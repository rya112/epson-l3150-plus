package io.github.rya112.l3150plus.printer

import io.github.rya112.l3150plus.core.PrinterStatus
import kotlin.test.Test
import kotlin.test.assertEquals

class ReadinessTest {
    private val tracker = Readiness.Tracker()

    @Test
    fun followsThePrinter() {
        assertEquals(Readiness.CHECKING, tracker.current)
        assertEquals(Readiness.READY, tracker.next(PrinterStatus.IDLE))
        assertEquals(Readiness.BUSY, tracker.next(PrinterStatus.BUSY))
        assertEquals(Readiness.OUT_OF_PAPER, tracker.next(PrinterStatus.OUT_OF_PAPER))
        assertEquals(Readiness.NEEDS_ATTENTION, tracker.next(PrinterStatus.NEEDS_ATTENTION))
    }

    @Test
    fun aFewLostAnswersChangeNothing() {
        tracker.next(PrinterStatus.IDLE)
        repeat(3) { assertEquals(Readiness.READY, tracker.next(null)) }
        // An answer starts the count again.
        tracker.next(PrinterStatus.IDLE)
        repeat(3) { assertEquals(Readiness.READY, tracker.next(null)) }
        assertEquals(Readiness.SILENT, tracker.next(null))
        assertEquals(Readiness.READY, tracker.next(PrinterStatus.IDLE))
    }

    @Test
    fun aPrinterThatNeverAnswersIsSilent() {
        repeat(3) { assertEquals(Readiness.CHECKING, tracker.next(null)) }
        assertEquals(Readiness.SILENT, tracker.next(null))
    }
}
