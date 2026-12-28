package io.github.rya112.l3150plus.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.rya112.l3150plus.MainViewModel
import io.github.rya112.l3150plus.R

/** Opens the print log. Null unless developer mode is on. */
val LocalOpenLog = compositionLocalOf<(() -> Unit)?> { null }

/** The print log, newest first. Its lines are technical and stay in English. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen(model: MainViewModel) {
    val lines by model.logLines.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val back = { model.showLog(false) }
    BackHandler(onBack = back)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.log_title)) },
                navigationIcon = {
                    IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item { Toggle(stringResource(R.string.developer_mode), stringResource(R.string.developer_mode_hint), true) { model.setDeveloper(false) } }
            item { Hint(stringResource(R.string.log_hint)) }
            if (lines.isEmpty()) {
                item { Text(stringResource(R.string.log_empty)) }
            } else {
                item {
                    Row {
                        TextButton({ copy(context, model.shareableLog()) }) { Text(stringResource(R.string.log_copy)) }
                        TextButton({ share(context, model.shareableLog()) }) { Text(stringResource(R.string.log_share)) }
                        TextButton(model::clearLog) { Text(stringResource(R.string.log_clear)) }
                    }
                }
                items(lines.asReversed()) {
                    Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

private fun copy(context: Context, text: String) =
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("L3150 Plus", text))

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null))
}

/** Counts quick taps in a row. */
class TapCounter(private val needed: Int = 5, private val maxGapMs: Long = 1_500) {
    private var count = 0
    private var last = 0L

    /** True on the last of the taps needed. */
    fun tap(now: Long): Boolean {
        count = if (count > 0 && now - last > maxGapMs) 1 else count + 1
        last = now
        if (count < needed) return false
        count = 0
        return true
    }
}
