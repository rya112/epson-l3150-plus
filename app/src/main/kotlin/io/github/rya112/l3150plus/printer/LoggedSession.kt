package io.github.rya112.l3150plus.printer

import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Records how fast [session] takes the data. The data itself is never recorded. */
class LoggedSession(
    private val session: PrinterSession,
    private val log: PrintLog,
    private val sampleMs: Long = 5_000,
) : PrinterSession {
    @Volatile private var bytes = 0L
    @Volatile private var blockedSince = 0L
    @Volatile private var longestPause = 0L
    private val closed = CountDownLatch(1)

    override val output: OutputStream = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            timed { session.output.write(b, off, len) }
            bytes += len
        }

        override fun flush() = timed { session.output.flush() }
    }

    init {
        thread(isDaemon = true, name = "print-log-data") { sample() }
    }

    override fun finish() {
        log.add("Data: all ${kb(bytes)} KB handed over, waiting for the printer")
        val start = System.nanoTime()
        session.finish()
        log.add("Waited ${seconds(System.nanoTime() - start)} s for the end of the connection")
    }

    override fun abort() {
        log.add("Connection cut by the app, ${kb(bytes)} KB handed over")
        session.abort()
    }

    override fun close() {
        closed.countDown()
        session.close()
        log.add("Connection closed")
    }

    private inline fun timed(write: () -> Unit) {
        val start = System.nanoTime()
        blockedSince = start
        try {
            write()
        } finally {
            blockedSince = 0
            longestPause = maxOf(longestPause, System.nanoTime() - start)
        }
    }

    private fun sample() {
        var before = 0L
        var time = System.nanoTime()
        var report = sampleMs
        while (!closed.await(sampleMs, TimeUnit.MILLISECONDS)) {
            val now = System.nanoTime()
            val total = bytes
            val since = blockedSince
            val blocked = if (since == 0L) 0 else now - since
            if (total != before) {
                val speed = (total - before) / 1024 * 1_000_000_000 / (now - time)
                log.add("Data: ${kb(total)} KB handed over, $speed KB/s, longest pause ${seconds(maxOf(longestPause, blocked))} s")
                longestPause = 0
                report = sampleMs
            } else if (blocked / 1_000_000 >= report) {
                // Less and less often, because a printer without paper can wait for a long time.
                log.add("Data: nothing taken for ${seconds(blocked)} s, ${kb(total)} KB handed over")
                report *= 2
            }
            before = total
            time = now
        }
    }

    private fun kb(value: Long) = value / 1024
    private fun seconds(nanos: Long) = "${nanos / 1_000_000_000}.${nanos / 100_000_000 % 10}"
}
