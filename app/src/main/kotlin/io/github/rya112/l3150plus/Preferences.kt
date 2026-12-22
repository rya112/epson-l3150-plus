package io.github.rya112.l3150plus

import android.content.Context
import io.github.rya112.l3150plus.core.FlipProfile
import io.github.rya112.l3150plus.printer.PrinterTarget

/** Small on-device settings store. */
class Preferences(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var printer: PrinterTarget?
        get() = when (store.getString("target", null)) {
            "usb" -> PrinterTarget.Usb
            "wifi" -> lastWifi
            else -> null
        }
        set(value) = store.edit().apply {
            when (value) {
                is PrinterTarget.Wifi -> {
                    putString("target", "wifi")
                    putString("address", value.address)
                    putString("service", value.serviceName)
                }
                PrinterTarget.Usb -> putString("target", "usb")
                null -> remove("target")
            }
        }.apply()

    /** Kept while another connection is in use, so that Wi-Fi can be checked and chosen again. */
    val lastWifi: PrinterTarget.Wifi?
        get() = store.getString("address", null)?.let { PrinterTarget.Wifi(it, store.getString("service", null)) }

    var flip: FlipProfile
        get() = FlipProfile(store.getBoolean("reverseOrder", false), store.getBoolean("rotateBack", false))
        set(value) = store.edit()
            .putBoolean("reverseOrder", value.reverseOrder)
            .putBoolean("rotateBack", value.rotateBack)
            .apply()

    var batchSize: Int
        get() = store.getInt("batchSize", 20).coerceIn(1, MAX_BATCH)
        set(value) = store.edit().putInt("batchSize", value.coerceIn(1, MAX_BATCH)).apply()

    companion object {
        /** Two-sided feeder limit given in the L3150 manual. */
        const val MAX_BATCH = 30
    }
}
