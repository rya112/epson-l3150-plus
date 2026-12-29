package io.github.rya112.l3150plus.scan

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import io.github.rya112.l3150plus.core.ImagePdf
import java.io.File
import java.io.IOException
import java.io.OutputStream

enum class ScanFormat(val mime: String, val extension: String) { PDF("application/pdf", "pdf"), JPEG("image/jpeg", "jpg") }

/** A scanned page. It stays in memory until the user saves or shares it. */
class ScannedPage(val jpeg: ByteArray, val dpi: Int) {
    fun write(format: ScanFormat, output: OutputStream) = when (format) {
        ScanFormat.PDF -> ImagePdf.write(listOf(jpeg), dpi, output)
        ScanFormat.JPEG -> output.write(jpeg)
    }
}

object ScanFiles {
    /** Removes the copies made for other apps. They may still be reading the last one, so it is not done right after sharing. */
    fun clear(context: Context) {
        folder(context).listFiles()?.forEach { it.delete() }
    }

    /** Writes to the file the user has just created, and removes it when that fails. */
    fun save(context: Context, page: ScannedPage, format: ScanFormat, target: Uri) {
        try {
            val output = context.contentResolver.openOutputStream(target, "wt") ?: throw IOException("The file cannot be written")
            output.use { page.write(format, it) }
        } catch (e: Exception) {
            discard(context, target)
            throw e
        }
    }

    fun discard(context: Context, target: Uri) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
    }

    /** A chooser that lets the chosen app read a copy named [name], and nothing else. */
    fun share(context: Context, page: ScannedPage, format: ScanFormat, name: String): Intent {
        val file = File(folder(context).apply { mkdirs() }, "$name.${format.extension}")
        file.outputStream().use { page.write(format, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType(format.mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        return Intent.createChooser(send, null)
    }

    /** The only folder other apps can be given access to, in scan_files.xml. */
    private fun folder(context: Context) = File(context.cacheDir, "shared_scans")
}
