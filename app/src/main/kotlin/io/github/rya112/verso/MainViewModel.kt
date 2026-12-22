package io.github.rya112.verso

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.hardware.usb.UsbManager
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.rya112.verso.core.FlipProfile
import io.github.rya112.verso.core.LayoutMode
import io.github.rya112.verso.core.LayoutOptions
import io.github.rya112.verso.core.Media
import io.github.rya112.verso.core.NetworkPrinter
import io.github.rya112.verso.core.PageRange
import io.github.rya112.verso.core.Paper
import io.github.rya112.verso.core.Pass
import io.github.rya112.verso.core.PrintSettings
import io.github.rya112.verso.core.Sheet
import io.github.rya112.verso.core.SheetPlanner
import io.github.rya112.verso.core.Side
import io.github.rya112.verso.document.DocumentLoader
import io.github.rya112.verso.document.DocumentSource
import io.github.rya112.verso.document.FlipTestDocument
import io.github.rya112.verso.document.SidePainter
import io.github.rya112.verso.printer.JobRequest
import io.github.rya112.verso.printer.PrintState
import io.github.rya112.verso.printer.PrinterDiscovery
import io.github.rya112.verso.printer.PrinterTarget
import io.github.rya112.verso.printer.UsbInspector
import io.github.rya112.verso.printer.UsbStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiState(
    /** Changes with every opened document, even when the name repeats. */
    val documentId: Int = 0,
    val documentName: String? = null,
    val pageCount: Int = 0,
    val loading: Boolean = false,
    val loadFailed: Boolean = false,
    val range: String = "",
    val rangeValid: Boolean = true,
    val layout: LayoutOptions = LayoutOptions(),
    val settings: PrintSettings = PrintSettings(),
    val sheets: List<Sheet> = emptyList(),
    val passes: List<Pass> = emptyList(),
    val printer: PrinterTarget? = null,
    val found: List<PrinterTarget.Wifi> = emptyList(),
    val searching: Boolean = false,
    val usbStatus: UsbStatus = UsbStatus.NOTHING,
    val flip: FlipProfile = FlipProfile(),
    val batchSize: Int = 20,
    val showPrinter: Boolean = false,
) {
    val canPrint: Boolean get() = passes.isNotEmpty() && printer != null
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as VersoApp
    private val preferences = app.preferences
    private val engine = app.engine

    val printState: StateFlow<PrintState> = engine.state
    val currentJob: JobRequest? get() = engine.job

    private val mutableState = MutableStateFlow(
        UiState(printer = preferences.printer, flip = preferences.flip, batchSize = preferences.batchSize),
    )
    val state: StateFlow<UiState> = mutableState.asStateFlow()

    private var document: DocumentSource? = null
    private var planning: Job? = null
    private var search: Job? = null
    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshUsb()
    }

    init {
        engine.onAddressChanged = { savePrinter(it) }
        // Copies belonging to a running job must stay.
        if (engine.state.value is PrintState.Idle) DocumentLoader.clear(app)
        val usbEvents = IntentFilter(UsbManager.ACTION_USB_DEVICE_ATTACHED).apply {
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(app, usbReceiver, usbEvents, ContextCompat.RECEIVER_NOT_EXPORTED)
        refreshUsb()
    }

    fun open(uris: List<Uri>) {
        if (uris.isEmpty() || engine.state.value !is PrintState.Idle) return
        mutableState.update { it.copy(loading = true, loadFailed = false) }
        viewModelScope.launch {
            val opened = withContext(Dispatchers.IO) {
                try {
                    DocumentLoader.open(app, uris)
                } catch (e: Exception) {
                    Log.w("Verso", "Could not open the document", e)
                    null
                }
            }
            if (opened == null) {
                mutableState.update { it.copy(loading = false, loadFailed = true) }
                return@launch
            }
            closeDocument()
            document = opened
            mutableState.update {
                it.copy(
                    loading = false, documentId = it.documentId + 1, documentName = opened.name, pageCount = opened.pageCount,
                    range = "", rangeValid = true, sheets = emptyList(), passes = emptyList(),
                )
            }
            plan()
        }
    }

    fun closeDocument() {
        planning?.cancel()
        val old = document
        document = null
        mutableState.update { it.copy(documentName = null, pageCount = 0, sheets = emptyList(), passes = emptyList()) }
        if (old != null) viewModelScope.launch(Dispatchers.IO) { old.close() }
    }

    fun setRange(text: String) = change { it.copy(range = text) }
    fun setLayout(layout: LayoutOptions) = change {
        // The manual rules out two-sided printing on anything but plain paper.
        val media = if (layout.mode == LayoutMode.SINGLE_SIDED) it.settings.media else Media.PLAIN
        it.copy(layout = layout, settings = it.settings.copy(media = media))
    }
    fun setSettings(settings: PrintSettings) = change { it.copy(settings = settings) }

    fun setBatchSize(size: Int) {
        preferences.batchSize = size
        change { it.copy(batchSize = preferences.batchSize) }
    }

    fun setFlip(flip: FlipProfile) {
        preferences.flip = flip
        change { it.copy(flip = flip) }
    }

    private fun change(transform: (UiState) -> UiState) {
        mutableState.update(transform)
        plan()
    }

    private fun plan() {
        planning?.cancel()
        val source = document ?: return
        val current = state.value
        planning = viewModelScope.launch {
            val pages = PageRange.parse(current.range, source.pageCount)
            if (pages == null) {
                mutableState.update { it.copy(rangeValid = false, sheets = emptyList(), passes = emptyList()) }
                return@launch
            }
            val sheets = withContext(Dispatchers.IO) {
                runCatching { SheetPlanner.sheets(pages, current.layout) { source.size(it).isLandscape } }.getOrDefault(emptyList())
            }
            val batch = if (current.settings.paper == Paper.LEGAL) 1 else current.batchSize
            val passes = SheetPlanner.passes(sheets, batch, current.flip)
            mutableState.update { it.copy(rangeValid = true, sheets = sheets, passes = passes) }
        }
    }

    /** Preview without the half turn of the back, because it is meant to be read on screen. */
    suspend fun preview(side: Side, paper: Paper, width: Int): Bitmap? {
        val source = document ?: return null
        return withContext(Dispatchers.IO) {
            runCatching { SidePainter(source, paper, FlipProfile()).preview(side, width) }.getOrNull()
        }
    }

    fun print() {
        val current = state.value
        val source = document ?: return
        val target = current.printer ?: return
        engine.start(JobRequest(source, current.settings, current.passes, current.flip, target))
    }

    /** Prints three numbered sheets on both sides, with no corrections applied. */
    fun printFlipTest() {
        val target = state.value.printer ?: return
        val test = FlipTestDocument(app.getString(R.string.flip_test))
        val flip = FlipProfile()
        val sheets = SheetPlanner.sheets((0 until test.pageCount).toList(), LayoutOptions(LayoutMode.DOUBLE_SIDED)) { false }
        engine.start(JobRequest(test, PrintSettings(), SheetPlanner.passes(sheets, 3, flip), flip, target))
    }

    fun continueJob() = engine.continueJob()
    fun resume(goodSides: Int) = engine.resume(goodSides)
    fun cancel() = engine.cancel()
    fun reportProblem() = engine.reportProblem()
    fun dismiss() = engine.dismiss()

    fun showPrinter(show: Boolean) {
        mutableState.update { it.copy(showPrinter = show) }
        if (show) searchPrinters() else search?.cancel()
    }

    fun searchPrinters() {
        search?.cancel()
        mutableState.update { it.copy(searching = true, found = emptyList()) }
        refreshUsb()
        search = viewModelScope.launch {
            val listening = launch {
                PrinterDiscovery.printers(app).catch { Log.w("Verso", "Discovery failed", it) }.collect { printer ->
                    mutableState.update { s ->
                        s.copy(found = s.found.filter { it.serviceName != printer.serviceName } + printer)
                    }
                }
            }
            delay(SEARCH_MS)
            listening.cancel()
            mutableState.update { it.copy(searching = false) }
        }
    }

    /** Looks at the USB port again. A printer found there is used right away if none was chosen. */
    fun refreshUsb() {
        val status = UsbInspector.status(app)
        mutableState.update { it.copy(usbStatus = status) }
        if (status == UsbStatus.READY && state.value.printer == null) savePrinter(PrinterTarget.Usb)
    }

    fun usbReport(): String = UsbInspector.report(app)

    fun savePrinter(printer: PrinterTarget) {
        preferences.printer = printer
        mutableState.update { it.copy(printer = printer) }
    }

    /** Returns false when [text] is not a private address. */
    fun saveAddress(text: String): Boolean {
        val valid = runCatching { NetworkPrinter.localAddress(text) }.isSuccess
        if (valid) savePrinter(PrinterTarget.Wifi(text.trim(), null))
        return valid
    }

    override fun onCleared() {
        app.unregisterReceiver(usbReceiver)
        // A job in progress still needs its document; the copy is removed on the next start.
        if (engine.state.value is PrintState.Idle) document?.close()
    }

    private companion object {
        const val SEARCH_MS = 12_000L
    }
}
