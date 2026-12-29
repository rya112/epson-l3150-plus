package io.github.rya112.l3150plus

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
import io.github.rya112.l3150plus.core.FlipProfile
import io.github.rya112.l3150plus.core.LayoutMode
import io.github.rya112.l3150plus.core.LayoutOptions
import io.github.rya112.l3150plus.core.MaintenanceTask
import io.github.rya112.l3150plus.core.Media
import io.github.rya112.l3150plus.core.NetworkPrinter
import io.github.rya112.l3150plus.core.PageRange
import io.github.rya112.l3150plus.core.Paper
import io.github.rya112.l3150plus.core.Pass
import io.github.rya112.l3150plus.core.PrintSettings
import io.github.rya112.l3150plus.core.PrinterStatus
import io.github.rya112.l3150plus.core.Sheet
import io.github.rya112.l3150plus.core.SheetPlanner
import io.github.rya112.l3150plus.core.Side
import io.github.rya112.l3150plus.document.DocumentLoader
import io.github.rya112.l3150plus.document.DocumentSource
import io.github.rya112.l3150plus.document.FlipTestDocument
import io.github.rya112.l3150plus.document.SidePainter
import io.github.rya112.l3150plus.printer.JobRequest
import io.github.rya112.l3150plus.printer.PrintLog
import io.github.rya112.l3150plus.printer.PrintState
import io.github.rya112.l3150plus.printer.PrinterDiscovery
import io.github.rya112.l3150plus.printer.PrinterLinks
import io.github.rya112.l3150plus.printer.PrinterTarget
import io.github.rya112.l3150plus.printer.Readiness
import io.github.rya112.l3150plus.printer.SavedJob
import io.github.rya112.l3150plus.printer.UsbInspector
import io.github.rya112.l3150plus.printer.UsbStatus
import io.github.rya112.l3150plus.printer.WifiDoctor
import io.github.rya112.l3150plus.printer.WifiReport
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How far a [MaintenanceTask] went. */
enum class MaintenanceStage {
    SENDING,
    SENT,

    /** Nothing reached the printer. */
    NOT_SENT,

    /** The connection failed after it was open, so the printer may have started. */
    UNKNOWN,
}

data class Maintenance(val task: MaintenanceTask, val stage: MaintenanceStage)

data class UiState(
    /** Changes with every opened document, even when the name repeats. */
    val documentId: Int = 0,
    val documentName: String? = null,
    val pageCount: Int = 0,
    val isPhotos: Boolean = false,
    val loading: Boolean = false,
    val loadFailed: Boolean = false,
    val range: String = "",
    val rangeValid: Boolean = true,
    val layout: LayoutOptions = LayoutOptions(),
    val settings: PrintSettings = PrintSettings(),
    val sheets: List<Sheet> = emptyList(),
    val passes: List<Pass> = emptyList(),
    val printer: PrinterTarget? = null,
    /** Only kept up to date for a printer on the Wi-Fi, while the first screen is visible. */
    val readiness: Readiness = Readiness.CHECKING,
    val found: List<PrinterTarget.Wifi> = emptyList(),
    val searching: Boolean = false,
    val usbStatus: UsbStatus = UsbStatus.NOTHING,
    val flip: FlipProfile = FlipProfile(),
    val batchSize: Int = 20,
    val showPrinter: Boolean = false,
    val showHelp: Boolean = false,
    val checking: Boolean = false,
    val wifiReport: WifiReport? = null,
    /** Left open when the app was closed. The user has to continue or discard it. */
    val interrupted: SavedJob? = null,
    val restoring: Boolean = false,
    val maintenance: Maintenance? = null,
    val developer: Boolean = false,
    val showLog: Boolean = false,
) {
    val canPrint: Boolean get() = passes.isNotEmpty() && printer != null
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as PlusApp
    private val preferences = app.preferences
    private val engine = app.engine

    val printState: StateFlow<PrintState> = engine.state
    val currentJob: JobRequest? get() = engine.job

    private val mutableState = MutableStateFlow(
        UiState(
            printer = preferences.printer, flip = preferences.flip, batchSize = preferences.batchSize,
            settings = preferences.settings, layout = LayoutOptions(fill = preferences.fillPhotos),
            developer = preferences.developer,
        ),
    )
    val state: StateFlow<UiState> = mutableState.asStateFlow()

    val logLines: StateFlow<List<String>> = app.printLog.lines

    private var document: DocumentSource? = null
    private var planning: Job? = null
    private var search: Job? = null
    private var maintaining: Job? = null
    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshUsb()
    }

    init {
        engine.onAddressChanged = { savePrinter(it) }
        // Copies belonging to a running job must stay, and so must those of one that can go on.
        if (engine.state.value is PrintState.Idle) {
            val saved = app.savedJob.load()
            if (saved == null) app.savedJob.clear()
            DocumentLoader.clear(app, keep = saved?.files.orEmpty())
            mutableState.update { it.copy(interrupted = saved) }
        }
        val usbEvents = IntentFilter(UsbManager.ACTION_USB_DEVICE_ATTACHED).apply {
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(app, usbReceiver, usbEvents, ContextCompat.RECEIVER_NOT_EXPORTED)
        refreshUsb()
    }

    fun open(uris: List<Uri>) {
        if (uris.isEmpty()) return
        // A finished job has nothing left to ask, so a newly shared file may take its place.
        if (engine.state.value is PrintState.Finished) dismiss()
        if (engine.state.value !is PrintState.Idle) return
        mutableState.update { it.copy(loading = true, loadFailed = false) }
        viewModelScope.launch {
            val opened = withContext(Dispatchers.IO) {
                try {
                    DocumentLoader.open(app, uris)
                } catch (e: Exception) {
                    Log.w("L3150Plus", "Could not open the document", e)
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
                    isPhotos = opened.isPhotos,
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
    fun setLayout(layout: LayoutOptions) {
        preferences.fillPhotos = layout.fill
        change {
            // The manual rules out two-sided printing on anything but plain paper.
            val media = if (layout.mode == LayoutMode.SINGLE_SIDED) it.settings.media else Media.PLAIN
            it.copy(layout = layout, settings = it.settings.copy(media = media))
        }
    }

    fun setSettings(settings: PrintSettings) {
        preferences.settings = settings
        change { it.copy(settings = settings) }
    }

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
            val batch = if (current.settings.paper == Paper.LEGAL) 1 else current.batchSize
            // The choice is kept for the next photos, but it never applies to a PDF.
            val layout = current.layout.copy(fill = current.layout.fill && source.isPhotos)
            val (sheets, passes) = withContext(Dispatchers.IO) {
                val sheets = runCatching { SheetPlanner.sheets(pages, layout) { source.size(it).isLandscape } }
                    .onFailure { Log.w("L3150Plus", "Could not plan the sheets", it) }
                    .getOrDefault(emptyList())
                sheets to SheetPlanner.passes(sheets, batch, current.flip)
            }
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
    fun stopWaiting() = engine.stopWaiting()
    fun reportProblem() = engine.reportProblem()

    fun dismiss() {
        val printed = engine.job?.document
        engine.dismiss()
        // A job may be older than this object. Then nothing else would close its document.
        if (engine.job == null && printed != null && printed !== document) {
            viewModelScope.launch(Dispatchers.IO) { printed.close() }
        }
    }

    /** Opens the interrupted job again. Printing only goes on after the user's next answer. */
    fun continueInterrupted() {
        val saved = state.value.interrupted ?: return
        val target = state.value.printer ?: return
        if (state.value.restoring) return
        mutableState.update { it.copy(restoring = true, loadFailed = false) }
        viewModelScope.launch {
            val opened = withContext(Dispatchers.IO) {
                runCatching { DocumentLoader.open(saved.name, saved.files) }
                    .onFailure { Log.w("L3150Plus", "Could not open the interrupted job", it) }
                    .getOrNull()
            }
            if (opened == null) {
                discardInterrupted()
                mutableState.update { it.copy(loadFailed = true) }
                return@launch
            }
            engine.restore(JobRequest(opened, saved.settings, saved.passes, saved.flip, target), saved.position)
            mutableState.update { it.copy(interrupted = null, restoring = false) }
        }
    }

    fun discardInterrupted() {
        val saved = state.value.interrupted ?: return
        app.savedJob.clear()
        mutableState.update { it.copy(interrupted = null, restoring = false) }
        viewModelScope.launch(Dispatchers.IO) { saved.files.forEach { it.delete() } }
    }

    /**
     * Follows the printer until cancelled, for the first screen. It never uses the cable, since that
     * would open a connection that a job may need.
     */
    suspend fun watchPrinter(target: PrinterTarget.Wifi) = withContext(Dispatchers.IO) {
        val tracker = Readiness.Tracker()
        mutableState.update { it.copy(readiness = tracker.current) }
        fun show(status: PrinterStatus?): Readiness =
            tracker.next(status).also { new -> if (isActive) mutableState.update { it.copy(readiness = new) } }
        // Opened again after a silence, because the phone may have changed to another network.
        while (isActive) {
            try {
                // Not logged: it would hide what matters in the print log.
                PrinterLinks.status(app, target, log = null).use { source ->
                    do {
                        val status = source.read()
                        val readiness = show(status)
                        delay(if (status == null) RETRY_MS else WATCH_MS)
                    } while (readiness != Readiness.SILENT)
                }
            } catch (e: IOException) {
                Log.w("L3150Plus", "The status cannot be read", e)
                show(null)
            }
            delay(RETRY_MS)
        }
    }

    fun showPrinter(show: Boolean) {
        mutableState.update { it.copy(showPrinter = show) }
        if (show) searchPrinters() else search?.cancel()
    }

    /** Turning developer mode off also deletes the log. */
    fun setDeveloper(on: Boolean) {
        preferences.developer = on
        app.printLog.enable(on)
        mutableState.update { it.copy(developer = on, showLog = it.showLog && on) }
    }

    fun showLog(show: Boolean) = mutableState.update { it.copy(showLog = show && it.developer) }
    fun clearLog() = app.printLog.clear()
    fun shareableLog(): String = app.printLog.shareable()

    fun showHelp(show: Boolean) {
        if (!show) forgetMaintenance()
        mutableState.update { it.copy(showHelp = show, wifiReport = null) }
    }

    /** Asks the printer for [task] once. It is never sent again by itself. */
    fun startMaintenance(task: MaintenanceTask) {
        val target = state.value.printer ?: return
        // An open job may have sheets waiting for their backs.
        if (engine.state.value !is PrintState.Idle || maintaining?.isActive == true) return
        mutableState.update { it.copy(maintenance = Maintenance(task, MaintenanceStage.SENDING)) }
        maintaining = viewModelScope.launch(Dispatchers.IO) {
            var open = false
            app.printLog.add("Maintenance: $task")
            val stage = try {
                PrinterLinks.open(app, target, app.printLog, { !isActive }, ::savePrinter).use {
                    open = true
                    it.output.write(task.bytes())
                    it.output.flush()
                    it.finish()
                }
                MaintenanceStage.SENT
            } catch (e: Exception) {
                Log.w("L3150Plus", "$task failed", e)
                app.printLog.add("Maintenance failed, ${PrintLog.describe(e)}")
                if (open) MaintenanceStage.UNKNOWN else MaintenanceStage.NOT_SENT
            }
            if (isActive) mutableState.update { it.copy(maintenance = Maintenance(task, stage)) }
        }
    }

    /** Called when the user leaves the step, so that the next one starts clean. */
    fun forgetMaintenance() {
        maintaining?.cancel()
        mutableState.update { it.copy(maintenance = null) }
    }

    fun checkWifi() {
        if (state.value.checking) return
        refreshUsb()
        mutableState.update { it.copy(checking = true, wifiReport = null) }
        viewModelScope.launch {
            val saved = preferences.lastWifi
            val report = withContext(Dispatchers.IO) {
                runCatching { WifiDoctor.examine(app, saved) }.onFailure { Log.w("L3150Plus", "Check failed", it) }.getOrNull()
            }
            mutableState.update { it.copy(checking = false, wifiReport = report) }
        }
    }

    fun searchPrinters() {
        search?.cancel()
        mutableState.update { it.copy(searching = true, found = emptyList()) }
        refreshUsb()
        search = viewModelScope.launch {
            val listening = launch {
                PrinterDiscovery.printers(app).catch { Log.w("L3150Plus", "Discovery failed", it) }.collect { printer ->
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
        engine.useTarget(printer)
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
        // The engine lives longer: keep saving the address without holding on to this object.
        val store = preferences
        engine.onAddressChanged = { store.printer = it }
        // A job in progress still needs its document; the copy is removed on the next start.
        if (engine.state.value is PrintState.Idle) document?.close()
    }

    private companion object {
        const val SEARCH_MS = 12_000L
        const val WATCH_MS = 10_000L
        const val RETRY_MS = 500L
    }
}
