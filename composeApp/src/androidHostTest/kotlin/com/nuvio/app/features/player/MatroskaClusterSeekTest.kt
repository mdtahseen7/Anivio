@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MatroskaClusterSeekTest {
    @Test
    fun `finds the cluster before the wanted time when FFmpeg wrote the file`() {
        val file = File(clusterBytes = List(60) { 200_000 }, crc = true)
        assertEquals(file.clusterAt(second = 30), file.seek(targetSecond = 30, guess = file.starts[30] - 1_000))
    }

    @Test
    fun `goes back when the guess is past the wanted time`() {
        // The first half takes far fewer bytes than the second, so guessing by size lands too late.
        val file = File(clusterBytes = List(60) { if (it < 40) 50_000 else 900_000 })
        val read = file.seek(targetSecond = 35, guess = file.bytes.size / 2)
        assertTrue(read in file.clusterAt(20)..file.clusterAt(35), "read from $read")
    }

    @Test
    fun `goes forward when the guess is long before the wanted time`() {
        val file = File(clusterBytes = List(120) { if (it < 60) 400_000 else 40_000 })
        val read = file.seek(targetSecond = 110, guess = file.starts[50] + 10)
        assertTrue(read in file.clusterAt(95)..file.clusterAt(110), "read from $read")
    }

    @Test
    fun `falls back to the last cluster there is when the wanted part is missing`() {
        val file = File(clusterBytes = List(20) { 200_000 }, missingBytes = 6_000_000)
        val read = file.seek(targetSecond = 45, guess = 8_000_000)
        assertTrue(read in file.clusterAt(0)..file.clusterAt(19), "read from $read")
    }

    @Test
    fun `leaves a seek to a cluster alone`() {
        val file = File(clusterBytes = List(60) { 200_000 })
        assertEquals(file.clusterAt(3), file.seek(targetSecond = 50, guess = file.starts[3]))
    }

    @Test
    fun `reads the time of a cluster`() {
        val id = byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75)
        val size = byteArrayOf(0x41, 0x00)
        val time = byteArrayOf(0xE7.toByte(), 0x82.toByte(), 0x03, 0xE8.toByte())
        val position = byteArrayOf(0xA7.toByte(), 0x81.toByte(), 0x05)
        assertEquals(1_000_000L, (id + size + time).let { parseClusterTimeUs(it, it.size) })
        assertEquals(1_000_000L, (id + size + position + time).let { parseClusterTimeUs(it, it.size) })
        assertNull((id + size + position).let { parseClusterTimeUs(it, it.size) })
        assertNull((id + size + time).let { parseClusterTimeUs(it, it.size - 1) })
    }

    /** One cluster a second, after some bytes that belong to none. */
    private class File(clusterBytes: List<Int>, crc: Boolean = false, missingBytes: Int = 0) {
        val starts = mutableListOf<Int>()
        val bytes: ByteArray

        init {
            val random = Random(1)
            val out = ByteArrayOutputStream()
            out.write(random.nextBytes(70_000))
            clusterBytes.forEachIndexed { second, size ->
                starts += out.size()
                val ms = second * 1_000
                out.write(byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75))
                out.write(byteArrayOf(0x10, (size shr 16).toByte(), (size shr 8).toByte(), size.toByte()))
                if (crc) out.write(byteArrayOf(0xBF.toByte(), 0x84.toByte(), 1, 2, 3, 4))
                out.write(byteArrayOf(0xE7.toByte(), 0x83.toByte(), (ms shr 16).toByte(), (ms shr 8).toByte(), ms.toByte()))
                out.write(random.nextBytes(size))
            }
            out.write(ByteArray(missingBytes))
            bytes = out.toByteArray()
        }

        fun clusterAt(second: Int): Long = starts[second].toLong()

        /** Seeks like ExoPlayer's loader does and returns where the wrapped extractor starts reading. */
        fun seek(targetSecond: Int, guess: Int): Long {
            val target = targetSecond * C.MICROS_PER_SECOND
            val delegate = RecordingExtractor(clusterAt(0))
            val extractor = MatroskaClusterSeekExtractor(delegate)
            extractor.init(NoOutput)
            extractor.seek(guess.toLong(), target)
            val holder = PositionHolder().apply { position = guess.toLong() }
            repeat(20) {
                val result = extractor.read(input(holder.position), holder)
                delegate.readFrom?.let { return it }
                assertEquals(Extractor.RESULT_SEEK, result)
            }
            error("never settled")
        }

        private fun input(start: Long): ExtractorInput {
            var position = start.toInt()
            val reader = DataReader { target, offset, length ->
                val count = minOf(length, bytes.size - position)
                if (count <= 0) {
                    C.RESULT_END_OF_INPUT
                } else {
                    bytes.copyInto(target, offset, position, position + count)
                    position += count
                    count
                }
            }
            return DefaultExtractorInput(reader, start, bytes.size.toLong())
        }
    }

    private class RecordingExtractor(private val firstCluster: Long) : Extractor {
        var readFrom: Long? = null

        override fun init(output: ExtractorOutput) = output.seekMap(object : SeekMap {
            override fun isSeekable() = true
            override fun getDurationUs() = 60 * C.MICROS_PER_SECOND
            override fun getSeekPoints(timeUs: Long) = SeekMap.SeekPoints(SeekPoint(timeUs, firstCluster))
        })

        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
            readFrom = input.position
            return Extractor.RESULT_CONTINUE
        }

        override fun sniff(input: ExtractorInput) = true
        override fun seek(position: Long, timeUs: Long) = Unit
        override fun release() = Unit
    }

    private object NoOutput : ExtractorOutput {
        override fun track(id: Int, type: Int): TrackOutput = error("unused")
        override fun endTracks() = Unit
        override fun seekMap(seekMap: SeekMap) = Unit
    }
}
