package io.github.rya112.l3150plus.core

import kotlin.math.max
import kotlin.math.min

/** x' = a*x + c*y + e, y' = b*x + d*y + f */
data class Affine(val a: Double, val b: Double, val c: Double, val d: Double, val e: Double, val f: Double) {
    fun map(x: Double, y: Double) = Pair(a * x + c * y + e, b * x + d * y + f)

    /** This transform followed by [next]. */
    fun then(next: Affine) = Affine(
        next.a * a + next.c * b, next.b * a + next.d * b,
        next.a * c + next.c * d, next.b * c + next.d * d,
        next.a * e + next.c * f + next.e, next.b * e + next.d * f + next.f,
    )
}

/** Rectangle on the printable area, in pixels. */
data class PixelRect(val left: Double, val top: Double, val right: Double, val bottom: Double)

/** Positions document pages on the printable area of a portrait sheet. */
class Placement(private val areaWidth: Int, private val areaHeight: Int, private val flip: FlipProfile) {
    constructor(paper: Paper, flip: FlipProfile) : this(paper.printableWidthPx, paper.printableHeightPx, flip)

    /** Maps a page of [pageWidth] x [pageHeight] units into slot [slot], centred and scaled to fit or to fill it. */
    fun transform(side: Side, slot: Int, pageWidth: Double, pageHeight: Double): Affine {
        val cell = cell(side, slot)
        val w = cell.right - cell.left
        val h = cell.bottom - cell.top
        // A page lying across its cell is turned instead of being shrunk, unless told otherwise.
        val turn = side.turnPages && (pageWidth > pageHeight) != (w > h) && pageWidth != pageHeight
        val pw = if (turn) pageHeight else pageWidth
        val ph = if (turn) pageWidth else pageHeight
        val scale = if (side.fill) max(w / pw, h / ph) else min(w / pw, h / ph)
        val x = cell.left + (w - pw * scale) / 2
        val y = cell.top + (h - ph * scale) / 2
        val local = if (turn) {
            Affine(0.0, scale, -scale, 0.0, x + pageHeight * scale, y)
        } else {
            Affine(scale, 0.0, 0.0, scale, x, y)
        }
        return local.then(sheetTransform(side))
    }

    /** The slot area on the physical sheet, used to clip pages so they never overlap. */
    fun clip(side: Side, slot: Int): PixelRect {
        val cell = cell(side, slot)
        val t = sheetTransform(side)
        val (x1, y1) = t.map(cell.left, cell.top)
        val (x2, y2) = t.map(cell.right, cell.bottom)
        return PixelRect(min(x1, x2), min(y1, y2), maxOf(x1, x2), maxOf(y1, y2))
    }

    private fun cell(side: Side, slot: Int): PixelRect {
        val w = (if (side.landscape) areaHeight else areaWidth).toDouble()
        val h = (if (side.landscape) areaWidth else areaHeight).toDouble()
        val count = side.slots.size
        // Two slots sit along the long edge; four form a grid.
        val columns = if (count == 1 || (count == 2 && !side.landscape)) 1 else 2
        val rows = count / columns
        val gap = if (count == 1) 0.0 else GAP_PX
        val cw = (w - gap * (columns - 1)) / columns
        val ch = (h - gap * (rows - 1)) / rows
        val left = (slot % columns) * (cw + gap)
        val top = (slot / columns) * (ch + gap)
        return PixelRect(left, top, left + cw, top + ch)
    }

    /**
     * Turns the reading orientation into the portrait sheet. The back of a landscape sheet is
     * turned the other way, so that both sides read upright when the sheet is turned at its
     * left edge (a booklet's spine).
     */
    private fun sheetTransform(side: Side): Affine {
        val w = areaWidth.toDouble()
        val h = areaHeight.toDouble()
        val base = when {
            !side.landscape -> Affine(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
            side.isBack -> Affine(0.0, -1.0, 1.0, 0.0, 0.0, h)
            else -> Affine(0.0, 1.0, -1.0, 0.0, w, 0.0)
        }
        val halfTurn = side.isBack && flip.rotateBack
        return if (halfTurn) base.then(Affine(-1.0, 0.0, 0.0, -1.0, w, h)) else base
    }

    private companion object {
        const val GAP_PX = 84.0
    }
}
