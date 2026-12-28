package io.github.rya112.l3150plus.core

/** Things the printer does by itself when asked. Described in docs/PROTOCOL.md. */
enum class MaintenanceTask(private val command: String) {
    /** Prints one sheet that shows clogged nozzles. */
    NOZZLE_CHECK("NC"),

    /** Uses ink. The printer must not be turned off meanwhile, and its status does not show the end. */
    HEAD_CLEANING("CH");

    /** The whole stream to send, which is a job of its own. */
    fun bytes(): ByteArray = EscprWriter.remoteJob(command, 0, 0)
}
