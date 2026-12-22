package io.github.rya112.l3150plus.printer

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build

enum class UsbStatus {
    /** This phone cannot act as a USB host. */
    UNSUPPORTED,

    /** Nothing is connected, or the phone is not powering the port. */
    NOTHING,

    /** Something is connected, but it does not offer a printer interface. */
    NOT_A_PRINTER,
    READY,
}

/** Tells what Android sees on the USB port. Needs no permission and never talks to the device. */
object UsbInspector {
    fun status(context: Context): UsbStatus = when {
        UsbSession.isConnected(context) -> UsbStatus.READY
        devices(context).isNotEmpty() -> UsbStatus.NOT_A_PRINTER
        !context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST) -> UsbStatus.UNSUPPORTED
        else -> UsbStatus.NOTHING
    }

    /** Plain text for bug reports. Serial numbers are left out. */
    fun report(context: Context): String = buildString {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        appendLine("L3150 Plus $version, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("USB host: ${context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)}")
        val devices = devices(context)
        appendLine("USB devices: ${devices.size}")
        for (device in devices) {
            appendLine("- %04X:%04X %s".format(device.vendorId, device.productId, device.productName ?: "?"))
            for (i in 0 until device.interfaceCount) {
                val item = device.getInterface(i)
                append("  interface ${item.id}.${item.alternateSetting}: ")
                append("class ${item.interfaceClass}/${item.interfaceSubclass}/${item.interfaceProtocol},")
                for (e in 0 until item.endpointCount) {
                    val endpoint = item.getEndpoint(e)
                    val direction = if (endpoint.direction == UsbConstants.USB_DIR_OUT) "out" else "in"
                    append(" $direction(type ${endpoint.type})")
                }
                appendLine()
            }
        }
    }.trimEnd()

    private fun devices(context: Context): List<UsbDevice> =
        context.getSystemService(UsbManager::class.java)?.deviceList?.values?.toList().orEmpty()
}
