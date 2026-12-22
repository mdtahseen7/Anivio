package com.nuvio.app.features.player

import java.io.ByteArrayOutputStream

/** Small H.264 transport streams for the HLS parameter set tests. */
internal object TestTransportStream {
    const val PMT_PID = 0x1000
    const val VIDEO_PID = 0x100

    // Parameter sets of the 1080p stream the stall was reported on.
    val SPS = hex("67640034acd940780227e5c05a808080a00032e9e009896811e30632c0")
    val PPS = hex("68ebe72c8b")
    val START = byteArrayOf(0, 0, 0, 1)
    val AUD = START + byteArrayOf(0x09, 0xF0.toByte())

    fun hex(value: String) = ByteArray(value.length / 2) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** A segment of three frames, opening on an IDR frame with or without the SPS and PPS before it. */
    fun segment(withParameterSets: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tables())
        val idr = AUD + (if (withParameterSets) START + SPS + START + PPS else ByteArray(0)) +
            START + byteArrayOf(0x65, 0x88.toByte()) + ByteArray(400) { 0x11 }
        val frames = listOf(idr, AUD + START + byteArrayOf(0x41, 0x9A.toByte()) + ByteArray(200) { 0x22 })
        frames.plus(frames[1]).forEachIndexed { index, frame ->
            out.write(videoPes(frame, pts = 900_000L + index * 3_000L, continuityStart = index * 4))
        }
        return out.toByteArray()
    }

    /** A PAT and a PMT listing one stream of [streamType] on [VIDEO_PID]. */
    fun tables(streamType: Int = 0x1B): ByteArray =
        tsPacket(0, section(0x00, byteArrayOf(0, 1, 0xC1.toByte(), 0, 0, 0, 1, 0xF0.toByte(), 0x00))) +
            tsPacket(
                PMT_PID,
                section(
                    0x02,
                    byteArrayOf(
                        0, 1, 0xC1.toByte(), 0, 0,
                        0xE1.toByte(), 0x00, 0xF0.toByte(), 0x00,
                        streamType.toByte(), 0xE1.toByte(), 0x00, 0xF0.toByte(), 0x00
                    )
                )
            )

    fun section(tableId: Int, body: ByteArray): ByteArray {
        val length = body.size + 4
        val header = byteArrayOf(tableId.toByte(), (0xB0 or (length shr 8)).toByte(), (length and 0xFF).toByte())
        val withoutCrc = header + body
        val crc = crc32Mpeg(withoutCrc)
        return withoutCrc + byteArrayOf((crc ushr 24).toByte(), (crc ushr 16).toByte(), (crc ushr 8).toByte(), crc.toByte())
    }

    fun tsPacket(pid: Int, section: ByteArray): ByteArray {
        val packet = ByteArray(188) { 0xFF.toByte() }
        packet[0] = 0x47
        packet[1] = (0x40 or (pid shr 8)).toByte()
        packet[2] = (pid and 0xFF).toByte()
        packet[3] = 0x10
        packet[4] = 0 // pointer field
        section.copyInto(packet, 5)
        return packet
    }

    fun videoPes(es: ByteArray, pts: Long, continuityStart: Int): ByteArray {
        val ptsBytes = byteArrayOf(
            (0x21 or ((pts shr 29) and 0x0E).toInt()).toByte(),
            (pts shr 22).toByte(),
            (0x01 or ((pts shr 14) and 0xFE).toInt()).toByte(),
            (pts shr 7).toByte(),
            (0x01 or ((pts shl 1) and 0xFE).toInt()).toByte()
        )
        val pes = byteArrayOf(0, 0, 1, 0xE0.toByte(), 0, 0, 0x80.toByte(), 0x80.toByte(), 5) + ptsBytes + es
        val out = ByteArrayOutputStream()
        var offset = 0
        var continuity = continuityStart
        while (offset < pes.size) {
            val chunk = minOf(184, pes.size - offset)
            val packet = ByteArray(188)
            packet[0] = 0x47
            packet[1] = ((if (offset == 0) 0x40 else 0) or (VIDEO_PID shr 8)).toByte()
            packet[2] = (VIDEO_PID and 0xFF).toByte()
            var write = 4
            if (chunk < 184) {
                val adaptationLength = 183 - chunk
                packet[3] = (0x30 or (continuity and 0x0F)).toByte()
                packet[4] = adaptationLength.toByte()
                if (adaptationLength > 0) {
                    packet[5] = 0
                    packet.fill(0xFF.toByte(), 6, 5 + adaptationLength)
                }
                write = 5 + adaptationLength
            } else {
                packet[3] = (0x10 or (continuity and 0x0F)).toByte()
            }
            pes.copyInto(packet, write, offset, offset + chunk)
            out.write(packet)
            offset += chunk
            continuity++
        }
        return out.toByteArray()
    }

    private fun crc32Mpeg(data: ByteArray): Int {
        var crc = -1
        for (byte in data) {
            crc = crc xor (byte.toInt() shl 24)
            repeat(8) { crc = if (crc < 0) (crc shl 1) xor 0x04C11DB7 else crc shl 1 }
        }
        return crc
    }

    /** A playlist of three segments, seg_000.ts to seg_002.ts. */
    fun mediaPlaylist(ended: Boolean = true, extraHeader: String? = null): String = buildString {
        append("#EXTM3U\n#EXT-X-VERSION:6\n#EXT-X-TARGETDURATION:10\n#EXT-X-MEDIA-SEQUENCE:0\n")
        extraHeader?.let { append(it).append('\n') }
        for (i in 0..2) append("#EXTINF:6.0,\nseg_00$i.ts\n")
        if (ended) append("#EXT-X-ENDLIST\n")
    }
}
