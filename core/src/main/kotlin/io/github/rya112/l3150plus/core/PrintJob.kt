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
        val width = settings.paper.printableWidthPx
        val height = settings.paper.printableHeightPx
        val pixels = IntArray(width * STRIP_ROWS)
        val writer = EscprWriter(out, settings)
        writer.startJob()
        sides.forEachIndexed { index, side ->
            writer.startPage(morePagesFollow = index < sides.lastIndex)
            if (!side.isBlank) {
                var top = 0
                while (top < height) {
                    if (isCancelled()) throw PrintCancelledException()
                    val rows = minOf(STRIP_ROWS, height - top)
                    try {
                        renderer.render(side, width, top, rows, pixels)
                    } catch (e: Exception) {
                        throw RenderException(e)
                    }
                    for (r in 0 until rows) writer.writeRow(top + r, pixels, r * width)
                    top += rows
                }
            }
            writer.endPage()
            out.flush()
            onSideSent(index + 1)
        }
        writer.endJob()
    }
}
