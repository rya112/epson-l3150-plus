package io.github.rya112.l3150plus.core

/** Minimal independent reader for ESC/P-R jobs, used to check what the encoder produced. */
class EscprDecoder(private val data: ByteArray) {
    data class Command(val group: Char, val name: String, val payload: ByteArray)
    class Page(val moreFollow: Boolean, val rows: MutableMap<Int, IntArray> = sortedMapOf())

    val commands: List<Command>
    val pages = mutableListOf<Page>()

    init {
        var i = indexOf("ESCPR".toByteArray(), after = indexOf(byteArrayOf(0x1B, 0, 0, 0), 0)) + 5
        val list = mutableListOf<Command>()
        while (true) {
            check(data[i].toInt() == 0x1B) { "Missing ESC at $i" }
            val length = (0..3).sumOf { u8(i + 2 + it) shl (8 * it) }
            val name = String(data, i + 6, 4)
            list += Command(data[i + 1].toInt().toChar(), name, data.copyOfRange(i + 10, i + 10 + length))
            i += 10 + length
            if (name == "endj") break
        }
        commands = list
        for (c in list) when (c.name) {
            "setn" -> pages += Page(c.payload[0].toInt() == 1)
            "dsnd" -> pages.last().rows[c.payload.be(2)] = unpack(c.payload)
        }
    }

    private fun unpack(p: ByteArray): IntArray {
        val body = p.copyOfRange(7, p.size)
        check(body.size == p.be(5))
        fun pixel(at: Int) = (body[at].toInt() and 0xFF shl 16) or (body[at + 1].toInt() and 0xFF shl 8) or
            (body[at + 2].toInt() and 0xFF)
        if (p[4].toInt() == 0) return IntArray(body.size / 3) { pixel(it * 3) }
        val out = ArrayList<Int>()
        var i = 0
        while (i < body.size) {
            val n = body[i++].toInt() and 0xFF
            if (n >= 0x80) {
                val v = pixel(i); i += 3
                repeat(257 - n) { out += v }
            } else {
                repeat(n + 1) { out += pixel(i); i += 3 }
            }
        }
        return out.toIntArray()
    }

    private fun ByteArray.be(at: Int) = (this[at].toInt() and 0xFF shl 8) or (this[at + 1].toInt() and 0xFF)
    private fun u8(at: Int) = data[at].toInt() and 0xFF
    private fun indexOf(needle: ByteArray, after: Int): Int =
        (after..data.size - needle.size).first { s -> needle.indices.all { data[s + it] == needle[it] } }
}
