package io.github.rya112.verso.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.rya112.verso.MainViewModel
import io.github.rya112.verso.Preferences
import io.github.rya112.verso.R
import io.github.rya112.verso.UiState
import io.github.rya112.verso.core.LayoutMode
import io.github.rya112.verso.core.Media
import io.github.rya112.verso.core.Paper
import io.github.rya112.verso.core.Quality
import io.github.rya112.verso.core.Side

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(state: UiState, model: MainViewModel) {
    BackHandler { model.closeDocument() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.documentName.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = model::closeDocument) {
                        Icon(Icons.Default.Close, stringResource(R.string.close))
                    }
                },
            )
        },
        bottomBar = { PrintBar(state, model) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SheetPreviews(state, model) }
            item { Box(Modifier.padding(horizontal = 16.dp)) { LayoutSection(state, model) } }
            item { Box(Modifier.padding(horizontal = 16.dp)) { PagesSection(state, model) } }
            item { Box(Modifier.padding(horizontal = 16.dp)) { QualitySection(state, model) } }
        }
    }
}

@Composable
private fun PrintBar(state: UiState, model: MainViewModel) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(onClick = { model.showPrinter(true) }) {
                Text(printerName(state.printer), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Button(model::print, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = state.canPrint) {
                val count = state.sheets.size
                Text(
                    if (count == 0) stringResource(R.string.print)
                    else pluralStringResource(R.plurals.print_sheets, count, count),
                )
            }
        }
    }
}

@Composable
private fun SheetPreviews(state: UiState, model: MainViewModel) {
    val sides = state.sheets.flatMapIndexed { i, sheet ->
        listOfNotNull(sheet.front, sheet.back).map { i + 1 to it }
    }
    LazyRow(
        Modifier.height(228.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(sides) { _, (number, side) ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SidePreview(state.documentId, side, state.settings.paper, model)
                val label = if (side.isBack) R.string.sheet_back else R.string.sheet_front
                Text(stringResource(label, number), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun SidePreview(documentId: Int, side: Side, paper: Paper, model: MainViewModel) {
    var bitmap by remember(documentId, side, paper) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(documentId, side, paper) { bitmap = model.preview(side, paper, PREVIEW_WIDTH) }
    val ratio = paper.widthMm.toFloat() / paper.heightMm.toFloat()
    val shown = if (side.landscape) 1 / ratio else ratio
    Box(
        Modifier.height(196.dp).aspectRatio(shown, matchHeightConstraintsFirst = true)
            .background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        bitmap?.let { image ->
            // Printed sheets are portrait. Landscape sides are turned back so they can be read.
            val upright = if (!side.landscape) image else image.turned(if (side.isBack) 90f else -90f)
            Image(upright.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}

private fun Bitmap.turned(degrees: Float): Bitmap =
    Bitmap.createBitmap(this, 0, 0, width, height, android.graphics.Matrix().apply { postRotate(degrees) }, true)

@Composable
private fun LayoutSection(state: UiState, model: MainViewModel) {
    val layout = state.layout
    Section(stringResource(R.string.layout)) {
        Choices(
            listOf(
                LayoutMode.SINGLE_SIDED to stringResource(R.string.mode_single),
                LayoutMode.DOUBLE_SIDED to stringResource(R.string.mode_double),
                LayoutMode.BOOKLET to stringResource(R.string.mode_booklet),
            ),
            layout.mode,
        ) { model.setLayout(layout.copy(mode = it)) }

        if (layout.mode == LayoutMode.BOOKLET) {
            Hint(stringResource(R.string.booklet_hint))
            Text(stringResource(R.string.fold_label), style = MaterialTheme.typography.labelLarge)
            Choices(
                listOf(0 to stringResource(R.string.fold_all)) +
                    listOf(4, 8).map { it to pluralStringResource(R.plurals.sheets, it, it) },
                layout.sheetsPerFold,
            ) { model.setLayout(layout.copy(sheetsPerFold = it)) }
        } else {
            Text(stringResource(R.string.pages_per_side), style = MaterialTheme.typography.labelLarge)
            Choices(listOf(1, 2, 4).map { it to "$it" }, layout.pagesPerSide) {
                model.setLayout(layout.copy(pagesPerSide = it))
            }
        }
        if (layout.mode != LayoutMode.SINGLE_SIDED) {
            val turns = state.passes.count { it.isBackPass }
            if (turns > 0) {
                Text(
                    if (turns == 1) stringResource(R.string.turn_once) else stringResource(R.string.turn_batches, turns),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            if (state.settings.paper == Paper.LEGAL) {
                Hint(stringResource(R.string.batch_legal))
            } else {
                Stepper(stringResource(R.string.batch_size), state.batchSize, 1..Preferences.MAX_BATCH, model::setBatchSize)
                Hint(stringResource(R.string.batch_hint))
            }
        }
    }
}

@Composable
private fun PagesSection(state: UiState, model: MainViewModel) {
    Section(stringResource(R.string.pages)) {
        OutlinedTextField(
            state.range, model::setRange, Modifier.fillMaxWidth(), singleLine = true, isError = !state.rangeValid,
            label = { Text(stringResource(R.string.range_label)) },
            placeholder = { Text(stringResource(R.string.range_placeholder)) },
            supportingText = {
                Text(
                    if (state.rangeValid) pluralStringResource(R.plurals.page_count, state.pageCount, state.pageCount)
                    else stringResource(R.string.range_invalid, state.pageCount),
                )
            },
        )
        Stepper(stringResource(R.string.copies), state.layout.copies, 1..99) {
            model.setLayout(state.layout.copy(copies = it))
        }
    }
}

@Composable
private fun QualitySection(state: UiState, model: MainViewModel) {
    val settings = state.settings
    var advanced by rememberSaveable { mutableStateOf(false) }
    Section(stringResource(R.string.paper_and_quality)) {
        Choices(
            listOf(
                Paper.A4 to "A4", Paper.LETTER to stringResource(R.string.paper_letter),
                Paper.LEGAL to stringResource(R.string.paper_legal), Paper.A5 to "A5", Paper.A6 to "A6",
                Paper.PHOTO_10X15 to "10 \u00D7 15 cm",
            ),
            settings.paper,
        ) { model.setSettings(settings.copy(paper = it)) }

        Text(stringResource(R.string.quality), style = MaterialTheme.typography.labelLarge)
        Choices(
            listOf(Quality.STANDARD to stringResource(R.string.quality_standard), Quality.HIGH to stringResource(R.string.quality_high)) +
                if (advanced) listOf(Quality.DRAFT to stringResource(R.string.quality_draft)) else emptyList(),
            settings.quality,
        ) { model.setSettings(settings.copy(quality = it)) }

        Toggle(stringResource(R.string.grayscale), null, settings.grayscale) {
            model.setSettings(settings.copy(grayscale = it))
        }
        Toggle(stringResource(R.string.slow), stringResource(R.string.slow_hint), settings.slow) {
            model.setSettings(settings.copy(slow = it))
        }

        if (advanced) {
            Text(stringResource(R.string.media), style = MaterialTheme.typography.labelLarge)
            if (state.layout.mode == LayoutMode.SINGLE_SIDED) {
                Choices(
                    listOf(
                        Media.PLAIN to stringResource(R.string.media_plain),
                        Media.PHOTO_GLOSSY to stringResource(R.string.media_photo_glossy),
                        Media.PREMIUM_GLOSSY to "Premium Glossy",
                        Media.PREMIUM_SEMIGLOSS to "Premium Semigloss",
                        Media.ULTRA_GLOSSY to "Ultra Glossy",
                        Media.MATTE to stringResource(R.string.media_matte),
                        Media.ENVELOPE to stringResource(R.string.media_envelope),
                    ),
                    settings.media,
                ) { model.setSettings(settings.copy(media = it)) }
            } else {
                Hint(stringResource(R.string.media_two_sided))
            }
        }
        TextButton(onClick = { advanced = !advanced }) {
            Text(stringResource(if (advanced) R.string.fewer_options else R.string.more_options))
        }
    }
}

private const val PREVIEW_WIDTH = 420
