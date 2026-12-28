package io.github.rya112.l3150plus.printer

import io.github.rya112.l3150plus.core.RenderException
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrintLogTest {
    private val folder = createTempDirectory("log").toFile()
    private val file = File(folder, "log.txt")
    private fun log(header: String = "") = PrintLog(file, header).also { it.enable(true); it.flush() }
    private fun PrintLog.texts() = lines.value.map { it.drop(19) }

    @AfterTest
    fun clean() {
        folder.deleteRecursively()
    }

    @Test
    fun recordsNothingUntilItIsTurnedOn() {
        val log = PrintLog(file)
        log.add("one")
        log.flush()
        assertTrue(log.lines.value.isEmpty())
        assertFalse(file.exists())
    }

    @Test
    fun survivesClosingTheApp() {
        log("App 1").run { add("one"); flush() }
        val again = log("App 2")
        again.add("two")
        assertEquals(listOf("App 1", "one", "App 2", "two"), again.texts())
    }

    @Test
    fun keepsOnlyTheNewestLines() {
        val log = log()
        repeat(3 * PrintLog.MAX_LINES) { log.add("$it") }
        log.flush()
        assertEquals(PrintLog.MAX_LINES, log.lines.value.size)
        assertEquals("${3 * PrintLog.MAX_LINES - 1}", log.texts().last())
        assertTrue(file.readLines().size <= 2 * PrintLog.MAX_LINES)
        assertEquals(log.lines.value, log().lines.value)
    }

    @Test
    fun turningItOffDeletesIt() {
        val log = log()
        log.add("one")
        log.enable(false)
        log.add("two")
        log.flush()
        assertTrue(log.lines.value.isEmpty())
        assertFalse(file.exists())
    }

    @Test
    fun sharedTextHidesAddressesAndKeepsTheRest() {
        val log = log()
        log.add("Connecting to 192.168.0.50, attempt 1")
        log.add("Not connected: failed to connect to /fe80::1ff:fe23:4567:890a%wlan0 (port 9100) from fd00::5")
        log.add("Status: 4/00 BUSY at 12.5 s")
        val shared = log.shareable().lines()
        assertEquals("Connecting to [address], attempt 1", shared[0].drop(19))
        assertEquals("Not connected: failed to connect to /[address] (port 9100) from [address]", shared[1].drop(19))
        assertEquals(log.lines.value[2], shared[2])
        assertTrue("192.168.0.50" in log.lines.value[0])
    }

    @Test
    fun aDamagedPageDoesNotRevealTheDocument() {
        assertFalse("secret" in PrintLog.describe(RenderException(IOException("secret.pdf"))))
        assertEquals("IOException: reset", PrintLog.describe(IOException("reset")))
    }

    @Test
    fun aFileThatCannotBeWrittenIsIgnored() {
        val log = PrintLog(File(folder, "missing/log.txt")).also { it.enable(true) }
        log.add("one")
        log.flush()
        log.add("two")
        log.flush()
        assertEquals(listOf("one", "two"), log.texts())
    }

    @Test
    fun followsTheDataAndThePauses() {
        val log = log()
        val gate = CountDownLatch(1)
        val received = java.io.ByteArrayOutputStream()
        val session = LoggedSession(object : PrinterSession {
            override val output = object : OutputStream() {
                override fun write(b: Int) = received.write(b)
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (received.size() > 0) gate.await(10, TimeUnit.SECONDS)
                    received.write(b, off, len)
                }
            }
            override fun finish() = Unit
            override fun abort() = Unit
            override fun close() = Unit
        }, log, sampleMs = 20)
        val data = ByteArray(4096) { it.toByte() }
        val sender = thread { session.output.write(data); session.output.write(data); session.finish(); session.close() }
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (log.texts().none { "nothing taken" in it } && System.nanoTime() < end) Thread.sleep(5)
        gate.countDown()
        sender.join(10_000)
        assertContentEquals(data + data, received.toByteArray())
        val texts = log.texts()
        assertTrue(texts.any { it.startsWith("Data: nothing taken for") && it.endsWith(" 4 KB handed over") }, "$texts")
        assertTrue("Data: all 8 KB handed over, waiting for the printer" in texts, "$texts")
        assertEquals("Connection closed", texts.last())
    }
}
