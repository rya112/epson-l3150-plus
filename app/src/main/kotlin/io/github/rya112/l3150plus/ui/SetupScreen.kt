package io.github.rya112.l3150plus.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.rya112.l3150plus.MainViewModel
import io.github.rya112.l3150plus.R
import io.github.rya112.l3150plus.UiState
import io.github.rya112.l3150plus.core.LayoutMode
import io.github.rya112.l3150plus.core.Orientation
import io.github.rya112.l3150plus.core.Paper
import io.github.rya112.l3150plus.core.Quality
import io.github.rya112.l3150plus.core.Side
import kotlinx.coroutines.launch

/** The sheet takes the stage. One line sums up the job and opens all the options. */
@Composable
fun SetupScreen(state: UiState, model: MainViewModel) {
    var choosing by rememberSaveable { mutableStateOf(false) }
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
                        choosing = true
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).windowInsetsPadding(WindowInsets.safeDrawing)) {
                        Header(state, model)
                        Stage(state, model, Modifier.weight(1f))
                    }
                    Controls(state, model, Modifier.fillMaxWidth()) { choosing = true }
                }
            }
        }
    }
    if (choosing) OptionSheet(state, model) { choosing = false }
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
        // Wraps when the letters are large.
        FlowRow(
            Modifier.padding(horizontal = 8.dp, vertical = 8.dp), itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            if (hasBacks) {
                Segments(
                    listOf(false to stringResource(R.string.front), true to stringResource(R.string.back_side)), back,
                    Modifier.width(180.dp),
                ) { showBack = it }
            }
            if (sheets.size > 1) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { scope.launch { pager.animateScrollToPage(current - 1) } }, enabled = current > 0) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.previous_sheet))
                    }
                    val position = stringResource(R.string.sheet_position, current + 1, sheets.size)
                    Text(
                        stringResource(R.string.sheet_short, current + 1, sheets.size),
                        Modifier.semantics { contentDescription = position }, style = MaterialTheme.typography.bodyLarge,
                    )
                    IconButton(onClick = { scope.launch { pager.animateScrollToPage(current + 1) } }, enabled = current < sheets.lastIndex) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next_sheet))
                    }
                }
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
private fun Controls(state: UiState, model: MainViewModel, modifier: Modifier, onChange: () -> Unit) {
    Surface(shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            modifier.navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onChange),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(jobSummary(state), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.change), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
            }
            if (state.printer == null) {
                MainButton(stringResource(R.string.printer_none)) { model.showPrinter(true) }
            } else {
                Button(model::print, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = state.canPrint) {
                    val count = state.sheets.size
                    Text(
                        if (count == 0) stringResource(R.string.print) else pluralStringResource(R.plurals.print_sheets, count, count),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

/** The usual choices always, and the others only when they are not the default. */
@Composable
private fun jobSummary(state: UiState): String {
    val layout = state.layout
    val settings = state.settings
    val booklet = layout.mode == LayoutMode.BOOKLET
    return buildList {
        val mode = modeName(layout.mode)
        add(if (state.isPhotos && layout.fill) stringResource(R.string.mode_filled, mode) else mode)
        add(pluralStringResource(R.plurals.summary_copies, layout.copies, layout.copies))
        add(stringResource(if (settings.grayscale) R.string.summary_gray else R.string.summary_color))
        add(paperSummary(settings))
        if (state.range.isNotBlank()) add(stringResource(R.string.summary_pages, state.range))
        if (!booklet && layout.pagesPerSide > 1) add(stringResource(R.string.summary_per_side, layout.pagesPerSide))
        if (!booklet && layout.orientation != Orientation.AUTO) add(orientationName(layout.orientation).lowercase())
        if (settings.quality != Quality.STANDARD || settings.isAdjusted || settings.slow) {
            add(stringResource(R.string.summary_quality, qualitySummary(settings).lowercase()))
        }
    }.joinToString()
}

private const val PREVIEW_WIDTH = 900
