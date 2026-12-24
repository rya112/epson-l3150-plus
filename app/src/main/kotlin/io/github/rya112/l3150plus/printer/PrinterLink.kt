package io.github.rya112.l3150plus.printer

import android.content.Context
import io.github.rya112.l3150plus.core.NetworkPrinter
import io.github.rya112.l3150plus.core.StatusReader
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream

sealed interface PrinterTarget {
    /** [serviceName] finds the printer again when the router gives it another address. */
    data class Wifi(val address: String, val serviceName: String?) : PrinterTarget
    data object Usb : PrinterTarget
}

/** An open connection carrying a single job. */
interface PrinterSession : Closeable {
    val output: OutputStream

    /** Waits until the printer has taken all data. */
    fun finish()

    /** Interrupts a blocked write from another thread. */
    fun abort()
}

class UsbPrinterMissingException : IOException("No USB printer found")
class UsbPermissionException : IOException("USB permission denied")

object PrinterLinks {
    /** Blocks until connected. [isCancelled] is polled while waiting. */
    fun open(context: Context, target: PrinterTarget, isCancelled: () -> Boolean, onAddressChanged: (PrinterTarget.Wifi) -> Unit): PrinterSession =
        when (target) {
            is PrinterTarget.Wifi -> WifiSession.open(context, target, isCancelled, onAddressChanged)
            PrinterTarget.Usb -> UsbSession.open(context, isCancelled)
        }

    /** Null over USB, where reading the status was not studied yet. */
    fun status(context: Context, target: PrinterTarget): StatusSource? {
        if (target !is PrinterTarget.Wifi) return null
        val address = NetworkPrinter.localAddress(target.address)
        val hold = WifiHold(context)
        try {
            val reader = StatusReader(address, hold.newDatagramSocket())
            return object : StatusSource {
                override fun read() = reader.read()
                override fun close() = try {
                    reader.close()
                } finally {
                    hold.release()
                }
            }
        } catch (e: Exception) {
            hold.release()
            throw e
        }
    }
}
