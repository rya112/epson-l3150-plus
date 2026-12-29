package io.github.rya112.l3150plus.core

import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/** Raised when an address is outside the local network. */
class NotLocalAddressException(address: String) : IOException("$address is not on the local network")

object NetworkPrinter {
    const val PORT = 9100
    /**
     * Data waiting here still goes out before the end of a cancelled job. The system would keep
     * about 500 KB, over a minute of a slow L3150.
     */
    private const val SEND_BUFFER = 128 * 1024
    private const val CONNECT_TIMEOUT_MS = 4_000
    private const val DRAIN_TIMEOUT_MS = 10 * 60_000
    private val RETRY_DELAYS_MS = longArrayOf(0, 1_000, 2_000, 4_000)

    /** Accepts numeric private addresses only: no names are resolved and nothing leaves the network. */
    fun localAddress(text: String): InetAddress {
        val value = text.trim()
        val numeric = IPV4.matches(value) || (':' in value && IPV6.matches(value))
        if (!numeric) throw NotLocalAddressException(value)
        val address = try {
            InetAddress.getByName(value)
        } catch (e: IOException) {
            throw NotLocalAddressException(value)
        }
        if (!isLocal(address)) throw NotLocalAddressException(value)
        return address
    }

    fun isLocal(address: InetAddress): Boolean = when (address) {
        is Inet4Address -> address.isSiteLocalAddress || address.isLinkLocalAddress
        is Inet6Address -> address.isLinkLocalAddress || (address.address[0].toInt() and 0xFE) == 0xFC
        else -> false
    }

    /**
     * Connects, retrying for a few seconds because the printer may be waking its radio.
     * Only the connection is retried. Data is never resent, which would print pages twice.
     */
    fun connect(
        address: InetAddress,
        port: Int = PORT,
        isCancelled: () -> Boolean = { false },
        delays: LongArray = RETRY_DELAYS_MS,
        newSocket: () -> Socket = { Socket() },
    ): Socket {
        if (!isLocal(address)) throw NotLocalAddressException(address.hostAddress ?: "address")
        return connectWithRetry(InetSocketAddress(address, port), isCancelled, newSocket, delays)
    }

    /** A single quick attempt that sends nothing, to find out whether the printer answers. */
    fun answers(address: InetAddress, newSocket: () -> Socket = { Socket() }): Boolean {
        if (!isLocal(address)) return false
        return try {
            connectWithRetry(InetSocketAddress(address, PORT), { false }, newSocket, longArrayOf(0)).close()
            true
        } catch (_: IOException) {
            false
        }
    }

    internal fun connectWithRetry(
        target: InetSocketAddress,
        isCancelled: () -> Boolean,
        newSocket: () -> Socket,
        delays: LongArray = RETRY_DELAYS_MS,
    ): Socket {
        var failure: IOException? = null
        for (delay in delays) {
            if (delay > 0) Thread.sleep(delay)
            if (isCancelled()) throw PrintCancelledException()
            val socket = newSocket()
            try {
                socket.sendBufferSize = SEND_BUFFER
                socket.connect(target, CONNECT_TIMEOUT_MS)
                socket.keepAlive = true
                socket.tcpNoDelay = true
                return socket
            } catch (e: IOException) {
                socket.close()
                failure = e
            }
        }
        throw failure ?: IOException("Could not connect")
    }

    /**
     * Ends a job cleanly: signals the end of the data and waits for the printer to take all of
     * it. The L3150 closes the connection when it is done, which can take minutes, because it
     * reads at the speed it prints. Closing earlier cuts the page, also when cancelling: end the job
     * first, and close the socket only when the printer does not take the data.
     */
    fun finish(socket: Socket, timeoutMs: Int = DRAIN_TIMEOUT_MS) {
        socket.shutdownOutput()
        socket.soTimeout = timeoutMs
        val buffer = ByteArray(256)
        try {
            while (socket.getInputStream().read(buffer) >= 0) Unit
        } catch (_: SocketTimeoutException) {
            // A safety net for firmware that keeps the socket open.
        }
        socket.close()
    }

    private val IPV4 = Regex("""(25[0-5]|2[0-4]\d|1?\d?\d)(\.(25[0-5]|2[0-4]\d|1?\d?\d)){3}""")
    private val IPV6 = Regex("""[0-9A-Fa-f:.]+(%[\w.-]+)?""")
}
