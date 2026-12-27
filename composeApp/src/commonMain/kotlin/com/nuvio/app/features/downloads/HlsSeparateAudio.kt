package com.nuvio.app.features.downloads

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.serialization.Serializable

/** An audio track that a master playlist offers as a stream of its own, next to a video without sound. */
internal data class HlsAudioRendition(
    val uri: String,
    val language: String?,
)

/** Where the saved part of one separate audio track ends. */
@Serializable
internal data class HlsAudioCursor(
    val segment: Int = 0,
    /** How many units (audio packets or samples) of [segment] are saved. */
    val unit: Int = 0,
    /** The packet counter of the track in a transport stream. */
    val counter: Int = 0,
)

/** The video and its separate audio tracks in formats that can't be joined. */
internal class HlsMuxException(message: String) : Exception(message)

/**
 * Joins a video without sound and its separate audio tracks into one file, one video segment at a time.
 * The same segments and [cursors] always give the same bytes, so a download can carry on after a restart.
 */
internal interface HlsAudioMuxer {
    /** The audio saved so far, one entry for each track. */
    val cursors: List<HlsAudioCursor>

    /** What the file starts with, before the first segment. */
    val header: ByteArray?

    /** Room after the header for what is only known at the end. */
    val reserved: ByteArray?

    /**
     * Returns [video], segment [index] of the video, with the sound that belongs to it. [offset] is where
     * the result goes in the file. The last segment also gets all the sound that is left.
     */
    suspend fun mux(index: Int, video: ByteArray, offset: Long): ByteArray
}

/** Reads one separate audio track as a row of units, segment after segment. */
internal class HlsAudioReader<T>(
    cursor: HlsAudioCursor,
    /** For each audio segment, how many discontinuities come before it or at its start. */
    private val discontinuities: List<Int>,
    private val load: suspend (segment: Int) -> List<T>,
) {
    private val fetches = mutableMapOf<Int, Deferred<List<T>>>()
    private val loaded = mutableMapOf<Int, List<T>>()

    var segment = cursor.segment
        private set
    var unit = cursor.unit
        private set

    /** Starts fetching the segments up to [endExclusive] that aren't here yet. */
    fun prefetch(scope: CoroutineScope, endExclusive: Int) {
        for (index in segment until minOf(endExclusive, discontinuities.size)) {
            // One that failed or was stopped is tried again.
            if (index !in loaded && fetches[index]?.isCancelled != false) {
                fetches[index] = scope.async { load(index) }
            }
        }
    }

    /** The next unit, unless the video at [discontinuity] hasn't reached it yet. */
    suspend fun peek(discontinuity: Int): Next<T>? {
        while (segment < discontinuities.size) {
            if (discontinuities[segment] > discontinuity) return null
            val units = units(segment)
            if (unit < units.size) {
                return Next(units[unit], isFromEarlierPart = discontinuities[segment] < discontinuity)
            }
            loaded.remove(segment)
            segment++
            unit = 0
        }
        return null
    }

    fun advance() {
        unit++
    }

    private suspend fun units(index: Int): List<T> = loaded[index] ?: run {
        val fetch = fetches.remove(index)
        (fetch?.await() ?: load(index)).also { loaded[index] = it }
    }

    class Next<T>(
        val value: T,
        /** The video is already past the discontinuity that ends this unit's part of the timeline. */
        val isFromEarlierPart: Boolean,
    )
}

/** Players and files name languages with three letters, playlists mostly with two. */
internal fun String.toThreeLetterLanguage(): String? {
    val code = substringBefore('-').substringBefore('_').trim().lowercase()
    return when {
        code.length == 3 && code.all { it in 'a'..'z' } -> code
        else -> threeLetterLanguages[code]
    }
}

private val threeLetterLanguages = mapOf(
    "ar" to "ara", "bg" to "bul", "bn" to "ben", "ca" to "cat", "cs" to "ces", "da" to "dan", "de" to "deu",
    "el" to "ell", "en" to "eng", "es" to "spa", "et" to "est", "eu" to "eus", "fa" to "fas", "fi" to "fin",
    "fr" to "fra", "gl" to "glg", "he" to "heb", "hi" to "hin", "hr" to "hrv", "hu" to "hun", "id" to "ind",
    "it" to "ita", "ja" to "jpn", "kn" to "kan", "ko" to "kor", "lt" to "lit", "lv" to "lav", "ml" to "mal",
    "mr" to "mar", "ms" to "msa", "nb" to "nob", "nl" to "nld", "no" to "nor", "pl" to "pol", "pt" to "por",
    "ro" to "ron", "ru" to "rus", "sk" to "slk", "sl" to "slv", "sr" to "srp", "sv" to "swe", "ta" to "tam",
    "te" to "tel", "th" to "tha", "tl" to "tgl", "tr" to "tur", "uk" to "ukr", "ur" to "urd", "vi" to "vie",
    "zh" to "zho",
)

/** A growing array of bytes with the big-endian numbers that media files use. */
internal class HlsByteBuffer(capacity: Int = 1024) {
    private var bytes = ByteArray(capacity)
    var size = 0
        private set

    fun write(source: ByteArray, start: Int = 0, end: Int = source.size) {
        val count = end - start
        if (size + count > bytes.size) bytes = bytes.copyOf(maxOf(bytes.size * 2, size + count))
        source.copyInto(bytes, size, start, end)
        size += count
    }

    fun writeByte(value: Int) = write(byteArrayOf(value.toByte()))

    fun writeShort(value: Int) {
        writeByte(value ushr 8)
        writeByte(value)
    }

    fun writeInt(value: Int) {
        writeShort(value ushr 16)
        writeShort(value)
    }

    fun writeLong(value: Long) {
        writeInt((value ushr 32).toInt())
        writeInt(value.toInt())
    }

    fun setInt(position: Int, value: Int) {
        for (index in 0..3) bytes[position + index] = (value ushr (24 - 8 * index)).toByte()
    }

    fun toByteArray(): ByteArray = bytes.copyOf(size)
}

internal fun ByteArray.u8(position: Int): Int = this[position].toInt() and 0xFF

internal fun ByteArray.u16(position: Int): Int = (u8(position) shl 8) or u8(position + 1)

internal fun ByteArray.i32(position: Int): Int = (u16(position) shl 16) or u16(position + 2)

internal fun ByteArray.u32(position: Int): Long = i32(position).toLong() and 0xFFFFFFFFL

internal fun ByteArray.i64(position: Int): Long = (u32(position) shl 32) or u32(position + 4)
