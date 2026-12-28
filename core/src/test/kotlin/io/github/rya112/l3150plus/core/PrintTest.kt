package io.github.rya112.l3150plus.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PrintTest {
    private val settings = PrintSettings(paper = Paper.A6)
    private val sides = listOf(Side(listOf(0), false, false), Side(listOf(null), false, false), Side(listOf(2), false, false))
    private val renderer = SideRenderer { side, width, top, rows, pixels ->
        for (i in 0 until rows * width) pixels[i] = 0xFF000000.toInt() or (side.slots[0]!! + top + i / width)
    }

    @Test
    fun stripsJoinIntoWholePages() {
        val out = ByteArrayOutputStream()
        val sent = mutableListOf<Int>()
        PrintJob.send(out, settings, sides, renderer) { sent += it }
        val job = EscprDecoder(out.toByteArray())
        assertEquals(listOf(1, 2, 3), sent)
        assertEquals(listOf(settings.paper.printableHeightPx, 0, settings.paper.printableHeightPx), job.pages.map { it.rows.size })
        assertTrue(job.pages[2].rows.all { (y, row) -> row.all { it == y + 2 } })
    }

    @Test
    fun renderingFailuresAreNotConnectionFailures() {
        assertFailsWith<RenderException> {
            PrintJob.send(ByteArrayOutputStream(), settings, sides, { _, _, _, _, _ -> throw java.io.IOException("bad page") })
        }
    }

    @Test
    fun cancellationStopsTheJob() {
        assertFailsWith<PrintCancelledException> {
            PrintJob.send(ByteArrayOutputStream(), settings, sides, renderer, isCancelled = { true })
        }
    }

    /** The bytes after the last page of a job that ran to its end. */
    private fun jobEnd(): String {
        val whole = ByteArrayOutputStream().also { PrintJob.send(it, settings, sides, renderer) }.toString("ISO-8859-1")
        return whole.substring(whole.lastIndexOf("endp") - 6)
    }

    @Test
    fun cancellingInTheMiddleOfAPageEndsThePageAndTheJob() {
        val out = ByteArrayOutputStream()
        var asked = 0
        val sent = mutableListOf<Int>()
        assertFailsWith<PrintCancelledException> {
            PrintJob.send(out, settings, sides, renderer, isCancelled = { ++asked > 100 }) { sent += it }
        }
        val job = EscprDecoder(out.toByteArray())
        assertEquals(1, job.pages.size)
        assertTrue(job.pages[0].rows.size in 1..100)
        assertEquals(emptyList(), sent)
        assertTrue(out.toString("ISO-8859-1").endsWith(jobEnd()))
    }

    @Test
    fun aPageThatCannotBePaintedStillEndsTheJob() {
        val out = ByteArrayOutputStream()
        assertFailsWith<RenderException> {
            PrintJob.send(out, settings, sides, { side, width, top, rows, pixels ->
                if (side.slots[0] == 2) throw IOException("bad page")
                renderer.render(side, width, top, rows, pixels)
            })
        }
        assertEquals(3, EscprDecoder(out.toByteArray()).pages.size)
        assertTrue(out.toString("ISO-8859-1").endsWith(jobEnd()))
    }

    @Test
    fun cancellingBeforeTheStartSendsNothing() {
        val out = ByteArrayOutputStream()
        assertFailsWith<PrintCancelledException> { PrintJob.send(out, settings, sides, renderer, isCancelled = { true }) }
        assertEquals(0, out.size())
    }

    @Test
    fun onlyPrivateNumericAddressesAreAccepted() {
        for (ok in listOf("192.168.15.20", " 10.0.0.9 ", "172.16.4.4", "169.254.1.1", "fe80::1", "fd00::5")) {
            NetworkPrinter.localAddress(ok)
        }
        for (bad in listOf("8.8.8.8", "printer.example.com", "172.32.0.1", "2001:db8::1", "", "192.168.1", "192.168.1.256", "0.0.0.0")) {
            assertFailsWith<NotLocalAddressException>(bad) { NetworkPrinter.localAddress(bad) }
        }
    }

    @Test
    fun connectionIsRetriedAndDataArrivesOnce() {
        val received = ByteArrayOutputStream()
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val reader = thread { server.accept().use { it.getInputStream().copyTo(received) } }
            var attempts = 0
            val socket = NetworkPrinter.connectWithRetry(
                InetSocketAddress(server.inetAddress, server.localPort),
                isCancelled = { false },
                newSocket = {
                    if (++attempts < 3) object : Socket() {
                        override fun connect(endpoint: java.net.SocketAddress?, timeout: Int) = throw java.net.ConnectException()
                    } else Socket()
                },
                delays = longArrayOf(0, 1, 1, 1),
            )
            val expected = ByteArrayOutputStream().also { PrintJob.send(it, settings, sides, renderer) }.toByteArray()
            val buffer = socket.sendBufferSize
            socket.getOutputStream().write(expected)
            NetworkPrinter.finish(socket)
            reader.join(5_000)
            assertEquals(3, attempts)
            assertEquals(128 * 1024, buffer)
            assertContentEquals(expected, received.toByteArray())
        }
    }

    @Test
    fun finishWaitsForASlowPrinter() {
        val data = ByteArray(300_000) { it.toByte() }
        val received = ByteArrayOutputStream()
        var done = false
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val printer = thread {
                server.accept().use {
                    val chunk = ByteArray(30_000)
                    while (true) {
                        val n = it.getInputStream().read(chunk)
                        if (n < 0) break
                        received.write(chunk, 0, n)
                        Thread.sleep(50)
                    }
                    done = true
                }
            }
            val socket = Socket(server.inetAddress, server.localPort)
            socket.getOutputStream().write(data)
            NetworkPrinter.finish(socket)
            assertTrue(done, "The connection was closed before the printer took everything")
            printer.join(5_000)
            assertContentEquals(data, received.toByteArray())
        }
    }

    @Test
    fun aConnectionLostWhileThePrinterReadsIsAnError() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val printer = thread {
                server.accept().use {
                    it.getInputStream().read()
                    it.setSoLinger(true, 0) // Closes with a reset.
                }
            }
            Socket(server.inetAddress, server.localPort).use { socket ->
                socket.getOutputStream().write(ByteArray(1_000))
                assertFailsWith<IOException> { NetworkPrinter.finish(socket) }
            }
            printer.join(5_000)
        }
    }
}
