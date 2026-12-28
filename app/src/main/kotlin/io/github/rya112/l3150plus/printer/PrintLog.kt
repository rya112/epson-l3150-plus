package io.github.rya112.l3150plus.printer

import io.github.rya112.l3150plus.core.RenderException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * What happened while printing, for developer mode. It records nothing until it is turned on,
 * and never leaves the phone by itself.
 *
 * Callers must not pass names or contents of documents. Files are written on a thread of their
 * own, and a failure to write is ignored, so that the log never holds up a print.
 */
class PrintLog(
    private val file: File,
    /** Opens the log each time the app starts, for example with its version. */
    private val header: String = "",
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "print-log").apply { isDaemon = true } }
    private val mutableLines = MutableStateFlow(emptyList<String>())

    /** Oldest first. */
    val lines: StateFlow<List<String>> = mutableLines.asStateFlow()

    @Volatile var enabled = false
        private set
    private var hasHeader = false
    private var inFile = 0

    /** Turning it off also deletes what was recorded. */
    @Synchronized
    fun enable(on: Boolean) {
        if (on == enabled) return
        enabled = on
        if (on) writer.execute(::load) else clear()
    }

    @Synchronized
    fun add(text: String) {
        if (!enabled) return
        if (!hasHeader) {
            hasHeader = true
            if (header.isNotEmpty()) add(header)
        }
        val line = TIME.format(Instant.ofEpochMilli(now()).atZone(ZoneId.systemDefault())) + " " +
            text.replace('\n', ' ').take(MAX_TEXT)
        mutableLines.value = (mutableLines.value + line).takeLast(MAX_LINES)
        writer.execute { save(line) }
    }

    @Synchronized
    fun clear() {
        mutableLines.value = emptyList()
        hasHeader = false
        writer.execute {
            file.delete()
            inFile = 0
        }
    }

    /** The log without the addresses of the local network. */
    fun shareable(): String = lines.value.joinToString("\n") {
        // The time looks like an address, so it stays out of the search.
        it.take(TIME_LENGTH) + ADDRESS.replace(it.drop(TIME_LENGTH), "[address]")
    }

    /** Waits until everything so far is in the file. */
    internal fun flush() {
        writer.submit {}.get(10, TimeUnit.SECONDS)
    }

    private fun load() {
        val old = try {
            if (file.exists()) file.readLines().takeLast(MAX_LINES) else return
        } catch (_: IOException) {
            return
        }
        inFile = old.size
        synchronized(this) {
            if (enabled) mutableLines.value = (old + mutableLines.value).takeLast(MAX_LINES)
        }
    }

    private fun save(line: String) {
        try {
            file.appendText(line + "\n")
            if (++inFile < 2 * MAX_LINES) return
            file.writeText(file.readLines().takeLast(MAX_LINES).joinToString("\n", postfix = "\n"))
            inFile = MAX_LINES
        } catch (_: IOException) {
            // The log is not worth a failed print.
        }
    }

    companion object {
        const val MAX_LINES = 1_000
        private const val MAX_TEXT = 200
        private const val TIME_LENGTH = 18
        private val TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS")

        private val ADDRESS = Regex(
            """\d{1,3}(\.\d{1,3}){3}|(?<![\w:])[0-9A-Fa-f]{0,4}(:[0-9A-Fa-f]{0,4}){2,7}(%[\w.-]+)?""",
        )

        /** The message of a page that failed may name the document, so only its type is kept. */
        fun describe(e: Throwable): String =
            if (e is RenderException) "the page could not be painted, ${e.cause?.javaClass?.simpleName}"
            else "${e.javaClass.simpleName}: ${e.message}"
    }
}
