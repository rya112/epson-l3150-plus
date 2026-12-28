package io.github.rya112.l3150plus.core

import kotlin.test.Test
import kotlin.test.assertEquals

class MaintenanceTaskTest {
    private fun hex(task: MaintenanceTask) = task.bytes().joinToString("") { "%02x".format(it) }

    /** The bytes that worked on a real L3150. */
    private fun expected(command: String) =
        "0000001b0140454a4c20313238342e340a40454a4c20202020200a1b40" +
            "1b2852080000" + "52454d4f544531" + command + "1b000000" +
            "1b40" + "1b2852080000" + "52454d4f544531" + "4a45010000" + "1b000000"

    @Test
    fun matchesWhatThePrinterAccepted() {
        assertEquals(expected("4e4302000000"), hex(MaintenanceTask.NOZZLE_CHECK))
        assertEquals(expected("434802000000"), hex(MaintenanceTask.HEAD_CLEANING))
    }
}
