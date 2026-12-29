package io.github.rya112.l3150plus.ui

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.rya112.l3150plus.MainViewModel
import io.github.rya112.l3150plus.R
import io.github.rya112.l3150plus.UiState
import io.github.rya112.l3150plus.printer.PrinterTarget
import io.github.rya112.l3150plus.printer.Readiness
import io.github.rya112.l3150plus.printer.UsbStatus

@Composable
fun StartScreen(state: UiState, model: MainViewModel, pickPdf: () -> Unit, pickImages: () -> Unit, scan: () -> Unit) {
    val printer = state.printer
    if (printer is PrinterTarget.Wifi) {
        val lifecycle = LocalLifecycleOwner.current
        LaunchedEffect(printer, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watchPrinter(printer) }
        }
    }
    val actions: @Composable ColumnScope.() -> Unit = {
        Action(R.drawable.ic_document, R.string.print_pdf, R.string.print_pdf_hint, !state.loading, pickPdf)
        Action(R.drawable.ic_image, R.string.print_photos, R.string.print_photos_hint, !state.loading, pickImages)
        Action(R.drawable.ic_scan, R.string.scan, R.string.scan_action_hint, !state.loading, scan)
        Action(R.drawable.ic_help, R.string.solve_problem, R.string.solve_problem_hint, enabled = true) { model.showHelp(true) }
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.loadFailed) Text(stringResource(R.string.load_failed), color = MaterialTheme.colorScheme.error)
        Box(Modifier.padding(top = 12.dp)) { Hint(stringResource(R.string.start_hint)) }
    }
    Scaffold(bottomBar = { VersionFooter(state.developer) { model.setDeveloper(true) } }) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { PrinterHeader(state) { model.showPrinter(true) } }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), content = actions)
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                    PrinterHeader(state) { model.showPrinter(true) }
                    actions()
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.PrinterHeader(state: UiState, onChange: () -> Unit) {
    val printer = state.printer
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            printerState(state), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onChange) {
            Text(stringResource(if (printer == null) R.string.printer_choose else R.string.printer_change), style = MaterialTheme.typography.titleMedium)
        }
    }
    Text(
        if (printer == null) stringResource(R.string.app_name) else printerName(printer),
        style = MaterialTheme.typography.headlineLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    PrinterDrawing(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 20.dp).size(width = 230.dp, height = 160.dp))
}

@Composable
private fun printerState(state: UiState): String = stringResource(
    when (state.printer) {
        null -> R.string.printer_choose_hint
        PrinterTarget.Usb -> if (state.usbStatus == UsbStatus.READY) R.string.state_usb else R.string.state_no_usb
        is PrinterTarget.Wifi -> when (state.readiness) {
            Readiness.CHECKING -> R.string.state_checking
            Readiness.READY -> R.string.state_ready
            Readiness.BUSY -> R.string.state_busy
            Readiness.OUT_OF_PAPER -> R.string.no_paper_title
            Readiness.NEEDS_ATTENTION -> R.string.state_attention
            Readiness.SILENT -> R.string.state_silent
        }
    },
)

@Composable
private fun Action(icon: Int, title: Int, detail: Int, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    HorizontalDivider(color = colors.outlineVariant)
    Row(
        Modifier.fillMaxWidth().clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = 76.dp).padding(vertical = 10.dp)
            .alpha(if (enabled) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(48.dp).background(colors.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, tint = colors.onPrimaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Hint(stringResource(detail))
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.onSurfaceVariant)
    }
}

/** Only decoration: the text above it says the same. */
@Composable
private fun PrinterDrawing(modifier: Modifier) {
    val body = MaterialTheme.colorScheme.primaryContainer
    val dark = Color(0xFF0B2A30)
    val line = Color(0xFFA9B7B6)
    Canvas(modifier) {
        val u = minOf(size.width / 260f, size.height / 182f)
        fun at(x: Int, y: Int) = Offset(x * u, y * u)
        fun box(color: Color, x: Int, y: Int, width: Int, height: Int, corner: Int = 0) =
            drawRoundRect(color, at(x, y), Size(width * u, height * u), CornerRadius(corner * u))
        box(Color.White, 60, 0, 140, 76)
        listOf(90, 104, 70).forEachIndexed { i, width -> box(line, 78, 16 + i * 12, width, 5) }
        box(body, 14, 54, 232, 84, 14)
        box(Color(0xFF2A6A76), 14, 54, 232, 20, 10)
        box(dark, 178, 88, 50, 34, 5)
        listOf(Color(0xFFE2E9E8), Color(0xFF4FC3E0), Color(0xFFE06C9F), Color(0xFFF2D45C)).forEachIndexed { i, ink ->
            box(ink, 185 + i * 10, 102, 7, 14)
        }
        box(dark, 48, 112, 116, 12, 4)
        val sheet = Path().apply {
            listOf(at(54, 120), at(158, 120), at(168, 178), at(44, 178)).forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
            close()
        }
        drawPath(sheet, Color.White)
        box(line, 66, 136, 70, 5)
        box(line, 64, 150, 84, 5)
    }
}

@Composable
private fun VersionFooter(developer: Boolean, onDeveloper: () -> Unit) {
    val context = LocalContext.current
    val openLog = LocalOpenLog.current
    val taps = remember { TapCounter() }
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    // Not a button, so that screen readers do not announce a hidden action.
    val tappable = if (developer) Modifier else Modifier.pointerInput(Unit) {
        detectTapGestures {
            if (taps.tap(SystemClock.elapsedRealtime())) {
                onDeveloper()
                Toast.makeText(context, R.string.developer_mode_on, Toast.LENGTH_LONG).show()
            }
        }
    }
    Column(Modifier.fillMaxWidth().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (openLog != null) TextButton(openLog) { Text(stringResource(R.string.log_title)) }
        Box(tappable.padding(horizontal = 24.dp, vertical = 12.dp)) { Hint(stringResource(R.string.version, version)) }
    }
}

@Composable
fun printerName(printer: PrinterTarget?): String = when (printer) {
    null -> stringResource(R.string.printer_none)
    PrinterTarget.Usb -> stringResource(R.string.printer_usb)
    is PrinterTarget.Wifi -> printer.serviceName ?: stringResource(R.string.printer_wifi, printer.address)
}
