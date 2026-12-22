package com.nuvio.app.features.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SniffFailure
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser

/** Makes seeking work in MKV files whose index is missing, see [MatroskaClusterSeekExtractor]. */
@UnstableApi
internal class MatroskaClusterSeekExtractorsFactory(
    private val delegate: ExtractorsFactory,
) : ExtractorsFactory {
    override fun createExtractors(): Array<Extractor> = delegate.createExtractors().wrapMatroska()

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        delegate.createExtractors(uri, responseHeaders).wrapMatroska()

    @Deprecated("Deprecated in Media3, which still calls it")
    override fun experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled: Boolean): ExtractorsFactory =
        apply {
            @Suppress("DEPRECATION")
            delegate.experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled)
        }

    override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory =
        apply { delegate.setSubtitleParserFactory(subtitleParserFactory) }

    override fun experimentalSetCodecsToParseWithinGopSampleDependencies(codecsToParseWithinGopSampleDependencies: Int): ExtractorsFactory =
        apply { delegate.experimentalSetCodecsToParseWithinGopSampleDependencies(codecsToParseWithinGopSampleDependencies) }

    private fun Array<Extractor>.wrapMatroska(): Array<Extractor> =
        Array(size) { index -> this[index].let { if (it is MatroskaExtractor) MatroskaClusterSeekExtractor(it) else it } }
}

/**
 * In a file whose index is missing, such as a half-downloaded one, [MatroskaExtractor] guesses where a
 * time is and reads from the next cluster. It doesn't recognise the clusters FFmpeg writes, so nothing
 * played, and a guess past the wanted time left the picture black until then.
 *
 * This finds the cluster itself: the last one it can locate that starts at or before the wanted time.
 * A seek that lands on a cluster, as every seek with an index does, is passed on untouched.
 */
@UnstableApi
internal class MatroskaClusterSeekExtractor(private val delegate: Extractor) : Extractor {
    private var seekMap: SeekMap? = null
    private var search: ClusterSearch? = null

    override fun init(output: ExtractorOutput) = delegate.init(object : ExtractorOutput {
        override fun track(id: Int, type: Int): TrackOutput = output.track(id, type)
        override fun endTracks() = output.endTracks()
        override fun seekMap(seekMap: SeekMap) {
            this@MatroskaClusterSeekExtractor.seekMap = seekMap
            output.seekMap(seekMap)
        }
    })

    override fun seek(position: Long, timeUs: Long) {
        val firstCluster = seekMap?.takeIf { it.isSeekable }?.getSeekPoints(0L)?.first?.position
        search = if (firstCluster != null && position > firstCluster) ClusterSearch(firstCluster, timeUs) else null
        // It only compares the position to decide whether to look for a cluster, which is done here.
        delegate.seek(0L, timeUs)
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val target = search?.next(input)
        if (target != null) {
            seekPosition.position = target
            return Extractor.RESULT_SEEK
        }
        search = null
        return delegate.read(input, seekPosition)
    }

    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)
    override fun getSniffFailureDetails(): List<SniffFailure> = delegate.sniffFailureDetails
    override fun release() = delegate.release()
    override fun getUnderlyingImplementation(): Extractor = delegate.underlyingImplementation
}

@UnstableApi
private class ClusterSearch(firstClusterPosition: Long, private val targetUs: Long) {
    /** The best cluster so far; the first one is always early enough. */
    private var early = firstClusterPosition
    private var earlyUs = 0L
    private var late = C.INDEX_UNSET.toLong()
    private var lateUs = C.TIME_UNSET
    private var attempts = 0
    private var settled = false

    /** Moves [input] to the cluster to read from and returns null, or returns where to continue. */
    fun next(input: ExtractorInput): Long? {
        if (settled) return null
        val start = input.position
        if (attempts++ == 0 && input.isAtCluster()) return null

        val clusterUs = input.skipToCluster()
        if (clusterUs != null && clusterUs <= targetUs) {
            early = input.position
            earlyUs = clusterUs
            if (targetUs - clusterUs <= CLOSE_ENOUGH_US) return null
        } else {
            late = start
            lateUs = clusterUs ?: C.TIME_UNSET
        }

        // Positions between the two clusters are guessed from their times, or halved without them.
        val end = if (late != C.INDEX_UNSET.toLong()) late else input.length
        val guess = when {
            end == C.LENGTH_UNSET.toLong() -> early
            lateUs == C.TIME_UNSET -> early + (end - early) / 2
            else -> early + ((end - early) * ((targetUs - earlyUs).toDouble() / (lateUs - earlyUs))).toLong() - GUESS_MARGIN_BYTES
        }
        if (attempts >= MAX_ATTEMPTS || guess <= early || end - early <= GUESS_MARGIN_BYTES) {
            settled = true
            return early.takeIf { it != input.position }
        }
        return guess
    }

    private companion object {
        const val CLOSE_ENOUGH_US = 15_000_000L
        const val GUESS_MARGIN_BYTES = 256L * 1024L
        const val MAX_ATTEMPTS = 8
    }
}

@UnstableApi
private fun ExtractorInput.isAtCluster(): Boolean {
    val id = ByteArray(CLUSTER_ID.size)
    return peekUpTo(id) == id.size && id.contentEquals(CLUSTER_ID)
}

/** Skips to the next cluster and returns its time, or returns null if there is none nearby. */
@UnstableApi
private fun ExtractorInput.skipToCluster(): Long? {
    val buffer = ByteArray(SCAN_CHUNK_BYTES)
    var scanned = 0L
    while (scanned < MAX_SCAN_BYTES) {
        val read = peekUpTo(buffer)
        for (index in 0..read - CLUSTER_ID.size) {
            if (CLUSTER_ID.indices.any { buffer[index + it] != CLUSTER_ID[it] }) continue
            val timeUs = clusterTimeUsAt(index) ?: continue
            skipFully(index)
            return timeUs
        }
        // Downloads leave zeros where a part is missing.
        if (read < buffer.size || buffer.all { it == 0.toByte() }) return null
        val advance = read - CLUSTER_ID.size + 1
        skipFully(advance)
        scanned += advance
    }
    return null
}

/** Time of the cluster starting [offset] bytes from here, or null if none does. */
@UnstableApi
private fun ExtractorInput.clusterTimeUsAt(offset: Int): Long? {
    resetPeekPosition()
    if (offset > 0 && !advancePeekPosition(offset, true)) return null
    val header = ByteArray(CLUSTER_HEADER_BYTES)
    val available = peekUpTo(header, reset = false)
    resetPeekPosition()
    return parseClusterTimeUs(header, available)
}

@UnstableApi
private fun ExtractorInput.peekUpTo(buffer: ByteArray, reset: Boolean = true): Int {
    if (reset) resetPeekPosition()
    var total = 0
    while (total < buffer.size) {
        val read = peek(buffer, total, buffer.size - total)
        if (read == C.RESULT_END_OF_INPUT) break
        total += read
    }
    if (reset) resetPeekPosition()
    return total
}

/** Assumes the usual timestamp scale of one millisecond. */
internal fun parseClusterTimeUs(header: ByteArray, length: Int): Long? {
    if (length < CLUSTER_ID.size + 1 || CLUSTER_ID.indices.any { header[it] != CLUSTER_ID[it] }) return null
    var position = CLUSTER_ID.size + vintLength(header[CLUSTER_ID.size])
    // FFmpeg puts a checksum in front of the time, other muxers the cluster's position.
    while (position + 1 < length && header[position].toInt() and 0xFF in IDS_BEFORE_TIME) {
        position += 2 + (header[position + 1].toInt() and 0x7F)
    }
    if (position + 2 > length || header[position].toInt() and 0xFF != ID_CLUSTER_TIME) return null
    val size = (header[position + 1].toInt() and 0xFF) - 0x80
    position += 2
    if (size !in 1..7 || position + size > length) return null
    var timeMs = 0L
    repeat(size) { timeMs = (timeMs shl 8) or (header[position + it].toLong() and 0xFF) }
    return timeMs * 1_000L
}

/** Length in bytes of a Matroska number that starts with [first]; 9 for an invalid one. */
private fun vintLength(first: Byte): Int = Integer.numberOfLeadingZeros(first.toInt() and 0xFF) - 23

private val CLUSTER_ID = byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75)
private val IDS_BEFORE_TIME = setOf(0xBF, 0xA7, 0xAB)
private const val ID_CLUSTER_TIME = 0xE7
private const val CLUSTER_HEADER_BYTES = 48
private const val SCAN_CHUNK_BYTES = 16 * 1024
private const val MAX_SCAN_BYTES = 8L * 1024L * 1024L
