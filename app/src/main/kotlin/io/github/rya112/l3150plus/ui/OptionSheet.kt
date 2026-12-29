package io.github.rya112.l3150plus.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.rya112.l3150plus.MainViewModel
import io.github.rya112.l3150plus.Preferences
import io.github.rya112.l3150plus.R
import io.github.rya112.l3150plus.UiState
import io.github.rya112.l3150plus.core.LayoutMode
import io.github.rya112.l3150plus.core.Media
import io.github.rya112.l3150plus.core.Orientation
import io.github.rya112.l3150plus.core.Paper
import io.github.rya112.l3150plus.core.PrintSettings
import io.github.rya112.l3150plus.core.Quality

/** The options that open in place, one at a time. */
private enum class OptionRow(val title: Int) {
    PAGES(R.string.pages),
    PAPER(R.string.paper),
    PER_SIDE(R.string.pages_per_side),
    ORIENTATION(R.string.orientation),
    PHOTOS(R.string.photo_size),
    FOLD(R.string.fold_label),
    BATCH(R.string.batch_size),
    QUALITY(R.string.quality),
}

/** Every option of the job. What changes most often is ready to use, and the rest shows its value. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OptionSheet(state: UiState, model: MainViewModel, onClose: () -> Unit) {
    var open by rememberSaveable { mutableStateOf<OptionRow?>(null) }
    val booklet = state.layout.mode == LayoutMode.BOOKLET
    val shown = OptionRow.entries.filter { row ->
        when (row) {
            OptionRow.PER_SIDE, OptionRow.ORIENTATION -> !booklet
            OptionRow.PHOTOS -> state.isPhotos
            OptionRow.FOLD -> booklet
            OptionRow.BATCH -> state.layout.mode != LayoutMode.SINGLE_SIDED
            else -> true
        }
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.options), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClose) { Text(stringResource(R.string.options_done), style = MaterialTheme.typography.titleMedium) }
                }
                Choices(LayoutMode.entries.map { it to modeName(it) }, state.layout.mode) { model.setLayout(state.layout.copy(mode = it)) }
                TurnHint(state)
                Stepper(stringResource(R.string.copies), state.layout.copies, 1..99) { model.setLayout(state.layout.copy(copies = it)) }
                Segments(
                    stringResource(R.string.scan_color_label),
                    listOf(false to stringResource(R.string.scan_color), true to stringResource(R.string.scan_gray)), state.settings.grayscale,
                ) { model.setSettings(state.settings.copy(grayscale = it)) }
            }
            shown.forEach { row ->
                Expandable(stringResource(row.title), optionValue(row, state), row == open, { open = if (row == open) null else row }) {
                    when (row) {
                        OptionRow.PAGES -> PagesPanel(state, model)
                        OptionRow.PAPER -> PaperPanel(state, model)
                        OptionRow.PER_SIDE -> Choices(listOf(1, 2, 4).map { it to "$it" }, state.layout.pagesPerSide) {
                            model.setLayout(state.layout.copy(pagesPerSide = it))
                        }
                        OptionRow.ORIENTATION -> OrientationPanel(state, model)
                        OptionRow.PHOTOS -> PhotosPanel(state, model)
                        OptionRow.FOLD -> FoldPanel(state, model)
                        OptionRow.BATCH -> BatchPanel(state, model)
                        OptionRow.QUALITY -> QualityPanel(state, model)
                    }
                }
            }
            OptionLine(
                stringResource(R.string.printer), printerName(state.printer), Icons.AutoMirrored.Filled.KeyboardArrowRight,
                Modifier.clickable(role = Role.Button) { model.showPrinter(true) },
            )
        }
    }
}

@Composable
private fun optionValue(row: OptionRow, state: UiState): String = when (row) {
    OptionRow.PAGES -> state.range.ifBlank { stringResource(R.string.all_pages) }
    OptionRow.PAPER -> paperSummary(state.settings)
    OptionRow.PER_SIDE -> "${state.layout.pagesPerSide}"
    OptionRow.ORIENTATION -> orientationName(state.layout.orientation)
    OptionRow.PHOTOS -> stringResource(if (state.layout.fill) R.string.photo_fill else R.string.photo_fit)
    OptionRow.FOLD -> foldName(state.layout.sheetsPerFold)
    OptionRow.BATCH -> if (state.settings.paper == Paper.LEGAL) "1" else "${state.batchSize}"
    OptionRow.QUALITY -> qualitySummary(state.settings)
}

@Composable
private fun Expandable(title: String, value: String, open: Boolean, onToggle: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val description = stringResource(if (open) R.string.option_open else R.string.option_closed)
    OptionLine(
        title, value, if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
        Modifier.clickable(role = Role.Button, onClick = onToggle).semantics { stateDescription = description },
    )
    AnimatedVisibility(open) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
private fun OptionLine(title: String, value: String, icon: ImageVector, modifier: Modifier) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            value, Modifier.weight(1f), textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium,
        )
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What the user will have to do with the paper. */
@Composable
private fun TurnHint(state: UiState) {
    if (state.layout.mode == LayoutMode.BOOKLET) Hint(stringResource(R.string.booklet_hint))
    val turns = state.passes.count { it.isBackPass }
    if (turns > 0) Hint(if (turns == 1) stringResource(R.string.turn_once) else stringResource(R.string.turn_batches, turns))
}

@Composable
private fun PhotosPanel(state: UiState, model: MainViewModel) {
    val layout = state.layout
    Choices(
        listOf(false to stringResource(R.string.photo_fit), true to stringResource(R.string.photo_fill)), layout.fill,
    ) { model.setLayout(layout.copy(fill = it)) }
    Hint(stringResource(if (layout.fill) R.string.photo_fill_hint else R.string.photo_fit_hint))
}

@Composable
private fun FoldPanel(state: UiState, model: MainViewModel) {
    Choices(listOf(0, 4, 8).map { it to foldName(it) }, state.layout.sheetsPerFold) {
        model.setLayout(state.layout.copy(sheetsPerFold = it))
    }
}

@Composable
private fun foldName(sheets: Int): String =
    if (sheets == 0) stringResource(R.string.fold_all) else pluralStringResource(R.plurals.sheets, sheets, sheets)

@Composable
private fun BatchPanel(state: UiState, model: MainViewModel) {
    if (state.settings.paper == Paper.LEGAL) {
        Hint(stringResource(R.string.batch_legal))
    } else {
        Stepper(stringResource(R.string.batch_size), state.batchSize, 1..Preferences.MAX_BATCH, onChange = model::setBatchSize)
        Hint(stringResource(R.string.batch_hint))
    }
}

@Composable
private fun OrientationPanel(state: UiState, model: MainViewModel) {
    val selected = state.layout.orientation
    Choices(Orientation.entries.map { it to orientationName(it) }, selected) {
        model.setLayout(state.layout.copy(orientation = it))
    }
    Hint(stringResource(if (selected == Orientation.AUTO) R.string.orientation_auto_hint else R.string.orientation_fixed_hint))
}

@Composable
private fun PaperPanel(state: UiState, model: MainViewModel) {
    val settings = state.settings
    Choices(Paper.entries.map { it to paperName(it) }, settings.paper) { model.setSettings(settings.copy(paper = it)) }
    Text(stringResource(R.string.media), style = MaterialTheme.typography.labelLarge)
    if (state.layout.mode == LayoutMode.SINGLE_SIDED) {
        Choices(MEDIA.map { it to mediaName(it) }, settings.media) { model.setSettings(settings.copy(media = it)) }
    } else {
        Hint(stringResource(R.string.media_two_sided))
    }
}

@Composable
private fun QualityPanel(state: UiState, model: MainViewModel) {
    val settings = state.settings
    Choices(listOf(Quality.STANDARD, Quality.HIGH, Quality.DRAFT).map { it to qualityName(it) }, settings.quality) {
        model.setSettings(settings.copy(quality = it))
    }
    if (settings.quality == Quality.DRAFT) Hint(stringResource(R.string.draft_hint))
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
private fun PagesPanel(state: UiState, model: MainViewModel) {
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
}

@Composable
private fun RowScope.MarkButton(mark: String, description: String, onClick: () -> Unit) =
    OutlinedButton(onClick, Modifier.weight(1f).semantics { contentDescription = description }) {
        Text(mark, style = MaterialTheme.typography.titleLarge)
    }

/** The size, and the type when it is not plain paper. */
@Composable
fun paperSummary(settings: PrintSettings): String {
    val size = paperName(settings.paper)
    return if (settings.media == Media.PLAIN) size else "$size (${mediaName(settings.media)})"
}

@Composable
fun qualitySummary(settings: PrintSettings): String {
    val quality = qualityName(settings.quality)
    return if (settings.isAdjusted || settings.slow) stringResource(R.string.quality_adjusted, quality) else quality
}

private val MEDIA = listOf(
    Media.PLAIN, Media.PHOTO_GLOSSY, Media.PREMIUM_GLOSSY, Media.PREMIUM_SEMIGLOSS, Media.ULTRA_GLOSSY, Media.MATTE, Media.ENVELOPE,
)

@Composable
private fun mediaName(media: Media): String = when (media) {
    Media.PLAIN -> stringResource(R.string.media_plain)
    Media.PHOTO_GLOSSY -> stringResource(R.string.media_photo_glossy)
    Media.PREMIUM_GLOSSY -> "Premium Glossy"
    Media.PREMIUM_SEMIGLOSS -> "Premium Semigloss"
    Media.ULTRA_GLOSSY -> "Ultra Glossy"
    Media.MATTE -> stringResource(R.string.media_matte)
    Media.ENVELOPE -> stringResource(R.string.media_envelope)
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
