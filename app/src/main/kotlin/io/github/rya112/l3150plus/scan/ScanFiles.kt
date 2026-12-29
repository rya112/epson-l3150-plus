package io.github.rya112.l3150plus.scan

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import io.github.rya112.l3150plus.core.ImagePdf
import io.github.rya112.l3150plus.core.PdfPage
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer

enum class ScanFormat(val mime: String, val extension: String) { PDF("application/pdf", "pdf"), JPEG("image/jpeg", "jpg") }

object ScanFiles {
    /** Removes the copies made for other apps. They may still be reading the last one, so it is not done right after sharing. */
    fun clear(context: Context) {
        folder(context).listFiles()?.forEach { it.delete() }
    }

    /** The page as the user turned it, made smaller for the screen. */
    fun preview(page: ScanPage): Bitmap = decode(page, PREVIEW_SIDE)

    /** Fails when [jpeg] cannot be shown. */
    fun check(jpeg: ByteArray) = decode(ImageDecoder.createSource(ByteBuffer.wrap(jpeg)), CHECK_SIDE).recycle()

    /** A JPEG holds one page, so only the first of [pages] is written. */
    private fun write(pages: List<ScanPage>, format: ScanFormat, output: OutputStream) {
        val first = pages.first()
        when {
            format == ScanFormat.PDF -> ImagePdf.write(pages.map { PdfPage(it.dpi, it.turns, it.file::readBytes) }, output)
            first.turns == 0 -> first.file.inputStream().use { it.copyTo(output) }
            else -> {
                val turned = decode(first, Int.MAX_VALUE)
                val done = turned.compress(Bitmap.CompressFormat.JPEG, TURNED_QUALITY, output)
                turned.recycle()
                if (!done) throw IOException("The image cannot be written")
            }
        }
    }

    private fun decode(page: ScanPage, maxSide: Int): Bitmap {
        val image = decode(ImageDecoder.createSource(page.file), maxSide)
        if (page.turns == 0) return image
        val turn = Matrix().apply { postRotate(page.turns * 90f) }
        return Bitmap.createBitmap(image, 0, 0, image.width, image.height, turn, true).also { if (it != image) image.recycle() }
    }

    private fun decode(source: ImageDecoder.Source, maxSide: Int): Bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        // Hardware bitmaps cannot be turned.
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetSampleSize(maxOf(1, maxOf(info.size.width, info.size.height) / maxSide))
    }

    /** Writes to the file the user has just created, and removes it when that fails. */
    fun save(context: Context, pages: List<ScanPage>, format: ScanFormat, target: Uri) {
        try {
            val output = context.contentResolver.openOutputStream(target, "wt") ?: throw IOException("The file cannot be written")
            output.use { write(pages, format, it) }
        } catch (e: Exception) {
            discard(context, target)
            throw e
        }
    }

    fun discard(context: Context, target: Uri) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
    }

    /** A chooser that lets the chosen app read a copy named [name], and nothing else. */
    fun share(context: Context, pages: List<ScanPage>, format: ScanFormat, name: String): Intent {
        val file = File(folder(context).apply { mkdirs() }, "$name.${format.extension}")
        file.outputStream().use { write(pages, format, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType(format.mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        return Intent.createChooser(send, null)
    }

    /** The only folder other apps can be given access to, in scan_files.xml. */
    private fun folder(context: Context) = File(context.cacheDir, "shared_scans")

    private const val PREVIEW_SIDE = 1_600
    private const val CHECK_SIDE = 64
    private const val TURNED_QUALITY = 95
}
