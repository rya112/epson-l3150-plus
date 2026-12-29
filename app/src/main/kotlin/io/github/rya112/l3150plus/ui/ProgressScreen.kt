package io.github.rya112.l3150plus.ui

import android.Manifest
import android.content.res.Configuration
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.rya112.l3150plus.MainViewModel
import io.github.rya112.l3150plus.R
import io.github.rya112.l3150plus.core.Pass
import io.github.rya112.l3150plus.printer.JobRequest
import io.github.rya112.l3150plus.printer.Output
import io.github.rya112.l3150plus.printer.PrintState
import io.github.rya112.l3150plus.printer.Problem
import kotlinx.coroutines.delay

@Composable
fun ProgressScreen(state: PrintState, model: MainViewModel) {
    // Leaving would hide a job that still needs an answer, so back does nothing here.
    BackHandler {}
    AskForNotifications()
    val job = model.currentJob ?: return
    when (state) {
        is PrintState.Printing -> Printing(state, job, model)
        is PrintState.WaitingForPaper -> WaitingForPaper(state, job, model)
        is PrintState.Stopped -> Stopped(state, job, model)
        is PrintState.Finished -> Finished(state, job, model)
        PrintState.Idle -> Unit
    }
}

@Composable
private fun AskForNotifications() {
    if (Build.VERSION.SDK_INT < 33) return
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
}

/** Title on top, scrolling content in the middle, actions always in reach at the bottom. */
@Composable
private fun Frame(
    pass: Pass,
    title: String,
    text: String,
    actions: @Composable ColumnScope.() -> Unit,
    stages: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val openLog = LocalOpenLog.current
    // A phone on its side has no room for them outside the part that scrolls.
    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Column(Modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (stages != null && !wide) Box(Modifier.padding(bottom = 12.dp)) { stages() }
                if (pass.batchCount > 1) {
                    Text(
                        stringResource(R.string.batch_of, pass.batch, pass.batchCount),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(title, style = MaterialTheme.typography.headlineMedium)
                Hint(text)
            }
        }
        Surface(Modifier.weight(1f), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(
                Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
            ) {
                LazyColumn(
                    Modifier.weight(1f), contentPadding = PaddingValues(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (stages != null && wide) item { stages() }
                    content()
                    if (openLog != null) item { TextButton(openLog) { Text(stringResource(R.string.log_title)) } }
                }
                Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp), content = actions)
            }
        }
    }
}

@Composable
private fun ColumnScope.SecondaryButton(text: Int, onClick: () -> Unit) =
    TextButton(onClick, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(text)) }

@Composable
fun MainButton(text: String, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }

/** The three stages of a two-sided batch. Null for a one-sided one. */
private fun stagesOf(job: JobRequest, pass: Pass): (@Composable () -> Unit)? {
    if (job.passes.none { it.batch == pass.batch && it.isBackPass }) return null
    return { Stages(pass) }
}

@Composable
private fun Stages(pass: Pass) {
    Steps(
        listOf(stringResource(R.string.step_fronts), stringResource(R.string.step_turn), stringResource(R.string.step_backs)),
        current = if (pass.isBackPass) 2 else 0,
    )
}

@Composable
private fun Printing(state: PrintState.Printing, job: JobRequest, model: MainViewModel) {
    val total = state.pass.sides.size
    val trouble = troubleTitle(state.output)
    // The status only says that the printer is busy, not whether this job goes on.
    var slow by remember(state.pass, state.sent) { mutableStateOf(false) }
    LaunchedEffect(state.pass, state.sent) {
        delay(SLOW_SIDE_MS)
        slow = true
    }
    Frame(
        state.pass,
        title = stringResource(if (state.cancelling) R.string.cancelling_title else trouble ?: if (state.pass.isBackPass) R.string.printing_backs else R.string.printing_fronts),
        text = when {
            state.cancelling -> stringResource(R.string.cancelling_text)
            trouble != null -> troubleText(state.output, state.pass)
            state.output == Output.BUSY -> stringResource(R.string.printer_busy)
            state.connecting -> stringResource(R.string.connecting)
            else -> stringResource(R.string.progress_hint)
        },
        actions = {
            if (state.cancelling) SecondaryButton(R.string.stop_waiting, model::stopWaiting)
            else SecondaryButton(R.string.cancel, model::cancel)
        },
        stages = stagesOf(job, state.pass),
    ) {
        item {
            if (state.connecting || state.cancelling) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(progress = { state.sent.toFloat() / total }, Modifier.fillMaxWidth())
                    Text(stringResource(R.string.progress_sent, state.sent, total))
                }
            }
        }
        if (slow && trouble == null && !state.cancelling) item { Hint(stringResource(R.string.slow_side_hint)) }
        batchMap(BatchMap.of(job, state.pass, state.sent))
    }
}

/** Longer than a page normally takes. */
private const val SLOW_SIDE_MS = 5 * 60_000L

/** Null unless the printer waits for the user. */
private fun troubleTitle(output: Output): Int? = when (output) {
    Output.OUT_OF_PAPER -> R.string.no_paper_title
    Output.NEEDS_ATTENTION -> R.string.attention_title
    else -> null
}

@Composable
private fun troubleText(output: Output, pass: Pass) = stringResource(
    when {
        output == Output.NEEDS_ATTENTION -> R.string.attention_text
        pass.isBackPass -> R.string.no_paper_text_backs
        else -> R.string.no_paper_text
    },
)

/** The paper instructions only appear after the user confirms that every sheet came out. */
@Composable
private fun WaitingForPaper(state: PrintState.WaitingForPaper, job: JobRequest, model: MainViewModel) {
    // Not the whole state: news from the printer must not undo the answer.
    var allOut by remember(state.printed, state.next) { mutableStateOf(false) }
    val count = state.printed.sides.size
    if (allOut && state.next.isBackPass) {
        FlipScreen(state.next, model)
        return
    }
    if (allOut) {
        Frame(
            state.next,
            title = stringResource(R.string.reload_title),
            text = stringResource(R.string.reload_text, state.next.sides.size),
            actions = {
                MainButton(stringResource(R.string.reload_continue), model::continueJob)
                SecondaryButton(R.string.stop_here, model::dismiss)
            },
        ) { batchMap(BatchMap.of(job, state.next, 0)) }
        return
    }
    val lastPages = state.printed.sides.last().slots.filterNotNull().map { it + 1 }
    val hint = stringResource(if (state.output == Output.DONE) R.string.output_done_text else R.string.wait_text)
    Frame(
        state.printed,
        title = when (state.output) {
            Output.OUT_OF_PAPER -> stringResource(R.string.no_paper_title)
            Output.NEEDS_ATTENTION -> stringResource(R.string.attention_title)
            Output.DONE -> stringResource(R.string.output_done_title)
            else -> pluralStringResource(R.plurals.wait_title, count, count)
        },
        text = when {
            troubleTitle(state.output) != null -> troubleText(state.output, state.printed)
            lastPages.isEmpty() -> hint
            else -> "$hint ${stringResource(R.string.wait_last_pages, lastPages.joinToString())}"
        },
        actions = {
            MainButton(pluralStringResource(R.plurals.wait_done, count, count)) { allOut = true }
            SecondaryButton(R.string.report_problem, model::reportProblem)
        },
        stages = stagesOf(job, state.printed),
    ) { batchMap(BatchMap.of(job, state.printed, count)) }
}

@Composable
private fun Finished(state: PrintState.Finished, job: JobRequest, model: MainViewModel) {
    Frame(
        state.printed,
        title = stringResource(
            when (state.output) {
                Output.OUT_OF_PAPER, Output.NEEDS_ATTENTION -> troubleTitle(state.output) ?: R.string.finished_title
                Output.DONE -> R.string.output_done_title
                else -> R.string.finished_title
            },
        ),
        text = when (state.output) {
            Output.OUT_OF_PAPER, Output.NEEDS_ATTENTION -> troubleText(state.output, state.printed)
            Output.DONE -> stringResource(R.string.output_done_text)
            Output.COMING_OUT -> stringResource(R.string.still_printing)
            Output.UNKNOWN, Output.BUSY -> stringResource(R.string.finished_hint)
        },
        actions = {
            MainButton(stringResource(R.string.done), model::dismiss)
            SecondaryButton(R.string.report_problem, model::reportProblem)
        },
    ) { batchMap(BatchMap.of(job, state.printed, state.printed.sides.size)) }
}

/** Changes with the printer, because a change in the text alone is easy to miss. */
private fun stoppedTitle(state: PrintState.Stopped): Int = when {
    state.problem != Problem.CANCELLED && state.problem != Problem.CUT -> R.string.stopped_title
    state.output == Output.OUT_OF_PAPER -> R.string.no_paper_title
    state.output == Output.DONE -> R.string.printer_free_title
    else -> R.string.cancelled_title
}

/** What the printer does after the user cancelled. Null when it does not say. */
private fun cancelledText(state: PrintState.Stopped): Int? = when {
    state.problem != Problem.CANCELLED && state.problem != Problem.CUT -> null
    state.output == Output.OUT_OF_PAPER -> R.string.cancelled_no_paper
    state.output == Output.DONE -> R.string.cancelled_free
    state.output == Output.COMING_OUT && state.problem == Problem.CANCELLED -> R.string.cancelled_finishing
    else -> null
}

@Composable
private fun Stopped(state: PrintState.Stopped, job: JobRequest, model: MainViewModel) {
    // The printer buffers data, so what was sent is only a starting point for the answer.
    var good by remember(state.pass, state.sent, state.problem) { mutableIntStateOf(maxOf(0, state.sent - 1)) }
    val mayHavePrinted = state.sent > 0 || state.problem in listOf(Problem.INTERRUPTED, Problem.CANCELLED, Problem.CUT, Problem.CLOSED)
    Frame(
        state.pass,
        title = stringResource(stoppedTitle(state)),
        text = stringResource(
            cancelledText(state) ?: when (state.problem) {
                Problem.REPORTED -> R.string.problem_reported
                Problem.CANCELLED -> R.string.problem_cancelled
                Problem.CUT -> R.string.problem_cut
                Problem.UNREACHABLE -> R.string.problem_unreachable
                Problem.INTERRUPTED -> R.string.problem_interrupted
                Problem.NOT_LOCAL -> R.string.ip_invalid
                Problem.USB_MISSING -> R.string.problem_usb_missing
                Problem.USB_DENIED -> R.string.problem_usb_denied
                Problem.DOCUMENT -> R.string.problem_document
                Problem.CLOSED -> R.string.problem_closed
            },
        ),
        actions = {
            MainButton(stringResource(R.string.resume)) { model.resume(good) }
            if (state.problem in listOf(Problem.UNREACHABLE, Problem.INTERRUPTED, Problem.NOT_LOCAL, Problem.USB_MISSING)) {
                SecondaryButton(R.string.solve_problem) { model.showHelp(true) }
            }
            SecondaryButton(R.string.stop_here, model::dismiss)
        },
    ) {
        if (mayHavePrinted) {
            item { Hint(stringResource(R.string.resume_hint)) }
            item { Stepper(stringResource(R.string.good_sheets), good, 0..state.pass.sides.size) { good = it } }
        }
        batchMap(BatchMap.of(job, state.pass, good))
    }
}
