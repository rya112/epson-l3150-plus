package io.github.rya112.l3150plus.printer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbRequest
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.rya112.l3150plus.core.PrintCancelledException
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Printer connected to the phone with a USB cable and an OTG adapter. */
class UsbSession private constructor(
    private val connection: UsbDeviceConnection,
    private val usbInterface: UsbInterface,
    endpoint: UsbEndpoint,
    isCancelled: () -> Boolean,
) : PrinterSession {
    override val output: OutputStream = UsbOutputStream(connection, endpoint, isCancelled).buffered(CHUNK)

    override fun finish() = output.flush()

    /** Writes poll for cancellation. Closing the device under a pending request is not safe. */
    override fun abort() = Unit

    override fun close() {
        connection.releaseInterface(usbInterface)
        connection.close()
    }

    companion object {
        private const val EPSON_VENDOR_ID = 0x04B8
        private const val IPP_OVER_USB = 4
        private const val CHUNK = 16 * 1024
        private const val ACTION_PERMISSION = "io.github.rya112.l3150plus.USB_PERMISSION"

        private class Port(val device: UsbDevice, val usbInterface: UsbInterface, val endpoint: UsbEndpoint)

        fun isConnected(context: Context): Boolean = findPort(context) != null

        fun open(context: Context, isCancelled: () -> Boolean): UsbSession {
            val manager = context.getSystemService(UsbManager::class.java)
            val port = findPort(context) ?: throw UsbPrinterMissingException()
            if (!manager.hasPermission(port.device)) requestPermission(context, manager, port.device, isCancelled)
            val connection = manager.openDevice(port.device) ?: throw IOException("Could not open the USB printer")
            if (!connection.claimInterface(port.usbInterface, true)) {
                connection.close()
                throw IOException("The USB printer is busy")
            }
            // Printers often offer several protocols as alternates of one interface.
            connection.setInterface(port.usbInterface)
            return UsbSession(connection, port.usbInterface, port.endpoint, isCancelled)
        }

        private fun findPort(context: Context): Port? {
            val manager = context.getSystemService(UsbManager::class.java) ?: return null
            // The interface is what matters. Epson comes first in case a hub has other printers.
            for (device in manager.deviceList.values.sortedBy { it.vendorId != EPSON_VENDOR_ID }) {
                for (i in 0 until device.interfaceCount) {
                    val candidate = device.getInterface(i)
                    if (candidate.interfaceClass != UsbConstants.USB_CLASS_PRINTER) continue
                    if (candidate.interfaceProtocol == IPP_OVER_USB) continue
                    for (e in 0 until candidate.endpointCount) {
                        val endpoint = candidate.getEndpoint(e)
                        val isBulkOut = endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                            endpoint.direction == UsbConstants.USB_DIR_OUT
                        if (isBulkOut) return Port(device, candidate, endpoint)
                    }
                }
            }
            return null
        }

        private fun requestPermission(context: Context, manager: UsbManager, device: UsbDevice, isCancelled: () -> Boolean) {
            val answered = CountDownLatch(1)
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = answered.countDown()
            }
            ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION_PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED)
            try {
                // The system fills in the answer, so the intent must be mutable. It is explicit.
                val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val intent = Intent(ACTION_PERMISSION).setPackage(context.packageName)
                manager.requestPermission(device, PendingIntent.getBroadcast(context, 0, intent, flags))
                while (!answered.await(500, TimeUnit.MILLISECONDS)) {
                    if (isCancelled()) throw PrintCancelledException()
                }
            } finally {
                context.unregisterReceiver(receiver)
            }
            // The broadcast is only a wake-up call; the real answer comes from the system.
            if (!manager.hasPermission(device)) throw UsbPermissionException()
        }
    }

    /**
     * Uses queued requests because a timed-out bulkTransfer does not say how much was sent, and
     * guessing would corrupt the page. A queued request simply stays pending while the printer
     * is busy or out of paper.
     */
    private class UsbOutputStream(
        private val connection: UsbDeviceConnection,
        private val endpoint: UsbEndpoint,
        private val isCancelled: () -> Boolean,
    ) : OutputStream() {
        private val chunk = ByteBuffer.allocateDirect(CHUNK)

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            var sent = 0
            while (sent < len) {
                val size = minOf(CHUNK, len - sent)
                chunk.clear()
                chunk.put(b, off + sent, size)
                chunk.flip()
                sent += send(chunk)
            }
        }

        private fun send(buffer: ByteBuffer): Int {
            val request = UsbRequest()
            if (!request.initialize(connection, endpoint)) throw IOException("USB transfer could not start")
            try {
                if (!request.queue(buffer)) throw IOException("USB transfer failed")
                while (true) {
                    try {
                        connection.requestWait(500) ?: throw IOException("USB transfer failed")
                        if (buffer.position() == 0) throw IOException("The printer was disconnected")
                        return buffer.position()
                    } catch (_: TimeoutException) {
                        if (isCancelled()) {
                            request.cancel()
                            // The buffer belongs to the system until the cancelled request returns.
                            runCatching { connection.requestWait(1_000) }
                            throw PrintCancelledException()
                        }
                    }
                }
            } finally {
                request.close()
            }
        }
    }
}
