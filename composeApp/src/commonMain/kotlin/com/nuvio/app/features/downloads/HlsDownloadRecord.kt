package com.nuvio.app.features.downloads

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The files behind one HLS download: the growing video, the record of what it holds, and the finished file. */
internal interface HlsDownloadFiles {
    fun partialLength(): Long

    fun readPartial(offset: Long, length: Int): ByteArray

    /**
     * Writes [bytes] at [offset], ends the file there and returns once they are on disk.
     * Throws [DownloadStorageFullException] when they don't fit.
     */
    fun writePartial(offset: Long, bytes: ByteArray)

    fun truncatePartial(length: Long)

    fun readRecord(): String?

    /** Replaces the record in one step, so a crash leaves either the old one or the new one. */
    fun writeRecord(text: String)

    fun deleteRecord()

    /** Deletes the partial video and its record. */
    fun discard(): Boolean

    fun finishedLength(): Long?

    /** Turns the partial video into the finished file. */
    fun finish()
}

/**
 * What a partial HLS download holds. It is written after each segment, once that segment's bytes are
 * on disk, so the first [savedBytes] of the partial file are always whole segments in order. It holds
 * no links, only hashes, because links can carry access tokens.
 */
@Serializable
internal data class HlsDownloadRecord(
    val version: Int = CURRENT_VERSION,
    /** The playlist without its links: segment count, durations, byte ranges and encryption. */
    val structureHash: String,
    /** The links of the playlist. These change when a stream is refreshed. */
    val linksHash: String,
    val variantBandwidth: Long? = null,
    val initialization: SavedPiece? = null,
    val savedSegments: Int = 0,
    val savedBytes: Long = 0L,
    val firstSegment: SavedPiece? = null,
    val lastSegment: SavedPiece? = null,
    val estimatedTotalBytes: Long? = null,
    val complete: Boolean = false,
) {
    @Serializable
    data class SavedPiece(val offset: Long, val length: Int, val sha256: String)

    fun plusInitialization(bytes: ByteArray): HlsDownloadRecord =
        copy(initialization = pieceOf(bytes), savedBytes = savedBytes + bytes.size)

    fun plusSegment(bytes: ByteArray, totalSegments: Int): HlsDownloadRecord {
        val piece = pieceOf(bytes)
        val segmentCount = savedSegments + 1
        val byteCount = savedBytes + bytes.size
        val otherBytes = initialization?.length ?: 0
        return copy(
            savedSegments = segmentCount,
            savedBytes = byteCount,
            firstSegment = firstSegment ?: piece,
            lastSegment = piece,
            // Segments differ a lot in size, and the first ones are often small, so this uses the average
            // of everything saved so far. The progress it gives is the share of finished segments.
            estimatedTotalBytes = (otherBytes + (byteCount - otherBytes).toDouble() * totalSegments / segmentCount)
                .toLong()
                .coerceAtLeast(byteCount),
            complete = segmentCount == totalSegments,
        )
    }

    fun encode(): String = json.encodeToString(serializer(), this)

    private fun pieceOf(bytes: ByteArray) = SavedPiece(savedBytes, bytes.size, sha256Hex(bytes))

    companion object {
        private const val CURRENT_VERSION = 1
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun decode(text: String): HlsDownloadRecord? =
            runCatching { json.decodeFromString(serializer(), text) }
                .getOrNull()
                ?.takeIf { it.version == CURRENT_VERSION }
    }
}

/**
 * Reads the record and makes the partial file match it: a half-written tail is cut off. Returns null
 * and clears the files when they can't be trusted, such as a partial file from before records existed.
 */
internal fun HlsDownloadFiles.loadRecord(): HlsDownloadRecord? {
    val record = readRecord()?.let(HlsDownloadRecord::decode)
    if (record == null || partialLength() < record.savedBytes || !holds(record)) {
        discard()
        return null
    }
    if (partialLength() > record.savedBytes) truncatePartial(record.savedBytes)
    return record
}

private fun HlsDownloadFiles.holds(record: HlsDownloadRecord): Boolean =
    listOfNotNull(record.initialization, record.firstSegment, record.lastSegment).distinct().all { piece ->
        runCatching { sha256Hex(readPartial(piece.offset, piece.length)) }.getOrNull() == piece.sha256
    }
