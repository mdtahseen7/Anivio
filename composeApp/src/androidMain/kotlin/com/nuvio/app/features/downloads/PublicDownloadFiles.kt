package com.nuvio.app.features.downloads

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI

/**
 * Moves finished downloads from [privateDirectory] to [publicDirectory].
 *
 * The planned names are written to a small file next to the original before anything is copied. After
 * an interruption, that file says which public files belong to an unfinished move, so a later run can
 * complete the move or clean it up.
 */
internal class PublicDownloadFiles(
    private val privateDirectory: File,
    val publicDirectory: File,
    private val freeSpace: (File) -> Long = File::getUsableSpace,
    private val onFilesChanged: (List<File>) -> Unit = {},
) {
    @Serializable
    private data class Move(val files: List<MovedFile>)

    /** The first file of a [Move] is the video, the others are its subtitles. */
    @Serializable
    private data class MovedFile(val from: String, val to: String) {
        val source get() = File(from)
        val target get() = File(to)
        val unfinished get() = target.resolveSibling(".${target.name}.saving")

        fun isCopied(): Boolean = target.isFile && target.length() == source.length()
    }

    fun contains(file: File): Boolean = file.normalize().startsWith(publicDirectory)

    /** Asks the file system, so that no link or odd path can lead to a file outside the two folders. */
    private fun manages(file: File): Boolean = file.isInside(privateDirectory) || file.isInside(publicDirectory)

    fun copy(request: PublicCopyRequest, shouldContinue: () -> Boolean): PublicCopyResult {
        val video = request.videoUri.toLocalFileOrNull()?.takeIf(File::isFile) ?: return PublicCopyResult.Failed
        val move = readMove(request.fileName)?.takeIf { it.files.first().source == video } ?: run {
            discard(request.fileName)
            plan(request, video)
        }
        return try {
            val missingBytes = move.files.filterNot(MovedFile::isCopied).sumOf { it.source.length() }
            val folder = move.files.first().target.parentFile
            writeMove(request.fileName, move)
            if (folder == null || (!folder.isDirectory && !folder.mkdirs())) throw IOException("Can't create $folder")
            if (freeSpace(folder) < missingBytes + SPARE_BYTES) {
                remove(request.fileName, move)
                return PublicCopyResult.StorageFull
            }
            move.files.filterNot(MovedFile::isCopied).forEach { file ->
                if (!file.copy(shouldContinue)) {
                    remove(request.fileName, move)
                    return PublicCopyResult.Stopped
                }
            }
            onFilesChanged(move.files.map(MovedFile::target))
            PublicCopyResult.Copied(
                videoUri = move.files.first().target.toURI().toString(),
                subtitleUris = move.files.drop(1).associate { file ->
                    file.source.toURI().toString() to file.target.toURI().toString()
                },
            )
        } catch (error: IOException) {
            println("PublicDownloadFiles: couldn't save ${request.fileName}: $error")
            val outOfSpace = error.message.orEmpty().contains("ENOSPC")
            remove(request.fileName, move)
            if (outOfSpace) PublicCopyResult.StorageFull else PublicCopyResult.Failed
        } catch (error: SecurityException) {
            println("PublicDownloadFiles: couldn't save ${request.fileName}: $error")
            remove(request.fileName, move)
            PublicCopyResult.Failed
        }
    }

    fun finishMove(fileName: String) {
        val move = readMove(fileName) ?: return
        // When the public copy has disappeared in the meantime, the original is the only one left.
        move.files.filter(MovedFile::isCopied).forEach { it.source.delete() }
        moveRecord(fileName).delete()
    }

    fun discard(fileName: String) {
        remove(fileName, readMove(fileName) ?: return)
    }

    /** Removes everything an interrupted move has on the device, the originals included. */
    fun deleteEverything(fileName: String) {
        val move = readMove(fileName) ?: return
        move.files.forEach { it.source.delete() }
        remove(fileName, move)
    }

    /** Deletes a file, and the show's folder with its last one. */
    fun delete(file: File): Boolean {
        if (!manages(file)) return false
        val deleted = file.delete()
        if (deleted && contains(file)) {
            onFilesChanged(listOf(file))
            deleteFolderIfEmpty(file.parentFile)
        }
        return deleted
    }

    private fun plan(request: PublicCopyRequest, video: File): Move {
        val folder = File(publicDirectory, request.folderName)
        val languages = mutableMapOf<String, Int>()
        val subtitles = request.subtitles.mapNotNull { subtitle ->
            val source = subtitle.localFileUri.toLocalFileOrNull()
                ?.takeIf { it.isFile && !contains(it) }
                ?: return@mapNotNull null
            // Players load a subtitle by themselves when it has the video's name.
            val language = subtitle.language.filter { it.isLetterOrDigit() || it == '-' }.take(20).ifBlank { "sub" }
            val number = (languages[language] ?: 0) + 1
            languages[language] = number
            val suffix = if (number == 1) language else "$language.$number"
            source to "$suffix.${source.extension}"
        }
        val extension = video.publicExtension()
        return generateSequence(1) { it + 1 }.map { attempt ->
            val name = if (attempt == 1) request.displayName else "${request.displayName} ($attempt)"
            Move(
                listOf(MovedFile(video.path, File(folder, "$name.$extension").path)) +
                    subtitles.map { (source, suffix) -> MovedFile(source.path, File(folder, "$name.$suffix").path) },
            )
        }.first { move -> move.files.none { it.target.exists() } }
    }

    /** Returns false when it was told to stop. The file only gets its name once it is complete. */
    private fun MovedFile.copy(shouldContinue: () -> Boolean): Boolean {
        source.inputStream().use { input ->
            FileOutputStream(unfinished).use { output ->
                val buffer = ByteArray(COPY_BUFFER_BYTES)
                while (true) {
                    if (!shouldContinue()) return false
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
                output.fd.sync()
            }
        }
        if (unfinished.length() != source.length()) throw IOException("Incomplete copy of $source")
        if (!unfinished.renameTo(target)) throw IOException("Can't name $target")
        return true
    }

    private fun remove(fileName: String, move: Move) {
        val deleted = move.files.filter { file ->
            file.unfinished.delete()
            file.target.delete()
        }
        if (deleted.isNotEmpty()) onFilesChanged(deleted.map(MovedFile::target))
        deleteFolderIfEmpty(move.files.first().target.parentFile)
        moveRecord(fileName).delete()
    }

    private fun deleteFolderIfEmpty(folder: File?) {
        // Deleting a folder that still holds something fails, which is what we want.
        if (folder != null && contains(folder)) folder.delete()
    }

    private fun moveRecord(fileName: String) = File(privateDirectory, "$fileName.move.json")

    private fun readMove(fileName: String): Move? = runCatching {
        Json.decodeFromString<Move>(moveRecord(fileName).readText()).takeIf { it.files.isNotEmpty() }
    }.getOrNull()

    private fun writeMove(fileName: String, move: Move) {
        val record = moveRecord(fileName)
        val next = record.resolveSibling("${record.name}.tmp")
        FileOutputStream(next).use { output ->
            output.write(Json.encodeToString(move).encodeToByteArray())
            output.fd.sync()
        }
        if (!next.renameTo(record)) throw IOException("Can't save $record")
    }

    private companion object {
        const val COPY_BUFFER_BYTES = 1024 * 1024

        /** Left free, so that saving a download never fills up the phone completely. */
        const val SPARE_BYTES = 32L * 1024 * 1024
    }
}

internal fun String.toLocalFileOrNull(): File? =
    runCatching { if (startsWith("file:")) File(URI(this)) else File(this) }.getOrNull()

private fun File.isInside(directory: File): Boolean =
    runCatching { canonicalPath.startsWith(directory.canonicalPath + File.separator) }.getOrDefault(false)

/** Joined HLS segments are usually MPEG-TS, though the download is named .mp4. Other apps go by the name. */
private fun File.publicExtension(): String {
    if (extension != "mp4") return extension.ifBlank { "mp4" }
    val start = inputStream().use { input ->
        val bytes = ByteArray(TS_PACKET_BYTES * 2 + 1)
        var size = 0
        while (size < bytes.size) {
            val read = input.read(bytes, size, bytes.size - size)
            if (read < 0) break
            size += read
        }
        bytes.takeIf { size == bytes.size }
    }
    val isTransportStream = start != null && (0..2).all { start[it * TS_PACKET_BYTES] == TS_SYNC_BYTE }
    return if (isTransportStream) "ts" else "mp4"
}

private const val TS_PACKET_BYTES = 188
private const val TS_SYNC_BYTE: Byte = 0x47
