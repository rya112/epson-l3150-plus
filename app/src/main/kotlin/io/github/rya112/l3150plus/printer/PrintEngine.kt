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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class JobRequest(
    val document: DocumentSource,
    val settings: PrintSettings,
    val passes: List<Pass>,
    val flip: FlipProfile,
    val target: PrinterTarget,
)

enum class Problem {
    REPORTED, CANCELLED,

    /** Cancelled, but the printer did not take the end of the job and may wait for the rest. */
    CUT, UNREACHABLE, INTERRUPTED, NOT_LOCAL, USB_MISSING, USB_DENIED, DOCUMENT,

    /** The process ended in the middle of the pass. */
    CLOSED,
}

/** Where the sheets of a pass are, as far as the printer tells. */
enum class Output {
    /** The printer does not say, as over USB. */
    UNKNOWN,
    COMING_OUT,
    OUT_OF_PAPER,

    /** A jam or an open cover. */
    NEEDS_ATTENTION,

    /** Still working on something that came before this pass. */
    BUSY,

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
        /** The job is being ended, so that the printer lets go of the sheet. */
        val cancelling: Boolean = false,
    ) : PrintState

    /**
     * The data of [printed] was handed over, but its sheets may still be coming out: the printer
     * keeps pages in memory. [output] helps, but the user says when it is safe to touch the paper.
     */
    data class WaitingForPaper(val printed: Pass, val next: Pass, val output: Output = Output.UNKNOWN) : PrintState

    /** After cancelling, [output] still tells what the printer does with the data it has. */
    data class Stopped(
        val pass: Pass,
        val sent: Int,
        val problem: Problem,
        val output: Output = Output.UNKNOWN,
    ) : PrintState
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
    private val cancelGraceMs: Long = 3 * 60_000,
    private val stuckGraceMs: Long = 30_000,
    private val log: PrintLog? = null,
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
    @Volatile private var aborted = false
    private var cancelTimer: Job? = null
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

    /**
     * Ends the job early. The printer first gets time to take the end of the page and of the
     * job, which waits behind the data that was already handed over. A printer that waits for
     * the user gets less time, because it takes nothing.
     */
    fun cancel() {
        if (cancelled || state.value !is PrintState.Printing) return
        cancelled = true
        log?.add("Cancel requested")
        mutableState.update { (it as? PrintState.Printing)?.copy(cancelling = true) ?: it }
        cancelTimer = scope.launch {
            val start = System.nanoTime()
            var waited = 0L
            while (waited < cancelGraceMs) {
                if (waited >= stuckGraceMs && (output == Output.OUT_OF_PAPER || output == Output.NEEDS_ATTENTION)) break
                delay(minOf(500, cancelGraceMs - waited))
                waited = (System.nanoTime() - start) / 1_000_000
            }
            cut("The printer did not take the end of the job in ${waited / 1000} s")
        }
    }

    /** After [cancel], does not wait for the printer any longer. */
    fun stopWaiting() {
        if (!cancelled || state.value !is PrintState.Printing) return
        cancelTimer?.cancel()
        scope.launch { cut("The user stopped waiting") }
    }

    private fun cut(reason: String) {
        val open = session ?: return
        aborted = true
        log?.add(reason)
        // Wakes up a write that is waiting for the printer.
        runCatching { open.abort() }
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
        cancelTimer?.cancel()
        cancelled = false
        aborted = false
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
            logStart(request, pass, skip)
            // From the start, because a printer in trouble may not take the connection.
            watch(target ?: request.target).await(FIRST_ANSWER_MS, TimeUnit.MILLISECONDS)
            val opened = connect(target ?: request.target, { cancelled && (session == null || aborted) }) {
                target = it
                log?.add("The printer moved to ${it.address}")
                onAddressChanged(it)
                watch(it).await(FIRST_ANSWER_MS, TimeUnit.MILLISECONDS)
            }
            session = opened
            opened.use {
                connected = true
                if (cancelled) throw PrintCancelledException()
                mutableState.update { (it as? PrintState.Printing)?.copy(connecting = false) ?: it }
                try {
                    PrintJob.send(
                        out = it.output,
                        settings = request.settings,
                        sides = pass.sides.drop(skip),
                        renderer = rendererFor(request),
                        isCancelled = { cancelled },
                        onSideSent = { count ->
                            sent = skip + count
                            log?.add("Side $sent of ${pass.sides.size} handed over")
                            savePosition(sent)
                            mutableState.update { s -> (s as? PrintState.Printing)?.copy(sent = sent) ?: s }
                        },
                    )
                } catch (e: PrintCancelledException) {
                    if (!aborted) {
                        log?.add("The page and the job were ended early")
                        it.finish()
                    }
                    throw e
                } catch (e: RenderException) {
                    runCatching { it.finish() }
                    throw e
                } catch (e: OutOfMemoryError) {
                    runCatching { it.finish() }
                    throw e
                }
                it.finish()
                // Aborting makes finish return early, which is not the same as success.
                if (cancelled) throw PrintCancelledException()
            }
            log?.add("Pass finished")
            finishPass()
        } catch (e: Exception) {
            Log.w("L3150Plus", "Pass stopped", e)
            val problem = problem(e, connected)
            // The printer goes on with what it already has, and may need paper for it.
            if (!connected || problem != Problem.CANCELLED && problem != Problem.CUT) stopWatching()
            log?.add("Pass stopped, $problem, $sent sides handed over, ${PrintLog.describe(e)}")
            mutableState.value = PrintState.Stopped(pass, sent, problem, output)
        } catch (e: OutOfMemoryError) {
            Log.w("L3150Plus", "Out of memory", e)
            log?.add("Pass stopped, out of memory")
            stopWatching()
            mutableState.value = PrintState.Stopped(pass, sent, Problem.DOCUMENT)
        } finally {
            session = null
            awake.close()
        }
    }

    private fun logStart(request: JobRequest, pass: Pass, skip: Int) {
        val settings = request.settings
        val connection = if ((target ?: request.target) is PrinterTarget.Wifi) "Wi-Fi" else "USB"
        log?.add(
            "Pass ${passIndex + 1} of ${request.passes.size}, ${if (pass.isBackPass) "backs" else "fronts"}: " +
                "${pass.sides.size} sides, $skip already good, $connection, ${settings.paper}, ${settings.media}, ${settings.quality}" +
                (if (settings.grayscale) ", gray" else "") + if (settings.slow) ", slow" else "",
        )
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
     *
     * The result opens after the first question. Waiting for it before any data is sent tells
     * other work of the printer from this pass, since the printer takes a job while busy.
     */
    private fun watch(printer: PrinterTarget): CountDownLatch {
        val me = Any()
        val asked = CountDownLatch(1)
        watcher = me
        scope.launch {
            try {
                openStatus(printer)?.use { source -> host.keepAwake().use { follow(source, me, asked); readOn(source) } }
            } catch (e: Exception) {
                Log.w("L3150Plus", "The status cannot be read", e)
                show(me, Output.UNKNOWN)
            } finally {
                asked.countDown()
            }
        }
        return asked
    }

    /** With the log on, goes on for a while to record what the printer does after the end. */
    private suspend fun readOn(source: StatusSource) {
        val end = System.nanoTime() + LOG_AFTER_NS
        while (log?.enabled == true && state.value !is PrintState.Printing && System.nanoTime() < end) {
            source.read()
            delay(statusIntervalMs)
        }
    }

    private suspend fun follow(source: StatusSource, me: Any, asked: CountDownLatch) {
        val end = System.nanoTime() + WATCH_LIMIT_NS
        var silent = 0
        var idle = 0
        val sentBefore = (state.value as? PrintState.Printing)?.sent
        var busyBefore = false
        while (watcher === me && System.nanoTime() < end) {
            // Taken before asking: an answer from before the end of the data proves nothing.
            val printing = state.value as? PrintState.Printing
            val sending = printing != null
            val status = source.read()
            if (asked.count > 0) busyBefore = status == PrinterStatus.BUSY
            if (status == PrinterStatus.IDLE) busyBefore = false
            asked.countDown()
            silent = if (status == null) silent + 1 else 0
            if (status != null) idle = if (status == PrinterStatus.IDLE && !sending) idle + 1 else 0
            when {
                silent >= MAX_SILENT -> {
                    show(me, Output.UNKNOWN)
                    if (!sending) return
                }
                status == PrinterStatus.OUT_OF_PAPER -> show(me, Output.OUT_OF_PAPER)
                status == PrinterStatus.NEEDS_ATTENTION -> show(me, Output.NEEDS_ATTENTION)
                status == PrinterStatus.OK -> {
                    show(me, Output.UNKNOWN)
                    // It would never tell that the sheets are out.
                    if (!sending) return
                }
                // The first side is only taken when its turn comes.
                status == PrinterStatus.BUSY && printing != null &&
                    (printing.connecting || busyBefore && printing.sent == sentBefore) -> show(me, Output.BUSY)
                printing?.connecting == true && status != null -> show(me, Output.UNKNOWN)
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
                is PrintState.Stopped -> it.copy(output = value)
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
        aborted || cancelled && connected && e !is PrintCancelledException && e !is RenderException -> Problem.CUT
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

        /** A little more than one question takes when the answer gets lost. */
        const val FIRST_ANSWER_MS = 2_000L
        const val LOG_AFTER_NS = 2 * 60 * 1_000_000_000L
        const val WATCH_LIMIT_NS = 30 * 60 * 1_000_000_000L
    }
}
