package io.github.rya112.l3150plus.scan

import android.content.Context
import io.github.rya112.l3150plus.core.NetworkPrinter
import io.github.rya112.l3150plus.core.PrintCancelledException
import io.github.rya112.l3150plus.core.ScanSettings
import io.github.rya112.l3150plus.core.ScannerBusyException
import io.github.rya112.l3150plus.core.WsScanner
import io.github.rya112.l3150plus.printer.PrintLog
import io.github.rya112.l3150plus.printer.PrinterDiscovery
import io.github.rya112.l3150plus.printer.PrinterTarget
import io.github.rya112.l3150plus.printer.WifiHold
import java.io.IOException

class NoScannerException : IOException("No printer was found on the Wi-Fi")

/** One scan over Wi-Fi, from finding the printer to the image. */
class ScanTask(private val context: Context, private val log: PrintLog) {
    @Volatile private var cancelled = false
    @Volatile private var scanner: WsScanner? = null

    fun cancel() {
        cancelled = true
        scanner?.cancel()
    }

    /**
     * Blocks, and returns a JPEG. [saved] may be null or have an old address: the printer is then
     * searched, and [onMoved] tells where a saved one is now.
     */
    fun run(
        saved: PrinterTarget.Wifi?,
        settings: ScanSettings,
        onMoved: (PrinterTarget.Wifi) -> Unit,
        onProgress: (Int) -> Unit,
    ): ByteArray {
        log.add("Scan: ${settings.color}, ${settings.dpi} dpi")
        val hold = WifiHold(context)
        try {
            val image = find(hold, saved, onMoved).scan(settings, onProgress)
            log.add("Scan: received ${image.size} bytes")
            return image
        } catch (e: IOException) {
            log.add("Scan: ${if (cancelled) "cancelled" else PrintLog.describe(e)}")
            throw e
        } finally {
            hold.release()
        }
    }

    /** The scanner, once it is free. */
    private fun find(hold: WifiHold, saved: PrinterTarget.Wifi?, onMoved: (PrinterTarget.Wifi) -> Unit): WsScanner {
        if (saved == null) {
            val found = PrinterDiscovery.findAny(context, SEARCH_MS)
            checkCancelled()
            return ready(hold, found ?: throw NoScannerException())
        }
        try {
            return ready(hold, saved)
        } catch (e: ScannerBusyException) {
            throw e
        } catch (e: IOException) {
            checkCancelled()
            log.add("Scan: ${PrintLog.describe(e)}, searching for the printer again")
            val moved = saved.serviceName?.let { PrinterDiscovery.find(context, it, SEARCH_MS) }
            checkCancelled()
            if (moved == null || moved.address == saved.address) throw e
            return ready(hold, moved).also { onMoved(moved) }
        }
    }

    private fun ready(hold: WifiHold, target: PrinterTarget.Wifi): WsScanner {
        val found = WsScanner.at(NetworkPrinter.localAddress(target.address), hold::newSocket)
        scanner = found
        checkCancelled()
        found.waitUntilIdle()
        return found
    }

    private fun checkCancelled() {
        if (cancelled) throw PrintCancelledException()
    }

    private companion object {
        const val SEARCH_MS = 6_000L
    }
}
