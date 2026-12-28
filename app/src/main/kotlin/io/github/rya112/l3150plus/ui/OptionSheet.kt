package io.github.rya112.l3150plus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.rya112.l3150plus.MainViewModel
import io.github.rya112.l3150plus.Preferences
import io.github.rya112.l3150plus.R
import io.github.rya112.l3150plus.UiState
import io.github.rya112.l3150plus.core.LayoutMode
import io.github.rya112.l3150plus.core.Media
import io.github.rya112.l3150plus.core.Orientation
import io.github.rya112.l3150plus.core.Paper
import io.github.rya112.l3150plus.core.Quality

enum class OptionPanel(val title: Int) {
    LAYOUT(R.string.layout),
    PER_SIDE(R.string.pages_per_side),
    ORIENTATION(R.string.orientation),
    PAPER(R.string.paper),
    QUALITY(R.string.quality),
    PAGES(R.string.pages),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OptionSheet(panel: OptionPanel, state: UiState, model: MainViewModel, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(panel.title), style = MaterialTheme.typography.titleLarge)
            when (panel) {
                OptionPanel.LAYOUT -> LayoutOptionsPanel(state, model)
                OptionPanel.PER_SIDE -> Choices(listOf(1, 2, 4).map { it to "$it" }, state.layout.pagesPerSide) {
                    model.setLayout(state.layout.copy(pagesPerSide = it))
                }
                OptionPanel.ORIENTATION -> OrientationPanel(state, model)
                OptionPanel.PAPER -> PaperPanel(state, model)
                OptionPanel.QUALITY -> QualityPanel(state, model)
                OptionPanel.PAGES -> PagesPanel(state, model)
            }
        }
    }
}

@Composable
private fun ColumnScope.LayoutOptionsPanel(state: UiState, model: MainViewModel) {
    val layout = state.layout
    Choices(LayoutMode.entries.map { it to modeName(it) }, layout.mode) { model.setLayout(layout.copy(mode = it)) }
    if (layout.mode == LayoutMode.BOOKLET) {
        Hint(stringResource(R.string.booklet_hint))
        Text(stringResource(R.string.fold_label), style = MaterialTheme.typography.labelLarge)
        Choices(
            listOf(0 to stringResource(R.string.fold_all)) + listOf(4, 8).map { it to pluralStringResource(R.plurals.sheets, it, it) },
            layout.sheetsPerFold,
        ) { model.setLayout(layout.copy(sheetsPerFold = it)) }
    }
    if (state.isPhotos) {
        Text(stringResource(R.string.photo_size), style = MaterialTheme.typography.labelLarge)
        Choices(
            listOf(false to stringResource(R.string.photo_fit), true to stringResource(R.string.photo_fill)), layout.fill,
        ) { model.setLayout(layout.copy(fill = it)) }
        Hint(stringResource(if (layout.fill) R.string.photo_fill_hint else R.string.photo_fit_hint))
    }
    if (layout.mode == LayoutMode.SINGLE_SIDED) return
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
        Stepper(stringResource(R.string.batch_size), state.batchSize, 1..Preferences.MAX_BATCH, onChange = model::setBatchSize)
        Hint(stringResource(R.string.batch_hint))
    }
}

@Composable
private fun ColumnScope.OrientationPanel(state: UiState, model: MainViewModel) {
    val selected = state.layout.orientation
    Choices(Orientation.entries.map { it to orientationName(it) }, selected) {
        model.setLayout(state.layout.copy(orientation = it))
    }
    Hint(stringResource(if (selected == Orientation.AUTO) R.string.orientation_auto_hint else R.string.orientation_fixed_hint))
}

@Composable
private fun ColumnScope.PaperPanel(state: UiState, model: MainViewModel) {
    val settings = state.settings
    Choices(Paper.entries.map { it to paperName(it) }, settings.paper) { model.setSettings(settings.copy(paper = it)) }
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

@Composable
private fun ColumnScope.QualityPanel(state: UiState, model: MainViewModel) {
    val settings = state.settings
    Choices(listOf(Quality.STANDARD, Quality.HIGH, Quality.DRAFT).map { it to qualityName(it) }, settings.quality) {
        model.setSettings(settings.copy(quality = it))
    }
    if (settings.quality == Quality.DRAFT) Hint(stringResource(R.string.draft_hint))
    Toggle(stringResource(R.string.grayscale), null, settings.grayscale) { model.setSettings(settings.copy(grayscale = it)) }
    Toggle(stringResource(R.string.slow), stringResource(R.string.slow_hint), settings.slow) {
        model.setSettings(settings.copy(slow = it))
    }
    Stepper(stringResource(R.string.brightness), settings.brightness, Preferences.TONES, Preferences.TONE_STEP, signed = true) {
        model.setSettings(settings.copy(brightness = it))
    }
    Stepper(stringResource(R.string.contrast), settings.contrast, Preferences.TONES, Preferences.TONE_STEP, signed = true) {
        model.setSettings(settings.copy(contrast = it))
    }
    Hint(stringResource(R.string.tone_hint))
    if (settings.isAdjusted) {
        TextButton({ model.setSettings(settings.copy(brightness = 0, contrast = 0)) }) { Text(stringResource(R.string.tone_reset)) }
    }
}

@Composable
private fun ColumnScope.PagesPanel(state: UiState, model: MainViewModel) {
    // Kept here with its cursor, so that the buttons can write in the middle of the text.
    var field by rememberSaveable(state.documentId, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(state.range, TextRange(state.range.length)))
    }
    fun change(value: TextFieldValue) {
        field = value
        if (value.text != state.range) model.setRange(value.text)
    }
    fun insert(mark: String) {
        val start = field.selection.min
        change(TextFieldValue(field.text.replaceRange(start, field.selection.max, mark), TextRange(start + mark.length)))
    }
    OutlinedTextField(
        field, ::change, Modifier.fillMaxWidth(), singleLine = true, isError = !state.rangeValid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        label = { Text(stringResource(R.string.range_label)) },
        placeholder = { Text(stringResource(R.string.range_placeholder)) },
        supportingText = {
            Text(
                if (state.rangeValid) pluralStringResource(R.plurals.page_count, state.pageCount, state.pageCount)
                else stringResource(R.string.range_invalid, state.pageCount),
            )
        },
    )
    // Not every numeric keyboard has these two.
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MarkButton("-", stringResource(R.string.range_dash)) { insert("-") }
        MarkButton(",", stringResource(R.string.range_comma)) { insert(", ") }
    }
    Stepper(stringResource(R.string.copies), state.layout.copies, 1..99) { model.setLayout(state.layout.copy(copies = it)) }
}

@Composable
private fun RowScope.MarkButton(mark: String, description: String, onClick: () -> Unit) =
    OutlinedButton(onClick, Modifier.weight(1f).semantics { contentDescription = description }) {
        Text(mark, style = MaterialTheme.typography.titleLarge)
    }

@Composable
fun modeName(mode: LayoutMode): String = stringResource(
    when (mode) {
        LayoutMode.SINGLE_SIDED -> R.string.mode_single
        LayoutMode.DOUBLE_SIDED -> R.string.mode_double
        LayoutMode.BOOKLET -> R.string.mode_booklet
    },
)

@Composable
fun orientationName(orientation: Orientation): String = stringResource(
    when (orientation) {
        Orientation.AUTO -> R.string.orientation_auto
        Orientation.PORTRAIT -> R.string.orientation_portrait
        Orientation.LANDSCAPE -> R.string.orientation_landscape
    },
)

@Composable
fun qualityName(quality: Quality): String = stringResource(
    when (quality) {
        Quality.DRAFT -> R.string.quality_draft
        Quality.STANDARD -> R.string.quality_standard
        Quality.HIGH -> R.string.quality_high
    },
)

@Composable
fun paperName(paper: Paper): String = when (paper) {
    Paper.A4 -> "A4"
    Paper.LETTER -> stringResource(R.string.paper_letter)
    Paper.LEGAL -> stringResource(R.string.paper_legal)
    Paper.A5 -> "A5"
    Paper.A6 -> "A6"
    Paper.PHOTO_10X15 -> "10 \u00D7 15 cm"
}
