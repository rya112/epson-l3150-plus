package io.github.rya112.l3150plus.scan

import io.github.rya112.l3150plus.core.Crop
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class ScanStoreTest {
    private val folder: File = Files.createTempDirectory("scans").toFile()
    private val store = ScanStore(File(folder, "pages"))

    @AfterTest
    fun clean() {
        folder.deleteRecursively()
    }

    private fun image(n: Int) = byteArrayOf(n.toByte())
    private fun contents() = store.pages().map { it.file.readBytes().single().toInt() }

    @Test
    fun keepsTheOrderBeyondTenPages() {
        repeat(12) { store.add(image(it), 300) }
        assertEquals((0..11).toList(), contents())
    }

    @Test
    fun aNewScanTakesThePlaceOfThePage() {
        repeat(3) { store.add(image(it), 300) }
        store.turn(2)
        store.keepAll()
        store.replace(2, image(9), 100)
        assertEquals(listOf(0, 9, 2), contents())
        val page = store.pages()[1]
        assertEquals(listOf(100, 0, false), listOf(page.dpi, page.turns, page.kept))
        store.replace(2, image(8), 100)
        assertEquals(listOf(0, 8, 2), contents())
    }

    @Test
    fun removingLeavesTheOthersInPlace() {
        repeat(3) { store.add(image(it), 300) }
        store.remove(2)
        store.add(image(5), 300)
        assertEquals(listOf(0, 2, 5), contents())
    }

    @Test
    fun fourTurnsAreNone() {
        store.add(image(1), 300)
        val turns = List(4) { store.turn(1); store.pages().single().turns }
        assertEquals(listOf(1, 2, 3, 0), turns)
        assertContentEquals(image(1), store.pages().single().file.readBytes())
    }

    /** The saved file no longer matches the page. */
    @Test
    fun aTurnedPageHasToBeKeptAgain() {
        store.add(image(1), 300)
        store.keepAll()
        assertEquals(true, store.pages().single().kept)
        store.turn(1)
        assertEquals(false, store.pages().single().kept)
    }

    @Test
    fun removingAPageChangesWhatWasKept() {
        repeat(2) { store.add(image(it), 300) }
        store.keepAll()
        store.remove(1)
        assertEquals(listOf(false), store.pages().map { it.kept })
    }

    /** Closing the app after saving a PDF and then editing its pages used to lose them. */
    @Test
    fun pagesComeBackEvenAfterBeingKept() {
        repeat(3) { store.add(image(it), 300) }
        store.keepAll()
        store.replace(2, image(9), 300)
        store.remove(3)
        store.turn(2)
        val now = store.pages().last().file.lastModified()
        assertEquals(listOf(0, 1), store.restore(now, 1_000).map { it.turns })
        store.keepAll()
        assertEquals(2, store.restore(now, 1_000).size)
        assertEquals(listOf(0, 9), contents())
    }

    @Test
    fun anUnfinishedPageIsDeleted() {
        store.add(image(1), 300)
        store.add(image(2), 300)
        File(folder, "pages/unfinished").writeText("cut")
        val now = store.pages().last().file.lastModified()
        assertEquals(2, ScanStore(File(folder, "pages")).restore(now, 1_000).size)
        assertEquals(2, File(folder, "pages").list()!!.size)
    }

    @Test
    fun oldPagesAreDeleted() {
        store.add(image(1), 300)
        val now = store.pages().single().file.lastModified()
        assertEquals(emptyList(), store.restore(now + 1_001, 1_000))
        assertEquals(0, File(folder, "pages").list()!!.size)
    }

    @Test
    fun aCropIsRememberedAndTheWholePageStays() {
        val crop = Crop(0, 100, 5_000, 10_000)
        store.add(image(1), 300)
        store.keepAll()
        store.crop(1, Crop())
        assertEquals(true, store.pages().single().kept)
        store.crop(1, crop)
        store.turn(1)
        val page = store.pages().single()
        assertEquals(listOf(crop, 1, false), listOf(page.crop, page.turns, page.kept))
        assertContentEquals(image(1), page.file.readBytes())
        store.replace(1, image(2), 300)
        assertEquals(Crop(), store.pages().single().crop)
        assertEquals(listOf(2), contents())
    }

    @Test
    fun aDamagedCropShowsTheWholePage() {
        store.add(image(1), 300)
        store.pages().single().file.renameTo(File(folder, "pages/1-300-0-new-9000_0_10_99999.jpg"))
        assertEquals(Crop(), store.pages().single().crop)
    }
}
