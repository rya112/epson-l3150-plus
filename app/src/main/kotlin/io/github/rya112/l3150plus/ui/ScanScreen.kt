package io.github.rya112.l3150plus.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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

/** What would lose a page that was not kept, while the user is asked about it. */
private enum class Loss { LEAVE, REPLACE, REMOVE }

@OptIn(ExperimentalMaterial3Api::class)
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
            Loss.REPLACE -> state.page?.let(model::scan)
            Loss.REMOVE -> state.page?.let(model::remove)
        }
    }
    val request: (Loss) -> Unit = { loss ->
        val loses = if (loss == Loss.LEAVE) state.pages.any { !it.kept } else state.page?.kept == false
        if (loses) asking = loss else act(loss)
    }
    val back = { if (working) model.cancel() else request(Loss.LEAVE) }
    BackHandler(onBack = back)
    if (working) KeepScreenOn()
    asking?.let { loss ->
        DiscardDialog(all = loss == Loss.LEAVE && state.pages.size > 1, onDiscard = { asking = null; act(loss) }, onKeep = { asking = null })
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.scan)) },
                navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (working) {
                Progress(state, model)
            } else {
                state.problem?.let { Problem(it, onHelp) }
                state.page?.let { page ->
                    PageView(state, model, onTurn = { model.turn(page) }, onCrop = { model.startCrop(page) }, onRequest = request)
                    Keep(state, model)
                }
                Setup(state, model)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PageView(state: ScanUiState, model: ScanViewModel, onTurn: () -> Unit, onCrop: () -> Unit, onRequest: (Loss) -> Unit) {
    val count = state.pages.size
    val position = stringResource(R.string.scan_position, state.shown + 1, count)
    state.preview?.let { preview ->
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
            Image(
                preview.asImageBitmap(), position,
                Modifier.fillMaxWidth().heightIn(max = 480.dp).padding(8.dp), contentScale = ContentScale.Fit,
            )
        }
    }
    if (count > 1) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ model.show(state.shown - 1) }, enabled = state.shown > 0) { Text(stringResource(R.string.scan_previous)) }
            Text(position, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
            TextButton({ model.show(state.shown + 1) }, enabled = state.shown < count - 1) { Text(stringResource(R.string.scan_next)) }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onTurn) { Text(stringResource(R.string.scan_turn)) }
        OutlinedButton(onCrop) { Text(stringResource(R.string.scan_crop)) }
        OutlinedButton({ onRequest(Loss.REPLACE) }) { Text(stringResource(R.string.scan_again)) }
        OutlinedButton({ onRequest(Loss.REMOVE) }) { Text(stringResource(R.string.scan_remove)) }
    }
}

@Composable
private fun Setup(state: ScanUiState, model: ScanViewModel) {
    val first = state.pages.isEmpty()
    Section(stringResource(if (first) R.string.scan_new else R.string.scan_more)) {
        if (first) Hint(stringResource(R.string.scan_hint))
        Choices(
            listOf(ScanColor.COLOR to stringResource(R.string.scan_color), ScanColor.GRAY to stringResource(R.string.grayscale)),
            state.settings.color,
        ) { model.setSettings(state.settings.copy(color = it)) }
        Choices(
            listOf(300 to stringResource(R.string.scan_dpi, 300), 100 to stringResource(R.string.scan_dpi, 100)), state.settings.dpi,
        ) { model.setSettings(state.settings.copy(dpi = it)) }
        Hint(stringResource(R.string.scan_dpi_hint))
        Button({ model.scan() }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(if (first) R.string.scan else R.string.scan_add))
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
    OutlinedButton(model::cancel, Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel)) }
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
private fun Keep(state: ScanUiState, model: ScanViewModel) {
    val context = LocalContext.current
    val template = stringResource(R.string.scan_name)
    // Two launchers, because the type of the file is fixed when each one is made.
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ScanFormat.PDF.mime)) {
        model.save(it, ScanFormat.PDF)
    }
    val saveJpeg = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ScanFormat.JPEG.mime)) {
        model.save(it, ScanFormat.JPEG)
    }
    fun name() = template.format(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss")))

    Section(stringResource(if (state.pages.size > 1) R.string.scan_keep_pages else R.string.scan_keep)) {
        Choices(listOf(ScanFormat.PDF to "PDF", ScanFormat.JPEG to "JPEG"), state.format, model::setFormat)
        if (state.pages.size > 1) {
            Hint(stringResource(if (state.format == ScanFormat.PDF) R.string.scan_pdf_hint else R.string.scan_jpeg_hint))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                { (if (state.format == ScanFormat.PDF) savePdf else saveJpeg).launch("${name()}.${state.format.extension}") },
                Modifier.weight(1f).heightIn(min = 56.dp),
            ) { Text(stringResource(R.string.scan_save)) }
            OutlinedButton({ model.share(name(), context::startActivity) }, Modifier.weight(1f).heightIn(min = 56.dp)) {
                Text(stringResource(R.string.scan_share))
            }
        }
        if (state.saved) Text(stringResource(R.string.scan_saved), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (state.exportFailed) Text(stringResource(R.string.scan_export_failed), color = MaterialTheme.colorScheme.error)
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
