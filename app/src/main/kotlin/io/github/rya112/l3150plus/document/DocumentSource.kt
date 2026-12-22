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
import java.util.UUID

data class PageSize(val width: Double, val height: Double) {
    val isLandscape: Boolean get() = width > height
}

/** Printable pages. Implementations may be called from several threads. */
interface DocumentSource : Closeable {
    val name: String
    val pageCount: Int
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

    override val pageCount: Int = renderer.pageCount

    @Synchronized
    override fun size(page: Int): PageSize = sizes[page] ?: run {
        ensureOpen()
        renderer.openPage(page).use { PageSize(it.width.toDouble(), it.height.toDouble()) }
    }.also { sizes[page] = it }

    @Synchronized
    override fun draw(page: Int, target: Bitmap, clip: Rect, matrix: Matrix) {
        ensureOpen()
        renderer.openPage(page).use { it.render(target, clip, matrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT) }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        renderer.close()
        file.delete()
    }

    private fun ensureOpen() {
        if (closed) throw IOException("Document is closed")
    }
}

class ImagesDocument(override val name: String, private val files: List<File>) : DocumentSource {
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
    class UnsupportedDocumentException : IOException("Unsupported document")

    fun open(context: Context, uris: List<Uri>): DocumentSource {
        if (uris.isEmpty() || uris.any { it.scheme != ContentResolver.SCHEME_CONTENT }) throw UnsupportedDocumentException()
        val resolver = context.contentResolver
        val name = displayName(resolver, uris.first()) ?: "document"
        val folder = File(context.cacheDir, "documents").apply { mkdirs() }
        val files = mutableListOf<File>()
        try {
            for (uri in uris) {
                val file = File(folder, UUID.randomUUID().toString()).also { files += it }
                val input = resolver.openInputStream(uri) ?: throw UnsupportedDocumentException()
                input.use { from -> file.outputStream().use { from.copyTo(it) } }
            }
            return if (isPdf(files.first())) PdfDocument(name, files.first()) else ImagesDocument(name, files)
        } catch (e: Exception) {
            files.forEach { it.delete() }
            throw e
        }
    }

    /** Removes copies left behind by a previous run. */
    fun clear(context: Context) {
        File(context.cacheDir, "documents").deleteRecursively()
    }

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
