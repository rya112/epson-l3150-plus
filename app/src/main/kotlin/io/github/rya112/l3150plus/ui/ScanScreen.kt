package io.github.rya112.l3150plus.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.rya112.l3150plus.R
import io.github.rya112.l3150plus.ScanProblem
import io.github.rya112.l3150plus.ScanStage
import io.github.rya112.l3150plus.ScanUiState
import io.github.rya112.l3150plus.ScanViewModel
import io.github.rya112.l3150plus.core.ScanColor
import io.github.rya112.l3150plus.scan.ScanFormat
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** What would lose changes that were not kept, while the user is asked about it. */
private enum class Loss { LEAVE, REMOVE }

/** Where the pages go, while the user chooses the format. */
private enum class Export(val title: Int, val action: Int) {
    SAVE(R.string.scan_save_as, R.string.scan_choose_place),
    SHARE(R.string.scan_share_as, R.string.scan_choose_app),
}

@Composable
fun ScanScreen(state: ScanUiState, model: ScanViewModel, onHelp: () -> Unit) {
    val whole = state.cropping
    val cropped = state.page
    if (whole != null && cropped != null) {
        CropView(whole, cropped.crop.turned(cropped.turns), onDone = model::endCrop, onCancel = { model.endCrop(null) })
        return
    }
    val working = state.stage != ScanStage.READY
    var asking by rememberSaveable { mutableStateOf<Loss?>(null) }
    val act: (Loss) -> Unit = { loss ->
        when (loss) {
            Loss.LEAVE -> model.close()
            Loss.REMOVE -> state.page?.let(model::remove)
        }
    }
    val request: (Loss) -> Unit = { loss ->
        val loses = if (loss == Loss.LEAVE) state.pages.any { !it.kept } else state.page?.kept == false
        if (loses) asking = loss else act(loss)
    }
    val back = {
        when {
            working -> model.cancel()
            state.placing != null && state.pages.isNotEmpty() -> model.stopPlacing()
            else -> request(Loss.LEAVE)
        }
    }
    BackHandler(onBack = back)
    if (working) KeepScreenOn()
    asking?.let { loss ->
        DiscardDialog(all = loss == Loss.LEAVE && state.pages.size > 1, onDiscard = { asking = null; act(loss) }, onKeep = { asking = null })
    }
    if (working || state.isPlacing) Place(state, model, back, onHelp) else Pages(state, model, back) { request(Loss.REMOVE) }
}

/** A stage that takes the room left by the panel, which sits below it, or beside it when the screen is wide. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Frame(
    title: String,
    detail: String?,
    onBack: () -> Unit,
    stage: @Composable ColumnScope.() -> Unit,
    panel: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (detail != null) Hint(detail)
                    }
                },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            // The stage keeps some room even with large letters. The panel scrolls when it does not fit.
            val limit = maxHeight * PANEL_SHARE
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).fillMaxHeight().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally, content = stage)
                    Panel(Modifier.widthIn(max = 400.dp).fillMaxHeight(), RoundedCornerShape(topStart = 28.dp), panel)
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, content = stage)
                    Panel(Modifier.fillMaxWidth().heightIn(max = limit), RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), panel)
                }
            }
        }
    }
}

@Composable
private fun Panel(modifier: Modifier, shape: RoundedCornerShape, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier, shape = shape, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
        )
    }
}

/** Shows where the page goes, before and during a scan. */
@Composable
private fun Place(state: ScanUiState, model: ScanViewModel, onBack: () -> Unit, onHelp: () -> Unit) {
    val replaced = state.placing?.replaced?.let { page -> state.pages.indexOfFirst { it.order == page.order } + 1 } ?: 0
    Frame(
        stringResource(R.string.scan), detail = null, onBack,
        stage = {
            GlassDrawing(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp))
            Text(
                stringResource(R.string.scan_place), Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
            )
        },
    ) {
        if (state.stage != ScanStage.READY) {
            Progress(state, model)
            return@Frame
        }
        state.problem?.let { Problem(it, onHelp) }
        if (replaced > 0) Text(stringResource(R.string.scan_place_again, replaced), style = MaterialTheme.typography.bodyLarge)
        Segments(
            stringResource(R.string.scan_color_label),
            listOf(ScanColor.COLOR to stringResource(R.string.scan_color), ScanColor.GRAY to stringResource(R.string.scan_gray)),
            state.settings.color,
        ) { model.setSettings(state.settings.copy(color = it)) }
        Segments(
            stringResource(R.string.scan_detail),
            listOf(300 to stringResource(R.string.scan_detail_normal), 100 to stringResource(R.string.scan_detail_small)),
            state.settings.dpi,
        ) { model.setSettings(state.settings.copy(dpi = it)) }
        Hint(stringResource(R.string.scan_detail_hint))
        if (state.pages.isEmpty()) Hint(stringResource(R.string.scan_wifi_only))
        MainButton(stringResource(R.string.scan), model::scan)
    }
}

@Composable
private fun Pages(state: ScanUiState, model: ScanViewModel, onBack: () -> Unit, onRemove: () -> Unit) {
    val context = LocalContext.current
    val template = stringResource(R.string.scan_name)
    var export by rememberSaveable { mutableStateOf<Export?>(null) }
    // Two launchers, because the type of the file is fixed when each one is made.
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ScanFormat.PDF.mime)) {
        model.save(it, ScanFormat.PDF)
    }
    val saveJpeg = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ScanFormat.JPEG.mime)) {
        model.save(it, ScanFormat.JPEG)
    }
    fun name() = template.format(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss")))

    val page = state.page ?: return
    val position = stringResource(R.string.scan_position, state.shown + 1, state.pages.size)
    Frame(
        stringResource(R.string.scan_title), position, onBack,
        stage = {
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                state.preview?.let { Image(it.asImageBitmap(), position, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                Tool(R.drawable.ic_turn, R.string.scan_turn, Modifier.weight(1f)) { model.turn(page) }
                Tool(R.drawable.ic_crop, R.string.scan_crop, Modifier.weight(1f)) { model.startCrop(page) }
                Tool(R.drawable.ic_redo, R.string.scan_again, Modifier.weight(1f)) { model.place(page) }
                Tool(R.drawable.ic_remove, R.string.scan_remove, Modifier.weight(1f), onRemove)
            }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Thumbnails(state, model, Modifier.weight(1f))
            OutlinedButton({ model.place() }, Modifier.heightIn(min = 56.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                Text("+ ${stringResource(R.string.scan_another)}")
            }
        }
        if (state.saved) Text(stringResource(R.string.scan_saved), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (state.exportFailed) {
            Text(
                stringResource(R.string.scan_export_failed), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val padding = PaddingValues(horizontal = 12.dp)
            OutlinedButton({ export = Export.SHARE }, Modifier.weight(1f).heightIn(min = 56.dp), contentPadding = padding) {
                Text(stringResource(R.string.scan_share), style = MaterialTheme.typography.titleMedium)
            }
            Button({ export = Export.SAVE }, Modifier.weight(1f).heightIn(min = 56.dp), contentPadding = padding) {
                Text(stringResource(R.string.scan_save), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    export?.let { chosen ->
        FormatSheet(chosen, state, model::setFormat, onClose = { export = null }) {
            export = null
            when (chosen) {
                Export.SAVE -> (if (state.format == ScanFormat.PDF) savePdf else saveJpeg).launch("${name()}.${state.format.extension}")
                Export.SHARE -> model.share(name(), context::startActivity)
            }
        }
    }
}

@Composable
private fun Tool(icon: Int, label: Int, modifier: Modifier, onClick: () -> Unit) {
    TextButton(onClick, modifier.heightIn(min = 64.dp), shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(4.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(painterResource(icon), contentDescription = null)
            Text(
                stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun Thumbnails(state: ScanUiState, model: ScanViewModel, modifier: Modifier) {
    val list = rememberLazyListState()
    LaunchedEffect(state.shown, state.pages.size) { list.animateScrollToItem(state.shown) }
    LazyRow(modifier, list, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(state.pages, key = { _, page -> page.order }) { index, page ->
            val description = stringResource(R.string.scan_position, index + 1, state.pages.size)
            Thumbnail(state.thumbnails[page.order], description, index == state.shown) { model.show(index) }
        }
    }
}

@Composable
private fun Thumbnail(image: Bitmap?, description: String, selected: Boolean, onClick: () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    Surface(
        Modifier.size(width = 60.dp, height = 76.dp).border(3.dp, color, MaterialTheme.shapes.small)
            .selectable(selected, role = Role.Tab, onClick = onClick),
        shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        // A page that cannot be read still has its place, and can be removed.
        if (image == null) Text(description, Modifier.padding(6.dp), style = MaterialTheme.typography.labelSmall)
        else Image(image.asImageBitmap(), description, Modifier.padding(6.dp).fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FormatSheet(export: Export, state: ScanUiState, onFormat: (ScanFormat) -> Unit, onClose: () -> Unit, onDone: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(export.title), style = MaterialTheme.typography.titleLarge)
            Format(
                R.drawable.ic_document, "PDF", pluralStringResource(R.plurals.scan_pdf_pages, state.pages.size, state.pages.size),
                state.format == ScanFormat.PDF,
            ) { onFormat(ScanFormat.PDF) }
            Format(
                R.drawable.ic_image, "JPEG", stringResource(R.string.scan_jpeg_page, state.shown + 1), state.format == ScanFormat.JPEG,
            ) { onFormat(ScanFormat.JPEG) }
            MainButton(stringResource(export.action), onDone)
        }
    }
}

@Composable
private fun Format(icon: Int, title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick), shape = MaterialTheme.shapes.large,
        color = Color.Transparent, border = if (selected) BorderStroke(2.dp, colors.primary) else BorderStroke(1.dp, colors.outline),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(painterResource(icon), contentDescription = null, tint = colors.primary)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Hint(detail)
            }
            if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = colors.primary)
        }
    }
}

@Composable
private fun Progress(state: ScanUiState, model: ScanViewModel) {
    val cancelling = state.stage == ScanStage.CANCELLING
    Text(
        stringResource(if (cancelling) R.string.cancelling_title else R.string.scan_working),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.headlineSmall,
    )
    LinearProgressIndicator(Modifier.fillMaxWidth())
    if (cancelling) return
    Hint(if (state.receivedKb > 0) stringResource(R.string.scan_received, state.receivedKb) else stringResource(R.string.scan_starting))
    OutlinedButton(model::cancel, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.cancel)) }
}

@Composable
private fun Problem(problem: ScanProblem, onHelp: () -> Unit) {
    val text = when (problem) {
        ScanProblem.NO_PRINTER -> R.string.scan_no_printer
        ScanProblem.BUSY -> R.string.scan_busy
        ScanProblem.REFUSED -> R.string.scan_refused
        ScanProblem.CONNECTION -> R.string.scan_connection
        ScanProblem.STORAGE -> R.string.scan_storage
    }
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(stringResource(text), color = MaterialTheme.colorScheme.error)
        if (problem == ScanProblem.NO_PRINTER || problem == ScanProblem.CONNECTION) {
            TextButton(onHelp) { Text(stringResource(R.string.solve_problem)) }
        }
    }
}

@Composable
private fun DiscardDialog(all: Boolean, onDiscard: () -> Unit, onKeep: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text(stringResource(if (all) R.string.scan_discard_all_title else R.string.scan_discard_title)) },
        text = { Text(stringResource(if (all) R.string.scan_discard_all_text else R.string.scan_discard_text)) },
        confirmButton = { TextButton(onDiscard) { Text(stringResource(R.string.scan_discard)) } },
        dismissButton = { TextButton(onKeep) { Text(stringResource(R.string.back)) } },
    )
}

/** The scan would be lost if Android put the app to sleep halfway. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

private const val PANEL_SHARE = 0.65f
