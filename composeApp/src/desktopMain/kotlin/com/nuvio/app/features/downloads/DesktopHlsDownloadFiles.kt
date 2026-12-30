package com.nuvio.app.features.downloads

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal class DesktopHlsDownloadFiles(
    directory: File,
    fileName: String,
) : HlsDownloadFiles {
    val finished = File(directory, fileName)
    private val partial = File(directory, "$fileName.part")
    private val record = File(directory, "$fileName.part.json")
    private val nextRecord = File(directory, "$fileName.part.json.tmp")

    override fun partialLength(): Long = partial.length()

    override fun readPartial(offset: Long, length: Int): ByteArray =
        RandomAccessFile(partial, "r").use { file ->
            file.seek(offset)
            ByteArray(length).also(file::readFully)
        }

    override fun writePartial(offset: Long, bytes: ByteArray) = reportingFullStorage(bytes.size) {
        RandomAccessFile(partial, "rw").use { file ->
            file.seek(offset)
            file.write(bytes)
            file.setLength(offset + bytes.size)
            file.fd.sync()
        }
    }

    override fun patchPartial(offset: Long, bytes: ByteArray) {
        RandomAccessFile(partial, "rw").use { file ->
            file.seek(offset)
            file.write(bytes)
            file.fd.sync()
        }
    }

    override fun truncatePartial(length: Long) {
        RandomAccessFile(partial, "rw").use { it.setLength(length) }
    }

    override fun readRecord(): String? = runCatching { record.readText() }.getOrNull()

    override fun writeRecord(text: String) {
        val bytes = text.encodeToByteArray()
        reportingFullStorage(bytes.size) {
            FileOutputStream(nextRecord).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            nextRecord.replaceFile(record)
        }
    }

    override fun deleteRecord() {
        record.delete()
        nextRecord.delete()
    }

    override fun discard(): Boolean {
        // The record goes first: a partial video without a record is never trusted.
        deleteRecord()
        partial.delete()
        return !partial.exists() && !record.exists()
    }

    override fun finishedLength(): Long? = finished.takeIf(File::exists)?.length()

    override fun finish() {
        partial.replaceFile(finished)
    }

    private inline fun reportingFullStorage(size: Int, write: () -> Unit) {
        try {
            write()
        } catch (error: IOException) {
            val outOfSpace = (partial.parentFile?.usableSpace ?: Long.MAX_VALUE) < size
            throw if (outOfSpace) DownloadStorageFullException(error) else error
        }
    }
}

/** Windows refuses a plain rename onto a file that exists, so this replaces it. */
internal fun File.replaceFile(target: File) {
    try {
        Files.move(toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}
