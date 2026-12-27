package com.nuvio.app.features.downloads

import kotlinx.serialization.Serializable

private const val DEFAULT_BASE_IS_MOOF = 0x020000
private const val SYNC_SAMPLE = 0x02000000

/** One audio sample inside the segment it came in. */
internal class Mp4Sample(
    val time: Long,
    val duration: Int,
    val source: ByteArray,
    val start: Int,
    val size: Int,
    val description: Int,
)

/** Room for a table of contents, which can only be filled in once every segment is saved. */
@Serializable
internal data class HlsReservedIndex(val offset: Long, val size: Int, val trackId: Int, val timescale: Long)

/**
 * Adds separate audio tracks to a fragmented MP4. The header lists all tracks, and the samples of each
 * audio track that belong to a video segment follow right after it as a fragment of their own.
 */
internal class HlsFmp4Muxer private constructor(
    private val video: Mp4Track,
    private val tracks: List<Track>,
    private val videoDiscontinuities: List<Int>,
    override val header: ByteArray,
) : HlsAudioMuxer {

    private class Track(val id: Int, val timescale: Long, val reader: HlsAudioReader<Mp4Sample>)

    override val reserved: ByteArray = HlsByteBuffer().apply {
        val size = SIDX_HEADER_BYTES + SIDX_ENTRY_BYTES * videoDiscontinuities.size
        writeInt(size)
        write("free".encodeToByteArray())
        write(ByteArray(size - 8))
    }.toByteArray()

    val index: HlsReservedIndex
        get() = HlsReservedIndex(header.size.toLong(), reserved.size, video.id, video.timescale)

    override val cursors: List<HlsAudioCursor>
        get() = tracks.map { HlsAudioCursor(it.reader.segment, it.reader.unit) }

    override suspend fun mux(index: Int, video: ByteArray, offset: Long): ByteArray {
        val isLast = index == videoDiscontinuities.lastIndex
        val discontinuity = if (isLast) Int.MAX_VALUE else videoDiscontinuities[index]
        val out = HlsByteBuffer(video.size + video.size / 8)
        val end = out.writeVideo(video, offset)

        tracks.forEach { track ->
            val samples = mutableListOf<Mp4Sample>()
            while (true) {
                val next = track.reader.peek(discontinuity) ?: break
                val sample = next.value
                if (!isLast && !next.isFromEarlierPart && sample.time.toDouble() / track.timescale >= end) break
                samples += sample
                track.reader.advance()
            }
            samples.inRuns().forEach { out.writeFragment(track.id, index + 1, it) }
        }
        // An empty box marks where the segment ends, for the table of contents.
        out.box("free") {}
        return out.toByteArray()
    }

    /** Returns when the segment ends, in seconds. */
    private fun HlsByteBuffer.writeVideo(segment: ByteArray, offset: Long): Double {
        var end = 0L
        var previous = ""
        segment.boxes().forEach { box ->
            // An index or a marker of its own would be wrong in the joined file.
            if (box.type in droppedBoxes && previous != "moof") return@forEach
            val copy = segment.copyOfRange(box.start, box.end)
            if (box.type == "moof") {
                val position = offset + size
                copy.children(MOOF_HEADER_BYTES).filter { it.type == "traf" }.forEach { traf ->
                    val fragment = copy.fragment(traf) ?: return@forEach
                    if (fragment.trackId == video.id) end = maxOf(end, fragment.end(video))
                    fragment.baseOffsetPosition?.let { copy.setLong(it, position) }
                }
            }
            write(copy)
            previous = box.type
        }
        if (end == 0L) throw HlsMuxException("A video segment has no video in it")
        return end.toDouble() / video.timescale
    }

    companion object {
        fun create(
            videoInitialization: ByteArray,
            audioInitializations: List<ByteArray>,
            cursors: List<HlsAudioCursor>?,
            languages: List<String?>,
            videoDiscontinuities: List<Int>,
            audioDiscontinuities: List<List<Int>>,
            fetch: suspend (track: Int, segment: Int) -> ByteArray,
        ): Pair<HlsFmp4Muxer, List<HlsAudioReader<*>>> {
            val moov = videoInitialization.movie()
            val videoTracks = videoInitialization.tracks(moov)
            val video = videoTracks.firstOrNull { it.handler == "vide" } ?: throw HlsMuxException("The video has no video track")
            val firstId = videoTracks.maxOf { it.id } + 1
            val sources = audioInitializations.map { bytes ->
                bytes to (
                    bytes.tracks(bytes.movie()).firstOrNull { it.handler == "soun" }
                        ?: throw HlsMuxException("There is no audio in the audio track")
                    )
            }
            val tracks = sources.mapIndexed { index, (_, source) ->
                Track(
                    id = firstId + index,
                    timescale = source.timescale,
                    reader = HlsAudioReader(cursors?.getOrNull(index) ?: HlsAudioCursor(), audioDiscontinuities[index]) { segment ->
                        fetch(index, segment).samples(source)
                    },
                )
            }
            val header = joinedHeader(videoInitialization, moov, sources, firstId, languages)
            return HlsFmp4Muxer(video, tracks, videoDiscontinuities, header) to tracks.map { it.reader }
        }

        private fun joinedHeader(
            video: ByteArray,
            moov: Mp4Box,
            sources: List<Pair<ByteArray, Mp4Track>>,
            firstId: Int,
            languages: List<String?>,
        ): ByteArray {
            val children = video.children(moov)
            val timescale = video.movieTimescale(moov)
            val lastTrack = children.last { it.type == "trak" }
            val out = HlsByteBuffer(video.size * 2)
            video.boxes().firstOrNull { it.type == "ftyp" }?.let { out.write(video, it.start, it.end) }
            out.box("moov") {
                children.forEach { child ->
                    when (child.type) {
                        "mvhd" -> {
                            val copy = video.copyOfRange(child.start, child.end)
                            copy.setInt(copy.size - 4, firstId + sources.size)
                            write(copy)
                        }
                        "mvex" -> box("mvex") {
                            write(video, child.content, child.end)
                            sources.forEachIndexed { index, (_, source) ->
                                box("trex") {
                                    writeInt(0)
                                    writeInt(firstId + index)
                                    writeInt(source.defaultDescription)
                                    writeInt(source.defaultDuration)
                                    writeInt(source.defaultSize)
                                    writeInt(source.defaultFlags)
                                }
                            }
                        }
                        else -> write(video, child.start, child.end)
                    }
                    if (child == lastTrack) {
                        sources.forEachIndexed { index, (bytes, source) ->
                            val scale = timescale.toDouble() / bytes.movieTimescale(bytes.movie())
                            write(bytes.trackCopy(source, firstId + index, scale, languages[index]))
                        }
                    }
                }
            }
            return out.toByteArray()
        }

        private fun ByteArray.trackCopy(track: Mp4Track, id: Int, scale: Double, language: String?): ByteArray {
            val copy = copyOfRange(track.box.start, track.box.end)
            val trak = copy.boxes().first()
            copy.find(trak, "tkhd")?.let { box ->
                val long = copy.u8(box.content) == 1
                // Enabled and part of the film.
                copy[box.content + 3] = (copy.u8(box.content + 3) or 3).toByte()
                copy.setInt(box.content + if (long) 20 else 12, id)
                copy.scale(box.content + if (long) 28 else 20, long, scale)
            }
            copy.find(trak, "edts", "elst")?.let { box ->
                val long = copy.u8(box.content) == 1
                val entry = if (long) 20 else 12
                repeat(copy.i32(box.content + 4)) { copy.scale(box.content + 8 + it * entry, long, scale) }
            }
            val code = language?.toThreeLetterLanguage()
            if (code != null) {
                copy.find(trak, "mdia", "mdhd")?.let { box ->
                    val position = box.content + if (copy.u8(box.content) == 1) 32 else 20
                    val packed = code.fold(0) { value, letter -> (value shl 5) or (letter.code - 0x60) }
                    copy[position] = (packed shr 8).toByte()
                    copy[position + 1] = packed.toByte()
                }
            }
            return copy
        }

        private fun ByteArray.scale(position: Int, long: Boolean, factor: Double) {
            if (factor == 1.0) return
            if (long) {
                val value = i64(position)
                if (value > 0) setLong(position, (value * factor).toLong())
            } else {
                val value = u32(position)
                if (value != 0xFFFFFFFFL) setInt(position, (value * factor).toLong().toInt())
            }
        }
    }
}

private const val MOOF_HEADER_BYTES = 8
private const val SIDX_HEADER_BYTES = 40
private const val SIDX_ENTRY_BYTES = 12
private val droppedBoxes = setOf("styp", "sidx", "ssix", "emsg", "prft", "mfra")

/**
 * Fills in the table of contents that [index] left room for. Players need it to jump to another
 * position. It only reads what is saved, so it also works when the app was closed right before.
 */
internal fun HlsDownloadFiles.completeIndex(index: HlsReservedIndex, end: Long) {
    class Entry(val offset: Long, val time: Long, val end: Long)

    val entries = mutableListOf<Entry>()
    var segmentStart = index.offset + index.size
    var isNewSegment = true
    var position = segmentStart
    while (position + 8 <= end) {
        val start = readPartial(position, minOf(16L, end - position).toInt())
        val size = when (val short = start.u32(0)) {
            1L -> start.i64(8)
            else -> short
        }
        if (size < 8) return
        when (start.boxType(4)) {
            "free" -> {
                segmentStart = position + size
                isNewSegment = true
            }
            "moof" -> if (isNewSegment) {
                val moof = readPartial(position, size.toInt())
                val fragment = moof.children(MOOF_HEADER_BYTES)
                    .filter { it.type == "traf" }
                    .firstNotNullOfOrNull { box -> moof.fragment(box)?.takeIf { it.trackId == index.trackId } }
                if (fragment != null) {
                    entries += Entry(segmentStart, fragment.time, fragment.time + fragment.knownDuration)
                    isNewSegment = false
                }
            }
        }
        position += size
    }
    val room = (index.size - SIDX_HEADER_BYTES) / SIDX_ENTRY_BYTES
    if (entries.isEmpty() || entries.size != room) return

    val sidx = HlsByteBuffer(index.size)
    sidx.writeInt(index.size)
    sidx.write("sidx".encodeToByteArray())
    sidx.writeInt(0x01000000)
    // Of no track in particular. ExoPlayer doesn't look at this number, and FFmpeg would take an index of
    // one track for the place of all its fragments and jump wrong. Without an index it finds its own way.
    sidx.writeInt(0)
    sidx.writeInt(index.timescale.toInt())
    sidx.writeLong(entries.first().time)
    sidx.writeLong(0)
    sidx.writeInt(entries.size)
    var lastDuration = 0L
    entries.forEachIndexed { number, entry ->
        val next = entries.getOrNull(number + 1)
        val duration = ((next?.time ?: entry.end) - entry.time).takeIf { it > 0 } ?: lastDuration
        lastDuration = duration
        sidx.writeInt(((next?.offset ?: end) - entry.offset).toInt())
        sidx.writeInt(duration.toInt())
        // Starts with a picture that can be shown on its own.
        sidx.writeInt(0x90000000.toInt())
    }
    patchPartial(index.offset, sidx.toByteArray())
}

private data class Mp4Box(val type: String, val start: Int, val content: Int, val end: Int)

private class Mp4Track(
    val box: Mp4Box,
    val id: Int,
    val handler: String,
    val timescale: Long,
    val defaultDescription: Int,
    val defaultDuration: Int,
    val defaultSize: Int,
    val defaultFlags: Int,
)

private class Mp4Run(
    val dataOffset: Int?,
    /** Null where the fragment's or the track's default holds. */
    val durations: List<Int?>,
    val sizes: List<Int?>,
)

private class Mp4Fragment(
    val trackId: Int,
    val time: Long,
    val description: Int?,
    /** Where the fragment says at which position of the file it is, if it does. */
    val baseOffsetPosition: Int?,
    val runs: List<Mp4Run>,
    val defaultDuration: Int?,
    val defaultSize: Int?,
) {
    /** Zero when only the track's default says it. */
    val knownDuration: Long get() = duration(trackDefault = 0)

    fun end(track: Mp4Track): Long = time + duration(track.defaultDuration)

    private fun duration(trackDefault: Int): Long =
        runs.sumOf { run -> run.durations.sumOf { (it ?: defaultDuration ?: trackDefault).toLong() } }
}

private fun ByteArray.boxType(position: Int): String =
    CharArray(4) { this[position + it].toInt().toChar() }.concatToString()

private fun ByteArray.boxes(from: Int = 0, to: Int = size): List<Mp4Box> {
    val boxes = mutableListOf<Mp4Box>()
    var position = from
    while (position + 8 <= to) {
        val short = u32(position)
        val content = position + if (short == 1L) 16 else 8
        if (content > to) break
        val length = when (short) {
            0L -> (to - position).toLong()
            1L -> i64(position + 8)
            else -> short
        }
        if (length < content - position || position + length > to) throw HlsMuxException("A piece of the stream is cut off")
        val end = (position + length).toInt()
        boxes += Mp4Box(boxType(position + 4), position, content, end)
        position = end
    }
    return boxes
}

private fun ByteArray.children(box: Mp4Box): List<Mp4Box> = boxes(box.content, box.end)

private fun ByteArray.children(headerBytes: Int): List<Mp4Box> = boxes(headerBytes, size)

private fun ByteArray.find(parent: Mp4Box, vararg path: String): Mp4Box? =
    path.fold(parent as Mp4Box?) { box, type -> box?.let { children(it).firstOrNull { child -> child.type == type } } }

private fun ByteArray.movie(): Mp4Box =
    boxes().firstOrNull { it.type == "moov" } ?: throw HlsMuxException("The stream isn't an MP4")

private fun ByteArray.movieTimescale(moov: Mp4Box): Long {
    val mvhd = find(moov, "mvhd") ?: throw HlsMuxException("The stream has no header")
    return u32(mvhd.content + if (u8(mvhd.content) == 1) 20 else 12).coerceAtLeast(1)
}

private fun ByteArray.tracks(moov: Mp4Box): List<Mp4Track> {
    val defaults = find(moov, "mvex")?.let(::children).orEmpty().filter { it.type == "trex" }.associateBy { i32(it.content + 4) }
    return children(moov).filter { it.type == "trak" }.mapNotNull { trak ->
        val tkhd = find(trak, "tkhd") ?: return@mapNotNull null
        val mdhd = find(trak, "mdia", "mdhd") ?: return@mapNotNull null
        val hdlr = find(trak, "mdia", "hdlr") ?: return@mapNotNull null
        val id = i32(tkhd.content + if (u8(tkhd.content) == 1) 20 else 12)
        val trex = defaults[id]?.content
        Mp4Track(
            box = trak,
            id = id,
            handler = boxType(hdlr.content + 8),
            timescale = u32(mdhd.content + if (u8(mdhd.content) == 1) 20 else 12).coerceAtLeast(1),
            defaultDescription = trex?.let { i32(it + 8) } ?: 1,
            defaultDuration = trex?.let { i32(it + 12) } ?: 0,
            defaultSize = trex?.let { i32(it + 16) } ?: 0,
            defaultFlags = trex?.let { i32(it + 20) } ?: 0,
        )
    }
}

private fun ByteArray.fragment(traf: Mp4Box): Mp4Fragment? {
    val children = children(traf)
    val tfhd = children.firstOrNull { it.type == "tfhd" }?.content ?: return null
    val flags = i32(tfhd) and 0xFFFFFF
    var position = tfhd + 8
    fun next(flag: Int, bytes: Int): Int? = if (flags and flag == 0) null else position.also { position += bytes }
    val baseOffset = next(0x01, 8)
    val description = next(0x02, 4)
    val duration = next(0x08, 4)
    val size = next(0x10, 4)
    val tfdt = children.firstOrNull { it.type == "tfdt" }?.content ?: throw HlsMuxException("A piece of the stream has no time")
    return Mp4Fragment(
        trackId = i32(tfhd + 4),
        time = if (u8(tfdt) == 1) i64(tfdt + 4) else u32(tfdt + 4),
        description = description?.let(::i32),
        baseOffsetPosition = baseOffset,
        runs = children.filter { it.type == "trun" }.map { run(it.content) },
        defaultDuration = duration?.let(::i32),
        defaultSize = size?.let(::i32),
    )
}

private fun ByteArray.run(trun: Int): Mp4Run {
    val flags = i32(trun) and 0xFFFFFF
    val count = i32(trun + 4)
    var position = trun + 8
    fun next(flag: Int): Int? = if (flags and flag == 0) null else i32(position).also { position += 4 }
    val dataOffset = next(0x01)
    next(0x04)
    val durations = ArrayList<Int?>(count)
    val sizes = ArrayList<Int?>(count)
    repeat(count) {
        durations += next(0x100)
        sizes += next(0x200)
        next(0x400)
        next(0x800)
    }
    return Mp4Run(dataOffset, durations, sizes)
}

/** The samples of [track] in this segment. */
private fun ByteArray.samples(track: Mp4Track): List<Mp4Sample> {
    val samples = mutableListOf<Mp4Sample>()
    boxes().filter { it.type == "moof" }.forEach { moof ->
        children(moof).filter { it.type == "traf" }.forEach { traf ->
            val fragment = fragment(traf)?.takeIf { it.trackId == track.id } ?: return@forEach
            var time = fragment.time
            var position = moof.end + 8
            fragment.runs.forEach { run ->
                run.dataOffset?.let { position = moof.start + it }
                run.durations.forEachIndexed { index, ownDuration ->
                    val duration = ownDuration ?: fragment.defaultDuration ?: track.defaultDuration
                    val size = run.sizes[index] ?: fragment.defaultSize ?: track.defaultSize
                    if (position < 0 || size < 0 || position + size > this.size) {
                        throw HlsMuxException("A piece of the audio is cut off")
                    }
                    samples += Mp4Sample(time, duration, this, position, size, fragment.description ?: track.defaultDescription)
                    time += duration
                    position += size
                }
            }
        }
    }
    return samples
}

/** Splits where the audio has a gap, because a fragment only names the time of its first sample. */
private fun List<Mp4Sample>.inRuns(): List<List<Mp4Sample>> {
    val runs = mutableListOf<MutableList<Mp4Sample>>()
    forEach { sample ->
        val last = runs.lastOrNull()?.last()
        if (last == null || last.time + last.duration != sample.time || last.description != sample.description) {
            runs += mutableListOf<Mp4Sample>()
        }
        runs.last() += sample
    }
    return runs
}

private fun HlsByteBuffer.box(type: String, content: HlsByteBuffer.() -> Unit) {
    val start = size
    writeInt(0)
    write(type.encodeToByteArray())
    content()
    setInt(start, size - start)
}

private fun HlsByteBuffer.writeFragment(trackId: Int, number: Int, samples: List<Mp4Sample>) {
    val start = size
    var dataOffsetPosition = 0
    box("moof") {
        box("mfhd") {
            writeInt(0)
            writeInt(number)
        }
        box("traf") {
            box("tfhd") {
                writeInt(DEFAULT_BASE_IS_MOOF or 0x22)
                writeInt(trackId)
                writeInt(samples.first().description)
                writeInt(SYNC_SAMPLE)
            }
            box("tfdt") {
                writeInt(0x01000000)
                writeLong(samples.first().time)
            }
            box("trun") {
                writeInt(0x000301)
                writeInt(samples.size)
                dataOffsetPosition = size
                writeInt(0)
                samples.forEach {
                    writeInt(it.duration)
                    writeInt(it.size)
                }
            }
        }
    }
    setInt(dataOffsetPosition, size - start + 8)
    box("mdat") { samples.forEach { write(it.source, it.start, it.start + it.size) } }
}

private fun ByteArray.setInt(position: Int, value: Int) {
    for (index in 0..3) this[position + index] = (value ushr (24 - 8 * index)).toByte()
}

private fun ByteArray.setLong(position: Int, value: Long) {
    setInt(position, (value ushr 32).toInt())
    setInt(position + 4, value.toInt())
}
