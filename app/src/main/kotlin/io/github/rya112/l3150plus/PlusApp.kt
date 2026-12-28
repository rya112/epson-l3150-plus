package io.github.rya112.l3150plus

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.PowerManager
import io.github.rya112.l3150plus.document.SidePainter
import io.github.rya112.l3150plus.printer.JobFile
import io.github.rya112.l3150plus.printer.JobHost
import io.github.rya112.l3150plus.printer.PrintEngine
import io.github.rya112.l3150plus.printer.PrintLog
import io.github.rya112.l3150plus.printer.PrinterLinks
import java.io.Closeable
import java.io.File

/** Holds what outlives the screens, and connects the print engine to Android. */
class PlusApp : Application() {
    val preferences by lazy { Preferences(this) }
    val savedJob by lazy { JobFile(File(noBackupFilesDir, "job")) }
    val printLog by lazy {
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        PrintLog(File(noBackupFilesDir, "print-log.txt"), "L3150 Plus $version, Android ${Build.VERSION.RELEASE}")
            .also { it.enable(preferences.developer) }
    }
    val engine by lazy {
        PrintEngine(
            connect = { target, isCancelled, onAddressChanged -> PrinterLinks.open(this, target, printLog, isCancelled, onAddressChanged) },
            rendererFor = { SidePainter(it.document, it.settings.paper, it.flip) },
            host = AndroidJobHost(this),
            openStatus = { PrinterLinks.status(this, it, printLog) },
            store = savedJob,
            log = printLog,
        )
    }
}

private class AndroidJobHost(private val context: Context) : JobHost {
    override fun onJobActive() = PrintService.start(context)

    override fun keepAwake(): Closeable {
        val lock = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "l3150plus:print")
        // The limit is a safety net for a printer left without paper.
        lock.acquire(MAX_AWAKE_MS)
        return Closeable { if (lock.isHeld) lock.release() }
    }

    private companion object {
        const val MAX_AWAKE_MS = 2 * 60 * 60 * 1000L
    }
}
