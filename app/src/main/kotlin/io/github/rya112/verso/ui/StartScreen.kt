package io.github.rya112.verso.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.rya112.verso.MainViewModel
import io.github.rya112.verso.R
import io.github.rya112.verso.UiState
import io.github.rya112.verso.printer.PrinterTarget

@Composable
fun StartScreen(state: UiState, model: MainViewModel, pickPdf: () -> Unit, pickImages: () -> Unit) {
    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.start_title), style = MaterialTheme.typography.headlineMedium)
            Hint(stringResource(R.string.start_hint))
            Spacer(Modifier.heightIn(min = 12.dp))
            Button(pickPdf, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !state.loading) {
                Text(stringResource(R.string.pick_pdf))
            }
            OutlinedButton(pickImages, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !state.loading) {
                Text(stringResource(R.string.pick_images))
            }
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.loadFailed) {
                Text(stringResource(R.string.load_failed), color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.heightIn(min = 12.dp))
            PrinterCard(state.printer) { model.showPrinter(true) }
        }
    }
}

@Composable
fun PrinterCard(printer: PrinterTarget?, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(printerName(printer), style = MaterialTheme.typography.titleMedium)
            Hint(stringResource(if (printer == null) R.string.printer_choose_hint else R.string.printer_change_hint))
        }
    }
}

@Composable
fun printerName(printer: PrinterTarget?): String = when (printer) {
    null -> stringResource(R.string.printer_none)
    PrinterTarget.Usb -> stringResource(R.string.printer_usb)
    is PrinterTarget.Wifi -> printer.serviceName ?: stringResource(R.string.printer_wifi, printer.address)
}
