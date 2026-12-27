package com.nuvio.app.features.downloads

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.posix.ENOSPC
import platform.posix.FILE
import platform.posix.SEEK_SET
import platform.posix.errno
import platform.posix.fclose
import platform.posix.fflush
import platform.posix.fileno
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseeko
import platform.posix.fsync
import platform.posix.ftruncate
import platform.posix.fwrite
import platform.posix.rename
import platform.posix.truncate

@OptIn(ExperimentalForeignApi::class)
internal class IosHlsDownloadFiles(
    directory: String,
    fileName: String,
) : HlsDownloadFiles {
    private val finished = "$directory/$fileName"
    private val partial = "$directory/$fileName.part"
    private val record = "$directory/$fileName.part.json"
    private val nextRecord = "$directory/$fileName.part.json.tmp"

    override fun partialLength(): Long = fileSizeOrNull(partial) ?: 0L

    override fun readPartial(offset: Long, length: Int): ByteArray =
        read(partial, offset, length) ?: throw IosFileException("Failed to read the partial download")

    override fun writePartial(offset: Long, bytes: ByteArray) {
        // "r+b" keeps what is there but needs the file to exist, so the first write creates it.
        val file = fopen(partial, "r+b") ?: fopen(partial, "w+b") ?: failWriting()
        file.writeAndClose(offset, bytes)
    }

    override fun patchPartial(offset: Long, bytes: ByteArray) {
        val file = fopen(partial, "r+b") ?: failWriting()
        file.writeAndClose(offset, bytes, endsFile = false)
    }

    override fun truncatePartial(length: Long) {
        if (truncate(partial, length) != 0) failWriting()
    }

    override fun readRecord(): String? {
        val length = fileSizeOrNull(record) ?: return null
        return read(record, 0L, length.toInt())?.decodeToString()
    }

    override fun writeRecord(text: String) {
        val file = fopen(nextRecord, "wb") ?: failWriting()
        file.writeAndClose(0L, text.encodeToByteArray())
        if (rename(nextRecord, record) != 0) failWriting()
    }

    override fun deleteRecord() {
        removePathIfExists(record)
        removePathIfExists(nextRecord)
    }

    override fun discard(): Boolean {
        // The record goes first: a partial video without a record is never trusted.
        deleteRecord()
        return removePathIfExists(partial)
    }

    override fun finishedLength(): Long? = fileSizeOrNull(finished)

    override fun finish() {
        if (rename(partial, finished) != 0) failWriting()
    }

    private fun read(path: String, offset: Long, length: Int): ByteArray? {
        val bytes = ByteArray(length)
        if (length == 0) return bytes
        val file = fopen(path, "rb") ?: return null
        try {
            if (fseeko(file, offset, SEEK_SET) != 0) return null
            val count = bytes.usePinned { fread(it.addressOf(0), 1.convert(), length.convert(), file) }
            return bytes.takeIf { count.toLong() == length.toLong() }
        } finally {
            fclose(file)
        }
    }

    private fun CPointer<FILE>.writeAndClose(offset: Long, bytes: ByteArray, endsFile: Boolean = true) {
        try {
            if (fseeko(this, offset, SEEK_SET) != 0) failWriting()
            if (bytes.isNotEmpty()) {
                val count = bytes.usePinned { fwrite(it.addressOf(0), 1.convert(), bytes.size.convert(), this) }
                if (count.toLong() != bytes.size.toLong()) failWriting()
            }
            if (fflush(this) != 0) failWriting()
            if (endsFile && ftruncate(fileno(this), offset + bytes.size) != 0) failWriting()
            if (fsync(fileno(this)) != 0) failWriting()
        } finally {
            fclose(this)
        }
    }

    private fun failWriting(): Nothing {
        val error = IosFileException("Failed to write partial download file")
        throw if (errno == ENOSPC) DownloadStorageFullException(error) else error
    }
}

private class IosFileException(message: String) : Exception(message)
