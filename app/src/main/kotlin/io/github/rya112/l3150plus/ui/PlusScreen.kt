package io.github.rya112.l3150plus.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.rya112.l3150plus.MainViewModel
import io.github.rya112.l3150plus.ScanViewModel
import io.github.rya112.l3150plus.printer.PrintState

/** Chooses what to show. An open print job always comes first. */
@Composable
fun PlusScreen(model: MainViewModel, scanModel: ScanViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val printing by model.printState.collectAsStateWithLifecycle()
    val scan by scanModel.state.collectAsStateWithLifecycle()
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { model.open(listOfNotNull(it)) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { model.open(it) }
    val pickPdf = { pdfPicker.launch(arrayOf("application/pdf")) }
    val pickImages = { imagePicker.launch(arrayOf("image/*")) }
    val interrupted = state.interrupted

    val openLog = if (state.developer) ({ model.showLog(true) }) else null
    CompositionLocalProvider(LocalOpenLog provides openLog) {
        when {
            // Covers everything, since it matters most while something prints.
            state.showLog -> LogScreen(model)
            // Help may cover a job that stopped, but never one that is printing.
            state.showHelp && printing !is PrintState.Printing -> HelpScreen(state, model)
            printing !is PrintState.Idle -> ProgressScreen(printing, model)
            interrupted != null -> InterruptedScreen(interrupted, state.restoring, model)
            scan.open -> ScanScreen(scan, scanModel) { model.showHelp(true) }
            state.showPrinter -> PrinterScreen(state, model)
            state.documentName == null -> StartScreen(state, model, pickPdf, pickImages, scanModel::open)
            else -> SetupScreen(state, model)
        }
    }
}
