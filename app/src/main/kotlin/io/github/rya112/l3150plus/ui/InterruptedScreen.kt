package io.github.rya112.l3150plus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.rya112.l3150plus.MainViewModel
import io.github.rya112.l3150plus.R
import io.github.rya112.l3150plus.printer.SavedJob

/** Asks what to do with a job that was open when the app was closed. */
@Composable
fun InterruptedScreen(job: SavedJob, restoring: Boolean, model: MainViewModel) {
    val pass = job.passes[job.position.pass]
    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (pass.batchCount > 1) {
                Text(
                    stringResource(R.string.batch_of, pass.batch, pass.batchCount),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(stringResource(R.string.interrupted_title), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.interrupted_text, job.name), style = MaterialTheme.typography.bodyLarge)
            Hint(stringResource(R.string.interrupted_hint))
            if (restoring) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(model::continueInterrupted, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !restoring) {
                Text(stringResource(R.string.interrupted_continue), style = MaterialTheme.typography.titleMedium)
            }
            TextButton(model::discardInterrupted, Modifier.align(Alignment.CenterHorizontally), enabled = !restoring) {
                Text(stringResource(R.string.interrupted_discard))
            }
        }
    }
}
