package com.nuvio.app.features.downloads

private const val PACKET = 188
private const val SYNC = 0x47
private const val FIRST_AUDIO_PID = 0x1A00
private const val MAX_SECTION_BYTES = PACKET - 5
private const val AAC_ADTS_STREAM = 0x0F
private const val FRAMES_PER_PES = 8

/** One audio packet (PES): its time in 1/90000 s, and either the packets it came in or its bare bytes. */
internal class TsAudioUnit(val time: Long, val packets: ByteArray?, val pes: ByteArray?)

/** What a video stream has to say about an audio track that is added to it. */
private class TsAudioStream(val type: Int, val descriptors: ByteArray)

private class TsAudioSegment(val stream: TsAudioStream, val units: List<TsAudioUnit>)

/**
 * Adds separate audio tracks to an MPEG transport stream. The packets of each track get a PID of their own
 * and go in between those of the video by their time, and the table of contents (PMT) lists them.
 */
internal class HlsTsMuxer private constructor(
    private val tracks: List<Track>,
    private val videoDiscontinuities: List<Int>,
) : HlsAudioMuxer {

    private class Track(
        val pid: Int,
        val stream: TsAudioStream,
        val language: String?,
        val reader: HlsAudioReader<TsAudioUnit>,
        var counter: Int,
    )

    override val header: ByteArray? = null
    override val reserved: ByteArray? = null

    override val cursors: List<HlsAudioCursor>
        get() = tracks.map { HlsAudioCursor(it.reader.segment, it.reader.unit, it.counter) }

    override suspend fun mux(index: Int, video: ByteArray, offset: Long): ByteArray {
        val packets = video.alignedPackets() ?: throw HlsMuxException("The video isn't a transport stream")
        val tables = TsTables.find(packets) ?: throw HlsMuxException("The video has no table of contents")
        val discontinuity = videoDiscontinuities[index]
        val out = HlsByteBuffer(packets.size + packets.size / 8)
        var pmtSeen = false

        for (start in packets.indices step PACKET) {
            val pid = packets.pid(start)
            if (pid == tables.pmtPid) {
                // The new table fits in one packet, so what follows the first packet of the old one goes.
                if (packets.startsUnit(start)) {
                    out.writePmt(tables, continuity = packets.u8(start + 3) and 0x0F)
                    pmtSeen = true
                }
                continue
            }
            if (pmtSeen && pid == tables.videoPid && packets.startsUnit(start)) {
                packets.pesTime(start)?.let { out.writeAudio(until = it, discontinuity) }
            }
            out.write(packets, start, start + PACKET)
        }
        if (index == videoDiscontinuities.lastIndex) out.writeAudio(until = null, discontinuity = Int.MAX_VALUE)
        return out.toByteArray()
    }

    private suspend fun HlsByteBuffer.writeAudio(until: Long?, discontinuity: Int) {
        tracks.forEach { track ->
            while (true) {
                val next = track.reader.peek(discontinuity) ?: break
                if (until != null && !next.isFromEarlierPart && next.value.time.isAfter(until)) break
                write(track, next.value)
                track.reader.advance()
            }
        }
    }

    private fun HlsByteBuffer.write(track: Track, unit: TsAudioUnit) {
        val packets = unit.packets ?: checkNotNull(unit.pes).toPackets()
        for (start in packets.indices step PACKET) {
            packets[start + 1] = ((packets.u8(start + 1) and 0xE0) or (track.pid shr 8)).toByte()
            packets[start + 2] = track.pid.toByte()
            // Counts on across segments: a player takes a repeated number for a repeated packet.
            if (packets.u8(start + 3) and 0x10 != 0) track.counter = (track.counter + 1) and 0x0F
            packets[start + 3] = ((packets.u8(start + 3) and 0xF0) or track.counter).toByte()
        }
        write(packets)
    }

    private fun HlsByteBuffer.writePmt(tables: TsTables, continuity: Int) {
        val section = HlsByteBuffer(PACKET)
        // Everything but the old length and checksum stays.
        section.write(tables.pmt, 0, tables.pmt.size - 4)
        tracks.forEach { track ->
            val descriptors = track.stream.descriptors + track.languageDescriptor()
            section.writeByte(track.stream.type)
            section.writeShort(0xE000 or track.pid)
            section.writeShort(0xF000 or descriptors.size)
            section.write(descriptors)
        }
        val body = section.toByteArray()
        val length = body.size + 4 - 3
        if (body.size + 4 > MAX_SECTION_BYTES) throw HlsMuxException("Too many audio tracks for one stream")
        body[1] = ((body.u8(1) and 0xF0) or (length shr 8)).toByte()
        body[2] = length.toByte()

        val packet = HlsByteBuffer(PACKET)
        packet.writeByte(SYNC)
        packet.writeShort(0x4000 or tables.pmtPid)
        packet.writeByte(0x10 or continuity)
        packet.writeByte(0)
        packet.write(body)
        packet.writeInt(crc32Mpeg(body))
        write(packet.toByteArray())
        write(ByteArray(PACKET - packet.size) { 0xFF.toByte() })
    }

    private fun Track.languageDescriptor(): ByteArray {
        val code = language?.toThreeLetterLanguage()
        if (code == null || stream.descriptors.descriptorTags().any { it == LANGUAGE_DESCRIPTOR }) return ByteArray(0)
        return byteArrayOf(LANGUAGE_DESCRIPTOR.toByte(), 4) + code.encodeToByteArray() + byteArrayOf(0)
    }

    companion object {
        fun create(
            cursors: List<HlsAudioCursor>?,
            languages: List<String?>,
            videoDiscontinuities: List<Int>,
            audioDiscontinuities: List<List<Int>>,
            firstSegments: List<ByteArray>,
            fetch: suspend (track: Int, segment: Int) -> ByteArray,
        ): Pair<HlsTsMuxer, List<HlsAudioReader<*>>> {
            val tracks = firstSegments.mapIndexed { index, first ->
                val cursor = cursors?.getOrNull(index) ?: HlsAudioCursor()
                Track(
                    pid = FIRST_AUDIO_PID + index,
                    stream = parseAudio(first).stream,
                    language = languages[index],
                    reader = HlsAudioReader(cursor, audioDiscontinuities[index]) { segment ->
                        parseAudio(if (segment == 0) first else fetch(index, segment)).units
                    },
                    counter = cursor.counter,
                )
            }
            return HlsTsMuxer(tracks, videoDiscontinuities) to tracks.map { it.reader }
        }

        private fun parseAudio(segment: ByteArray): TsAudioSegment =
            segment.alignedPackets()?.let(::parseTsAudio)
                ?: parseAdtsAudio(segment)
                ?: throw HlsMuxException("Unknown kind of audio")

        private fun parseTsAudio(packets: ByteArray): TsAudioSegment {
            val tables = TsTables.find(packets) ?: throw HlsMuxException("The audio has no table of contents")
            val audio = tables.streams.firstOrNull { it.isAudio } ?: throw HlsMuxException("There is no audio in the audio track")
            val units = mutableListOf<TsAudioUnit>()
            var time: Long? = null
            var current = HlsByteBuffer()
            for (start in packets.indices step PACKET) {
                if (packets.pid(start) != audio.pid) continue
                val nextTime = if (packets.startsUnit(start)) packets.pesTime(start) else null
                if (nextTime != null) {
                    time?.let { units += TsAudioUnit(it, current.toByteArray(), pes = null) }
                    // What comes before the first time belongs to the end of the segment before it.
                    if (time != null) current = HlsByteBuffer()
                    time = nextTime
                }
                current.write(packets, start, start + PACKET)
            }
            time?.let { units += TsAudioUnit(it, current.toByteArray(), pes = null) }
            return TsAudioSegment(TsAudioStream(audio.type, audio.descriptors), units)
        }

        /** Bare AAC, with the time of its first frame in an ID3 tag in front of it. */
        private fun parseAdtsAudio(segment: ByteArray): TsAudioSegment? {
            var position = 0
            var firstTime: Long? = null
            while (segment.size >= position + 10 && segment.isId3At(position)) {
                val end = position + 10 + segment.syncSafeInt(position + 6)
                if (end > segment.size) return null
                firstTime = segment.appleTimestamp(position + 10, end) ?: firstTime
                position = end
            }
            if (segment.adtsFrameLength(position) == null) return null
            val start = firstTime ?: throw HlsMuxException("The audio track doesn't say when it starts")

            val units = mutableListOf<TsAudioUnit>()
            var samples = 0L
            while (true) {
                val unitStart = position
                val unitTime = start + samples * 90_000 / segment.adtsSampleRateAt(position)
                var frames = 0
                while (frames < FRAMES_PER_PES) {
                    val length = segment.adtsFrameLength(position)?.takeIf { position + it <= segment.size } ?: break
                    samples += 1024L * ((segment.u8(position + 6) and 0x03) + 1)
                    position += length
                    frames++
                }
                if (frames == 0) break
                units += TsAudioUnit(unitTime and TIME_MASK, packets = null, pesPacket(segment, unitStart, position, unitTime))
                if (segment.adtsFrameLength(position) == null) break
            }
            return TsAudioSegment(TsAudioStream(AAC_ADTS_STREAM, ByteArray(0)), units)
        }

        private fun pesPacket(source: ByteArray, start: Int, end: Int, time: Long): ByteArray {
            val pes = HlsByteBuffer(end - start + 14)
            pes.writeInt(0x000001C0)
            pes.writeShort(end - start + 8)
            pes.writeByte(0x80)
            pes.writeByte(0x80)
            pes.writeByte(5)
            pes.writeByte(0x21 or ((time shr 29).toInt() and 0x0E))
            pes.writeShort(((time shr 14).toInt() and 0xFFFE) or 1)
            pes.writeShort(((time shl 1).toInt() and 0xFFFE) or 1)
            pes.write(source, start, end)
            return pes.toByteArray()
        }
    }
}

private const val LANGUAGE_DESCRIPTOR = 0x0A
private const val TIME_MASK = (1L shl 33) - 1

/** Times are 33 bits long and start over, about once a day. */
private fun Long.isAfter(other: Long): Boolean {
    val difference = (this - other) and TIME_MASK
    return difference != 0L && difference < (1L shl 32)
}

private fun ByteArray.pid(start: Int): Int = u16(start + 1) and 0x1FFF

private fun ByteArray.startsUnit(start: Int): Boolean = u8(start + 1) and 0x40 != 0

private fun ByteArray.payloadStart(start: Int): Int? {
    val control = u8(start + 3) shr 4 and 0x03
    val payload = when (control) {
        1 -> start + 4
        3 -> start + 5 + u8(start + 4)
        else -> return null
    }
    return payload.takeIf { it < start + PACKET }
}

/** When the packet at [start] is to be decoded, or shown if it doesn't say. */
private fun ByteArray.pesTime(start: Int): Long? {
    val pes = payloadStart(start) ?: return null
    if (pes + 14 > start + PACKET || i32(pes) ushr 8 != 1) return null
    val flags = u8(pes + 7) shr 6
    return when {
        flags and 2 == 0 -> null
        flags == 3 && pes + 19 <= start + PACKET -> timestamp(pes + 14)
        else -> timestamp(pes + 9)
    }
}

private fun ByteArray.timestamp(position: Int): Long =
    ((u8(position) shr 1 and 0x07).toLong() shl 30) or
        ((u16(position + 1) shr 1).toLong() shl 15) or
        (u16(position + 3) shr 1).toLong()

/** The whole packets in here, without what some servers put in front of them. Null for anything else. */
private fun ByteArray.alignedPackets(): ByteArray? {
    // Three packets in a row at least: one of these bytes on its own can be anything.
    fun isStart(position: Int) = position + 3 * PACKET <= size &&
        (0..4).all { position + it * PACKET >= size || u8(position + it * PACKET) == SYNC }
    val start = (0..size - 3 * PACKET).firstOrNull(::isStart) ?: return null
    if (start == 0 && size % PACKET == 0 && indices.step(PACKET).all { u8(it) == SYNC }) return this
    val out = HlsByteBuffer(size)
    var position = start
    while (position + PACKET <= size) {
        if (u8(position) == SYNC) {
            out.write(this, position, position + PACKET)
            position += PACKET
        } else {
            position = (position..size - PACKET).firstOrNull(::isStart) ?: break
        }
    }
    return out.toByteArray()
}

private class TsStream(val type: Int, val pid: Int, val descriptors: ByteArray) {
    val isVideo get() = type in videoTypes
    val isAudio get() = type in audioTypes ||
        (type == PRIVATE_DATA && descriptors.descriptorTags().any { it in audioDescriptors })

    private companion object {
        const val PRIVATE_DATA = 0x06
        val videoTypes = setOf(0x01, 0x02, 0x10, 0x1B, 0x24, 0x33)
        val audioTypes = setOf(0x03, 0x04, 0x0F, 0x11, 0x1C, 0x81, 0x82, 0x84, 0x87, 0x88)
        // AC-3, E-AC-3, DTS, AAC and the extension that Opus and AC-4 use.
        val audioDescriptors = setOf(0x6A, 0x7A, 0x7B, 0x7C, 0x7F)
    }
}

private fun ByteArray.descriptorTags(): List<Int> {
    val tags = mutableListOf<Int>()
    var position = 0
    while (position + 2 <= size) {
        tags += u8(position)
        position += 2 + u8(position + 1)
    }
    return tags
}

/** The tables at the start of a transport stream: which packets hold what. */
private class TsTables(val pmtPid: Int, val pmt: ByteArray, val streams: List<TsStream>) {
    val videoPid: Int = (streams.firstOrNull(TsStream::isVideo))?.pid ?: (pmt.u16(8) and 0x1FFF)

    companion object {
        fun find(packets: ByteArray): TsTables? {
            val pat = packets.section(pid = 0) ?: return null
            val pmtPid = (8..pat.size - 8 step 4)
                .firstOrNull { pat.u16(it) != 0 }
                ?.let { pat.u16(it + 2) and 0x1FFF }
                ?: return null
            val pmt = packets.section(pmtPid) ?: return null
            if (pmt.size < 16) return null
            val streams = mutableListOf<TsStream>()
            var position = 12 + (pmt.u16(10) and 0x0FFF)
            while (position + 5 <= pmt.size - 4) {
                val length = pmt.u16(position + 3) and 0x0FFF
                val end = position + 5 + length
                if (end > pmt.size - 4) return null
                streams += TsStream(
                    type = pmt.u8(position),
                    pid = pmt.u16(position + 1) and 0x1FFF,
                    descriptors = pmt.copyOfRange(position + 5, end),
                )
                position = end
            }
            return TsTables(pmtPid, pmt, streams)
        }

        /** The first complete table in the packets of [pid], its checksum included. */
        private fun ByteArray.section(pid: Int): ByteArray? {
            var section: HlsByteBuffer? = null
            for (start in indices step PACKET) {
                if (pid(start) != pid) continue
                var payload = payloadStart(start) ?: continue
                if (startsUnit(start)) {
                    payload += 1 + u8(payload)
                    section = HlsByteBuffer(PACKET)
                }
                if (section == null || payload >= start + PACKET) continue
                section.write(this, payload, start + PACKET)
                val bytes = section.toByteArray()
                if (bytes.size < 3) continue
                val length = 3 + (bytes.u16(1) and 0x0FFF)
                if (bytes.size >= length) return bytes.copyOf(length)
            }
            return null
        }
    }
}

/** Cuts a bare audio packet into transport stream packets. The PID and the counter are filled in later. */
private fun ByteArray.toPackets(): ByteArray {
    val out = HlsByteBuffer(size + size / 20 + PACKET)
    var position = 0
    while (position < size) {
        val count = minOf(PACKET - 4, size - position)
        val stuffing = PACKET - 4 - count
        out.writeByte(SYNC)
        out.writeShort(if (position == 0) 0x4000 else 0)
        out.writeByte(if (stuffing > 0) 0x30 else 0x10)
        if (stuffing > 0) {
            out.writeByte(stuffing - 1)
            if (stuffing > 1) {
                out.writeByte(0)
                out.write(ByteArray(stuffing - 2) { 0xFF.toByte() })
            }
        }
        out.write(this, position, position + count)
        position += count
    }
    return out.toByteArray()
}

private fun ByteArray.isId3At(position: Int): Boolean =
    this[position] == 'I'.code.toByte() && this[position + 1] == 'D'.code.toByte() && this[position + 2] == '3'.code.toByte()

private fun ByteArray.syncSafeInt(position: Int): Int =
    (0..3).fold(0) { value, index -> (value shl 7) or (u8(position + index) and 0x7F) }

private val appleTimestampOwner = "com.apple.streaming.transportStreamTimestamp".encodeToByteArray() + 0

private fun ByteArray.appleTimestamp(start: Int, end: Int): Long? {
    val last = end - appleTimestampOwner.size - 8
    for (position in start..last) {
        if (appleTimestampOwner.indices.all { this[position + it] == appleTimestampOwner[it] }) {
            return i64(position + appleTimestampOwner.size) and TIME_MASK
        }
    }
    return null
}

private fun ByteArray.adtsFrameLength(position: Int): Int? {
    if (position + 7 > size || u16(position) and 0xFFF6 != 0xFFF0) return null
    val length = (i32(position + 3) ushr 13) and 0x1FFF
    return length.takeIf { it > 7 && adtsSampleRates.getOrNull(u8(position + 2) shr 2 and 0x0F) != null }
}

private fun ByteArray.adtsSampleRateAt(position: Int): Int = adtsSampleRates[u8(position + 2) shr 2 and 0x0F]

private val adtsSampleRates =
    listOf(96_000, 88_200, 64_000, 48_000, 44_100, 32_000, 24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350)

private fun crc32Mpeg(bytes: ByteArray): Int {
    var crc = -1
    bytes.forEach { byte ->
        crc = crc xor (byte.toInt() shl 24)
        repeat(8) { crc = if (crc < 0) (crc shl 1) xor 0x04C11DB7 else crc shl 1 }
    }
    return crc
}
