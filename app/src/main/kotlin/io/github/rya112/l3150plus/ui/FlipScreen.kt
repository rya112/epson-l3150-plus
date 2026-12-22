package io.github.rya112.l3150plus.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.rya112.l3150plus.MainViewModel
import io.github.rya112.l3150plus.R
import io.github.rya112.l3150plus.core.Pass

private val Ground = Color(0xFF0B4F5C)
private val OnGround = Color.White
private val Edge = Color(0xFFF2B544)

/** Same strong colour in light and dark themes: this is the moment that needs attention. */
@Composable
fun FlipScreen(next: Pass, model: MainViewModel) {
    val count = next.sides.size
    Surface(Modifier.fillMaxSize(), color = Ground, contentColor = OnGround) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(20.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (next.batchCount > 1) {
                    Text(stringResource(R.string.batch_of, next.batch, next.batchCount), style = MaterialTheme.typography.labelLarge)
                }
                Text(stringResource(R.string.flip_title), style = MaterialTheme.typography.headlineLarge)
                Text(pluralStringResource(R.plurals.flip_text, count, count), style = MaterialTheme.typography.bodyLarge)
                Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 350.dp).padding(vertical = 12.dp)) {
                    TurnDrawing()
                    Row(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.flip_printed), Modifier.weight(1f), textAlign = TextAlign.Center)
                        Text(stringResource(R.string.blank_side), Modifier.weight(1f), textAlign = TextAlign.Center)
                    }
                }
                listOf(R.string.flip_step_turn, R.string.flip_step_edge, R.string.flip_step_load).forEachIndexed { i, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${i + 1}", style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(step), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            Button(
                model::continueJob, Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = OnGround, contentColor = Ground),
            ) { Text(stringResource(R.string.flip_continue), style = MaterialTheme.typography.titleMedium) }
            TextButton(
                model::dismiss, Modifier.align(Alignment.CenterHorizontally),
                colors = ButtonDefaults.textButtonColors(contentColor = OnGround),
            ) { Text(stringResource(R.string.stop_here)) }
        }
    }
}

/** The printed stack on the left, the same stack turned on the right. The marked edge stays up. */
@Composable
private fun TurnDrawing() {
    Canvas(Modifier.fillMaxWidth().aspectRatio(350f / 210f)) {
        val u = size.width / 350f
        stack(26 * u, u, printed = true)
        stack(204 * u, u, printed = false)
        val line = Stroke(4 * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val arc = Path().apply {
            moveTo(88 * u, 30 * u)
            cubicTo(120 * u, 2 * u, 230 * u, 2 * u, 262 * u, 28 * u)
        }
        val head = Path().apply {
            moveTo(246 * u, 27 * u)
            lineTo(263 * u, 30 * u)
            lineTo(264 * u, 12 * u)
        }
        drawPath(arc, OnGround, style = line)
        drawPath(head, OnGround, style = line)
    }
}

private fun DrawScope.stack(left: Float, u: Float, printed: Boolean) {
    val sheet = Size(112 * u, 150 * u)
    val top = 44 * u
    drawRect(Color(0xFFA9CFD3), Offset(left + 8 * u, top + 8 * u), sheet)
    drawRect(Color.White, Offset(left, top), sheet)
    drawRect(Edge, Offset(left, top), Size(sheet.width, 9 * u))
    if (!printed) return
    listOf(84, 84, 62, 84, 84, 50).forEachIndexed { i, width ->
        drawRect(Color(0xFF9FB0AF), Offset(left + 14 * u, top + (30 + i * 18) * u), Size(width * u, 5 * u))
    }
}
