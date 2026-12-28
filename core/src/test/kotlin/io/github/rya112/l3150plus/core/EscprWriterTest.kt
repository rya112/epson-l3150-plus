package io.github.rya112.l3150plus.core

import java.io.ByteArrayOutputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class EscprWriterTest {
    private val white = 0xFFFFFFFF.toInt()

    private fun encode(settings: PrintSettings = PrintSettings(), body: EscprWriter.() -> Unit): EscprDecoder {
        val out = ByteArrayOutputStream()
        EscprWriter(out, settings).apply { startJob(); body(); endJob() }
        return EscprDecoder(out.toByteArray())
    }

    private fun EscprDecoder.hex(name: String) =
        commands.first { it.name == name }.payload.joinToString("") { "%02x".format(it) }

    @Test
    fun jobHeaderMatchesReferenceValuesForA4() {
        val job = encode { startPage(false); endPage() }
        assertEquals("000100000000000000", job.hex("setq"))
        assertEquals("00000ba000001071002a002a00000b4c0000101d0000", job.hex("setj"))
    }

    @Test
    fun settingsReachTheHeader() {
        val job = encode(PrintSettings(media = Media.PHOTO_GLOSSY, quality = Quality.HIGH, grayscale = true, slow = true)) {
            startPage(false); endPage()
        }
        assertEquals("340201000000000000", job.hex("setq"))
        assertTrue(job.hex("setj").endsWith("0001"))
    }

    @Test
    fun brightnessAndContrastAreSignedBytes() {
        fun header(brightness: Int, contrast: Int) =
            encode(PrintSettings(brightness = brightness, contrast = contrast)) { startPage(false); endPage() }.hex("setq")
        assertEquals("00010019ce00000000", header(25, -50))
        assertEquals("000100807f00000000", header(-128, 127))
        assertFailsWith<IllegalArgumentException> { header(128, 0) }
        assertFailsWith<IllegalArgumentException> { header(0, -129) }
    }

    @Test
    fun rowsSurviveTheRoundTrip() {
        val width = Paper.A6.printableWidthPx
        val random = Random(7)
        val rows = listOf(
            IntArray(width) { if (it in 10..400) 0xFF112233.toInt() else white },
            IntArray(width) { random.nextInt() or 0xFF000000.toInt() }, // noise: sent uncompressed
            IntArray(width) { 0xFF000000.toInt() or (it / 3) },
            IntArray(width) { if (it % 2 == 0) white else 0xFF000000.toInt() },
            IntArray(width) { if (it == width - 1) 0xFF000000.toInt() else white },
        )
        val job = encode(PrintSettings(paper = Paper.A6)) {
            startPage(false)
            rows.forEachIndexed { y, row -> writeRow(y * 5, row) }
            endPage()
        }
        rows.forEachIndexed { y, row ->
            assertContentEquals(row.map { it and 0xFFFFFF }.toIntArray(), job.pages[0].rows[y * 5])
        }
    }

    @Test
    fun whiteRowsAreSkippedAndPagesAreFlagged() {
        val job = encode {
            startPage(true); writeRow(0, IntArray(Paper.A4.printableWidthPx) { white }); endPage()
            startPage(false); endPage()
        }
        assertEquals(listOf(true, false), job.pages.map { it.moreFollow })
        assertTrue(job.pages.all { it.rows.isEmpty() })
    }

    @Test
    fun grayscaleRemovesColour() {
        val job = encode(PrintSettings(grayscale = true)) {
            startPage(false)
            writeRow(0, IntArray(Paper.A4.printableWidthPx) { 0xFFFF0000.toInt() })
            endPage()
        }
        assertTrue(job.pages[0].rows.getValue(0).all { it == 0x4C4C4C })
    }

    @Test
    fun rejectsRowsOutOfOrder() {
        val row = IntArray(Paper.A4.printableWidthPx)
        val writer = EscprWriter(ByteArrayOutputStream(), PrintSettings())
        writer.startJob()
        writer.startPage(false)
        writer.writeRow(5, row)
        assertFailsWith<IllegalArgumentException> { writer.writeRow(5, row) }
        assertFailsWith<IllegalStateException> { writer.endJob() }
    }
}
