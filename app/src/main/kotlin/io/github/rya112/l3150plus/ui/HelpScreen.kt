package io.github.rya112.l3150plus.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.rya112.l3150plus.MainViewModel
import io.github.rya112.l3150plus.MaintenanceStage
import io.github.rya112.l3150plus.R
import io.github.rya112.l3150plus.UiState
import io.github.rya112.l3150plus.core.MaintenanceTask
import io.github.rya112.l3150plus.core.WifiVerdict
import io.github.rya112.l3150plus.printer.PrintState
import io.github.rya112.l3150plus.printer.UsbStatus
import io.github.rya112.l3150plus.printer.WifiReport

/** Checks the connection, says what is wrong and walks through the fix. */
@Composable
fun HelpScreen(state: UiState, model: MainViewModel) {
    var guide by rememberSaveable { mutableStateOf<Guide?>(null) }
    var askWps by rememberSaveable { mutableStateOf(false) }
    var showCodes by rememberSaveable { mutableStateOf(false) }
    when {
        guide != null -> GuideScreen(guide!!, state, model, onOpen = { guide = it }) { guide = null }
        showCodes -> CodesScreen { showCodes = false }
        askWps -> WpsQuestion(onBack = { askWps = false }) { askWps = false; guide = it }
        else -> HelpHome(state, model, onNewPassword = { askWps = true }, onCodes = { showCodes = true }) { guide = it }
    }
}

@Composable
private fun HelpHome(state: UiState, model: MainViewModel, onNewPassword: () -> Unit, onCodes: () -> Unit, open: (Guide) -> Unit) {
    Page(stringResource(R.string.help), onBack = { model.showHelp(false) }) {
        CheckSection(state, model, onNewPassword, open)
        Topics(R.string.help_connection) {
            Topic(R.string.topic_password, onClick = onNewPassword)
            Topic(R.string.topic_codes, onClick = onCodes)
            Topics(open, Guide.DROPS, Guide.USB)
        }
        Topics(R.string.help_result) { Topics(open, Guide.NOZZLES, Guide.ALIGNMENT, Guide.TWO_SIDED, Guide.CLEANING) }
        Topics(R.string.help_other) { Topics(open, Guide.INK, Guide.DIRECT, Guide.RESET) }
    }
}

@Composable
private fun CheckSection(state: UiState, model: MainViewModel, onNewPassword: () -> Unit, open: (Guide) -> Unit) {
    Section(stringResource(R.string.check_title)) {
        val report = state.wifiReport
        when {
            state.checking -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Hint(stringResource(R.string.checking))
            }
            report != null -> Result(report, state, model, onNewPassword, open)
            else -> Hint(stringResource(R.string.check_hint))
        }
        if (!state.checking) {
            val label = stringResource(if (report == null) R.string.check_start else R.string.check_again)
            if (report == null) MainButton(label, model::checkWifi) else OutlinedButton(model::checkWifi) { Text(label) }
        }
    }
}

@Composable
private fun Result(report: WifiReport, state: UiState, model: MainViewModel, onNewPassword: () -> Unit, open: (Guide) -> Unit) {
    val findings = report.findings
    Finding(findings.phoneOnWifi, stringResource(R.string.finding_phone))
    Finding(findings.announced, stringResource(R.string.finding_announced))
    Finding(findings.savedAnswers || findings.announcedAnswers, stringResource(R.string.finding_answers))
    Finding(state.usbStatus == UsbStatus.READY, stringResource(R.string.finding_usb))
    Text(
        stringResource(
            when (report.verdict) {
                WifiVerdict.OK, WifiVerdict.FOUND_ELSEWHERE -> R.string.verdict_ok
                WifiVerdict.PHONE_OFF_WIFI -> R.string.verdict_phone
                WifiVerdict.NOT_ANSWERING -> R.string.verdict_not_answering
                WifiVerdict.NOT_ON_NETWORK -> R.string.verdict_not_on_network
            },
        ),
        style = MaterialTheme.typography.bodyLarge,
    )
    when (report.verdict) {
        WifiVerdict.OK, WifiVerdict.FOUND_ELSEWHERE -> report.printer?.let { printer ->
            if (state.printer == printer) Hint(stringResource(R.string.already_in_use, printer.address))
            else MainButton(stringResource(R.string.use_wifi_printer)) { model.savePrinter(printer) }
        }
        WifiVerdict.PHONE_OFF_WIFI -> WifiSettingsButton()
        WifiVerdict.NOT_ANSWERING -> MainButton(stringResource(R.string.guide_drops)) { open(Guide.DROPS) }
        WifiVerdict.NOT_ON_NETWORK -> {
            MainButton(stringResource(R.string.topic_password), onNewPassword)
            OutlinedButton({ open(Guide.DROPS) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.nothing_changed)) }
        }
    }
}

@Composable
private fun Finding(good: Boolean, text: String) {
    val colors = MaterialTheme.colorScheme
    val answer = stringResource(if (good) R.string.yes else R.string.no)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(
            answer, style = MaterialTheme.typography.titleSmall,
            color = if (good) colors.primary else colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun Topics(title: Int, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) {
            Text(
                stringResource(title), Modifier.padding(bottom = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
            )
            content()
        }
    }
}

@Composable
private fun Topics(open: (Guide) -> Unit, vararg guides: Guide) = guides.forEach { guide -> Topic(guide.title, guide.summary) { open(guide) } }

@Composable
private fun Topic(title: Int, summary: Int? = null, onClick: () -> Unit) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            if (summary != null) Hint(stringResource(summary))
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WpsQuestion(onBack: () -> Unit, open: (Guide) -> Unit) {
    Page(stringResource(R.string.topic_password), onBack) {
        Text(stringResource(R.string.wps_question), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.wps_question_text), style = MaterialTheme.typography.bodyLarge)
        MainButton(stringResource(R.string.wps_yes)) { open(Guide.WPS) }
        OutlinedButton({ open(Guide.NO_WPS) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.wps_no)) }
    }
}

/** The printer explains a failed connection with a code on its own report. */
@Composable
private fun CodesScreen(onBack: () -> Unit) {
    var code by rememberSaveable { mutableStateOf<ReportCode?>(null) }
    Page(stringResource(R.string.topic_codes), onBack) {
        Text(stringResource(R.string.codes_text), style = MaterialTheme.typography.titleLarge)
        PanelDrawing(setOf(PanelPart.STATUS))
        Text(stringResource(R.string.codes_question), style = MaterialTheme.typography.bodyLarge)
        Choices(ReportCode.entries.map { it to it.label }, code) { code = it }
        code?.let {
            Section(it.label) { Text(stringResource(it.advice), style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

@Composable
private fun GuideScreen(guide: Guide, state: UiState, model: MainViewModel, onOpen: (Guide) -> Unit, onClose: () -> Unit) {
    var index by rememberSaveable(guide) { mutableIntStateOf(0) }
    val step = guide.steps[index]
    val last = index == guide.steps.lastIndex
    DisposableEffect(guide, index) { onDispose { model.forgetMaintenance() } }
    val back: () -> Unit = { if (index > 0) index -= 1 else onClose() }
    Page(stringResource(guide.title), back) {
        LinearProgressIndicator(progress = { (index + 1f) / guide.steps.size }, Modifier.fillMaxWidth())
        Text(stringResource(R.string.step_of, index + 1, guide.steps.size), style = MaterialTheme.typography.labelLarge)
        Text(stringResource(step.text), style = MaterialTheme.typography.titleLarge)
        if (step.parts.isNotEmpty()) PanelDrawing(step.parts)
        when (step.action) {
            StepAction.WIFI_SETTINGS -> WifiSettingsButton()
            StepAction.USB_DETAILS -> {
                val report = remember { model.usbReport() }
                SelectionContainer {
                    Text(report, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
            StepAction.NOZZLE_CHECK -> MaintenanceAction(MaintenanceTask.NOZZLE_CHECK, state, model)
            StepAction.HEAD_CLEANING -> MaintenanceAction(MaintenanceTask.HEAD_CLEANING, state, model)
            StepAction.NOZZLE_PATTERN -> NozzlePatterns()
            null -> Unit
        }
        when {
            !last -> MainButton(stringResource(R.string.next_step)) { index++ }
            guide == Guide.RESET -> MainButton(stringResource(R.string.guide_wps)) { onOpen(Guide.WPS) }
            guide == Guide.TWO_SIDED -> MainButton(stringResource(R.string.flip_setup)) {
                onClose()
                model.showHelp(false)
                model.showPrinter(true)
            }
            guide == Guide.NOZZLES -> {
                MainButton(stringResource(R.string.pattern_gaps)) { onOpen(Guide.CLEANING) }
                OutlinedButton(onClose, Modifier.fillMaxWidth()) { Text(stringResource(R.string.pattern_complete)) }
            }
            guide.checksWifi -> MainButton(stringResource(R.string.check_start)) {
                onClose()
                model.checkWifi()
            }
            else -> MainButton(stringResource(R.string.done), onClose)
        }
        if (!last && (guide == Guide.NO_WPS || guide == Guide.DROPS)) {
            TextButton({ onClose(); model.checkWifi() }, Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(R.string.solved_check))
            }
        }
        if (guide == Guide.WPS && last) {
            TextButton({ onOpen(Guide.NO_WPS) }, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.wps_failed)) }
        }
    }
}

@Composable
private fun WifiSettingsButton() {
    val context = LocalContext.current
    OutlinedButton(
        onClick = {
            try {
                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                // A few devices have no such screen. The text already says what to do.
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.open_wifi_settings)) }
}

/** The part of the control panel that matters here, with what the step mentions filled in. */
@Composable
private fun PanelDrawing(parts: Set<PanelPart>) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Part(R.string.panel_power, PanelPart.POWER in parts, Modifier.weight(1f))
                Part(R.string.panel_wifi, PanelPart.WIFI in parts, Modifier.weight(1f))
                Part(R.string.panel_status, PanelPart.STATUS in parts, Modifier.weight(1f))
                Part(R.string.panel_stop, PanelPart.STOP in parts, Modifier.weight(1f))
            }
            if (PanelPart.WIFI_LIGHT in parts || PanelPart.DIRECT_LIGHT in parts) {
                Row(Modifier.fillMaxWidth()) {
                    Part(R.string.light_wifi, PanelPart.WIFI_LIGHT in parts, Modifier.weight(1f), light = true)
                    Part(R.string.light_direct, PanelPart.DIRECT_LIGHT in parts, Modifier.weight(1f), light = true)
                }
            }
        }
    }
}

/** Starts [task] at most once per visit to the step, unless nothing reached the printer. */
@Composable
private fun MaintenanceAction(task: MaintenanceTask, state: UiState, model: MainViewModel) {
    val printing by model.printState.collectAsStateWithLifecycle()
    var asking by rememberSaveable { mutableStateOf(false) }
    val cleaning = task == MaintenanceTask.HEAD_CLEANING
    val label = stringResource(if (cleaning) R.string.clean_now else R.string.check_nozzles_now)
    val stage = state.maintenance?.takeIf { it.task == task }?.stage
    when {
        state.printer == null -> Hint(stringResource(R.string.maintenance_no_printer))
        printing !is PrintState.Idle || state.interrupted != null -> Hint(stringResource(R.string.maintenance_open_job))
        stage == MaintenanceStage.SENDING -> LinearProgressIndicator(Modifier.fillMaxWidth())
        stage == MaintenanceStage.SENT ->
            Text(stringResource(if (cleaning) R.string.clean_sent else R.string.check_nozzles_sent), style = MaterialTheme.typography.bodyLarge)
        stage == MaintenanceStage.UNKNOWN ->
            Text(stringResource(R.string.maintenance_unknown), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
        else -> {
            if (stage == MaintenanceStage.NOT_SENT) {
                Text(stringResource(R.string.maintenance_not_sent), color = MaterialTheme.colorScheme.error)
            }
            OutlinedButton(
                { if (cleaning) asking = true else model.startMaintenance(task) },
                Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text(label) }
        }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.clean_question)) },
            text = { Text(stringResource(R.string.clean_warning)) },
            confirmButton = { TextButton({ asking = false; model.startMaintenance(task) }) { Text(label) } },
            dismissButton = { TextButton({ asking = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** A complete nozzle check next to one with gaps. A sketch, not a copy of the printed pattern. */
@Composable
private fun NozzlePatterns() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        NozzlePattern(R.string.pattern_good, emptySet(), Modifier.weight(1f))
        NozzlePattern(R.string.pattern_bad, setOf(3, 4, 9, 14, 15, 21), Modifier.weight(1f))
    }
}

@Composable
private fun NozzlePattern(label: Int, missing: Set<Int>, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // White in both themes, as the paper is.
        Canvas(Modifier.fillMaxWidth().aspectRatio(1.2f).background(Color.White, MaterialTheme.shapes.medium).padding(12.dp)) {
            val columns = 4
            val rows = 6
            val cell = Size(size.width / columns, size.height / rows)
            repeat(columns * rows) { i ->
                if (i in missing) return@repeat
                val left = (i % columns) * cell.width
                val top = (i / columns) * cell.height
                drawLine(
                    Color(0xFF1D2B2A), Offset(left, top + cell.height * 0.2f),
                    Offset(left + cell.width, top + cell.height * 0.8f), strokeWidth = 2.dp.toPx(),
                )
            }
        }
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Part(label: Int, active: Boolean, modifier: Modifier, light: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val fill = when {
        !active -> Color.Transparent
        light -> Color(0xFF2E9E5B)
        else -> colors.primary
    }
    Column(
        modifier.semantics(mergeDescendants = true) { selected = active },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(if (light) 18.dp else 44.dp).background(fill, CircleShape).border(2.dp, if (active) fill else colors.outline, CircleShape))
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Page(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(PaddingValues(16.dp)),
            verticalArrangement = Arrangement.spacedBy(16.dp), content = content,
        )
    }
}
