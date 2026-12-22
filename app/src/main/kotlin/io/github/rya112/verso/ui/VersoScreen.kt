package io.github.rya112.verso.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.rya112.verso.MainViewModel
import io.github.rya112.verso.printer.PrintState

/** Chooses what to show. An open print job always comes first. */
@Composable
fun VersoScreen(model: MainViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val printing by model.printState.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { model.open(it) }
    val pickPdf = { picker.launch(arrayOf("application/pdf")) }
    val pickImages = { picker.launch(arrayOf("image/*")) }

    when {
        printing !is PrintState.Idle -> ProgressScreen(printing, model)
        state.showPrinter -> PrinterScreen(state, model)
        state.documentName == null -> StartScreen(state, model, pickPdf, pickImages)
        else -> SetupScreen(state, model)
    }
}
