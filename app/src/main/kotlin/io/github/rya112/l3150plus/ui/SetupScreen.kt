package io.github.rya112.l3150plus.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.rya112.l3150plus.MainViewModel
import io.github.rya112.l3150plus.R
import io.github.rya112.l3150plus.UiState
import io.github.rya112.l3150plus.core.LayoutMode
import io.github.rya112.l3150plus.core.Paper
import io.github.rya112.l3150plus.core.Side
import kotlinx.coroutines.launch

/** The sheet takes the stage. Every option is one tap away and opens in a panel. */
@Composable
fun SetupScreen(state: UiState, model: MainViewModel) {
    var panel by rememberSaveable { mutableStateOf<OptionPanel?>(null) }
    BackHandler { model.closeDocument() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceVariant) {
        BoxWithConstraints {
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing)) {
                        Header(state, model)
                        Stage(state, model, Modifier.weight(1f))
                    }
                    Controls(state, model, Modifier.widthIn(max = 400.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        panel = it
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).windowInsetsPadding(WindowInsets.safeDrawing)) {
                        Header(state, model)
                        Stage(state, model, Modifier.weight(1f))
                    }
                    Controls(state, model, Modifier.fillMaxWidth()) { panel = it }
                }
            }
        }
    }
    panel?.let { open -> OptionSheet(open, state, model) { panel = null } }
}

@Composable
private fun Header(state: UiState, model: MainViewModel) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = model::closeDocument) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
        Column(Modifier.weight(1f)) {
            Text(
                state.documentName.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            Hint(pluralStringResource(R.plurals.page_count, state.pageCount, state.pageCount))
        }
    }
}

@Composable
private fun Stage(state: UiState, model: MainViewModel, modifier: Modifier) {
    val sheets = state.sheets
    if (sheets.isEmpty()) {
        Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            if (!state.rangeValid) Text(stringResource(R.string.range_invalid, state.pageCount), textAlign = TextAlign.Center)
        }
        return
    }
    val pager = rememberPagerState { sheets.size }
    val scope = rememberCoroutineScope()
    var showBack by rememberSaveable(state.documentId) { mutableStateOf(false) }
    val hasBacks = sheets.any { it.back != null }
    val back = showBack && hasBacks
    val current = pager.currentPage.coerceIn(sheets.indices)

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { index ->
            val sheet = sheets.getOrNull(index) ?: return@HorizontalPager
            Box(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                SidePreview(state.documentId, if (back) sheet.back else sheet.front, state.settings.paper, model)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = { scope.launch { pager.animateScrollToPage(current - 1) } }, enabled = current > 0) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.previous_sheet))
            }
            val label = if (back) R.string.sheet_back else R.string.sheet_front
            Text(stringResource(label, current + 1, sheets.size), style = MaterialTheme.typography.bodyLarge)
            IconButton(onClick = { scope.launch { pager.animateScrollToPage(current + 1) } }, enabled = current < sheets.lastIndex) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next_sheet))
            }
        }
        if (hasBacks) {
            Button(onClick = { showBack = !showBack }, Modifier.padding(bottom = 8.dp)) {
                Text(stringResource(if (back) R.string.show_front else R.string.show_back))
            }
        }
    }
}

/** [side] is null for the empty back of the last sheet. */
@Composable
private fun SidePreview(documentId: Int, side: Side?, paper: Paper, model: MainViewModel) {
    var bitmap by remember(documentId, side, paper) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(documentId, side, paper) {
        if (side != null) bitmap = model.preview(side, paper, PREVIEW_WIDTH)
    }
    val landscape = side?.landscape == true
    val ratio = (paper.widthMm / paper.heightMm).toFloat()
    Box(
        Modifier.aspectRatio(if (landscape) 1 / ratio else ratio).shadow(6.dp).background(Color.White),
        contentAlignment = Alignment.Center,
    ) {
        if (side == null) Text(stringResource(R.string.blank_side), color = Color(0xFF56625F))
        bitmap?.let { image ->
            // Printed sheets are portrait. Landscape sides are turned back so they can be read.
            val upright = remember(image) {
                if (side == null || !side.landscape) image else image.turned(if (side.isBack) 90f else -90f)
            }
            // The picture is the printable area, so the border left by the printer goes around it.
            val across = paper.printableWidthPx.toFloat() / paper.widthPx
            val along = paper.printableHeightPx.toFloat() / paper.heightPx
            Image(
                upright.asImageBitmap(), contentDescription = null,
                Modifier.fillMaxWidth(if (landscape) along else across).fillMaxHeight(if (landscape) across else along),
                contentScale = ContentScale.FillBounds,
            )
        }
    }
}

private fun Bitmap.turned(degrees: Float): Bitmap =
    Bitmap.createBitmap(this, 0, 0, width, height, android.graphics.Matrix().apply { postRotate(degrees) }, true)

@Composable
private fun Controls(state: UiState, model: MainViewModel, modifier: Modifier, open: (OptionPanel) -> Unit) {
    val booklet = state.layout.mode == LayoutMode.BOOKLET
    Surface(shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(modifier.navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val mode = modeName(state.layout.mode)
                val filled = state.isPhotos && state.layout.fill
                Tile(R.string.layout, if (filled) stringResource(R.string.mode_filled, mode) else mode, Modifier.weight(1f)) { open(OptionPanel.LAYOUT) }
                Tile(R.string.pages_per_side, if (booklet) "2" else "${state.layout.pagesPerSide}", Modifier.weight(1f), !booklet) {
                    open(OptionPanel.PER_SIDE)
                }
                val orientation = if (booklet) stringResource(R.string.orientation_landscape) else orientationName(state.layout.orientation)
                Tile(R.string.orientation, orientation, Modifier.weight(1f), !booklet) { open(OptionPanel.ORIENTATION) }
            }
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile(R.string.paper, paperName(state.settings.paper), Modifier.weight(1f)) { open(OptionPanel.PAPER) }
                val quality = qualityName(state.settings.quality)
                val adjusted = state.settings.isAdjusted
                Tile(R.string.quality, if (adjusted) stringResource(R.string.quality_adjusted, quality) else quality, Modifier.weight(1f)) { open(OptionPanel.QUALITY) }
                val range = state.range.ifBlank { stringResource(R.string.all_pages) }
                val copies = state.layout.copies
                Tile(R.string.pages, if (copies > 1) "$range \u00D7$copies" else range, Modifier.weight(1f)) { open(OptionPanel.PAGES) }
            }
            Button(model::print, Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 56.dp), enabled = state.canPrint) {
                val count = state.sheets.size
                Text(
                    if (count == 0) stringResource(R.string.print) else pluralStringResource(R.plurals.print_sheets, count, count),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            TextButton(onClick = { model.showPrinter(true) }, Modifier.align(Alignment.CenterHorizontally)) {
                Text(printerName(state.printer), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Tile(label: Int, value: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick, modifier = modifier.fillMaxHeight(), enabled = enabled, shape = MaterialTheme.shapes.medium,
        color = if (enabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Column(Modifier.heightIn(min = 64.dp).padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center) {
            Text(stringResource(label), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private const val PREVIEW_WIDTH = 900
