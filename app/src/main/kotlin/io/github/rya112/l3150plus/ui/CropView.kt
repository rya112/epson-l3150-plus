package io.github.rya112.l3150plus.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.rya112.l3150plus.R
import io.github.rya112.l3150plus.core.Crop
import io.github.rya112.l3150plus.core.Edge
import kotlin.math.abs
import kotlin.math.roundToInt

/** Lets the user choose the part of [image] to keep. It does not scroll, which would compete with dragging. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropView(image: Bitmap, initial: Crop, onDone: (Crop) -> Unit, onCancel: () -> Unit) {
    var crop by remember(image) { mutableStateOf(initial) }
    BackHandler(onBack = onCancel)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.scan_crop)) },
                navigationIcon = { IconButton(onCancel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Hint(stringResource(R.string.scan_crop_hint))
            CropArea(image, { crop }, { crop = it }, Modifier.weight(1f).fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ crop = Crop() }, Modifier.weight(1f), enabled = !crop.isWhole) { Text(stringResource(R.string.scan_crop_whole)) }
                Button({ onDone(crop) }, Modifier.weight(1f)) { Text(stringResource(R.string.scan_crop_done)) }
            }
        }
    }
}

@Composable
private fun CropArea(image: Bitmap, crop: () -> Crop, onChange: (Crop) -> Unit, modifier: Modifier) {
    val picture = remember(image) { image.asImageBitmap() }
    val color = MaterialTheme.colorScheme.primary
    Canvas(
        modifier.pointerInput(image) {
            val margin = MARGIN.toPx()
            val reach = REACH.toPx()
            var start = crop()
            var edges = emptySet<Edge>()
            var moved = Offset.Zero
            detectDragGestures(
                onDragStart = {
                    start = crop()
                    moved = Offset.Zero
                    edges = grabbed(it, start.on(page(size.width.toFloat(), size.height.toFloat(), margin, image)), reach)
                },
            ) { change, amount ->
                change.consume()
                // Counted from the start, so that the side stays under the finger after reaching a limit.
                moved += amount
                val page = page(size.width.toFloat(), size.height.toFloat(), margin, image)
                if (edges.isNotEmpty()) {
                    onChange(start.dragged(edges, (moved.x / page.width * Crop.SIZE).roundToInt(), (moved.y / page.height * Crop.SIZE).roundToInt()))
                }
            }
        },
    ) {
        val page = page(size.width, size.height, MARGIN.toPx(), image)
        val kept = crop().on(page)
        drawImage(
            picture, dstOffset = IntOffset(page.left.roundToInt(), page.top.roundToInt()),
            dstSize = IntSize(page.width.roundToInt(), page.height.roundToInt()),
        )
        val shade = Color.Black.copy(alpha = 0.6f)
        drawRect(shade, page.topLeft, Size(page.width, kept.top - page.top))
        drawRect(shade, Offset(page.left, kept.bottom), Size(page.width, page.bottom - kept.bottom))
        drawRect(shade, Offset(page.left, kept.top), Size(kept.left - page.left, kept.height))
        drawRect(shade, Offset(kept.right, kept.top), Size(page.right - kept.right, kept.height))
        drawRect(color, kept.topLeft, kept.size, style = Stroke(2.dp.toPx()))
        for (corner in listOf(kept.topLeft, kept.topRight, kept.bottomLeft, kept.bottomRight)) {
            drawCircle(Color.White, 10.dp.toPx(), corner)
            drawCircle(color, 8.dp.toPx(), corner)
        }
    }
}

/** Where the page is drawn. The margin leaves the corners clear of the edge of the screen, where Android goes back. */
private fun page(width: Float, height: Float, margin: Float, image: Bitmap): Rect {
    val scale = minOf((width - 2 * margin) / image.width, (height - 2 * margin) / image.height).coerceAtLeast(0.001f)
    val size = Size(image.width * scale, image.height * scale)
    return Rect(Offset((width - size.width) / 2, (height - size.height) / 2), size)
}

private fun Crop.on(page: Rect) = Rect(
    page.left + page.width * left / Crop.SIZE, page.top + page.height * top / Crop.SIZE,
    page.left + page.width * right / Crop.SIZE, page.top + page.height * bottom / Crop.SIZE,
)

/** The sides near the finger, or all of them when it is well inside. Empty when it is away from the area. */
internal fun grabbed(at: Offset, area: Rect, reach: Float): Set<Edge> {
    if (!area.inflate(reach).contains(at)) return emptySet()
    val sides = buildSet {
        // Only the nearer of two opposite sides, which matters when the area is small.
        val left = abs(at.x - area.left)
        val right = abs(at.x - area.right)
        if (minOf(left, right) <= reach) add(if (left < right) Edge.LEFT else Edge.RIGHT)
        val top = abs(at.y - area.top)
        val bottom = abs(at.y - area.bottom)
        if (minOf(top, bottom) <= reach) add(if (top < bottom) Edge.TOP else Edge.BOTTOM)
    }
    return sides.ifEmpty { Edge.entries.toSet() }
}

private val MARGIN = 20.dp
private val REACH = 28.dp
