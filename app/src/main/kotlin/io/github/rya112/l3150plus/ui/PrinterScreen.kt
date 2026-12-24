package io.github.rya112.l3150plus.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.rya112.l3150plus.MainViewModel
import io.github.rya112.l3150plus.R
import io.github.rya112.l3150plus.UiState
import io.github.rya112.l3150plus.printer.PrinterTarget
import io.github.rya112.l3150plus.printer.UsbStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrinterScreen(state: UiState, model: MainViewModel) {
    BackHandler { model.showPrinter(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.printer)) },
                navigationIcon = {
                    IconButton(onClick = { model.showPrinter(false) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ConnectionSection(state, model)
            OutlinedButton({ model.showHelp(true) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.solve_problem)) }
            AddressSection(model)
            FlipSection(state, model)
        }
    }
}

@Composable
private fun ConnectionSection(state: UiState, model: MainViewModel) {
    Section(stringResource(R.string.connection)) {
        val saved = state.printer
        val wifi = state.found + listOfNotNull(
            (saved as? PrinterTarget.Wifi)?.takeIf { s -> state.found.none { it.address == s.address } },
        )
        wifi.forEach { printer ->
            val isSelected = (saved as? PrinterTarget.Wifi)?.address == printer.address
            Option(printerName(printer), printer.address, isSelected) { model.savePrinter(printer) }
        }
        val usbDetail = when (state.usbStatus) {
            UsbStatus.READY -> R.string.usb_connected
            UsbStatus.NOTHING -> R.string.usb_nothing
            UsbStatus.NOT_A_PRINTER -> R.string.usb_not_a_printer
            UsbStatus.UNSUPPORTED -> R.string.usb_unsupported
        }
        Option(stringResource(R.string.printer_usb), stringResource(usbDetail), saved == PrinterTarget.Usb) {
            model.savePrinter(PrinterTarget.Usb)
        }
        if (state.searching) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            if (state.found.isEmpty()) Hint(stringResource(R.string.none_found))
            OutlinedButton(onClick = model::searchPrinters) { Text(stringResource(R.string.search_again)) }
        }
        UsbDetails(state, model)
    }
}

/** What Android sees on the port, so that a report can be sent without a computer. */
@Composable
private fun UsbDetails(state: UiState, model: MainViewModel) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) {
        Text(stringResource(if (open) R.string.usb_details_hide else R.string.usb_details_show))
    }
    if (open) {
        val report = remember(state.usbStatus, state.searching) { model.usbReport() }
        SelectionContainer {
            Text(report, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun Option(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Hint(detail)
        }
    }
}

@Composable
private fun AddressSection(model: MainViewModel) {
    var address by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }
    Section(stringResource(R.string.manual_address)) {
        OutlinedTextField(
            // Some numeric keyboards only have a comma.
            address, { address = it.replace(',', '.'); invalid = false }, Modifier.fillMaxWidth(), singleLine = true, isError = invalid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text(stringResource(R.string.ip_address)) },
            placeholder = { Text("192.168.0.50") },
            supportingText = { Text(stringResource(if (invalid) R.string.ip_invalid else R.string.ip_hint)) },
        )
        OutlinedButton(onClick = { invalid = !model.saveAddress(address) }, enabled = address.isNotBlank()) {
            Text(stringResource(R.string.use_address))
        }
    }
}

@Composable
private fun FlipSection(state: UiState, model: MainViewModel) {
    val flip = state.flip
    Section(stringResource(R.string.flip_setup)) {
        Hint(stringResource(R.string.flip_setup_hint))
        OutlinedButton(onClick = model::printFlipTest, enabled = state.printer != null) {
            Text(stringResource(R.string.flip_test_print))
        }
        Toggle(stringResource(R.string.flip_wrong_order), stringResource(R.string.flip_wrong_order_hint), flip.reverseOrder) {
            model.setFlip(flip.copy(reverseOrder = it))
        }
        Toggle(stringResource(R.string.flip_upside_down), stringResource(R.string.flip_upside_down_hint), flip.rotateBack) {
            model.setFlip(flip.copy(rotateBack = it))
        }
    }
}
