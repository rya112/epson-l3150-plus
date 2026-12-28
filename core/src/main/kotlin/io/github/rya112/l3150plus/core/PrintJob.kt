package io.github.rya112.l3150plus.core

import java.io.IOException
import java.io.OutputStream

/** Paints document pages. Implemented with PdfRenderer on Android and PDFBox on the desktop. */
fun interface SideRenderer {
    /**
     * Paints rows [top] until [top] + [rows] of [side] into [pixels] (0xAARRGGBB on white, one
     * row after the other, [width] pixels each).
     */
    fun render(side: Side, width: Int, top: Int, rows: Int, pixels: IntArray)
}

class PrintCancelledException : IOException("Printing was cancelled")

/** The document could not be painted. Keeps this apart from connection failures. */
class RenderException(cause: Exception) : RuntimeException("The page could not be painted", cause)

object PrintJob {
    /** Pages are painted in strips so that a full page never has to fit in memory. */
    private const val STRIP_ROWS = 1024

    /**
     * Sends [sides] as one job. [onSideSent] reports how many sides went out; the printer
     * buffers data, so the paper usually lags behind.
     *
     * When it is cancelled or a page cannot be painted, the page and the job are still ended
     * before the exception. A job that is just cut leaves the sheet inside the printer, which
     * stays busy waiting for the rest.
     */
    fun send(
        out: OutputStream,
        settings: PrintSettings,
        sides: List<Side>,
        renderer: SideRenderer,
        isCancelled: () -> Boolean = { false },
        onSideSent: (Int) -> Unit = {},
    ) {
        require(sides.isNotEmpty())
        if (isCancelled()) throw PrintCancelledException()
        val pixels = IntArray(settings.paper.printableWidthPx * STRIP_ROWS)
        val writer = EscprWriter(out, settings)
        writer.startJob()
        var stopped: Throwable? = null
        for ((index, side) in sides.withIndex()) {
            if (isCancelled()) stopped = PrintCancelledException()
            if (stopped != null) break
            writer.startPage(morePagesFollow = index < sides.lastIndex)
            if (!side.isBlank) stopped = paint(writer, settings.paper, side, renderer, pixels, isCancelled)
            writer.endPage()
            out.flush()
            if (stopped == null) onSideSent(index + 1)
        }
        writer.endJob()
        stopped?.let { throw it }
    }

    /** Returns why the page was left incomplete, or null. Failures of the connection are thrown. */
    private fun paint(
        writer: EscprWriter,
        paper: Paper,
        side: Side,
        renderer: SideRenderer,
        pixels: IntArray,
        isCancelled: () -> Boolean,
    ): Throwable? {
        val width = paper.printableWidthPx
        val height = paper.printableHeightPx
        var top = 0
        while (top < height) {
            if (isCancelled()) return PrintCancelledException()
            val rows = minOf(STRIP_ROWS, height - top)
            try {
                renderer.render(side, width, top, rows, pixels)
            } catch (e: Exception) {
                return RenderException(e)
            } catch (e: OutOfMemoryError) {
                return e
            }
            for (r in 0 until rows) {
                // For every row, because the printer reads at the speed it prints.
                if (isCancelled()) return PrintCancelledException()
                writer.writeRow(top + r, pixels, r * width)
            }
            top += rows
        }
        return null
    }
}
