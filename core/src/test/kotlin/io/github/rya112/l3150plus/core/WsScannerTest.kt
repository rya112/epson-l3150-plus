package io.github.rya112.l3150plus.core

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Header of a JPEG of 2544 x 3504 pixels, followed by bytes that look like the end of a line or part. */
internal fun jpeg(components: Int = 3) = byteArrayOf(-1, 0xD8.toByte(), -1, 0xE1.toByte(), 0, 4, 1, 2) +
    byteArrayOf(-1, 0xC0.toByte(), 0, 17, 8, 0x0D, 0xB0.toByte(), 0x09, 0xF0.toByte(), components.toByte()) +
    "\r\n--\r\n\r\n".toByteArray() + ByteArray(5_000) { it.toByte() } + byteArrayOf(-1, 0xD9.toByte())

class WsScannerTest {
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @AfterTest
    fun stop() = server.close()

    private fun scanner() = WsScanner("192.168.0.50", idleWaitMs = 1) { delays, isCancelled ->
        NetworkPrinter.connectWithRetry(InetSocketAddress(server.inetAddress, server.localPort), isCancelled, { Socket() }, delays)
    }

    /** Answers each request with what [answer] writes for its action. */
    private fun serve(answer: (action: String, socket: Socket) -> Unit) = thread(isDaemon = true) {
        while (true) {
            val socket = try {
                server.accept()
            } catch (_: IOException) {
                break
            }
            thread(isDaemon = true) {
                try {
                    socket.use {
                        val request = readRequest(it)
                        val action = Regex("wdp/scan/(\\w+)</a:Action>").find(request)!!.groupValues[1]
                        requests += request
                        answer(action, it)
                    }
                } catch (_: IOException) {
                    // The client went away, as when cancelling.
                }
            }
        }
    }

    private fun readRequest(socket: Socket): String {
        val input = socket.getInputStream()
        val text = StringBuilder()
        while (!text.endsWith("\r\n\r\n")) text.append(input.read().toChar())
        val length = Regex("Content-Length: (\\d+)").find(text)!!.groupValues[1].toInt()
        return text.toString() + String(input.readNBytes(length))
    }

    /** Chunked, as the L3150 answers. */
    private fun Socket.reply(body: ByteArray, status: String = "200 OK", type: String = "application/soap+xml", end: Boolean = true) {
        val out = ByteArrayOutputStream()
        out.write("HTTP/1.1 $status\r\nTransfer-Encoding: chunked\r\nContent-Type: $type\r\n\r\n".toByteArray())
        body.toList().chunked(700).forEach {
            out.write("%X\r\n".format(it.size).toByteArray() + it.toByteArray() + "\r\n".toByteArray())
        }
        if (end) out.write("0\r\n\r\n".toByteArray())
        getOutputStream().write(out.toByteArray())
        getOutputStream().flush()
    }

    private fun Socket.state(state: String) = reply("<w:ScannerState>$state</w:ScannerState>".toByteArray())
    private fun Socket.created() = reply("<w:JobId>7</w:JobId><w:JobToken>abc</w:JobToken>".toByteArray())
    private fun Socket.image(image: ByteArray, end: Boolean = true) = reply(
        "\r\n--x-1\r\nContent-Type: application/xop+xml\r\n\r\n<soap/>\r\n--x-1\r\nContent-Type:image/jpeg\r\n\r\n".toByteArray() +
            image + "\r\n--x-1--\r\n".toByteArray(),
        type = "multipart/related; boundary=\"x-1\"; type=\"application/xop+xml\"", end = end,
    )

    private fun actions() = synchronized(requests) { requests.map { Regex("wdp/scan/(\\w+)</a:Action>").find(it)!!.groupValues[1] } }

    @Test
    fun returnsTheImageUntouched() {
        serve { action, socket ->
            when (action) {
                "GetScannerElements" -> socket.state("Idle")
                "CreateScanJob" -> socket.created()
                "RetrieveImage" -> socket.image(jpeg())
            }
        }
        var received = 0
        val scanner = scanner()
        scanner.waitUntilIdle()
        assertContentEquals(jpeg(), scanner.scan(ScanSettings(ScanColor.GRAY, 100)) { received = it })
        assertTrue(received > jpeg().size)
        assertEquals(listOf("GetScannerElements", "CreateScanJob", "RetrieveImage"), actions())
        assertTrue("<c:ColorProcessing>Grayscale8</c:ColorProcessing><c:Resolution><c:Width>100</c:Width>" in requests[1])
        assertTrue("<c:JobId>7</c:JobId><c:JobToken>abc</c:JobToken>" in requests[2])
    }

    @Test
    fun waitsForABusyScanner() {
        var asked = 0
        serve { _, socket -> socket.state(if (++asked < 3) "Processing" else "Idle") }
        scanner().waitUntilIdle()
        assertEquals(3, asked)
    }

    @Test
    fun givesUpOnAScannerThatStaysBusy() {
        serve { _, socket -> socket.state("Processing") }
        assertFailsWith<ScannerBusyException> { scanner().waitUntilIdle() }
    }

    @Test
    fun readsTheStateAgainWhenAnAnswerIsLost() {
        var asked = 0
        serve { _, socket -> if (++asked == 2) socket.state("Idle") }
        scanner().waitUntilIdle()
        assertEquals(2, asked)
    }

    @Test
    fun neverStartsASecondScanByItself() {
        serve { _, _ -> }
        assertFailsWith<IOException> { scanner().scan(ScanSettings()) }
        assertEquals(listOf("CreateScanJob"), actions())
    }

    @Test
    fun tellsWhyAScanWasRefused() {
        serve { _, socket -> socket.reply("<Value>wscn:ServerErrorNotAcceptingJobs</Value>".toByteArray(), "400 Bad Request") }
        val failure = assertFailsWith<ScanRefusedException> { scanner().scan(ScanSettings()) }
        assertEquals("HTTP 400, ServerErrorNotAcceptingJobs", failure.message)
    }

    @Test
    fun aCutImageIsNotReturnedAndTheJobIsDropped() {
        serve { action, socket ->
            when (action) {
                "CreateScanJob" -> socket.created()
                "RetrieveImage" -> socket.image(jpeg(), end = false)
                "CancelJob" -> socket.reply(ByteArray(0))
            }
        }
        assertFailsWith<EOFException> { scanner().scan(ScanSettings()) }
        assertEquals(listOf("CreateScanJob", "RetrieveImage", "CancelJob"), actions())
        assertTrue("<c:JobId>7</c:JobId>" in requests[2])
    }

    @Test
    fun cancellingStopsTheTransferAndDropsTheJob() {
        val transferring = CountDownLatch(1)
        val dropped = CountDownLatch(1)
        serve { action, socket ->
            when (action) {
                "CreateScanJob" -> socket.created()
                "RetrieveImage" -> {
                    transferring.countDown()
                    dropped.await(10, TimeUnit.SECONDS)
                }
                "CancelJob" -> {
                    dropped.countDown()
                    socket.reply(ByteArray(0))
                }
            }
        }
        val scanner = scanner()
        thread {
            transferring.await()
            scanner.cancel()
        }
        assertFailsWith<PrintCancelledException> { scanner.scan(ScanSettings()) }
        assertEquals("CancelJob", actions().last())
    }

    @Test
    fun nothingIsSentAfterCancelling() {
        serve { _, socket -> socket.created() }
        val scanner = scanner().apply { cancel() }
        assertFailsWith<PrintCancelledException> { scanner.scan(ScanSettings()) }
        assertEquals(emptyList(), actions())
    }

    @Test
    fun refusesAnswersThatNeverEnd() {
        val endless = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n7FFFFFFF\r\n".byteInputStream()
        assertFailsWith<IOException> { HttpAnswer.read(endless) }
        assertFailsWith<IOException> { HttpAnswer.read("HTTP/1.1 200 OK\r\n\r\n".byteInputStream()) }
    }
}

class ImagePdfTest {
    @Test
    fun readsTheSizeOfAJpeg() {
        val info = JpegInfo.read(jpeg())!!
        assertEquals(listOf(2544, 3504, 3), listOf(info.width, info.height, info.components))
        assertNull(JpegInfo.read("not an image".toByteArray()))
        assertNull(JpegInfo.read(jpeg().copyOf(12)))
        assertNull(JpegInfo.read(jpeg(components = 4)))
    }

    @Test
    fun keepsTheImagesAndTheirSizeOnPaper() {
        val out = ByteArrayOutputStream()
        ImagePdf.write(listOf(PdfPage(300) { jpeg() }, PdfPage(100, turns = 1) { jpeg(components = 1) }), out)
        val pdf = String(out.toByteArray(), Charsets.ISO_8859_1)
        assertTrue("/Count 2 /Kids [3 0 R 6 0 R]" in pdf)
        assertTrue("/MediaBox [0 0 610.56 840.96] /Rotate 0 " in pdf)
        assertTrue("/MediaBox [0 0 1831.68 2522.88] /Rotate 90 " in pdf)
        assertTrue("/DeviceRGB" in pdf && "/DeviceGray" in pdf)
        assertTrue(String(jpeg(), Charsets.ISO_8859_1) in pdf)
    }

    @Test
    fun theTableOfContentsPointsAtEachObject() {
        val out = ByteArrayOutputStream()
        ImagePdf.write(List(2) { PdfPage(100) { jpeg() } }, out)
        val pdf = String(out.toByteArray(), Charsets.ISO_8859_1)
        val table = pdf.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        assertTrue(pdf.startsWith("xref\n0 9\n", table))
        val offsets = Regex("(\\d{10}) 00000 n ").findAll(pdf.substring(table)).map { it.groupValues[1].toInt() }.toList()
        assertEquals(8, offsets.size)
        offsets.forEachIndexed { i, offset -> assertTrue(pdf.startsWith("${i + 1} 0 obj\n", offset)) }
    }
}
