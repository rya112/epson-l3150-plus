package io.github.rya112.l3150plus.core

import java.io.OutputStream
import java.util.Locale

/** What a PDF needs to know about a JPEG. */
class JpegInfo(val width: Int, val height: Int, val components: Int) {
    companion object {
        /** Null when [data] is not a JPEG with a known number of colors. */
        fun read(data: ByteArray): JpegInfo? {
            fun byte(i: Int) = data[i].toInt() and 0xFF
            fun short(i: Int) = (byte(i) shl 8) or byte(i + 1)
            if (data.size < 4 || short(0) != 0xFFD8) return null
            var i = 2
            while (i + 9 < data.size && byte(i) == 0xFF) {
                val marker = byte(i + 1)
                // All start of frame markers, without the tables that share their range.
                if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                    val info = JpegInfo(width = short(i + 7), height = short(i + 5), components = byte(i + 9))
                    return info.takeIf { it.width > 0 && it.height > 0 && (it.components == 1 || it.components == 3) }
                }
                if (marker == 0xDA) return null
                i += 2 + short(i + 2)
            }
            return null
        }
    }
}

/** [turns] counts quarter turns to the right. [jpeg] is only read when its page is written. */
class PdfPage(val dpi: Int, val turns: Int = 0, val jpeg: () -> ByteArray)

/** Puts JPEG images in a PDF, one per page, without compressing them again. */
object ImagePdf {
    fun write(pages: List<PdfPage>, output: OutputStream) {
        require(pages.isNotEmpty())
        var position = 0L
        val offsets = mutableListOf<Long>()
        fun put(bytes: ByteArray) {
            output.write(bytes)
            position += bytes.size
        }
        fun put(text: String) = put(text.toByteArray(Charsets.ISO_8859_1))
        fun startObject() {
            offsets += position
            put("${offsets.size} 0 obj\n")
        }

        // Objects 1 and 2 are the catalog and the list of pages. Each image then takes three.
        fun pageObject(index: Int) = 3 + index * 3
        put("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n")
        startObject()
        put("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        startObject()
        put("<< /Type /Pages /Count ${pages.size} /Kids [${pages.indices.joinToString(" ") { "${pageObject(it)} 0 R" }}] >>\nendobj\n")
        pages.forEachIndexed { index, source ->
            val image = source.jpeg()
            val info = requireNotNull(JpegInfo.read(image)) { "Not a JPEG" }
            val page = pageObject(index)
            val width = points(info.width, source.dpi)
            val height = points(info.height, source.dpi)
            startObject()
            put("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $width $height] /Rotate ${source.turns.mod(4) * 90} /Contents ${page + 1} 0 R ")
            put("/Resources << /XObject << /Scan ${page + 2} 0 R >> >> >>\nendobj\n")
            val content = "q $width 0 0 $height 0 0 cm /Scan Do Q"
            startObject()
            put("<< /Length ${content.length} >>\nstream\n$content\nendstream\nendobj\n")
            startObject()
            put("<< /Type /XObject /Subtype /Image /Width ${info.width} /Height ${info.height} /BitsPerComponent 8 ")
            put("/ColorSpace /${if (info.components == 1) "DeviceGray" else "DeviceRGB"} /Filter /DCTDecode /Length ${image.size} >>\nstream\n")
            put(image)
            put("\nendstream\nendobj\n")
        }
        val table = position
        put("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { put("%010d 00000 n \n".format(Locale.ROOT, it)) }
        put("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$table\n%%EOF\n")
        output.flush()
    }

    private fun points(pixels: Int, dpi: Int) = "%.2f".format(Locale.ROOT, pixels * 72.0 / dpi)
}
