package io.github.rya112.l3150plus.printer

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import io.github.rya112.l3150plus.core.FlipProfile
import io.github.rya112.l3150plus.core.LayoutMode
import io.github.rya112.l3150plus.core.LayoutOptions
import io.github.rya112.l3150plus.core.Media
import io.github.rya112.l3150plus.core.Paper
import io.github.rya112.l3150plus.core.PrintSettings
import io.github.rya112.l3150plus.core.Quality
import io.github.rya112.l3150plus.core.SheetPlanner
import io.github.rya112.l3150plus.document.DocumentSource
import io.github.rya112.l3150plus.document.PageSize
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class JobFileTest {
    private val folder = createTempDirectory("job").toFile()
    private val file = File(folder, "job")
    private val copy = File(folder, "copy").apply { writeText("content") }
    private var time = 1_000_000_000_000L
    private val store = JobFile(file) { time }

    private class FakeDocument(override val files: List<File>) : DocumentSource {
        override val name = "Relatório.pdf"
        override val pageCount = 5
        override fun size(page: Int) = PageSize(1.0, 1.0)
        override fun draw(page: Int, target: Bitmap, clip: Rect, matrix: Matrix) = Unit
        override fun close() = Unit
    }

    private fun job(files: List<File> = listOf(copy)): JobRequest {
        val flip = FlipProfile(reverseOrder = true, rotateBack = true)
        val sheets = SheetPlanner.sheets((0 until 5).toList(), LayoutOptions(LayoutMode.BOOKLET, fill = true)) { false }
        val settings = PrintSettings(Paper.A5, Media.MATTE, Quality.HIGH, grayscale = true, slow = true, brightness = -20, contrast = 30)
        return JobRequest(FakeDocument(files), settings, SheetPlanner.passes(sheets, 1, flip), flip, PrinterTarget.Usb)
    }

    @AfterTest
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun bringsEverythingBack() {
        val job = job()
        store.save(job, JobPosition(0, 1))
        val position = JobPosition(pass = 2, sent = 1, waiting = true)
        store.save(job, position)
        val expected = SavedJob("Relatório.pdf", listOf(copy), job.settings, job.passes, job.flip, position)
        assertEquals(expected, JobFile(file) { time }.load())
    }

    @Test
    fun givesUpAfterADay() {
        store.save(job(), JobPosition(0, 0))
        time += JobFile.LIMIT_MS
        assertNotNull(store.load())
        time += 1
        assertNull(store.load())
    }

    @Test
    fun nothingToLoad() {
        assertNull(store.load())
        store.save(job(), JobPosition(0, 0))
        store.clear()
        assertNull(store.load())
    }

    @Test
    fun ignoresAJobThatCannotBeUsed() {
        store.save(job(), JobPosition(0, 0))
        val whole = file.readBytes()
        file.writeBytes(whole.copyOf(whole.size / 2))
        assertNull(store.load())
        file.writeBytes(whole)
        assertNotNull(store.load())
        copy.delete()
        assertNull(store.load())
    }

    @Test
    fun aJobWithoutFilesIsNotSaved() {
        store.save(job(), JobPosition(0, 0))
        store.save(job(files = emptyList()), JobPosition(0, 0))
        assertFalse(file.exists())
    }

    @Test
    fun anOldPositionIsNotKeptWhenSavingFails() {
        store.save(job(), JobPosition(0, 0))
        // A folder in the way of the draft makes the next save fail.
        File(folder, "job.new").mkdir()
        store.save(job(), JobPosition(1, 0))
        assertFalse(file.exists())
    }
}
