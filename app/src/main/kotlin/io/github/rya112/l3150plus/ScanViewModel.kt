package io.github.rya112.l3150plus

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.rya112.l3150plus.core.PrintCancelledException
import io.github.rya112.l3150plus.core.ScanRefusedException
import io.github.rya112.l3150plus.core.ScanSettings
import io.github.rya112.l3150plus.core.ScannerBusyException
import io.github.rya112.l3150plus.printer.PrinterTarget
import io.github.rya112.l3150plus.scan.NoScannerException
import io.github.rya112.l3150plus.scan.ScanFiles
import io.github.rya112.l3150plus.scan.ScanFormat
import io.github.rya112.l3150plus.scan.ScanTask
import io.github.rya112.l3150plus.scan.ScannedPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer

enum class ScanProblem { NO_PRINTER, BUSY, REFUSED, CONNECTION }

enum class ScanStage { READY, SCANNING, CANCELLING }

data class ScanUiState(
    val open: Boolean = false,
    val settings: ScanSettings = ScanSettings(),
    val stage: ScanStage = ScanStage.READY,
    val receivedKb: Int = 0,
    val problem: ScanProblem? = null,
    /** The scanned page, made smaller for the screen. */
    val preview: Bitmap? = null,
    val format: ScanFormat = ScanFormat.PDF,
    /** Saved or handed to another app, so that leaving loses nothing. */
    val kept: Boolean = false,
    val saved: Boolean = false,
    val exportFailed: Boolean = false,
)

class ScanViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as PlusApp
    private val mutableState = MutableStateFlow(ScanUiState())
    val state: StateFlow<ScanUiState> = mutableState.asStateFlow()

    private var page: ScannedPage? = null
    private var task: ScanTask? = null

    init {
        ScanFiles.clear(app)
    }

    fun open() = mutableState.update { it.copy(open = true) }

    /** Leaves the screen and forgets the page. */
    fun close() {
        if (state.value.stage != ScanStage.READY) return
        page = null
        mutableState.value = ScanUiState(settings = state.value.settings, format = state.value.format)
    }

    fun setSettings(settings: ScanSettings) = mutableState.update { it.copy(settings = settings) }
    fun setFormat(format: ScanFormat) = mutableState.update { it.copy(format = format, saved = false, exportFailed = false) }

    /** The page shown stays until a new one takes its place. */
    fun scan() {
        if (state.value.stage != ScanStage.READY) return
        val settings = state.value.settings
        val current = ScanTask(app, app.printLog).also { task = it }
        mutableState.update { it.copy(stage = ScanStage.SCANNING, receivedKb = 0, problem = null, saved = false, exportFailed = false) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val jpeg = current.run(app.preferences.lastWifi, settings, ::printerMoved) { bytes ->
                        val kb = bytes / 1024
                        if (kb != state.value.receivedKb) mutableState.update { it.copy(receivedKb = kb) }
                    }
                    ScannedPage(jpeg, settings.dpi) to preview(jpeg)
                }
            }
            task = null
            result.onSuccess { (scanned, preview) ->
                page = scanned
                mutableState.update { it.copy(stage = ScanStage.READY, preview = preview, kept = false) }
            }.onFailure { failure ->
                Log.w("L3150Plus", "Scan failed", failure)
                mutableState.update { it.copy(stage = ScanStage.READY, problem = problem(failure)) }
            }
        }
    }

    fun cancel() {
        val current = task ?: return
        mutableState.update { it.copy(stage = ScanStage.CANCELLING) }
        // Closing a connection is network work, which Android forbids on the main thread.
        viewModelScope.launch(Dispatchers.IO) { current.cancel() }
    }

    /** [target] was just created by the user, or is null if they changed their mind. */
    fun save(target: Uri?, format: ScanFormat) {
        if (target == null) return
        val scanned = page
        viewModelScope.launch {
            val done = withContext(Dispatchers.IO) {
                // Android may have closed the app while the user chose the place.
                if (scanned == null) ScanFiles.discard(app, target)
                scanned != null && runCatching { ScanFiles.save(app, scanned, format, target) }
                    .onFailure { Log.w("L3150Plus", "Could not save the scan", it) }.isSuccess
            }
            mutableState.update { it.copy(saved = done, kept = it.kept || done, exportFailed = !done) }
        }
    }

    fun share(name: String, start: (Intent) -> Unit) {
        val scanned = page ?: return
        val format = state.value.format
        viewModelScope.launch {
            val intent = withContext(Dispatchers.IO) {
                runCatching { ScanFiles.share(app, scanned, format, name) }
                    .onFailure { Log.w("L3150Plus", "Could not share the scan", it) }.getOrNull()
            }
            mutableState.update { it.copy(saved = false, kept = it.kept || intent != null, exportFailed = intent == null) }
            if (intent != null) start(intent)
        }
    }

    override fun onCleared() {
        val current = task ?: return
        Thread(current::cancel).start()
    }

    /** Only when the app prints over Wi-Fi: a chosen USB cable must stay chosen. */
    private fun printerMoved(printer: PrinterTarget.Wifi) {
        if (app.preferences.printer is PrinterTarget.Wifi) app.engine.onAddressChanged(printer)
    }

    private fun problem(failure: Throwable): ScanProblem? = when (failure) {
        is PrintCancelledException -> null
        is NoScannerException -> ScanProblem.NO_PRINTER
        is ScannerBusyException -> ScanProblem.BUSY
        is ScanRefusedException, is ImageDecoder.DecodeException -> ScanProblem.REFUSED
        else -> ScanProblem.CONNECTION
    }

    /** Decoding it also proves that the page can be opened. */
    private fun preview(jpeg: ByteArray): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(jpeg))) { decoder, info, _ ->
            decoder.setTargetSampleSize(maxOf(1, maxOf(info.size.width, info.size.height) / PREVIEW_SIDE))
        }

    private companion object {
        const val PREVIEW_SIDE = 1_600
    }
}
