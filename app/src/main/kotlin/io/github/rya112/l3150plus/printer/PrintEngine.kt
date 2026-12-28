package io.github.rya112.l3150plus.printer

import android.util.Log
import io.github.rya112.l3150plus.core.FlipProfile
import io.github.rya112.l3150plus.core.NotLocalAddressException
import io.github.rya112.l3150plus.core.Pass
import io.github.rya112.l3150plus.core.PrintCancelledException
import io.github.rya112.l3150plus.core.PrintJob
import io.github.rya112.l3150plus.core.PrintSettings
import io.github.rya112.l3150plus.core.PrinterStatus
import io.github.rya112.l3150plus.core.RenderException
import io.github.rya112.l3150plus.core.SideRenderer
import io.github.rya112.l3150plus.document.DocumentSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.Closeable

class JobRequest(
    val document: DocumentSource,
    val settings: PrintSettings,
    val passes: List<Pass>,
    val flip: FlipProfile,
    val target: PrinterTarget,
)

enum class Problem {
    REPORTED, CANCELLED, UNREACHABLE, INTERRUPTED, NOT_LOCAL, USB_MISSING, USB_DENIED, DOCUMENT,

    /** The process ended in the middle of the pass. */
    CLOSED,
}

/** Where the sheets of a pass are, as far as the printer tells. */
enum class Output {
    /** The printer does not say, as over USB. */
    UNKNOWN,
    COMING_OUT,
    OUT_OF_PAPER,

    /** The printer took all the data and stopped. */
    DONE,
}

sealed interface PrintState {
    data object Idle : PrintState

    /** [sent] counts from the start of the pass, including sheets printed before a retry. */
    data class Printing(
        val pass: Pass,
        val sent: Int,
        val connecting: Boolean,
        val output: Output = Output.UNKNOWN,
    ) : PrintState

    /**
     * The data of [printed] was handed over, but its sheets may still be coming out: the printer
     * keeps pages in memory. [output] helps, but the user says when it is safe to touch the paper.
     */
    data class WaitingForPaper(val printed: Pass, val next: Pass, val output: Output = Output.UNKNOWN) : PrintState
    data class Stopped(val pass: Pass, val sent: Int, val problem: Problem) : PrintState
    data class Finished(val printed: Pass, val output: Output = Output.UNKNOWN) : PrintState
}

/** Opens a connection. Blocks; the first callback is polled, the second reports a new address. */
typealias Connector = (PrinterTarget, () -> Boolean, (PrinterTarget.Wifi) -> Unit) -> PrinterSession

/** Reads the printer's status. */
interface StatusSource : Closeable {
    /** Blocks for a moment. Null when there was no answer. */
    fun read(): PrinterStatus?
}

/** What the engine needs from the system while a job is open. */
interface JobHost {
    /** A job started or went on. Called from the main thread. */
    fun onJobActive()

    /** Keeps the processor running until closed. */
    fun keepAwake(): Closeable
}

/**
 * Runs one job at a time and outlives the screen that started it.
 *
 * Commands come from the main thread and printing happens on [dispatcher]. [state] is the only
 * way progress leaves this class.
 */
class PrintEngine(
    private val connect: Connector,
    private val rendererFor: (JobRequest) -> SideRenderer,
    private val host: JobHost,
    /** Null for printers whose status cannot be read. */
    private val openStatus: (PrinterTarget) -> StatusSource? = { null },
    private val store: JobStore,
    private val statusIntervalMs: Long = 2_000,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutableState = MutableStateFlow<PrintState>(PrintState.Idle)
    val state: StateFlow<PrintState> = mutableState.asStateFlow()

    /** Called when the printer was found at a new address. */
    @Volatile var onAddressChanged: (PrinterTarget.Wifi) -> Unit = {}

    /** The open job, printing or waiting for the user. */
    @Volatile var job: JobRequest? = null
        private set
    @Volatile private var target: PrinterTarget? = null
    @Volatile private var passIndex = 0

    @Volatile private var cancelled = false
    @Volatile private var session: PrinterSession? = null

    /** Identifies the only watcher allowed to change [output]; the others give up. */
    @Volatile private var watcher: Any? = null
    @Volatile private var output = Output.UNKNOWN

    fun start(request: JobRequest) {
        if (state.value !is PrintState.Idle || request.passes.isEmpty()) return
        job = request
        target = request.target
        run(0, 0)
        host.onJobActive()
    }

    /**
     * Opens a job left by a process that ended. Nothing is sent: the user first says what came
     * out, as after any other stop.
     */
    fun restore(request: JobRequest, position: JobPosition) {
        if (state.value !is PrintState.Idle) return
        val pass = request.passes.getOrNull(position.pass) ?: return
        val next = request.passes.getOrNull(position.pass + 1)
        job = request
        target = request.target
        passIndex = position.pass
        if (position.waiting && next != null) {
            mutableState.value = PrintState.WaitingForPaper(pass, next)
            watch(request.target)
        } else {
            mutableState.value = PrintState.Stopped(pass, position.sent.coerceIn(0, pass.sides.size), Problem.CLOSED)
        }
        host.onJobActive()
    }

    /** Prints the next pass, once the user has put the paper back. */
    fun continueJob() {
        if (state.value is PrintState.WaitingForPaper) run(passIndex + 1, 0)
    }

    /** Retries the current pass, leaving out sides that already came out well. */
    fun resume(goodSides: Int) {
        val stopped = state.value as? PrintState.Stopped ?: return
        if (goodSides >= stopped.pass.sides.size) finishPass() else run(passIndex, goodSides)
        // The host lets go of finished jobs, and this one may have been reported after its end.
        if (state.value !is PrintState.Finished) host.onJobActive()
    }

    /** The data was sent, but some sheet of the last pass came out wrong or not at all. */
    fun reportProblem() {
        val printed = when (val current = state.value) {
            is PrintState.WaitingForPaper -> current.printed
            is PrintState.Finished -> current.printed
            else -> return
        }
        stopWatching()
        savePosition(printed.sides.size)
        mutableState.value = PrintState.Stopped(printed, printed.sides.size, Problem.REPORTED)
    }

    fun cancel() {
        cancelled = true
        // Aborting wakes up a write that is waiting for the printer.
        val open = session
        scope.launch { runCatching { open?.abort() } }
    }

    /** Lets a stopped job go on with the printer the user just chose. */
    fun useTarget(printer: PrinterTarget) {
        if (state.value !is PrintState.Printing) target = printer
    }

    /** Forgets a job that is not printing at the moment. */
    fun dismiss() {
        if (state.value is PrintState.Printing) return
        stopWatching()
        store.clear()
        mutableState.value = PrintState.Idle
        job = null
    }

    private fun run(index: Int, skip: Int) {
        val request = job ?: return
        val pass = request.passes[index]
        passIndex = index
        cancelled = false
        stopWatching()
        mutableState.value = PrintState.Printing(pass, skip, connecting = true)
        scope.launch { print(request, pass, skip) }
    }

    private fun print(request: JobRequest, pass: Pass, skip: Int) {
        val awake = host.keepAwake()
        var sent = skip
        var connected = false
        try {
            // Before any data leaves, so that a pass is never taken as not started.
            savePosition(skip)
            val opened = connect(target ?: request.target, { cancelled }) {
                target = it
                onAddressChanged(it)
            }
            session = opened
            opened.use {
                connected = true
                if (cancelled) throw PrintCancelledException()
                mutableState.value = PrintState.Printing(pass, sent, connecting = false)
                watch(target ?: request.target)
                PrintJob.send(
                    out = it.output,
                    settings = request.settings,
                    sides = pass.sides.drop(skip),
                    renderer = rendererFor(request),
                    isCancelled = { cancelled },
                    onSideSent = { count ->
                        sent = skip + count
                        savePosition(sent)
                        mutableState.value = PrintState.Printing(pass, sent, connecting = false, output)
                    },
                )
                it.finish()
                // Aborting makes finish return early, which is not the same as success.
                if (cancelled) throw PrintCancelledException()
            }
            finishPass()
        } catch (e: Exception) {
            Log.w("L3150Plus", "Pass stopped", e)
            stopWatching()
            mutableState.value = PrintState.Stopped(pass, sent, problem(e, connected))
        } catch (e: OutOfMemoryError) {
            Log.w("L3150Plus", "Out of memory", e)
            stopWatching()
            mutableState.value = PrintState.Stopped(pass, sent, Problem.DOCUMENT)
        } finally {
            session = null
            awake.close()
        }
    }

    private fun finishPass() {
        val passes = job?.passes ?: return
        val next = passes.getOrNull(passIndex + 1)
        // Saved before it is shown: from then on the main thread may change it.
        if (next == null) store.clear() else savePosition(passes[passIndex].sides.size, waiting = true)
        mutableState.value = if (next == null) PrintState.Finished(passes[passIndex], output) else PrintState.WaitingForPaper(passes[passIndex], next, output)
    }

    private fun savePosition(sent: Int, waiting: Boolean = false) {
        job?.let { store.save(it, JobPosition(passIndex, sent, waiting)) }
    }

    /**
     * Follows the printer until the sheets of this pass are out. It only informs: a printer that
     * does not answer changes nothing in the job.
     */
    private fun watch(printer: PrinterTarget) {
        val me = Any()
        watcher = me
        scope.launch {
            try {
                openStatus(printer)?.use { source -> host.keepAwake().use { follow(source, me) } }
            } catch (e: Exception) {
                Log.w("L3150Plus", "The status cannot be read", e)
                show(me, Output.UNKNOWN)
            }
        }
    }

    private suspend fun follow(source: StatusSource, me: Any) {
        val end = System.nanoTime() + WATCH_LIMIT_NS
        var silent = 0
        var idle = 0
        while (watcher === me && System.nanoTime() < end) {
            // Taken before asking: an answer from before the end of the data proves nothing.
            val sending = state.value is PrintState.Printing
            val status = source.read()
            silent = if (status == null) silent + 1 else 0
            if (status != null) idle = if (status == PrinterStatus.IDLE && !sending) idle + 1 else 0
            when {
                silent >= MAX_SILENT -> {
                    show(me, Output.UNKNOWN)
                    if (!sending) return
                }
                status == PrinterStatus.OUT_OF_PAPER -> show(me, Output.OUT_OF_PAPER)
                // Twice, because the printer may take a moment to start.
                idle >= 2 -> return show(me, Output.DONE)
                status != null -> show(me, Output.COMING_OUT)
            }
            delay(statusIntervalMs)
        }
        show(me, Output.UNKNOWN)
    }

    @Synchronized
    private fun show(me: Any, value: Output) {
        if (watcher !== me) return
        output = value
        mutableState.update {
            when (it) {
                is PrintState.Printing -> it.copy(output = value)
                is PrintState.WaitingForPaper -> it.copy(output = value)
                is PrintState.Finished -> it.copy(output = value)
                else -> it
            }
        }
    }

    @Synchronized
    private fun stopWatching() {
        watcher = null
        output = Output.UNKNOWN
    }

    private fun problem(e: Exception, connected: Boolean): Problem = when {
        cancelled || e is PrintCancelledException -> Problem.CANCELLED
        e is NotLocalAddressException -> Problem.NOT_LOCAL
        e is UsbPrinterMissingException -> Problem.USB_MISSING
        e is UsbPermissionException -> Problem.USB_DENIED
        e is RenderException -> Problem.DOCUMENT
        connected -> Problem.INTERRUPTED
        else -> Problem.UNREACHABLE
    }

    private companion object {
        /** About a minute without an answer. */
        const val MAX_SILENT = 17
        const val WATCH_LIMIT_NS = 30 * 60 * 1_000_000_000L
    }
}
