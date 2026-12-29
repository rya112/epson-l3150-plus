package io.github.rya112.l3150plus.core

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class PrinterStatusTest {
    /** Answer of a real L3150 to request 1, with the two values it gave in each situation. */
    private fun answer(status: Int, errors: Int, id: Int = 1) = hex(
        "303d02010004067075626c6963a2300202%04x02010002010030243010060b2b060102011903050101010201%02x".format(id, status) +
            "3010060b2b060102011903050102010401%02x".format(errors),
    )

    private fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun asksForBothValuesAtOnce() {
        val expected = "303b02010004067075626c6963a02e020200010201000201003022300f060b2b060102011903050101010500" +
            "300f060b2b060102011903050102010500"
        assertEquals(expected, Snmp.request(1).joinToString("") { "%02x".format(it) })
    }

    @Test
    fun understandsWhatThePrinterAnswered() {
        assertEquals(PrinterStatus.IDLE, Snmp.status(answer(3, 0x00), 1))
        assertEquals(PrinterStatus.BUSY, Snmp.status(answer(4, 0x00), 1))
        assertEquals(PrinterStatus.OUT_OF_PAPER, Snmp.status(answer(1, 0x42), 1))
    }

    /** Values from RFC 2790, not from a real printer. */
    @Test
    fun jamsAndOpenCoversNeedAttention() {
        assertEquals(PrinterStatus.NEEDS_ATTENTION, Snmp.status(answer(1, 0x04), 1))
        assertEquals(PrinterStatus.NEEDS_ATTENTION, Snmp.status(answer(1, 0x08), 1))
        assertEquals(PrinterStatus.NEEDS_ATTENTION, Snmp.status(answer(1, 0x46), 1))
        assertEquals(PrinterStatus.BUSY, Snmp.status(answer(1, 0x02), 1))
    }

    /** Values from the USB printer class specification. */
    @Test
    fun understandsTheUsbPortStatus() {
        assertEquals(PrinterStatus.OK, UsbPortStatus.parse(0x18))
        assertEquals(PrinterStatus.OUT_OF_PAPER, UsbPortStatus.parse(0x38))
        assertEquals(PrinterStatus.OUT_OF_PAPER, UsbPortStatus.parse(0x30))
        assertEquals(PrinterStatus.NEEDS_ATTENTION, UsbPortStatus.parse(0x10))
        assertNull(UsbPortStatus.parse(0))
    }

    @Test
    fun anythingElseIsUnknown() {
        val good = answer(3, 0)
        assertNull(Snmp.status(good, 2))
        for (length in good.indices) assertNull(Snmp.status(good.copyOf(length), 1), "$length bytes")
        for (i in good.indices) Snmp.status(good.copyOf().also { it[i] = 0xFF.toByte() }, 1) // Must not throw.
    }

    @Test
    fun skipsLateAnswersAndSurvivesSilence() {
        val here = InetAddress.getLoopbackAddress()
        DatagramSocket(0, here).use { printer ->
            val server = thread {
                val packet = DatagramPacket(ByteArray(500), 500)
                printer.receive(packet)
                for (reply in listOf(answer(3, 0, id = 0x7000), answer(1, 0x42, id = 1))) {
                    printer.send(DatagramPacket(reply, reply.size, packet.socketAddress))
                }
            }
            // The loopback address stands in for a private one.
            val socket = object : DatagramSocket(0, here) {
                override fun connect(address: InetAddress, port: Int) = super.connect(here, port)
            }
            StatusReader(InetAddress.getByName("192.168.0.50"), socket, printer.localPort).use {
                assertEquals(PrinterStatus.OUT_OF_PAPER, it.read())
                assertEquals("1/42", it.raw)
                server.join(5_000)
                assertNull(it.read())
                assertNull(it.raw)
            }
        }
    }

    @Test
    fun onlyAsksPrintersOnTheLocalNetwork() {
        DatagramSocket().use { socket ->
            assertFailsWith<NotLocalAddressException> { StatusReader(InetAddress.getByName("8.8.8.8"), socket) }
        }
    }
}
