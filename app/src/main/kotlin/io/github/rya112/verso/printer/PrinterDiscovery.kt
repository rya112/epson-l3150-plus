package io.github.rya112.verso.printer

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import io.github.rya112.verso.core.NetworkPrinter
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Finds Epson printers announced on the local network through mDNS. */
object PrinterDiscovery {
    private const val SERVICE_TYPE = "_pdl-datastream._tcp."

    fun printers(context: Context): Flow<PrinterTarget.Wifi> = callbackFlow {
        val manager = context.getSystemService(NsdManager::class.java)
        val pending = ArrayDeque<NsdServiceInfo>()
        var resolving = false

        // Older Android versions resolve one service at a time.
        fun resolveNext() {
            val service = synchronized(pending) {
                if (resolving) return
                val next = pending.removeFirstOrNull() ?: return
                resolving = true
                next
            }
            @Suppress("DEPRECATION")
            manager.resolveService(service, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = done()

                override fun onServiceResolved(info: NsdServiceInfo) {
                    val address = info.host
                    if (address != null && NetworkPrinter.isLocal(address)) {
                        address.hostAddress?.let { trySend(PrinterTarget.Wifi(it, info.serviceName)) }
                    }
                    done()
                }

                private fun done() {
                    synchronized(pending) { resolving = false }
                    resolveNext()
                }
            })
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                if (!info.serviceName.contains("epson", ignoreCase = true)) return
                synchronized(pending) { pending.addLast(info) }
                resolveNext()
            }

            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStopDiscoveryFailed(type: String, errorCode: Int) = Unit
            override fun onStartDiscoveryFailed(type: String, errorCode: Int) {
                close()
            }
        }
        manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose { runCatching { manager.stopServiceDiscovery(listener) } }
    }

    /** Blocking lookup of a printer seen before. */
    fun find(context: Context, serviceName: String, timeoutMs: Long): PrinterTarget.Wifi? = runBlocking {
        withTimeoutOrNull(timeoutMs) {
            runCatching { printers(context).first { it.serviceName == serviceName } }.getOrNull()
        }
    }
}
