package io.github.rya112.l3150plus.printer

import android.util.Log
import io.github.rya112.l3150plus.core.FlipProfile
import io.github.rya112.l3150plus.core.Media
import io.github.rya112.l3150plus.core.Paper
import io.github.rya112.l3150plus.core.Pass
import io.github.rya112.l3150plus.core.PrintSettings
import io.github.rya112.l3150plus.core.Quality
import io.github.rya112.l3150plus.core.Side
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.abs

/**
 * How far a job went. [sent] counts the sides of pass number [pass] that were handed over.
 * [waiting] means that the pass was sent whole and the user has to handle the paper.
 */
data class JobPosition(val pass: Int, val sent: Int, val waiting: Boolean = false)

/** Remembers the open job, in case Android ends the process. */
interface JobStore {
    /** Never fails: a job that cannot be saved is still printed. */
    fun save(job: JobRequest, position: JobPosition)
    fun clear()
}

/** A job left open by a process that ended. */
data class SavedJob(
    val name: String,
    /** The private copies of the document. */
    val files: List<File>,
    val settings: PrintSettings,
    val passes: List<Pass>,
    val flip: FlipProfile,
    val position: JobPosition,
)

/** Keeps the job in [file]. The connection is not saved, because the preferences have it. */
class JobFile(private val file: File, private val now: () -> Long = System::currentTimeMillis) : JobStore {
    private val draft = File(file.path + ".new")

    @Synchronized
    override fun save(job: JobRequest, position: JobPosition) {
        val files = job.document.files
        try {
            // The test sheets have no file, and are quicker to print again.
            if (files.isEmpty()) return clear()
            draft.outputStream().use { stream ->
                val out = DataOutputStream(stream.buffered())
                out.write(files, job, position)
                out.flush()
                stream.fd.sync()
            }
            Files.move(draft.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Exception) {
            Log.w("L3150Plus", "The job could not be saved", e)
            // An older position would lead to printing the same sheets twice.
            clear()
        }
    }

    @Synchronized
    override fun clear() {
        draft.delete()
        file.delete()
    }

    /** Null when there is no job, or when it is too old or can no longer be used. */
    @Synchronized
    fun load(): SavedJob? = try {
        if (file.isFile) DataInputStream(file.inputStream().buffered()).use { it.readJob() } else null
    } catch (e: Exception) {
        Log.w("L3150Plus", "The saved job cannot be read", e)
        null
    }

    private fun DataOutputStream.write(files: List<File>, job: JobRequest, position: JobPosition) {
        writeInt(FORMAT)
        writeLong(now())
        writeInt(position.pass)
        writeInt(position.sent)
        writeBoolean(position.waiting)
        writeUTF(job.document.name)
        writeInt(files.size)
        files.forEach { writeUTF(it.path) }
        writeUTF(job.settings.paper.name)
        writeUTF(job.settings.media.name)
        writeUTF(job.settings.quality.name)
        writeBoolean(job.settings.grayscale)
        writeBoolean(job.settings.slow)
        writeInt(job.settings.brightness)
        writeInt(job.settings.contrast)
        writeBoolean(job.flip.reverseOrder)
        writeBoolean(job.flip.rotateBack)
        writeInt(job.passes.size)
        job.passes.forEach { pass ->
            writeInt(pass.batch)
            writeInt(pass.batchCount)
            writeBoolean(pass.isBackPass)
            writeInt(pass.sides.size)
            pass.sides.forEach { side ->
                writeInt(side.slots.size)
                side.slots.forEach { writeInt(it ?: EMPTY) }
                writeBoolean(side.landscape)
                writeBoolean(side.isBack)
                writeBoolean(side.turnPages)
                writeBoolean(side.fill)
            }
        }
    }

    /** Arguments are evaluated in order, which has to match [write]. */
    private fun DataInputStream.readJob(): SavedJob? {
        if (readInt() != FORMAT) return null
        // Either way, because the clock of the phone may have been corrected.
        if (abs(now() - readLong()) > LIMIT_MS) return null
        val position = JobPosition(readInt(), readInt(), readBoolean())
        val job = SavedJob(
            name = readUTF(),
            files = List(readInt()) { File(readUTF()) },
            settings = PrintSettings(
                Paper.valueOf(readUTF()), Media.valueOf(readUTF()), Quality.valueOf(readUTF()),
                grayscale = readBoolean(), slow = readBoolean(), brightness = readInt(), contrast = readInt(),
            ),
            flip = FlipProfile(reverseOrder = readBoolean(), rotateBack = readBoolean()),
            passes = List(readInt()) {
                Pass(
                    readInt(), readInt(), readBoolean(),
                    List(readInt()) {
                        Side(
                            slots = List(readInt()) { readInt().takeIf { it != EMPTY } },
                            landscape = readBoolean(), isBack = readBoolean(), turnPages = readBoolean(), fill = readBoolean(),
                        )
                    },
                )
            },
            position = position,
        )
        return job.takeIf { position.pass in it.passes.indices && it.files.all(File::isFile) }
    }

    companion object {
        /** An abandoned job is given up after a day. */
        const val LIMIT_MS = 24 * 60 * 60 * 1000L
        private const val FORMAT = 2
        private const val EMPTY = -1
    }
}
