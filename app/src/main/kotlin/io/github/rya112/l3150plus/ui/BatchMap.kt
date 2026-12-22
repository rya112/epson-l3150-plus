package io.github.rya112.l3150plus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.rya112.l3150plus.R
import io.github.rya112.l3150plus.core.Side
import io.github.rya112.l3150plus.printer.JobRequest
import io.github.rya112.l3150plus.core.Pass

/** The sheets of one batch in the order they lie in the stack, and what was already sent. */
class BatchMap private constructor(
    val firstSheet: Int,
    val fronts: List<Side>,
    val backs: List<Side>?,
    private val sentFronts: Int,
    private val sentBacks: Int,
    private val backsReversed: Boolean,
) {
    fun frontSent(index: Int) = index < sentFronts
    fun backSent(index: Int) = (if (backsReversed) fronts.lastIndex - index else index) < sentBacks

    companion object {
        fun of(job: JobRequest, pass: Pass, sent: Int): BatchMap {
            val fronts = job.passes.first { it.batch == pass.batch && !it.isBackPass }.sides
            val backs = job.passes.find { it.batch == pass.batch && it.isBackPass }?.sides
            return BatchMap(
                firstSheet = 1 + job.passes.filter { it.batch < pass.batch && !it.isBackPass }.sumOf { it.sides.size },
                fronts = fronts,
                backs = if (job.flip.reverseOrder) backs?.reversed() else backs,
                sentFronts = if (pass.isBackPass) fronts.size else sent,
                sentBacks = if (pass.isBackPass) sent else 0,
                backsReversed = job.flip.reverseOrder,
            )
        }
    }
}

fun LazyListScope.batchMap(map: BatchMap) {
    val tall = map.fronts.size <= 4
    if (map.backs != null) {
        item {
            MapRow("") { modifier ->
                Text(stringResource(R.string.front), modifier, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.back_side), modifier, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
    items(map.fronts.size) { i ->
        MapRow("${map.firstSheet + i}") { modifier ->
            Cell(map.fronts[i], map.frontSent(i), tall, modifier)
            map.backs?.let { Cell(it[i], map.backSent(i), tall, modifier) }
        }
    }
}

@Composable
private fun MapRow(number: String, cells: @Composable (Modifier) -> Unit) {
    Row(
        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            number, Modifier.widthIn(min = 28.dp), color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleMedium,
        )
        cells(Modifier.weight(1f))
    }
}

@Composable
private fun Cell(side: Side, sent: Boolean, tall: Boolean, modifier: Modifier) {
    val outline = MaterialTheme.colorScheme.outline
    val look = if (sent) {
        Modifier.background(MaterialTheme.colorScheme.primary)
    } else {
        Modifier.drawBehind {
            val width = 2.dp.toPx()
            drawRect(
                outline, Offset(width / 2, width / 2), Size(size.width - width, size.height - width),
                style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
            )
        }
    }
    Box(
        modifier.then(look).heightIn(min = if (tall) 76.dp else 44.dp).semantics { selected = sent },
        contentAlignment = Alignment.Center,
    ) {
        val pages = side.slots.filterNotNull().map { it + 1 }
        Text(
            if (pages.isEmpty()) stringResource(R.string.blank_side) else pages.joinToString("   "),
            color = if (sent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            style = if (tall && pages.isNotEmpty()) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
        )
    }
}

/** [current] counts from 0. Earlier steps show as done. */
@Composable
fun Steps(titles: List<String>, current: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        titles.forEachIndexed { i, title ->
            val active = i == current
            val colors = MaterialTheme.colorScheme
            Row(
                Modifier.fillMaxWidth()
                    .background(if (active) colors.primaryContainer else Color.Transparent, MaterialTheme.shapes.large)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .semantics { selected = active },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val filled = i <= current
                Box(
                    Modifier.size(32.dp).background(if (filled) colors.primary else colors.surfaceVariant, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (i < current) "\u2713" else "${i + 1}", color = if (filled) colors.onPrimary else colors.onSurfaceVariant)
                }
                Text(
                    title, style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) colors.onPrimaryContainer else colors.onSurface,
                )
            }
        }
    }
}
