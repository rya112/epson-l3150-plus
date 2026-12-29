package io.github.rya112.l3150plus.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke

/**
 * The open scanner seen from the front, with a page against the corner marked on the printer: front
 * right, with the top of the page to the right. The text next to it says the same.
 */
@Composable
fun GlassDrawing(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier) {
        val u = minOf(size.width / WIDTH, size.height / HEIGHT)
        val left = (size.width - WIDTH * u) / 2
        val top = (size.height - HEIGHT * u) / 2
        fun at(x: Float, y: Float) = Offset(left + x * u, top + y * u)
        fun shape(vararg points: Pair<Float, Float>) = Path().apply {
            points.forEachIndexed { i, (x, y) -> at(x, y).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
        }

        drawPath(shape(26f to 0f, 274f to 0f, 292f to 84f, 8f to 84f).apply { close() }, colors.surfaceVariant)
        drawPath(shape(44f to 12f, 256f to 12f, 269f to 72f, 31f to 72f).apply { close() }, colors.outlineVariant)
        drawRoundRect(colors.primaryContainer, at(0f, 90f), Size(300 * u, 180 * u), CornerRadius(14 * u))
        drawRect(Color(0xFF0B2A30), at(24f, 106f), Size(222 * u, 148 * u))
        // A little smaller than the glass, so that the corner it touches is clear.
        drawRect(Color.White, at(48f, 122f), Size(198 * u, 132 * u))
        drawPath(
            shape(214f to 254f, 246f to 254f, 246f to 222f), Mark,
            style = Stroke(6 * u, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        val arrow = Stroke(5 * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(shape(172f to 180f, 226f to 234f), ArrowColor, style = arrow)
        drawPath(shape(206f to 234f, 226f to 234f, 226f to 214f), ArrowColor, style = arrow)
    }
}

private const val WIDTH = 300f
private const val HEIGHT = 270f
private val Mark = Color(0xFFF2B544)
private val ArrowColor = Color(0xFF0B4F5C)
