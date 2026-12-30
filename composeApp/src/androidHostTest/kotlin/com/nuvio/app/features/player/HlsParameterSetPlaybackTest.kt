package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import com.nuvio.app.features.player.TestTransportStream.mediaPlaylist
import com.nuvio.app.features.player.TestTransportStream.segment
import java.io.EOFException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.ByteString.Companion.decodeBase64
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Robolectric because Media3 needs android.util collections, TextUtils and Log here.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HlsParameterSetPlaybackTest {

    @Test
    fun media3OutputsVideoFromASegmentWithoutParameterSetsOnceTheInitSegmentIsFed() {
        val head = assertNotNull(HlsParameterSetInit.scanSegmentHead(segment(withParameterSets = true)))
        val init = assertNotNull(HlsParameterSetInit.buildInitSegment(head))

        val primed = extract(init, segment(withParameterSets = false))
        assertEquals(1920, primed.format?.width)
        assertEquals(1080, primed.format?.height)
        assertTrue(primed.sampleFlags.isNotEmpty())
        assertTrue(primed.sampleFlags.first() and C.BUFFER_FLAG_KEY_FRAME != 0)

        // Without it Media3 never gets a video format or sample: the reported stall.
        val unprimed = extract(segment(withParameterSets = false))
        assertNull(unprimed.format)
        assertTrue(unprimed.sampleFlags.isEmpty())
    }

    @Test
    fun segmentCheckGivesUpAtItsTimeLimit() {
        val started = System.nanoTime()
        assertNull(resultWithin(100) { Thread.sleep(5_000); "late" })
        assertTrue(System.nanoTime() - started < 2_000_000_000L)

        assertEquals("done", resultWithin(1_000) { "done" })
        assertNull(resultWithin<String>(1_000) { throw IllegalStateException("host gone") })
    }

    @Test
    fun playlistGetsAnInitSegmentOnlyWhenTheSecondSegmentLacksParameterSets() {
        val playlist = mediaPlaylist()
        val first = segment(withParameterSets = true)
        val fetched = ArrayList<String>()

        val rewritten = assertNotNull(
            HlsParameterSetInit.withParameterSetInit(playlist, "https://host/hls/index.m3u8?t=1") { uri ->
                fetched += uri
                if (uri.endsWith("seg_000.ts")) first else segment(withParameterSets = false)
            }
        )

        assertEquals(listOf("https://host/hls/seg_001.ts", "https://host/hls/seg_000.ts"), fetched)
        val mapLine = rewritten.lines().single { it.startsWith("#EXT-X-MAP") }
        assertTrue(rewritten.indexOf(mapLine) < rewritten.indexOf("#EXTINF"))
        val init = assertNotNull(mapLine.substringAfter("base64,").removeSuffix("\"").decodeBase64()).toByteArray()
        val firstHead = assertNotNull(HlsParameterSetInit.scanSegmentHead(first))
        assertContentEquals(HlsParameterSetInit.buildInitSegment(firstHead), init)

        val healthy = HlsParameterSetInit.withParameterSetInit(playlist, "https://host/hls/index.m3u8") {
            segment(withParameterSets = true)
        }
        assertNull(healthy)
    }

    private class RecordingTrack(val type: Int) : TrackOutput {
        var format: Format? = null
        val sampleFlags = ArrayList<Int>()

        override fun format(format: Format) {
            this.format = format
        }

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            val read = input.read(ByteArray(length), 0, length)
            if (read == C.RESULT_END_OF_INPUT && !allowEndOfInput) throw EOFException()
            return read
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            data.skipBytes(length)
        }

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            sampleFlags += flags
        }
    }

    /** Feeds [inputs] through one HLS-mode TsExtractor, as ExoPlayer does with an init segment and a segment. */
    private fun extract(vararg inputs: ByteArray): RecordingTrack {
        val tracks = HashMap<Int, RecordingTrack>()
        val extractor = TsExtractor(
            TsExtractor.MODE_HLS,
            TsExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA,
            SubtitleParser.Factory.UNSUPPORTED,
            TimestampAdjuster(0),
            DefaultTsPayloadReaderFactory(DefaultTsPayloadReaderFactory.FLAG_IGNORE_SPLICE_INFO_STREAM),
            TsExtractor.DEFAULT_TIMESTAMP_SEARCH_BYTES
        )
        extractor.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput = tracks.getOrPut(id) { RecordingTrack(type) }
            override fun endTracks() = Unit
            override fun seekMap(seekMap: SeekMap) = Unit
        })
        for (bytes in inputs) {
            var position = 0
            val reader = object : DataReader {
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (length == 0) return 0
                    if (position >= bytes.size) return C.RESULT_END_OF_INPUT
                    val count = minOf(length, bytes.size - position)
                    bytes.copyInto(buffer, offset, position, position + count)
                    position += count
                    return count
                }
            }
            val input = DefaultExtractorInput(reader, 0, bytes.size.toLong())
            while (extractor.read(input, PositionHolder()) == Extractor.RESULT_CONTINUE) Unit
        }
        return tracks.values.single { it.type == C.TRACK_TYPE_VIDEO }
    }
}
