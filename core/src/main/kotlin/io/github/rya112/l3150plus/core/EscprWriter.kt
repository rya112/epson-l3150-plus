package io.github.rya112.l3150plus.core

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * Encodes pages as an ESC/P-R job.
 *
 * Call order: [startJob], then for each page [startPage], [writeRow]*, [endPage], and finally
 * [endJob]. The format is described in docs/PROTOCOL.md.
 */
class EscprWriter(private val out: OutputStream, private val settings: PrintSettings) {
    private enum class State { NEW, IN_JOB, IN_PAGE, DONE }

    private val width = settings.paper.printableWidthPx
    private val height = settings.paper.printableHeightPx
    private val rgb = ByteArray(width * 3)
    private val packed = ByteArray(width * 4 + 8)
    private var state = State.NEW
    private var lastRow = -1

    fun startJob() {
        expect(State.NEW)
        out.write(JOB_PREFIX)
        command('q', "setq") {
            u8(settings.media.code)
            u8(settings.quality.code)
            u8(if (settings.grayscale) 1 else 0)
            u8(settings.brightness)
            u8(settings.contrast)
            u8(0) // saturation
            u8(0); u16(0) // palette: none, pixels are RGB
        }
        command('j', "setj") {
            u32(settings.paper.widthPx)
            u32(settings.paper.heightPx)
            u16(MARGIN_PX)
            u16(MARGIN_PX)
            u32(width)
            u32(height)
            u8(0) // 360 dpi
            u8(if (settings.slow) 1 else 0)
        }
        state = State.IN_JOB
    }

    fun startPage(morePagesFollow: Boolean) {
        expect(State.IN_JOB)
        command('p', "sttp") {}
        command('p', "setn") { u8(if (morePagesFollow) 1 else 0) }
        lastRow = -1
        state = State.IN_PAGE
    }

    /**
     * Writes row [y], read from [pixels] (0xAARRGGBB, already flattened on white) at [offset].
     * Rows must be sent top to bottom. Fully white rows are skipped, as the printer expects.
     */
    fun writeRow(y: Int, pixels: IntArray, offset: Int = 0) {
        expect(State.IN_PAGE)
        require(y in 0 until height) { "Row $y is outside the page" }
        require(y > lastRow) { "Rows must be sent in ascending order" }
        lastRow = y
        if (!fillRow(pixels, offset)) return

        val size = packRow()
        val useRaw = size >= rgb.size
        val data = if (useRaw) rgb else packed
        val length = if (useRaw) rgb.size else size
        header('d', "dsnd", 7 + length)
        out.write(
            byteArrayOf(
                0, 0,
                (y ushr 8).toByte(), y.toByte(),
                if (useRaw) 0 else 1,
                (length ushr 8).toByte(), length.toByte(),
            ),
        )
        out.write(data, 0, length)
    }

    fun endPage() {
        expect(State.IN_PAGE)
        command('p', "endp") { u8(0) }
        state = State.IN_JOB
    }

    fun endJob() {
        expect(State.IN_JOB)
        command('j', "endj") {}
        out.write(JOB_SUFFIX)
        out.flush()
        state = State.DONE
    }

    /** Copies a row into [rgb]. Returns false when it is completely white. */
    private fun fillRow(pixels: IntArray, offset: Int): Boolean {
        var hasInk = false
        var o = 0
        for (i in 0 until width) {
            val p = pixels[offset + i]
            var r = p ushr 16 and 0xFF
            var g = p ushr 8 and 0xFF
            var b = p and 0xFF
            if (settings.grayscale) {
                val luma = (r * 299 + g * 587 + b * 114 + 500) / 1000
                r = luma; g = luma; b = luma
            }
            if (r and g and b != 0xFF) hasInk = true
            rgb[o++] = r.toByte()
            rgb[o++] = g.toByte()
            rgb[o++] = b.toByte()
        }
        return hasInk
    }

    /**
     * Run-length encoding over whole pixels. A control byte below 0x80 is followed by n + 1
     * literal pixels; from 0x80 up, one pixel is repeated 257 - n times.
     */
    private fun packRow(): Int {
        var n = 0
        var i = 0
        while (i < width) {
            val run = runLength(i, MAX_RUN)
            if (run >= 2) {
                packed[n++] = (257 - run).toByte()
                n = copyPixels(i, 1, n)
                i += run
            } else {
                val start = i
                i++
                while (i < width && i - start < MAX_LITERAL && runLength(i, 2) < 2) i++
                packed[n++] = (i - start - 1).toByte()
                n = copyPixels(start, i - start, n)
            }
        }
        return n
    }

    private fun runLength(start: Int, max: Int): Int {
        val a = start * 3
        var count = 1
        while (count < max && start + count < width) {
            val b = (start + count) * 3
            if (rgb[a] != rgb[b] || rgb[a + 1] != rgb[b + 1] || rgb[a + 2] != rgb[b + 2]) break
            count++
        }
        return count
    }

    private fun copyPixels(start: Int, count: Int, at: Int): Int {
        System.arraycopy(rgb, start * 3, packed, at, count * 3)
        return at + count * 3
    }

    private fun expect(expected: State) = check(state == expected) { "Expected $expected but was $state" }

    private fun header(group: Char, name: String, length: Int) {
        out.write(0x1B)
        out.write(group.code)
        for (shift in 0..24 step 8) out.write(length ushr shift and 0xFF) // little endian
        out.write(name.toByteArray(Charsets.US_ASCII))
    }

    private fun command(group: Char, name: String, body: Payload.() -> Unit) {
        val payload = Payload().apply(body).bytes.toByteArray()
        header(group, name, payload.size)
        out.write(payload)
    }

    /** Command payloads are big endian. */
    private class Payload {
        val bytes = ByteArrayOutputStream()
        fun u8(v: Int) = bytes.write(v)
        fun u16(v: Int) { u8(v ushr 8); u8(v) }
        fun u32(v: Int) { u16(v ushr 16); u16(v) }
    }

    internal companion object {
        private const val MAX_RUN = 129
        private const val MAX_LITERAL = 128

        /** A job that only holds the remote command [name]. */
        fun remoteJob(name: String, vararg data: Int): ByteArray =
            LEAVE_PACKET_MODE + RESET + ENTER_REMOTE + remote(name, *data) + EXIT_REMOTE + JOB_SUFFIX

        private fun remote(name: String, vararg data: Int): ByteArray =
            name.toByteArray(Charsets.US_ASCII) +
                byteArrayOf(data.size.toByte(), (data.size ushr 8).toByte()) +
                data.map { it.toByte() }.toByteArray()

        private val LEAVE_PACKET_MODE = byteArrayOf(0, 0, 0, 0x1B, 1) +
            "@EJL 1284.4\n@EJL     \n".toByteArray(Charsets.US_ASCII)
        private val RESET = byteArrayOf(0x1B, '@'.code.toByte())
        private val ENTER_REMOTE = "\u001B(R".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(8, 0, 0) + "REMOTE1".toByteArray(Charsets.US_ASCII)
        private val EXIT_REMOTE = byteArrayOf(0x1B, 0, 0, 0)
        private val ENTER_ESCPR = "\u001B(R".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(6, 0, 0) + "ESCPR".toByteArray(Charsets.US_ASCII)

        private val JOB_PREFIX: ByteArray =
            LEAVE_PACKET_MODE + RESET + ENTER_REMOTE +
                // Job time. A constant keeps the output reproducible and leaks nothing.
                remote("TI", 0, 0x07, 0x6C, 1, 1, 1, 1, 1) +
                remote("JS", 0, 0, 0, 0) +
                remote("JH", 0, 0, 0, 0, 0, 0, *"ESCPRLib".map { it.code }.toIntArray()) +
                remote("HD", 0, 3, 4) +
                remote("PP", 0, 1, 0xFF) +
                EXIT_REMOTE + ENTER_ESCPR

        private val JOB_SUFFIX: ByteArray = RESET + ENTER_REMOTE + remote("JE", 0) + EXIT_REMOTE
    }
}
