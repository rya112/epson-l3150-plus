package io.github.rya112.l3150plus

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.rya112.l3150plus.core.Crop
import io.github.rya112.l3150plus.core.PrintCancelledException
import io.github.rya112.l3150plus.core.ScanRefusedException
import io.github.rya112.l3150plus.core.ScanSettings
import io.github.rya112.l3150plus.core.ScannerBusyException
import io.github.rya112.l3150plus.printer.PrinterTarget
import io.github.rya112.l3150plus.scan.NoScannerException
import io.github.rya112.l3150plus.scan.ScanFiles
import io.github.rya112.l3150plus.scan.ScanFormat
import io.github.rya112.l3150plus.scan.ScanPage
import io.github.rya112.l3150plus.scan.ScanStore
import io.github.rya112.l3150plus.scan.ScanTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class ScanProblem { NO_PRINTER, BUSY, REFUSED, CONNECTION, STORAGE }

enum class ScanStage { READY, SCANNING, CANCELLING }

/** The step before a scan. [replaced] is the page the new one takes the place of, if any. */
data class Placing(val replaced: ScanPage? = null)

data class ScanUiState(
    val open: Boolean = false,
    val settings: ScanSettings = ScanSettings(),
    val stage: ScanStage = ScanStage.READY,
    val receivedKb: Int = 0,
    val problem: ScanProblem? = null,
    val pages: List<ScanPage> = emptyList(),
    /** Position in [pages] of the page on the screen. */
    val shown: Int = 0,
    val preview: Bitmap? = null,
    /** Small images of [pages], by [ScanPage.order]. One that cannot be read is missing. */
    val thumbnails: Map<Int, Bitmap> = emptyMap(),
    /** Not null while the user prepares another scan. The first one does not need it. */
    val placing: Placing? = null,
    /** The whole page shown, while the user chooses the part to keep. */
    val cropping: Bitmap? = null,
    val format: ScanFormat = ScanFormat.PDF,
    val saved: Boolean = false,
    val exportFailed: Boolean = false,
) {
    val page: ScanPage? get() = pages.getOrNull(shown)
    val isPlacing: Boolean get() = placing != null || pages.isEmpty()
}

class ScanViewModel(application: Application, private val memory: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as PlusApp

    /** Not the cache, which Android may empty while the user is still scanning. */
    private val store = ScanStore(File(app.noBackupFilesDir, "scans"))

    /** One change of the files at a time, in the order the user asked for them. */
    private val files = Mutex()
    private val mutableState = MutableStateFlow(ScanUiState())
    val state: StateFlow<ScanUiState> = mutableState.asStateFlow()

    private var task: ScanTask? = null

    /** Only used while holding [files]. */
    private var thumbnails = emptyMap<String, Bitmap>()

    init {
        ScanFiles.clear(app)
        val left = store.restore(System.currentTimeMillis(), MAX_AGE_MS)
        if (left.isNotEmpty()) {
            mutableState.update { it.copy(open = true, pages = left, shown = memory[SHOWN] ?: 0) }
            change { }
        }
    }

    fun open() = mutableState.update { it.copy(open = true) }

    /** Makes room for a document sent by another app. The pages stay for later. */
    fun hide() {
        if (state.value.stage == ScanStage.READY) mutableState.update { it.copy(open = false) }
    }

    /** Leaves the screen and deletes the pages. */
    fun close() {
        if (state.value.stage != ScanStage.READY) return
        mutableState.update { it.copy(open = false, pages = emptyList(), preview = null, thumbnails = emptyMap(), placing = null, cropping = null, problem = null, saved = false, exportFailed = false) }
        change { store.clear() }
    }

    fun setSettings(settings: ScanSettings) = mutableState.update { it.copy(settings = settings) }
    fun setFormat(format: ScanFormat) = mutableState.update { it.copy(format = format, saved = false, exportFailed = false) }

    fun show(position: Int) = change { mutableState.update { it.copy(shown = position) } }

    fun turn(page: ScanPage) = change { store.turn(page.order) }

    fun startCrop(page: ScanPage) {
        viewModelScope.launch {
            val whole = files.withLock {
                withContext(Dispatchers.IO) {
                    // Turning may have renamed the file since the button was drawn.
                    store.pages().firstOrNull { it.order == page.order }?.let { runCatching { ScanFiles.wholePreview(it) }.getOrNull() }
                }
            }
            mutableState.update { if (it.page?.order == page.order) it.copy(cropping = whole) else it }
        }
    }

    /** [crop] is the part of the page as shown, or null to leave it as it was. */
    fun endCrop(crop: Crop?) {
        val page = state.value.page
        mutableState.update { it.copy(cropping = null) }
        if (crop != null && page != null) change { store.crop(page.order, crop.turned(-page.turns)) }
    }

    fun remove(page: ScanPage) = change { store.remove(page.order) }

    /** Prepares a scan that adds a page, or takes the place of [replaced]. */
    fun place(replaced: ScanPage? = null) =
        mutableState.update { it.copy(placing = Placing(replaced), problem = null, saved = false, exportFailed = false) }

    fun stopPlacing() = mutableState.update { it.copy(placing = null, problem = null) }

    /** A page that is being replaced stays when the scan fails. */
    fun scan() {
        if (state.value.stage != ScanStage.READY) return
        val replaced = state.value.placing?.replaced
        val settings = state.value.settings
        val current = ScanTask(app, app.printLog).also { task = it }
        mutableState.update { it.copy(stage = ScanStage.SCANNING, receivedKb = 0, problem = null, saved = false, exportFailed = false) }
        viewModelScope.launch {
            val scanned = withContext(Dispatchers.IO) {
                runCatching {
                    val jpeg = current.run(app.preferences.lastWifi, settings, ::printerMoved) { bytes ->
                        val kb = bytes / 1024
                        if (kb != state.value.receivedKb) mutableState.update { it.copy(receivedKb = kb) }
                    }
                    jpeg.also(ScanFiles::check)
                }
            }
            task = null
            scanned.onSuccess { jpeg ->
                val stored = update(showLast = replaced == null) {
                    if (replaced == null) store.add(jpeg, settings.dpi) else store.replace(replaced.order, jpeg, settings.dpi)
                }
                mutableState.update {
                    if (stored) it.copy(stage = ScanStage.READY, placing = null) else it.copy(stage = ScanStage.READY, problem = ScanProblem.STORAGE)
                }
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
        viewModelScope.launch {
            val done = export(format) { pages ->
                if (pages.isEmpty()) ScanFiles.discard(app, target) else ScanFiles.save(app, pages, format, target)
            } != null
            mutableState.update { it.copy(saved = done, exportFailed = !done) }
        }
    }

    fun share(name: String, start: (Intent) -> Unit) {
        val format = state.value.format
        viewModelScope.launch {
            val intent = export(format) { pages -> ScanFiles.share(app, pages, format, name) }
            mutableState.update { it.copy(saved = false, exportFailed = intent == null) }
            if (intent != null) start(intent)
        }
    }

    /** A PDF takes every page, a JPEG only the one shown. Null when it failed. */
    private suspend fun <T : Any> export(format: ScanFormat, write: (List<ScanPage>) -> T): T? {
        var result: T? = null
        update {
            val shown = state.value.page?.order
            val all = store.pages()
            val pages = if (format == ScanFormat.PDF) all else all.filter { it.order == shown }
            val written = write(pages)
            if (pages.isEmpty()) throw IOException("There is no page")
            // A JPEG of one page does not keep the others, nor the document they make.
            if (pages.size == all.size) store.keepAll()
            result = written
        }
        return result
    }

    override fun onCleared() {
        val current = task ?: return
        Thread(current::cancel).start()
    }

    private fun change(action: () -> Unit) {
        mutableState.update { it.copy(saved = false, exportFailed = false) }
        viewModelScope.launch { update(action = action) }
    }

    /** Runs [action] on the files, and then shows what they hold. False when it failed. */
    private suspend fun update(showLast: Boolean = false, action: () -> Unit): Boolean = files.withLock {
        withContext(Dispatchers.IO) {
            val done = runCatching(action).onFailure { Log.w("L3150Plus", "Could not change the scanned pages", it) }.isSuccess
            val pages = store.pages()
            val shown = (if (showLast && done) pages.lastIndex else state.value.shown).coerceIn(0, maxOf(0, pages.lastIndex))
            val preview = pages.getOrNull(shown)?.let { page -> runCatching { ScanFiles.preview(page) }.getOrNull() }
            memory[SHOWN] = shown
            val small = thumbnails(pages)
            mutableState.update { it.copy(pages = pages, shown = shown, preview = preview, thumbnails = small) }
            done
        }
    }

    /** Reads only the pages that changed since the last time. */
    private fun thumbnails(pages: List<ScanPage>): Map<Int, Bitmap> {
        val keys = pages.associate { it.order to "${it.order} ${it.turns} ${it.crop} ${it.file.lastModified()}" }
        val images = pages.mapNotNull { page ->
            val key = keys.getValue(page.order)
            (thumbnails[key] ?: runCatching { ScanFiles.thumbnail(page) }.getOrNull())?.let { key to it }
        }.toMap()
        thumbnails = images
        return keys.mapNotNull { (order, key) -> images[key]?.let { order to it } }.toMap()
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

    private companion object {
        const val SHOWN = "shown"
        const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
    }
}
