package io.github.rya112.l3150plus.document

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import io.github.rya112.l3150plus.core.FlipProfile
import io.github.rya112.l3150plus.core.Paper
import io.github.rya112.l3150plus.core.Placement
import io.github.rya112.l3150plus.core.Side
import io.github.rya112.l3150plus.core.SideRenderer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Paints sheet sides from a document, for printing and for previews. */
class SidePainter(
    private val document: DocumentSource,
    private val paper: Paper,
    flip: FlipProfile,
) : SideRenderer {
    private val placement = Placement(paper, flip)
    private var strip: Bitmap? = null

    override fun render(side: Side, width: Int, top: Int, rows: Int, pixels: IntArray) {
        val bitmap = strip?.takeIf { it.width == width && it.height >= rows }
            ?: Bitmap.createBitmap(width, rows, Bitmap.Config.ARGB_8888).also { strip = it }
        paint(side, bitmap, scale = 1.0, top = top)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, rows)
    }

    /** The side as it comes out of the printer, [width] pixels wide. */
    fun preview(side: Side, width: Int): Bitmap {
        val scale = width.toDouble() / paper.printableWidthPx
        val height = (paper.printableHeightPx * scale).roundToInt()
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { paint(side, it, scale, top = 0) }
    }

    private fun paint(side: Side, target: Bitmap, scale: Double, top: Int) {
        target.eraseColor(Color.WHITE)
        side.slots.forEachIndexed { slot, page ->
            if (page == null) return@forEachIndexed
            val area = placement.clip(side, slot)
            val clip = Rect(
                floor(area.left * scale).toInt(),
                floor(area.top * scale).toInt() - top,
                ceil(area.right * scale).toInt(),
                ceil(area.bottom * scale).toInt() - top,
            )
            if (!clip.intersect(0, 0, target.width, target.height)) return@forEachIndexed
            val size = document.size(page)
            val t = placement.transform(side, slot, size.width, size.height)
            val matrix = Matrix().apply {
                setValues(
                    floatArrayOf(
                        t.a.toFloat(), t.c.toFloat(), t.e.toFloat(),
                        t.b.toFloat(), t.d.toFloat(), t.f.toFloat(),
                        0f, 0f, 1f,
                    ),
                )
                postScale(scale.toFloat(), scale.toFloat())
                postTranslate(0f, -top.toFloat())
            }
            document.draw(page, target, clip, matrix)
        }
    }
}
