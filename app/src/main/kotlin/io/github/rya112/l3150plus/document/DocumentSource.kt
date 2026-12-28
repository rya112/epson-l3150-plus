package io.github.rya112.l3150plus.document

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID

data class PageSize(val width: Double, val height: Double) {
    val isLandscape: Boolean get() = width > height
}

/** Printable pages. Implementations may be called from several threads. */
interface DocumentSource : Closeable {
    val name: String
    val pageCount: Int

    /** Photos may have their edges cut. In other documents that could hide text. */
    val isPhotos: Boolean get() = false

    /** The private copies behind this document. Empty when it is drawn by the app. */
    val files: List<File> get() = emptyList()
    fun size(page: Int): PageSize

    /** Paints [page] on [target], mapping page units through [matrix] and staying inside [clip]. */
    fun draw(page: Int, target: Bitmap, clip: Rect, matrix: Matrix)
}

class PdfDocument(override val name: String, private val file: File) : DocumentSource {
    private val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = try {
        PdfRenderer(descriptor)
    } catch (e: Exception) {
        descriptor.close()
        throw e
    }
    private val sizes = arrayOfNulls<PageSize>(renderer.pageCount)
    private var closed = false

    /** PdfRenderer allows a single open page. Keeping it saves parsing it again for every strip. */
    private var openIndex = -1
    private var openPage: PdfRenderer.Page? = null

    override val pageCount: Int = renderer.pageCount
    override val files: List<File> get() = listOf(file)

    @Synchronized
    override fun size(page: Int): PageSize = sizes[page]
        ?: page(page).let { PageSize(it.width.toDouble(), it.height.toDouble()) }.also { sizes[page] = it }

    @Synchronized
    override fun draw(page: Int, target: Bitmap, clip: Rect, matrix: Matrix) {
        page(page).render(target, clip, matrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        closePage()
        renderer.close()
        file.delete()
    }

    private fun page(index: Int): PdfRenderer.Page {
        if (closed) throw IOException("Document is closed")
        openPage?.takeIf { openIndex == index }?.let { return it }
        closePage()
        return renderer.openPage(index).also { openPage = it; openIndex = index }
    }

    private fun closePage() {
        openPage?.close()
        openPage = null
        openIndex = -1
    }
}

class ImagesDocument(override val name: String, override val files: List<File>) : DocumentSource {
    private val sizes = files.map { file ->
        var size = PageSize(1.0, 1.0)
        // Decoding a tiny version checks the file and tells its size after EXIF rotation.
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            size = PageSize(info.size.width.toDouble(), info.size.height.toDouble())
            val shrink = maxOf(1, maxOf(info.size.width, info.size.height) / 64)
            decoder.setTargetSampleSize(shrink)
        }.recycle()
        size
    }
    private var cachedPage = -1
    private var cached: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    override val pageCount: Int = files.size
    override val isPhotos: Boolean get() = true
    override fun size(page: Int): PageSize = sizes[page]

    @Synchronized
    override fun draw(page: Int, target: Bitmap, clip: Rect, matrix: Matrix) {
        val image = load(page)
        val toPage = Matrix().apply {
            setScale((sizes[page].width / image.width).toFloat(), (sizes[page].height / image.height).toFloat())
            postConcat(matrix)
        }
        Canvas(target).apply {
            clipRect(clip)
            drawBitmap(image, toPage, paint)
        }
    }

    private fun load(page: Int): Bitmap {
        cached?.takeIf { cachedPage == page }?.let { return it }
        cached?.recycle()
        cached = null
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(files[page])) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > MAX_SIDE) {
                val scale = MAX_SIDE.toDouble() / longest
                decoder.setTargetSize(
                    maxOf(1, (info.size.width * scale).toInt()),
                    maxOf(1, (info.size.height * scale).toInt()),
                )
            }
        }
        cached = bitmap
        cachedPage = page
        return bitmap
    }

    @Synchronized
    override fun close() {
        cached?.recycle()
        cached = null
        cachedPage = -1
        files.forEach { it.delete() }
    }

    private companion object {
        /** Enough for A4 at the printer's resolution. */
        const val MAX_SIDE = 4200
    }
}

/** Numbered pages used to find out how the paper has to be turned. */
class FlipTestDocument(override val name: String) : DocumentSource {
    override val pageCount = 6
    override fun size(page: Int) = PageSize(595.0, 842.0)

    override fun draw(page: Int, target: Bitmap, clip: Rect, matrix: Matrix) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        Canvas(target).apply {
            clipRect(clip)
            concat(matrix)
            paint.textSize = 44f
            drawText("\u25B2 \u25B2 \u25B2", 297f, 90f, paint)
            paint.textSize = 260f
            drawText("${page / 2 + 1}${if (page % 2 == 0) "A" else "B"}", 297f, 500f, paint)
        }
    }

    override fun close() = Unit
}

/** Copies shared content into private storage, so that printing never depends on another app. */
object DocumentLoader {
    private const val MAX_BYTES = 500L * 1024 * 1024

    class UnsupportedDocumentException : IOException("Unsupported document")

    fun open(context: Context, uris: List<Uri>): DocumentSource {
        if (uris.isEmpty() || uris.any { it.scheme != ContentResolver.SCHEME_CONTENT }) throw UnsupportedDocumentException()
        val resolver = context.contentResolver
        val name = displayName(resolver, uris.first()) ?: "document"
        val folder = folder(context).apply { mkdirs() }
        val files = mutableListOf<File>()
        var budget = MAX_BYTES
        try {
            for (uri in uris) {
                val file = File(folder, UUID.randomUUID().toString()).also { files += it }
                val input = resolver.openInputStream(uri) ?: throw UnsupportedDocumentException()
                budget -= input.use { copy(it, file, budget) }
            }
            return open(name, files)
        } catch (e: Exception) {
            files.forEach { it.delete() }
            throw e
        }
    }

    /** Opens private copies made before. */
    fun open(name: String, files: List<File>): DocumentSource {
        val pdfs = files.count(::isPdf)
        return when {
            pdfs == 0 -> ImagesDocument(name, files)
            files.size == 1 -> PdfDocument(name, files.first())
            // Printing only the first of several PDFs would silently leave the others out.
            else -> throw UnsupportedDocumentException()
        }
    }

    /** Copies at most [limit] bytes, because the sending app decides how much it sends. */
    private fun copy(input: InputStream, file: File, limit: Long): Long {
        var total = 0L
        val buffer = ByteArray(64 * 1024)
        file.outputStream().use { output ->
            while (true) {
                val n = input.read(buffer)
                if (n < 0) return total
                total += n
                if (total > limit) throw UnsupportedDocumentException()
                output.write(buffer, 0, n)
            }
        }
    }

    /** Removes copies left behind by a previous run, except the ones in [keep]. */
    fun clear(context: Context, keep: List<File> = emptyList()) {
        folder(context).listFiles()?.forEach { if (it !in keep) it.delete() }
        // Used up to version 0.5.1.
        File(context.cacheDir, "documents").deleteRecursively()
    }

    /** Not the cache, which Android may empty while a job waits to be continued. */
    private fun folder(context: Context) = File(context.noBackupFilesDir, "documents")

    private fun isPdf(file: File): Boolean {
        val head = ByteArray(1024)
        val n = file.inputStream().use { it.read(head) }
        return n > 0 && String(head, 0, n, Charsets.ISO_8859_1).contains("%PDF-")
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (_: RuntimeException) {
        null
    }
}
