package io.github.rya112.verso.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.rya112.verso.MainViewModel
import io.github.rya112.verso.R
import io.github.rya112.verso.core.Pass
import io.github.rya112.verso.printer.PrintState
import io.github.rya112.verso.printer.Problem

@Composable
fun ProgressScreen(state: PrintState, model: MainViewModel) {
    // Leaving would hide a job that still needs an answer, so back does nothing here.
    BackHandler {}
    AskForNotifications()
    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (state) {
                is PrintState.Printing -> Printing(state, model)
                is PrintState.WaitingForPaper -> WaitingForPaper(state, model)
                is PrintState.Stopped -> Stopped(state, model)
                PrintState.Finished -> {
                    Title(stringResource(R.string.finished_title))
                    Hint(stringResource(R.string.finished_hint))
                    MainButton(stringResource(R.string.done), model::dismiss)
                }
                PrintState.Idle -> Unit
            }
        }
    }
}

@Composable
private fun AskForNotifications() {
    if (Build.VERSION.SDK_INT < 33) return
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
}

@Composable
private fun ColumnScope.Printing(state: PrintState.Printing, model: MainViewModel) {
    val total = state.pass.sides.size
    BatchLabel(state.pass)
    Title(stringResource(if (state.pass.isBackPass) R.string.printing_backs else R.string.printing_fronts))
    if (state.connecting) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Hint(stringResource(R.string.connecting))
    } else {
        LinearProgressIndicator(progress = { state.sent.toFloat() / total }, Modifier.fillMaxWidth())
        Text(stringResource(R.string.progress_sent, state.sent, total))
        Hint(stringResource(R.string.progress_hint))
    }
    TextButton(model::cancel, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.cancel)) }
}

/** The paper instructions only appear after the user confirms that every sheet came out. */
@Composable
private fun ColumnScope.WaitingForPaper(state: PrintState.WaitingForPaper, model: MainViewModel) {
    var allOut by remember(state) { mutableStateOf(false) }
    when {
        !allOut -> SheetsComingOut(state.printed, model) { allOut = true }
        state.next.isBackPass -> Flip(state.next, model)
        else -> Reload(state.next, model)
    }
}

@Composable
private fun ColumnScope.SheetsComingOut(printed: Pass, model: MainViewModel, onAllOut: () -> Unit) {
    val count = printed.sides.size
    BatchLabel(printed)
    Title(pluralStringResource(R.plurals.wait_title, count, count))
    LinearProgressIndicator(Modifier.fillMaxWidth())
    Text(stringResource(R.string.wait_text), style = MaterialTheme.typography.bodyLarge)
    val lastPages = printed.sides.last().slots.filterNotNull().map { it + 1 }
    if (lastPages.isNotEmpty()) {
        Text(
            pluralStringResource(R.plurals.wait_last_pages, lastPages.size, lastPages.joinToString()),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
    MainButton(pluralStringResource(R.plurals.wait_done, count, count), onAllOut)
    TextButton(model::dismiss, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.stop_here)) }
}

@Composable
private fun ColumnScope.Flip(next: Pass, model: MainViewModel) {
    BatchLabel(next)
    Title(stringResource(R.string.flip_title))
    TurningSheet(Modifier.align(Alignment.CenterHorizontally))
    listOf(R.string.flip_step_2, R.string.flip_step_3, R.string.flip_step_4)
        .forEachIndexed { i, step -> Text("${i + 1}. ${stringResource(step)}", style = MaterialTheme.typography.bodyLarge) }
    MainButton(stringResource(R.string.flip_continue), model::continueJob)
    TextButton(model::dismiss, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.stop_here)) }
}

@Composable
private fun ColumnScope.Reload(next: Pass, model: MainViewModel) {
    BatchLabel(next)
    Title(stringResource(R.string.reload_title))
    Text(stringResource(R.string.reload_text, next.sides.size), style = MaterialTheme.typography.bodyLarge)
    MainButton(stringResource(R.string.reload_continue), model::continueJob)
    TextButton(model::dismiss, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.stop_here)) }
}

@Composable
private fun ColumnScope.Stopped(state: PrintState.Stopped, model: MainViewModel) {
    // The printer buffers data, so what was sent is only a starting point for the answer.
    var good by remember(state) { mutableIntStateOf(maxOf(0, state.sent - 1)) }
    BatchLabel(state.pass)
    Title(stringResource(R.string.stopped_title))
    Text(
        stringResource(
            when (state.problem) {
                Problem.CANCELLED -> R.string.problem_cancelled
                Problem.UNREACHABLE -> R.string.problem_unreachable
                Problem.INTERRUPTED -> R.string.problem_interrupted
                Problem.NOT_LOCAL -> R.string.ip_invalid
                Problem.USB_MISSING -> R.string.problem_usb_missing
                Problem.USB_DENIED -> R.string.problem_usb_denied
                Problem.DOCUMENT -> R.string.problem_document
            },
        ),
        style = MaterialTheme.typography.bodyLarge,
    )
    val mayHavePrinted = state.sent > 0 || state.problem == Problem.INTERRUPTED || state.problem == Problem.CANCELLED
    if (mayHavePrinted) {
        Hint(stringResource(R.string.resume_hint))
        Stepper(stringResource(R.string.good_sheets), good, 0..state.pass.sides.size) { good = it }
    }
    MainButton(stringResource(R.string.resume)) { model.resume(good) }
    TextButton(model::dismiss, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.stop_here)) }
}

@Composable
private fun BatchLabel(pass: Pass) {
    if (pass.batchCount > 1) {
        Text(
            stringResource(R.string.batch_of, pass.batch, pass.batchCount),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.headlineMedium)

@Composable
private fun MainButton(text: String, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(text) }

/** A sheet turning like the page of a book: printed face, then blank face, top edge still up. */
@Composable
private fun TurningSheet(modifier: Modifier = Modifier) {
    val angle by rememberInfiniteTransition(label = "sheet").animateFloat(
        initialValue = 0f,
        targetValue = 180f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 3_200
                0f at 700
                180f at 1_900
                180f at 3_200
            },
            RepeatMode.Restart,
        ),
        label = "angle",
    )
    val showsBack = angle > 90f
    Box(
        modifier.size(116.dp, 164.dp)
            .graphicsLayer {
                rotationY = -angle
                cameraDistance = 14 * density
            }
            .background(Color.White).border(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp).heightIn(min = 6.dp)
                .background(MaterialTheme.colorScheme.primary),
        )
        if (!showsBack) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 36.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(7) { Box(Modifier.fillMaxWidth().heightIn(min = 4.dp).background(Color(0xFFB9C4C3))) }
            }
        }
    }
}
