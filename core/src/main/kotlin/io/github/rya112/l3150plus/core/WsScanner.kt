package io.github.rya112.l3150plus.core

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket
import java.util.UUID

/** [code] is the name used by the protocol. */
enum class ScanColor(val code: String) { COLOR("RGB24"), GRAY("Grayscale8") }

/** The L3150 only offers 100 and 300 [dpi] over Wi-Fi. */
data class ScanSettings(val color: ScanColor = ScanColor.COLOR, val dpi: Int = 300)

class ScannerBusyException : IOException("The scanner is busy")

/** The printer answered, but did not scan. */
class ScanRefusedException(reason: String) : IOException(reason)

/**
 * Scans over Wi-Fi with WS-Scan, a public protocol by Microsoft: SOAP messages over HTTP on port 80.
 * The calls block. [cancel] may come from any thread.
 */
class WsScanner internal constructor(
    private val host: String,
    private val idleWaitMs: Long = 2_000,
    private val connect: (delays: LongArray, isCancelled: () -> Boolean) -> Socket,
) {
    @Volatile private var cancelled = false
    @Volatile private var current: Socket? = null

    /** Closing the connection is what stops a transfer. The L3150 then drops the job. */
    fun cancel() {
        cancelled = true
        current?.close()
    }

    /** Waits a little, because the scanner takes a moment to be free after a cancelled scan. */
    fun waitUntilIdle() = stoppable {
        repeat(IDLE_CHECKS) { check ->
            if (check > 0) Thread.sleep(idleWaitMs)
            if (state() == "Idle") return@stoppable
        }
        throw ScannerBusyException()
    }

    /** Scans the whole glass and returns a JPEG. [onProgress] gets the number of bytes received so far. */
    fun scan(settings: ScanSettings, onProgress: (Int) -> Unit = {}): ByteArray = stoppable {
        // Sent only once: a second request could start a second scan.
        val created = call("CreateScanJob", ticket(settings))
        val job = created.text("JobId")
        val token = created.text("JobToken")
        if (created.status != 200 || job == null || token == null) throw ScanRefusedException(created.fault())
        try {
            val request = "<c:RetrieveImageRequest><c:JobId>$job</c:JobId><c:JobToken>$token</c:JobToken>" +
                "<c:DocumentDescription><c:DocumentName>scan</c:DocumentName></c:DocumentDescription></c:RetrieveImageRequest>"
            val answer = call("RetrieveImage", request, SCAN_TIMEOUT_MS, onProgress)
            if (answer.status != 200) throw ScanRefusedException(answer.fault())
            answer.image()
        } catch (e: IOException) {
            drop(job)
            throw e
        }
    }

    private fun state(): String? {
        val request = "<c:GetScannerElementsRequest><c:RequestedElements><c:Name>c:ScannerStatus</c:Name>" +
            "</c:RequestedElements></c:GetScannerElementsRequest>"
        var failure: IOException? = null
        // Reading the state changes nothing, so it may be repeated.
        repeat(STATE_ATTEMPTS) {
            try {
                return call("GetScannerElements", request, STATE_TIMEOUT_MS).text("ScannerState")
            } catch (e: IOException) {
                if (cancelled) throw e
                failure = e
            }
        }
        throw failure!!
    }

    /** Best effort. Without it the L3150 drops the job by itself in under a minute. */
    private fun drop(job: String) {
        try {
            val body = "<c:CancelJobRequest><c:JobId>$job</c:JobId></c:CancelJobRequest>"
            connect(longArrayOf(0, 1_000)) { false }.use { exchange(it, "CancelJob", body, STATE_TIMEOUT_MS) {} }
        } catch (_: IOException) {
            // What made the scan fail matters more.
        }
    }

    private fun call(action: String, body: String, timeoutMs: Int = ANSWER_TIMEOUT_MS, onProgress: (Int) -> Unit = {}): HttpAnswer =
        connect(CONNECT_DELAYS_MS) { cancelled }.use { socket ->
            current = socket
            try {
                if (cancelled) throw PrintCancelledException()
                exchange(socket, action, body, timeoutMs, onProgress)
            } finally {
                current = null
            }
        }

    private fun exchange(socket: Socket, action: String, body: String, timeoutMs: Int, onProgress: (Int) -> Unit): HttpAnswer {
        socket.soTimeout = timeoutMs
        val envelope = envelope(action, body).toByteArray()
        val head = "POST $PATH HTTP/1.1\r\nHost: $host\r\nContent-Type: application/soap+xml; charset=utf-8\r\n" +
            "Content-Length: ${envelope.size}\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(head.toByteArray() + envelope)
            flush()
        }
        return HttpAnswer.read(socket.getInputStream().buffered(), onProgress)
    }

    /** Tells a cancelled scan from a broken connection. */
    private inline fun <T> stoppable(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw if (cancelled) PrintCancelledException() else e
    }

    private fun envelope(action: String, body: String) =
        """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope" """ +
            """xmlns:a="http://schemas.xmlsoap.org/ws/2004/08/addressing" xmlns:c="$SCAN"><s:Header>""" +
            "<a:To>http://$host:$PORT$PATH</a:To><a:Action>$SCAN/$action</a:Action>" +
            "<a:MessageID>urn:uuid:${UUID.randomUUID()}</a:MessageID><a:ReplyTo><a:Address>" +
            "http://schemas.xmlsoap.org/ws/2004/08/addressing/role/anonymous</a:Address></a:ReplyTo></s:Header>" +
            "<s:Body>$body</s:Body></s:Envelope>"

    companion object {
        const val PORT = 80
        private const val PATH = "/WDP/SCAN"
        private const val SCAN = "http://schemas.microsoft.com/windows/2006/08/wdp/scan"
        private const val IDLE_CHECKS = 5
        private const val STATE_ATTEMPTS = 3
        private const val STATE_TIMEOUT_MS = 10_000
        private const val ANSWER_TIMEOUT_MS = 30_000

        /** The longest silence while the scanner works, not the length of the scan. */
        private const val SCAN_TIMEOUT_MS = 60_000

        /** The L3150 often ignores the first attempts on this port. */
        private val CONNECT_DELAYS_MS = longArrayOf(0, 1_000, 2_000, 4_000)

        /** The whole glass, in thousandths of an inch. */
        private const val WIDTH = 8500
        private const val HEIGHT = 11700

        fun at(address: InetAddress, newSocket: () -> Socket = { Socket() }): WsScanner {
            val text = address.hostAddress.orEmpty().substringBefore('%')
            return WsScanner(if (':' in text) "[$text]" else text) { delays, isCancelled ->
                NetworkPrinter.connect(address, PORT, isCancelled, delays, newSocket)
            }
        }

        private fun ticket(settings: ScanSettings) =
            "<c:CreateScanJobRequest><c:ScanTicket><c:JobDescription><c:JobName>scan</c:JobName>" +
                "<c:JobOriginatingUserName>user</c:JobOriginatingUserName><c:JobInformation>scan</c:JobInformation>" +
                "</c:JobDescription><c:DocumentParameters><c:Format>exif</c:Format>" +
                "<c:CompressionQualityFactor>50</c:CompressionQualityFactor><c:ImagesToTransfer>1</c:ImagesToTransfer>" +
                "<c:InputSource>Platen</c:InputSource><c:ContentType>Text</c:ContentType><c:InputSize><c:InputMediaSize>" +
                "<c:Width>$WIDTH</c:Width><c:Height>$HEIGHT</c:Height></c:InputMediaSize></c:InputSize>" +
                "<c:Exposure><c:ExposureSettings><c:Contrast>0</c:Contrast><c:Brightness>0</c:Brightness>" +
                "<c:Sharpness>0</c:Sharpness></c:ExposureSettings></c:Exposure><c:Scaling><c:ScalingWidth>100</c:ScalingWidth>" +
                "<c:ScalingHeight>100</c:ScalingHeight></c:Scaling><c:Rotation>0</c:Rotation><c:MediaSides><c:MediaFront>" +
                "<c:ScanRegion><c:ScanRegionXOffset>0</c:ScanRegionXOffset><c:ScanRegionYOffset>0</c:ScanRegionYOffset>" +
                "<c:ScanRegionWidth>$WIDTH</c:ScanRegionWidth><c:ScanRegionHeight>$HEIGHT</c:ScanRegionHeight></c:ScanRegion>" +
                "<c:ColorProcessing>${settings.color.code}</c:ColorProcessing><c:Resolution><c:Width>${settings.dpi}</c:Width>" +
                "<c:Height>${settings.dpi}</c:Height></c:Resolution></c:MediaFront></c:MediaSides></c:DocumentParameters>" +
                "</c:ScanTicket></c:CreateScanJobRequest>"
    }
}

internal class HttpAnswer(val status: Int, private val contentType: String, private val body: ByteArray) {
    private val content by lazy { String(body, Charsets.ISO_8859_1) }

    /** The text of the first [element], whatever its prefix. */
    fun text(element: String): String? = Regex("<(?:\\w+:)?$element(?:\\s[^>]*)?>\\s*([^<]*?)\\s*<").find(content)?.groupValues?.get(1)

    fun fault(): String = "HTTP $status, " + (Regex("""\w+:((?:Client|Server)Error\w+)""").find(content)?.groupValues?.get(1) ?: "no details")

    /** The image part of a multipart answer. */
    fun image(): ByteArray {
        val boundary = Regex("""boundary="?([^";]+)""").find(contentType)?.groupValues?.get(1)
            ?: throw ScanRefusedException("The answer has no image")
        val delimiter = "--$boundary"
        var start = content.indexOf(delimiter)
        while (start >= 0) {
            val headersEnd = content.indexOf("\r\n\r\n", start)
            val end = content.indexOf("\r\n$delimiter", start + delimiter.length)
            if (headersEnd < 0 || end < 0) break
            val isImage = content.substring(start, headersEnd).contains("content-type:\\s*image/".toRegex(RegexOption.IGNORE_CASE))
            if (isImage && headersEnd + 4 <= end) {
                val image = body.copyOfRange(headersEnd + 4, end)
                if (JpegInfo.read(image) == null) break
                return image
            }
            start = end + 2
        }
        throw ScanRefusedException("The answer has no image")
    }

    companion object {
        /** Far above a full page at 300 dpi. Protects the memory from a device that never stops. */
        private const val MAX_BODY = 64 * 1024 * 1024
        private const val MAX_LINE = 8 * 1024

        fun read(input: InputStream, onProgress: (Int) -> Unit = {}): HttpAnswer {
            val status = line(input).split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("Not an HTTP answer")
            val headers = generateSequence { line(input).ifEmpty { null } }
                .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':', "").trim() }
            val body = ByteArrayOutputStream()
            if (headers["transfer-encoding"].equals("chunked", ignoreCase = true)) {
                while (true) {
                    val size = line(input).substringBefore(';').trim().toIntOrNull(16)?.takeIf { it >= 0 } ?: throw IOException("Bad chunk")
                    if (size == 0) break
                    copy(input, body, size, onProgress)
                    line(input)
                }
            } else {
                // Without a length there would be no way to tell a complete answer from a cut one.
                val length = headers["content-length"]?.toIntOrNull()?.takeIf { it >= 0 } ?: throw IOException("No length")
                copy(input, body, length, onProgress)
            }
            return HttpAnswer(status, headers["content-type"].orEmpty(), body.toByteArray())
        }

        private fun copy(input: InputStream, body: ByteArrayOutputStream, size: Int, onProgress: (Int) -> Unit) {
            if (size > MAX_BODY - body.size()) throw IOException("The answer is too long")
            val buffer = ByteArray(16 * 1024)
            var left = size
            while (left > 0) {
                val n = input.read(buffer, 0, minOf(left, buffer.size))
                if (n < 0) throw EOFException("The answer was cut")
                body.write(buffer, 0, n)
                left -= n
                onProgress(body.size())
            }
        }

        private fun line(input: InputStream): String {
            val text = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0) throw EOFException("The answer was cut")
                if (c == '\n'.code) return text.toString().removeSuffix("\r")
                if (text.length >= MAX_LINE) throw IOException("The line is too long")
                text.append(c.toChar())
            }
        }
    }
}
