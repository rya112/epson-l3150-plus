package io.github.rya112.l3150plus.printer

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import io.github.rya112.l3150plus.core.NetworkPrinter
import java.io.IOException
import java.io.OutputStream
import java.net.DatagramSocket
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Printer connection that stays on Wi-Fi. When the Wi-Fi has a poor internet link, Android may
 * send traffic over mobile data, where the printer cannot be reached. Asking for the Wi-Fi
 * network explicitly avoids that, and a Wi-Fi lock keeps the radio awake during the job.
 */
class WifiSession private constructor(private val hold: WifiHold, private val socket: Socket) : PrinterSession {
    override val output: OutputStream = socket.getOutputStream().buffered(1 shl 16)

    override fun finish() = NetworkPrinter.finish(socket)

    override fun abort() = socket.close()

    override fun close() {
        try {
            socket.close()
        } finally {
            hold.release()
        }
    }

    companion object {
        private const val REDISCOVERY_MS = 6_000L

        fun open(
            context: Context,
            target: PrinterTarget.Wifi,
            log: PrintLog,
            isCancelled: () -> Boolean,
            onAddressChanged: (PrinterTarget.Wifi) -> Unit,
        ): WifiSession {
            val hold = WifiHold(context)
            try {
                fun connect(address: String): Socket {
                    var attempt = 0
                    return NetworkPrinter.connect(NetworkPrinter.localAddress(address), isCancelled = isCancelled) {
                        log.add("Connecting to $address, attempt ${++attempt}")
                        hold.newSocket()
                    }
                }

                val socket = try {
                    connect(target.address)
                } catch (e: IOException) {
                    if (isCancelled()) throw e
                    log.add("Not connected, ${PrintLog.describe(e)}")
                    val service = target.serviceName ?: throw e
                    log.add("Searching for the printer again")
                    val moved = PrinterDiscovery.find(context, service, REDISCOVERY_MS) ?: throw e
                    if (moved.address == target.address) throw e
                    connect(moved.address).also { onAddressChanged(moved) }
                }
                return WifiSession(hold, socket)
            } catch (e: Exception) {
                hold.release()
                throw e
            }
        }
    }
}

internal class WifiHold(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val found = CompletableFuture<Network>()
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            found.complete(network)
        }
    }

    @Suppress("DEPRECATION") // The low-latency replacement only works with the screen on.
    private val lock = context.applicationContext.getSystemService(WifiManager::class.java)
        .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "l3150plus:print")
        .apply { setReferenceCounted(false) }

    private var released = false

    init {
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        connectivity.requestNetwork(request, callback)
        lock.acquire()
    }

    fun isOnWifi(): Boolean = network() != null

    fun newSocket(): Socket = network()?.socketFactory?.createSocket() ?: Socket()

    fun newDatagramSocket(): DatagramSocket {
        val socket = DatagramSocket()
        try {
            network()?.bindSocket(socket)
            return socket
        } catch (e: IOException) {
            socket.close()
            throw e
        }
    }

    private fun network(): Network? = try {
        found.get(3, TimeUnit.SECONDS)
    } catch (_: TimeoutException) {
        null // For example when this phone is the hotspot the printer uses.
    }

    @Synchronized
    fun release() {
        if (released) return
        released = true
        connectivity.unregisterNetworkCallback(callback)
        if (lock.isHeld) lock.release()
    }
}
