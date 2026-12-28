package io.github.rya112.l3150plus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.rya112.l3150plus.MainViewModel
import io.github.rya112.l3150plus.R
import io.github.rya112.l3150plus.UiState
import io.github.rya112.l3150plus.printer.PrinterTarget

@Composable
fun StartScreen(state: UiState, model: MainViewModel, pickPdf: () -> Unit, pickImages: () -> Unit) {
    Scaffold(bottomBar = { VersionFooter() }) { padding ->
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
            TextButton({ model.showHelp(true) }, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.solve_problem)) }
        }
    }
}

@Composable
private fun VersionFooter() {
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), contentAlignment = Alignment.Center) {
        Hint(stringResource(R.string.version, version))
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
