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
    private val engine = PrintEngine({ t, c, a -> connect(t, c, a) }, { render }, host, { openStatus(it) }, statusIntervalMs = 5)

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
    fun cancellingWhileThePrinterDrainsIsNotSuccess() {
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
        assertEquals(Problem.CANCELLED, await<PrintState.Stopped>().problem)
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
