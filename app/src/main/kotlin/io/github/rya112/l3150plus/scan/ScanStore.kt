package io.github.rya112.l3150plus.scan

import io.github.rya112.l3150plus.core.Crop
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * A scanned page. [turns] counts quarter turns to the right. [crop] is the part to keep, before turning,
 * and [file] always has the whole page. [kept] tells that the page was saved or
 * shared together with all the others, and that none of them was changed or removed since.
 */
data class ScanPage(val file: File, val order: Int, val dpi: Int, val turns: Int, val kept: Boolean, val crop: Crop = Crop())

/**
 * The pages of the current scan, in private storage, so that they survive the end of the process.
 * Everything about a page is in the name of its file, which leaves no second file to keep in step.
 * Not thread safe.
 */
class ScanStore(private val folder: File) {
    fun pages(): List<ScanPage> = folder.listFiles().orEmpty().mapNotNull(::parse).sortedBy { it.order }

    fun add(jpeg: ByteArray, dpi: Int) = write(jpeg, (pages().lastOrNull()?.order ?: 0) + 1, dpi)

    /** Puts a new scan in the place of the page with this [order], which is only lost once the new one is written. */
    fun replace(order: Int, jpeg: ByteArray, dpi: Int) {
        val old = page(order)
        write(jpeg, order, dpi)
        if (old != null && old.file != file(order, dpi, turns = 0, kept = false)) old.file.delete()
    }

    fun turn(order: Int) = change(order) { it.copy(turns = (it.turns + 1) % 4, kept = false) }

    fun crop(order: Int, crop: Crop) = change(order) { if (crop == it.crop) it else it.copy(crop = crop, kept = false) }

    /** Call it after saving or sharing all the pages together. */
    fun keepAll() = mark(kept = true)

    fun remove(order: Int) {
        page(order)?.file?.delete()
        // What was saved has a page more than what is left.
        mark(kept = false)
    }

    fun clear() {
        folder.listFiles()?.forEach { it.delete() }
    }

    /**
     * What a previous run left behind, unless it is older than [maxAgeMs]. Pages already kept come
     * back too: the user may not be done with them, and an app they were shared with may have been closed.
     */
    fun restore(now: Long, maxAgeMs: Long): List<ScanPage> {
        val pages = pages()
        val newest = pages.maxOfOrNull { it.file.lastModified() } ?: 0
        if (now - newest > maxAgeMs) clear()
        File(folder, UNFINISHED).delete()
        return pages()
    }

    private fun mark(kept: Boolean) = pages().forEach { page -> change(page.order) { it.copy(kept = kept) } }

    private fun page(order: Int) = pages().firstOrNull { it.order == order }

    private fun write(jpeg: ByteArray, order: Int, dpi: Int) {
        folder.mkdirs()
        val unfinished = File(folder, UNFINISHED)
        try {
            unfinished.writeBytes(jpeg)
            move(unfinished, file(order, dpi, turns = 0, kept = false))
        } catch (e: IOException) {
            unfinished.delete()
            throw e
        }
    }

    private fun change(order: Int, edit: (ScanPage) -> ScanPage) {
        val page = page(order) ?: return
        val to = edit(page).let { file(it.order, it.dpi, it.turns, it.kept, it.crop) }
        if (to != page.file) move(page.file, to)
    }

    private fun move(from: File, to: File) {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private fun file(order: Int, dpi: Int, turns: Int, kept: Boolean, crop: Crop = Crop()): File {
        val part = if (crop.isWhole) "" else "-${crop.left}_${crop.top}_${crop.right}_${crop.bottom}"
        return File(folder, "$order-$dpi-$turns-${if (kept) "kept" else "new"}$part.jpg")
    }

    private fun parse(file: File): ScanPage? {
        val (order, dpi, turns, kept, part) = NAME.matchEntire(file.name)?.destructured ?: return null
        val crop = if (part.isEmpty()) Crop() else {
            val (left, top, right, bottom) = part.split('_').map { it.toInt() }
            runCatching { Crop(left, top, right, bottom) }.getOrDefault(Crop())
        }
        return ScanPage(file, order.toInt(), dpi.toInt(), turns.toInt(), kept == "kept", crop)
    }

    private companion object {
        const val UNFINISHED = "unfinished"
        val NAME = Regex("""(\d{1,6})-(\d{2,4})-([0-3])-(kept|new)(?:-(\d{1,5}_\d{1,5}_\d{1,5}_\d{1,5}))?\.jpg""")
    }
}
