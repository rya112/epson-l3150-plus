package io.github.rya112.l3150plus

import android.content.Context
import android.content.SharedPreferences
import io.github.rya112.l3150plus.core.FlipProfile
import io.github.rya112.l3150plus.core.PrintSettings
import io.github.rya112.l3150plus.printer.PrinterTarget

/** Small on-device settings store. */
class Preferences(private val store: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("settings", Context.MODE_PRIVATE))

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

    /** The paper type is left out: photo paper is rarely still loaded the next time. */
    var settings: PrintSettings
        get() {
            val default = PrintSettings()
            return PrintSettings(
                paper = saved("paper", default.paper),
                quality = saved("quality", default.quality),
                grayscale = store.getBoolean("grayscale", default.grayscale),
                slow = store.getBoolean("slow", default.slow),
                brightness = store.getInt("brightness", default.brightness).coerceIn(TONES),
                contrast = store.getInt("contrast", default.contrast).coerceIn(TONES),
            )
        }
        set(value) = store.edit()
            .putString("paper", value.paper.name)
            .putString("quality", value.quality.name)
            .putBoolean("grayscale", value.grayscale)
            .putBoolean("slow", value.slow)
            .putInt("brightness", value.brightness)
            .putInt("contrast", value.contrast)
            .apply()

    var fillPhotos: Boolean
        get() = store.getBoolean("fillPhotos", false)
        set(value) = store.edit().putBoolean("fillPhotos", value).apply()

    /** Shows the print log. */
    var developer: Boolean
        get() = store.getBoolean("developer", false)
        set(value) = store.edit().putBoolean("developer", value).apply()

    /** Falls back to [default] when another version saved a name that does not exist here. */
    private inline fun <reified T : Enum<T>> saved(key: String, default: T): T {
        val name = store.getString(key, null)
        return enumValues<T>().firstOrNull { it.name == name } ?: default
    }

    companion object {
        /** Two-sided feeder limit given in the L3150 manual. */
        const val MAX_BATCH = 30

        /** Brightness and contrast offered in the app, as far as they were tested on paper. */
        val TONES = -50..50
        const val TONE_STEP = 10
    }
}
