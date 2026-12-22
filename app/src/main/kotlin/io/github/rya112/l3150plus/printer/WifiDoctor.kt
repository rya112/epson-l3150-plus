package io.github.rya112.l3150plus.printer

import android.content.Context
import io.github.rya112.l3150plus.core.NetworkPrinter
import io.github.rya112.l3150plus.core.NotLocalAddressException
import io.github.rya112.l3150plus.core.WifiFindings
import io.github.rya112.l3150plus.core.WifiVerdict

/** [printer] is the one that answered, or the one that was at least seen. */
data class WifiReport(val findings: WifiFindings, val printer: PrinterTarget.Wifi?) {
    val verdict: WifiVerdict = WifiVerdict.of(findings)
}

/** Finds out why the printer cannot be reached. Never sends print data. */
object WifiDoctor {
    private const val SEARCH_MS = 10_000L

    /** Blocks for a few seconds. */
    fun examine(context: Context, saved: PrinterTarget.Wifi?): WifiReport {
        val hold = WifiHold(context)
        try {
            val phoneOnWifi = hold.isOnWifi()
            if (saved != null && answers(hold, saved)) {
                return WifiReport(WifiFindings(phoneOnWifi, savedAnswers = true, announced = true, announcedAnswers = true), saved)
            }
            val seen = PrinterDiscovery.findAny(context, SEARCH_MS)
            val seenAnswers = seen != null && answers(hold, seen)
            return WifiReport(WifiFindings(phoneOnWifi, savedAnswers = false, announced = seen != null, announcedAnswers = seenAnswers), seen)
        } finally {
            hold.release()
        }
    }

    private fun answers(hold: WifiHold, printer: PrinterTarget.Wifi): Boolean = try {
        NetworkPrinter.answers(NetworkPrinter.localAddress(printer.address), hold::newSocket)
    } catch (_: NotLocalAddressException) {
        false
    }
}
