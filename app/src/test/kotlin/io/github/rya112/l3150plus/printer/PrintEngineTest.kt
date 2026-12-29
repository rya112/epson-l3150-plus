package io.github.rya112.l3150plus.printer

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import io.github.rya112.l3150plus.core.FlipProfile
import io.github.rya112.l3150plus.core.LayoutMode
import io.github.rya112.l3150plus.core.LayoutOptions
import io.github.rya112.l3150plus.core.NotLocalAddressException
import io.github.rya112.l3150plus.core.Paper
import io.github.rya112.l3150plus.core.PrintSettings
import io.github.rya112.l3150plus.core.PrinterStatus
import io.github.rya112.l3150plus.core.SheetPlanner
import io.github.rya112.l3150plus.core.SideRenderer
import io.github.rya112.l3150plus.document.DocumentSource
import io.github.rya112.l3150plus.document.PageSize
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrintEngineTest {
    private val awake = AtomicInteger()
    private val activations = AtomicInteger()
    private val printed = mutableListOf<Int?>()
    private var connect: Connector = { _, _, _ -> FakeSession() }
    private var render = SideRenderer { side, _, top, _, pixels ->
        if (top == 0) synchronized(printed) { printed += side.slots.first() }
        pixels.fill(-1)
    }
    private val host = object : JobHost {
        override fun onJobActive() { activations.incrementAndGet() }
        override fun keepAwake(): Closeable { awake.incrementAndGet(); return Closeable { awake.decrementAndGet() } }
    }
    private var openStatus: (PrinterTarget) -> StatusSource? = { null }
    private val store = object : JobStore {
        @Volatile var saved: Pair<JobRequest, JobPosition>? = null
        override fun save(job: JobRequest, position: JobPosition) { saved = job to position }
        override fun clear() { saved = null }
    }
    private var grace = 10_000L
    private var engine = newEngine()
    private fun newEngine() = PrintEngine({ t, c, a -> connect(t, c, a) }, { render }, host, { openStatus(it) }, store, statusIntervalMs = 5, cancelGraceMs = grace, stuckGraceMs = 50)

    /** What the printer says from now on. */
    @Volatile private var status: PrinterStatus? = PrinterStatus.BUSY
    private val statusClosed = AtomicInteger()
    private fun answerStatus() {
        openStatus = {
            object : StatusSource {
                override fun read() = status
                override fun close() { statusClosed.incrementAndGet() }
            }
        }
    }

    private fun awaitTrue(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition() && System.nanoTime() < end) Thread.sleep(5)
        assertTrue(condition(), what)
    }

    private fun awaitOutput(output: Output) = awaitTrue("$output, but the state is ${engine.state.value}") {
        when (val s = engine.state.value) {
            is PrintState.Printing -> s.output == output
            is PrintState.WaitingForPaper -> s.output == output
            is PrintState.Finished -> s.output == output
            else -> false
        }
    }

    private open class FakeSession(override val output: OutputStream = OutputStream.nullOutputStream()) : PrinterSession {
        override fun finish() = Unit
        override fun abort() = Unit
        override fun close() = Unit
    }

    private object NoDocument : DocumentSource {
        override val name = "test"
        override val pageCount = 0
        override fun size(page: Int) = PageSize(1.0, 1.0)
        override fun draw(page: Int, target: Bitmap, clip: Rect, matrix: Matrix) = Unit
        override fun close() = Unit
    }

    private fun start(pages: Int = 4) {
        val sheets = SheetPlanner.sheets((0 until pages).toList(), LayoutOptions(LayoutMode.DOUBLE_SIDED)) { false }
        val flip = FlipProfile()
        engine.start(JobRequest(NoDocument, PrintSettings(Paper.A6), SheetPlanner.passes(sheets, 20, flip), flip, PrinterTarget.Usb))
    }

    private inline fun <reified T : PrintState> await(): T {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (engine.state.value !is T && System.nanoTime() < end) Thread.sleep(5)
        return assertIs<T>(engine.state.value)
    }

    @Test
    fun printsFrontsThenWaitsThenPrintsBacks() {
        start()
        await<PrintState.WaitingForPaper>()
        assertEquals(listOf<Int?>(0, 2), printed)
        engine.continueJob()
        await<PrintState.Finished>()
        assertEquals(listOf<Int?>(0, 2, 1, 3), printed)
        assertEquals(0, awake.get())
    }

    @Test
    fun continuingTwiceDoesNotSkipAPass() {
        start()
        await<PrintState.WaitingForPaper>()
        engine.continueJob()
        engine.continueJob()
        await<PrintState.Finished>()
        assertEquals(4, printed.size)
    }

    @Test
    fun resumesAfterTheGoodSheets() {
        start(6)
        await<PrintState.WaitingForPaper>()
        engine.reportProblem()
        assertEquals(Problem.REPORTED, await<PrintState.Stopped>().problem)
        printed.clear()
        engine.resume(1)
        await<PrintState.WaitingForPaper>()
        assertEquals(listOf<Int?>(2, 4), printed)
    }

    @Test
    fun aProblemOnTheLastSheetsCanStillBeReported() {
        start()
        await<PrintState.WaitingForPaper>()
        engine.continueJob()
        await<PrintState.Finished>()
        engine.reportProblem()
        val before = activations.get()
        engine.resume(1)
        assertTrue(activations.get() > before)
        await<PrintState.Finished>()
        assertEquals(3, printed.last())
    }

    @Test
    fun failuresAreToldApart() {
        fun problemWhen(connector: Connector): Problem {
            connect = connector
            start()
            return await<PrintState.Stopped>().problem.also { engine.dismiss() }
        }
        assertEquals(Problem.UNREACHABLE, problemWhen { _, _, _ -> throw IOException() })
        assertEquals(Problem.UNREACHABLE, problemWhen { _, _, _ -> throw SecurityException() })
        assertEquals(Problem.NOT_LOCAL, problemWhen { _, _, _ -> throw NotLocalAddressException("8.8.8.8") })
        assertEquals(Problem.USB_MISSING, problemWhen { _, _, _ -> throw UsbPrinterMissingException() })
        assertEquals(Problem.INTERRUPTED, problemWhen { _, _, _ ->
            FakeSession(object : OutputStream() { override fun write(b: Int) = throw IOException("reset") })
        })
        render = SideRenderer { _, _, _, _, _ -> throw IOException("damaged page") }
        assertEquals(Problem.DOCUMENT, problemWhen { _, _, _ -> FakeSession() })
        assertEquals(0, awake.get())
    }

    @Test
    fun theLogTellsAPrintWithoutNamingTheDocument() {
        val folder = kotlin.io.path.createTempDirectory("log").toFile()
        val log = PrintLog(java.io.File(folder, "log.txt")).also { it.enable(true) }
        engine = PrintEngine({ t, c, a -> connect(t, c, a) }, { render }, host, { null }, store, log = log)
        start()
        await<PrintState.WaitingForPaper>()
        log.flush()
        folder.deleteRecursively()
        val text = log.lines.value.joinToString("\n")
        for (part in listOf("Pass 1 of 2, fronts: 2 sides, 0 already good, USB, A6", "Side 2 of 2 handed over", "Pass finished")) {
            assertTrue(part in text, text)
        }
        assertTrue(NoDocument.name !in text, text)
    }

    @Test
    fun cancellingEndsTheJobInsteadOfCuttingIt() {
        val bytes = java.io.ByteArrayOutputStream()
        val aborts = AtomicInteger()
        val finishes = AtomicInteger()
        connect = { _, _, _ ->
            object : FakeSession(bytes) {
                override fun finish() { finishes.incrementAndGet() }
                override fun abort() { aborts.incrementAndGet() }
            }
        }
        val gate = CountDownLatch(1)
        val painting = holdFirstSide(gate)
        start()
        assertTrue(painting.await(10, TimeUnit.SECONDS))
        engine.cancel()
        assertTrue(assertIs<PrintState.Printing>(engine.state.value).cancelling)
        gate.countDown()
        val stopped = await<PrintState.Stopped>()
        assertEquals(Problem.CANCELLED to 0, stopped.problem to stopped.sent)
        assertEquals(1 to 0, finishes.get() to aborts.get())
        val text = bytes.toString("ISO-8859-1")
        assertTrue("endp" in text && "endj" in text)
        // The next pass starts clean.
        engine.resume(0)
        await<PrintState.WaitingForPaper>()
    }

    @Test
    fun aPrinterThatTakesNothingIsCutAfterAWhile() {
        grace = 50
        engine = newEngine()
        val aborted = CountDownLatch(1)
        val writing = CountDownLatch(1)
        connect = { _, _, _ ->
            object : FakeSession(object : OutputStream() {
                override fun write(b: Int) {
                    writing.countDown()
                    aborted.await(10, TimeUnit.SECONDS)
                    throw IOException("Socket closed")
                }
            }) {
                override fun abort() = aborted.countDown()
            }
        }
        start()
        assertTrue(writing.await(10, TimeUnit.SECONDS))
        engine.cancel()
        assertEquals(Problem.CUT, await<PrintState.Stopped>().problem)
        assertEquals(0, awake.get())
    }

    /** Starts a job whose end the printer never takes. The result counts down when it is cut. */
    private fun startWithoutEnd(): CountDownLatch {
        val draining = CountDownLatch(1)
        val aborted = CountDownLatch(1)
        connect = { _, _, _ ->
            object : FakeSession() {
                override fun finish() { draining.countDown(); aborted.await(10, TimeUnit.SECONDS) }
                override fun abort() = aborted.countDown()
            }
        }
        start()
        assertTrue(draining.await(10, TimeUnit.SECONDS))
        return aborted
    }

    @Test
    fun theUserMayStopWaitingAfterCancelling() {
        val aborted = startWithoutEnd()
        engine.stopWaiting() // Nothing was cancelled yet.
        engine.cancel()
        assertEquals(false, aborted.await(200, TimeUnit.MILLISECONDS))
        engine.stopWaiting()
        assertEquals(Problem.CUT, await<PrintState.Stopped>().problem)
    }

    @Test
    fun aPrinterWithoutPaperGetsLessTimeToEndTheJob() {
        answerStatus()
        status = PrinterStatus.OUT_OF_PAPER
        startWithoutEnd()
        awaitOutput(Output.OUT_OF_PAPER)
        val start = System.nanoTime()
        engine.cancel()
        assertEquals(Problem.CUT, await<PrintState.Stopped>().problem)
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(5))
    }

    @Test
    fun cancellingWhileThePrinterDrainsIsNotSuccess() {
        grace = 50
        engine = newEngine()
        val draining = CountDownLatch(1)
        val aborted = CountDownLatch(1)
        connect = { _, _, _ ->
            object : FakeSession() {
                override fun finish() { draining.countDown(); aborted.await(10, TimeUnit.SECONDS) }
                override fun abort() = aborted.countDown()
            }
        }
        start()
        assertTrue(draining.await(10, TimeUnit.SECONDS))
        engine.cancel()
        assertEquals(Problem.CUT, await<PrintState.Stopped>().problem)
    }

    @Test
    fun aStoppedJobGoesOnWithTheNewPrinter() {
        val used = mutableListOf<PrinterTarget>()
        connect = { target, _, _ -> used += target; if (target == PrinterTarget.Usb) throw IOException() else FakeSession() }
        start()
        await<PrintState.Stopped>()
        val wifi = PrinterTarget.Wifi("192.168.0.9", null)
        engine.useTarget(wifi)
        engine.resume(0)
        await<PrintState.WaitingForPaper>()
        assertEquals(listOf(PrinterTarget.Usb, wifi), used)
    }

    @Test
    fun tellsWhenPaperIsMissingAndWhenThePrinterStops() {
        answerStatus()
        start()
        await<PrintState.WaitingForPaper>()
        awaitOutput(Output.COMING_OUT)
        status = PrinterStatus.OUT_OF_PAPER
        awaitOutput(Output.OUT_OF_PAPER)
        status = PrinterStatus.BUSY
        awaitOutput(Output.COMING_OUT)
        status = PrinterStatus.IDLE
        awaitOutput(Output.DONE)
        // The user still decides when to go on.
        assertIs<PrintState.WaitingForPaper>(engine.state.value)
        awaitTrue("everything released") { statusClosed.get() == 1 && awake.get() == 0 }
    }

    @Test
    fun missingPaperShowsWhileThePrinterIsStillTakingData() {
        answerStatus()
        status = PrinterStatus.OUT_OF_PAPER
        val release = CountDownLatch(1)
        connect = { _, _, _ ->
            object : FakeSession() { override fun finish() { release.await(10, TimeUnit.SECONDS) } }
        }
        start()
        awaitOutput(Output.OUT_OF_PAPER)
        assertIs<PrintState.Printing>(engine.state.value)
        // Idle does not mean finished before all the data was taken.
        status = PrinterStatus.IDLE
        awaitOutput(Output.COMING_OUT)
        release.countDown()
        await<PrintState.WaitingForPaper>()
        awaitOutput(Output.DONE)
    }

    @Test
    fun tellsWhatThePrinterIsDoingBeforeItConnects() {
        answerStatus()
        val release = CountDownLatch(1)
        connect = { _, _, _ -> release.await(10, TimeUnit.SECONDS); FakeSession() }
        start()
        awaitOutput(Output.BUSY)
        status = PrinterStatus.OUT_OF_PAPER
        awaitOutput(Output.OUT_OF_PAPER)
        status = PrinterStatus.NEEDS_ATTENTION
        awaitOutput(Output.NEEDS_ATTENTION)
        status = PrinterStatus.IDLE
        awaitOutput(Output.UNKNOWN)
        assertTrue(assertIs<PrintState.Printing>(engine.state.value).connecting)
        assertEquals(emptyList(), printed)
        release.countDown()
        await<PrintState.WaitingForPaper>()
        awaitOutput(Output.DONE)
    }

    /**
     * Renders nothing until [gate] opens, like a printer that takes the data slowly. The result
     * opens when the first page starts.
     */
    private fun holdFirstSide(gate: CountDownLatch): CountDownLatch {
        val normal = render
        val painting = CountDownLatch(1)
        render = SideRenderer { side, width, top, rows, pixels ->
            painting.countDown()
            gate.await(10, TimeUnit.SECONDS)
            normal.render(side, width, top, rows, pixels)
        }
        return painting
    }

    @Test
    fun aPrinterThatWasBusyShowsUntilItTakesTheFirstSide() {
        answerStatus()
        val gate = CountDownLatch(1)
        holdFirstSide(gate)
        start()
        awaitOutput(Output.BUSY)
        // The status is asked before connecting, so the notice may come first.
        awaitTrue("connected") { (engine.state.value as? PrintState.Printing)?.connecting == false }
        awaitOutput(Output.BUSY)
        gate.countDown()
        await<PrintState.WaitingForPaper>()
        awaitOutput(Output.COMING_OUT)
    }

    @Test
    fun itsOwnPagesDoNotMakeThePrinterLookBusy() {
        answerStatus()
        status = PrinterStatus.IDLE
        val gate = CountDownLatch(1)
        holdFirstSide(gate)
        connect = { _, _, _ -> status = PrinterStatus.BUSY; FakeSession() }
        start()
        awaitOutput(Output.COMING_OUT)
        gate.countDown()
        await<PrintState.WaitingForPaper>()
    }

    @Test
    fun aFailedConnectionStopsTheQuestions() {
        answerStatus()
        connect = { _, _, _ -> awaitOutput(Output.BUSY); throw IOException() }
        start()
        await<PrintState.Stopped>()
        awaitTrue("released") { statusClosed.get() == 1 && awake.get() == 0 }
    }

    @Test
    fun followsThePrinterToItsNewAddress() {
        val asked = java.util.concurrent.CopyOnWriteArrayList<PrinterTarget>()
        answerStatus()
        val answering = openStatus
        openStatus = { asked += it; answering(it) }
        val moved = PrinterTarget.Wifi("192.168.0.9", null)
        connect = { _, _, changed -> awaitTrue("asked") { asked.size == 1 }; changed(moved); FakeSession() }
        start()
        await<PrintState.WaitingForPaper>()
        awaitTrue("asked again") { asked.toList() == listOf(PrinterTarget.Usb, moved) && statusClosed.get() == 1 }
        awaitOutput(Output.COMING_OUT)
    }

    @Test
    fun aPrinterThatOnlyTellsTroubleIsNeverTakenAsDone() {
        answerStatus()
        status = PrinterStatus.OUT_OF_PAPER
        val gate = CountDownLatch(1)
        holdFirstSide(gate)
        start()
        awaitOutput(Output.OUT_OF_PAPER)
        status = PrinterStatus.OK
        awaitOutput(Output.UNKNOWN)
        gate.countDown()
        await<PrintState.WaitingForPaper>()
        awaitTrue("stopped asking") { statusClosed.get() == 1 }
        assertEquals(Output.UNKNOWN, assertIs<PrintState.WaitingForPaper>(engine.state.value).output)
    }

    @Test
    fun afterCancellingItStillTellsWhatThePrinterDoes() {
        answerStatus()
        val gate = CountDownLatch(1)
        val painting = holdFirstSide(gate)
        start()
        assertTrue(painting.await(10, TimeUnit.SECONDS))
        engine.cancel()
        gate.countDown()
        await<PrintState.Stopped>()
        fun awaitStopped(output: Output) = awaitTrue("$output, but the state is ${engine.state.value}") {
            engine.state.value.let { it is PrintState.Stopped && it.problem == Problem.CANCELLED && it.output == output }
        }
        awaitStopped(Output.COMING_OUT)
        status = PrinterStatus.OUT_OF_PAPER
        awaitStopped(Output.OUT_OF_PAPER)
        status = PrinterStatus.IDLE
        awaitStopped(Output.DONE)
        awaitTrue("stopped asking") { statusClosed.get() == 1 }
    }

    @Test
    fun aSilentPrinterChangesNothing() {
        answerStatus()
        status = null
        start()
        assertEquals(Output.UNKNOWN, await<PrintState.WaitingForPaper>().output)
        awaitTrue("gave up") { statusClosed.get() == 1 }
        assertEquals(Output.UNKNOWN, await<PrintState.WaitingForPaper>().output)
        openStatus = { throw IOException("no network") }
        engine.continueJob()
        assertEquals(Output.UNKNOWN, await<PrintState.Finished>().output)
    }

    /** A new engine with what was saved stands for the app being opened again. */
    private fun reopen() {
        val (job, position) = assertNotNull(store.saved)
        engine = newEngine()
        printed.clear()
        engine.restore(job, position)
    }

    /** Hands over [sides] sides and then blocks, as if the process ended there. */
    private fun stopAfter(sides: Int, command: () -> Unit) {
        val stuck = CountDownLatch(1)
        val normal = render
        val seen = mutableSetOf<Int?>()
        render = SideRenderer { side, width, top, rows, pixels ->
            if (seen.add(side.slots.first()) && seen.size > sides) {
                stuck.countDown()
                Thread.sleep(Long.MAX_VALUE)
            }
            pixels.fill(-1)
        }
        command()
        assertTrue(stuck.await(10, TimeUnit.SECONDS))
        render = normal
    }

    @Test
    fun goesOnWithTheFrontsAfterTheProcessEnds() {
        stopAfter(2) { start(6) }
        reopen()
        val stopped = await<PrintState.Stopped>()
        assertEquals(Problem.CLOSED, stopped.problem)
        assertEquals(2, stopped.sent)
        assertEquals(emptyList(), printed)
        engine.resume(1)
        await<PrintState.WaitingForPaper>()
        assertEquals(listOf<Int?>(2, 4), printed)
        engine.continueJob()
        await<PrintState.Finished>()
        assertEquals(listOf<Int?>(2, 4, 1, 3, 5), printed)
    }

    @Test
    fun goesOnWaitingForThePaperAfterTheProcessEnds() {
        start()
        await<PrintState.WaitingForPaper>()
        val before = activations.get()
        reopen()
        await<PrintState.WaitingForPaper>()
        assertEquals(emptyList(), printed)
        assertEquals(before + 1, activations.get())
        engine.continueJob()
        await<PrintState.Finished>()
        assertEquals(listOf<Int?>(1, 3), printed)
    }

    @Test
    fun goesOnWithTheBacksAfterTheProcessEnds() {
        start(6)
        await<PrintState.WaitingForPaper>()
        stopAfter(1) { engine.continueJob() }
        reopen()
        val stopped = await<PrintState.Stopped>()
        assertTrue(stopped.pass.isBackPass)
        assertEquals(1, stopped.sent)
        assertEquals(emptyList(), printed)
        engine.resume(1)
        await<PrintState.Finished>()
        assertEquals(listOf<Int?>(3, 5), printed)
    }

    @Test
    fun aReportedProblemIsRemembered() {
        start()
        await<PrintState.WaitingForPaper>()
        engine.reportProblem()
        reopen()
        assertEquals(2, await<PrintState.Stopped>().sent)
    }

    @Test
    fun thePassIsSavedBeforeConnecting() {
        start()
        await<PrintState.WaitingForPaper>()
        var position: JobPosition? = null
        connect = { _, _, _ -> position = store.saved?.second; FakeSession() }
        engine.continueJob()
        await<PrintState.Finished>()
        assertEquals(JobPosition(pass = 1, sent = 0), position)
    }

    @Test
    fun nothingIsLeftOfAJobThatEnded() {
        start()
        await<PrintState.WaitingForPaper>()
        engine.continueJob()
        await<PrintState.Finished>()
        assertNull(store.saved)
        engine.dismiss()
        start()
        await<PrintState.WaitingForPaper>()
        engine.dismiss()
        assertNull(store.saved)
    }

    @Test
    fun closingAJobStopsTheQuestions() {
        answerStatus()
        start()
        await<PrintState.WaitingForPaper>()
        awaitOutput(Output.COMING_OUT)
        engine.dismiss()
        awaitTrue("released") { statusClosed.get() == 1 && awake.get() == 0 }
        assertEquals<PrintState>(PrintState.Idle, engine.state.value)
    }
}
