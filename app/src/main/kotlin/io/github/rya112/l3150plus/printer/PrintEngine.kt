package io.github.rya112.l3150plus.printer

import android.util.Log
import io.github.rya112.l3150plus.core.FlipProfile
import io.github.rya112.l3150plus.core.NotLocalAddressException
import io.github.rya112.l3150plus.core.Pass
import io.github.rya112.l3150plus.core.PrintCancelledException
import io.github.rya112.l3150plus.core.PrintJob
import io.github.rya112.l3150plus.core.PrintSettings
import io.github.rya112.l3150plus.core.RenderException
import io.github.rya112.l3150plus.core.SideRenderer
import io.github.rya112.l3150plus.document.DocumentSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.Closeable

class JobRequest(
    val document: DocumentSource,
    val settings: PrintSettings,
    val passes: List<Pass>,
    val flip: FlipProfile,
    val target: PrinterTarget,
)

enum class Problem { REPORTED, CANCELLED, UNREACHABLE, INTERRUPTED, NOT_LOCAL, USB_MISSING, USB_DENIED, DOCUMENT }

sealed interface PrintState {
    data object Idle : PrintState

    /** [sent] counts from the start of the pass, including sheets printed before a retry. */
    data class Printing(val pass: Pass, val sent: Int, val connecting: Boolean) : PrintState

    /**
     * The data of [printed] was handed over, but its sheets may still be coming out: the printer
     * keeps pages in memory. Only the user can tell when it is safe to touch the paper.
     */
    data class WaitingForPaper(val printed: Pass, val next: Pass) : PrintState
    data class Stopped(val pass: Pass, val sent: Int, val problem: Problem) : PrintState
    data class Finished(val printed: Pass) : PrintState
}

/** Opens a connection. Blocks; the first callback is polled, the second reports a new address. */
typealias Connector = (PrinterTarget, () -> Boolean, (PrinterTarget.Wifi) -> Unit) -> PrinterSession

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

    fun start(request: JobRequest) {
        if (state.value !is PrintState.Idle || request.passes.isEmpty()) return
        job = request
        target = request.target
        run(0, 0)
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
        mutableState.value = PrintState.Idle
        job = null
    }

    private fun run(index: Int, skip: Int) {
        val request = job ?: return
        val pass = request.passes[index]
        passIndex = index
        cancelled = false
        mutableState.value = PrintState.Printing(pass, skip, connecting = true)
        scope.launch { print(request, pass, skip) }
    }

    private fun print(request: JobRequest, pass: Pass, skip: Int) {
        val awake = host.keepAwake()
        var sent = skip
        var connected = false
        try {
            val opened = connect(target ?: request.target, { cancelled }) {
                target = it
                onAddressChanged(it)
            }
            session = opened
            opened.use {
                connected = true
                if (cancelled) throw PrintCancelledException()
                mutableState.value = PrintState.Printing(pass, sent, connecting = false)
                PrintJob.send(
                    out = it.output,
                    settings = request.settings,
                    sides = pass.sides.drop(skip),
                    renderer = rendererFor(request),
                    isCancelled = { cancelled },
                    onSideSent = { count ->
                        sent = skip + count
                        mutableState.value = PrintState.Printing(pass, sent, connecting = false)
                    },
                )
                it.finish()
                // Aborting makes finish return early, which is not the same as success.
                if (cancelled) throw PrintCancelledException()
            }
            finishPass()
        } catch (e: Exception) {
            Log.w("L3150Plus", "Pass stopped", e)
            mutableState.value = PrintState.Stopped(pass, sent, problem(e, connected))
        } catch (e: OutOfMemoryError) {
            Log.w("L3150Plus", "Out of memory", e)
            mutableState.value = PrintState.Stopped(pass, sent, Problem.DOCUMENT)
        } finally {
            session = null
            awake.close()
        }
    }

    private fun finishPass() {
        val passes = job?.passes ?: return
        val next = passes.getOrNull(passIndex + 1)
        mutableState.value = if (next == null) PrintState.Finished(passes[passIndex]) else PrintState.WaitingForPaper(passes[passIndex], next)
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
}
