package io.github.rya112.l3150plus.core

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/** What the printer says it is doing. */
enum class PrinterStatus {
    IDLE, BUSY, OUT_OF_PAPER,

    /** A paper jam or an open cover. */
    NEEDS_ATTENTION,

    /** Nothing is wrong, but the printer does not say whether it is printing, as over USB. */
    OK,
}

/** The answer to GET_PORT_STATUS, as the USB printer class defines it. */
object UsbPortStatus {
    private const val NO_ERROR = 0x08
    private const val SELECTED = 0x10
    private const val PAPER_EMPTY = 0x20

    /** Null when the answer makes no sense, so that it does not cause a false warning. */
    fun parse(value: Int): PrinterStatus? = when {
        value and PAPER_EMPTY != 0 -> PrinterStatus.OUT_OF_PAPER
        value and NO_ERROR != 0 -> PrinterStatus.OK
        value and SELECTED != 0 -> PrinterStatus.NEEDS_ATTENTION
        else -> null
    }
}

/**
 * Asks a network printer for its status with SNMP, reading two values of the standard printer
 * MIB. It never changes anything in the printer. Answers get lost often, above all while
 * printing, so a missing one means "unknown" and never an error.
 */
class StatusReader(address: InetAddress, private val socket: DatagramSocket, port: Int = PORT) : Closeable {
    private var id = 0

    /** The values behind the last answer, for the print log. Null when there was none. */
    var raw: String? = null
        private set

    init {
        if (!NetworkPrinter.isLocal(address)) throw NotLocalAddressException(address.hostAddress ?: "address")
        // A connected socket only takes answers from the printer.
        socket.connect(address, port)
        socket.soTimeout = TIMEOUT_MS
    }

    /** Blocks for a moment. Returns null when there is no usable answer. */
    fun read(): PrinterStatus? = try {
        raw = null
        id = id % 0x7FFF + 1
        val request = Snmp.request(id)
        socket.send(DatagramPacket(request, request.size))
        val answer = DatagramPacket(ByteArray(1500), 1500)
        var status: PrinterStatus? = null
        var left = MAX_LATE_ANSWERS
        while (status == null && left-- > 0) {
            answer.length = 1500
            socket.receive(answer)
            val values = Snmp.values(answer.data.copyOf(answer.length), id)
            raw = values?.toString()
            status = values?.status
        }
        status
    } catch (_: IOException) {
        null
    }

    override fun close() = socket.close()

    private companion object {
        const val PORT = 161
        const val TIMEOUT_MS = 1_500
        const val MAX_LATE_ANSWERS = 4
    }
}

/** The little of SNMP version 1 that [StatusReader] needs. */
internal object Snmp {
    private const val INTEGER = 0x02
    private const val TEXT = 0x04
    private const val NULL = 0x05
    private const val OBJECT_ID = 0x06
    private const val SEQUENCE = 0x30
    private const val GET = 0xA0
    private const val RESPONSE = 0xA2

    // hrPrinterStatus.1 and hrPrinterDetectedErrorState.1
    private val STATUS = byteArrayOf(0x2B, 6, 1, 2, 1, 25, 3, 5, 1, 1, 1)
    private val ERRORS = byteArrayOf(0x2B, 6, 1, 2, 1, 25, 3, 5, 1, 2, 1)

    private const val STATUS_IDLE = 3
    private const val ERROR_NO_PAPER = 0x40

    /** Jam and open door, as RFC 2790 defines them. Not seen on a real L3150 yet. */
    private const val ERROR_ATTENTION = 0x04 or 0x08

    fun request(id: Int): ByteArray {
        val zero = item(INTEGER, byteArrayOf(0))
        val names = item(SEQUENCE, item(OBJECT_ID, STATUS), item(NULL)) + item(SEQUENCE, item(OBJECT_ID, ERRORS), item(NULL))
        val number = item(INTEGER, byteArrayOf((id ushr 8).toByte(), id.toByte()))
        return item(
            SEQUENCE,
            zero,
            item(TEXT, "public".toByteArray(Charsets.US_ASCII)),
            item(GET, number, zero, zero, item(SEQUENCE, names)),
        )
    }

    class Values(private val state: Int, private val errors: ByteArray) {
        val status: PrinterStatus
            get() {
                val first = errors.firstOrNull()?.toInt() ?: 0
                return when {
                    // First, because loading paper would not solve it.
                    first and ERROR_ATTENTION != 0 -> PrinterStatus.NEEDS_ATTENTION
                    first and ERROR_NO_PAPER != 0 -> PrinterStatus.OUT_OF_PAPER
                    state == STATUS_IDLE -> PrinterStatus.IDLE
                    else -> PrinterStatus.BUSY
                }
            }

        override fun toString() = "$state/" + errors.joinToString("") { "%02x".format(it) }
    }

    fun status(answer: ByteArray, id: Int): PrinterStatus? = values(answer, id)?.status

    /** Returns null for anything but a complete answer to request [id]. */
    fun values(answer: ByteArray, id: Int): Values? = try {
        val message = Reader(answer).enter(SEQUENCE)
        message.next(INTEGER)
        message.next(TEXT)
        val body = message.enter(RESPONSE)
        val sameRequest = number(body.next(INTEGER)) == id
        val failed = number(body.next(INTEGER)) != 0
        body.next(INTEGER)
        val values = body.enter(SEQUENCE)
        val first = values.enter(SEQUENCE)
        val second = values.enter(SEQUENCE)
        val expected = first.next(OBJECT_ID).contentEquals(STATUS) && second.next(OBJECT_ID).contentEquals(ERRORS)
        if (!sameRequest || failed || !expected) {
            null
        } else {
            Values(number(first.next(INTEGER)), second.next(TEXT))
        }
    } catch (_: MalformedAnswer) {
        null
    }

    /** All items here are shorter than 128 bytes, so the length always fits in one byte. */
    private fun item(type: Int, vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(type)
        out.write(parts.sumOf { it.size })
        parts.forEach { out.write(it, 0, it.size) }
        return out.toByteArray()
    }

    private fun number(bytes: ByteArray): Int {
        if (bytes.isEmpty() || bytes.size > 4) throw MalformedAnswer()
        return bytes.drop(1).fold(bytes[0].toInt()) { value, b -> value shl 8 or (b.toInt() and 0xFF) }
    }

    private class MalformedAnswer : Exception()

    private class Reader(private val bytes: ByteArray) {
        private var at = 0

        fun enter(type: Int) = Reader(next(type))

        fun next(type: Int): ByteArray {
            if (byte() != type) throw MalformedAnswer()
            var length = byte()
            if (length > 0x80) {
                val count = length - 0x80
                if (count > 2) throw MalformedAnswer()
                length = 0
                repeat(count) { length = length shl 8 or byte() }
            } else if (length == 0x80) {
                throw MalformedAnswer()
            }
            if (length > bytes.size - at) throw MalformedAnswer()
            return bytes.copyOfRange(at, at + length).also { at += length }
        }

        private fun byte(): Int = if (at < bytes.size) bytes[at++].toInt() and 0xFF else throw MalformedAnswer()
    }
}
