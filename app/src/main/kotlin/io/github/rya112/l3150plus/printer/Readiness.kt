package io.github.rya112.l3150plus.printer

import io.github.rya112.l3150plus.core.PrinterStatus

/** What the first screen says about a printer on the Wi-Fi. */
enum class Readiness {
    CHECKING, READY, BUSY, OUT_OF_PAPER, NEEDS_ATTENTION,

    /** No answer for a while. The printer may be off, or on another address. */
    SILENT;

    /** Turns the answers into what to show. A lost one is common, so it takes a few to say so. */
    class Tracker {
        private var missed = 0
        var current = CHECKING
            private set

        fun next(status: PrinterStatus?): Readiness {
            missed = if (status == null) missed + 1 else 0
            current = when (status) {
                PrinterStatus.IDLE, PrinterStatus.OK -> READY
                PrinterStatus.BUSY -> BUSY
                PrinterStatus.OUT_OF_PAPER -> OUT_OF_PAPER
                PrinterStatus.NEEDS_ATTENTION -> NEEDS_ATTENTION
                null -> if (missed >= MAX_MISSED) SILENT else current
            }
            return current
        }
    }

    private companion object {
        const val MAX_MISSED = 4
    }
}
