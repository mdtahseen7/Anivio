package com.nuvio.app.features.player

import com.nuvio.app.features.player.TestTransportStream.PPS
import com.nuvio.app.features.player.TestTransportStream.SPS
import com.nuvio.app.features.player.TestTransportStream.START
import com.nuvio.app.features.player.TestTransportStream.VIDEO_PID
import com.nuvio.app.features.player.TestTransportStream.mediaPlaylist
import com.nuvio.app.features.player.TestTransportStream.segment
import com.nuvio.app.features.player.TestTransportStream.tables
import com.nuvio.app.features.player.TestTransportStream.tsPacket
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.ByteString.Companion.toByteString

class HlsParameterSetInitTest {

    @Test
    fun segmentOpeningOnAnIdrFrameHasNoParameterSets() {
        val head = assertNotNull(HlsParameterSetInit.scanSegmentHead(segment(withParameterSets = false)))

        assertEquals(VIDEO_PID, head.videoPid)
        assertTrue(head.reachedFirstSlice)
        assertFalse(head.hasParameterSets)
    }

    @Test
    fun parameterSetsAheadOfTheFirstSliceAreReadWithoutStartCodeBytes() {
        val head = assertNotNull(HlsParameterSetInit.scanSegmentHead(segment(withParameterSets = true)))

        assertTrue(head.reachedFirstSlice)
        assertContentEquals(SPS, head.sps)
        assertContentEquals(PPS, head.pps)
    }

    @Test
    fun streamWithoutH264VideoIsNotScanned() {
        assertNull(HlsParameterSetInit.scanSegmentHead(ByteArray(188 * 4) { 0x47 }))
        assertNull(HlsParameterSetInit.scanSegmentHead(ByteArray(4096)))
    }

    @Test
    fun segmentHeadIsSettledOnceTheFirstSliceOrANonH264StreamShows() {
        val segment = segment(withParameterSets = true)
        // The tables alone, then the first video packet with the SPS, PPS and the start of the IDR slice.
        assertFalse(HlsParameterSetInit.isSegmentHeadConclusive(segment.copyOf(376)))
        assertTrue(HlsParameterSetInit.isSegmentHeadConclusive(segment.copyOf(564)))

        // AAC only: settled as soon as the PMT is read, once enough packets show it is a transport stream.
        assertTrue(HlsParameterSetInit.isSegmentHeadConclusive(tables(streamType = 0x0F) + tsPacket(0x1FFF, ByteArray(0))))
        assertFalse(HlsParameterSetInit.isSegmentHeadConclusive(ByteArray(100)))
        assertTrue(HlsParameterSetInit.isSegmentHeadConclusive(ByteArray(4096)))
    }

    @Test
    fun initSegmentCarriesTheTablesAndParameterSetsInAtLeastFivePackets() {
        val head = assertNotNull(HlsParameterSetInit.scanSegmentHead(segment(withParameterSets = true)))
        val init = assertNotNull(HlsParameterSetInit.buildInitSegment(head))

        assertEquals(0, init.size % 188)
        assertTrue(init.size / 188 >= 5)
        assertContentEquals(head.patPacket, init.copyOfRange(0, 188))
        assertContentEquals(head.pmtPacket, init.copyOfRange(188, 376))
        assertTrue(init.toByteString().indexOf((START + SPS + START + PPS).toByteString()) > 376)
    }

    @Test
    fun onlyFinishedClearMediaPlaylistsWithoutTheirOwnInitSegmentQualify() {
        assertEquals(listOf("seg_000.ts", "seg_001.ts", "seg_002.ts"), HlsParameterSetInit.eligibleSegmentUris(mediaPlaylist()))
        assertNotNull(HlsParameterSetInit.eligibleSegmentUris(mediaPlaylist(extraHeader = "#EXT-X-DISCONTINUITY-SEQUENCE:0")))
        assertNotNull(HlsParameterSetInit.eligibleSegmentUris(mediaPlaylist(extraHeader = "#EXT-X-KEY:METHOD=NONE")))

        assertNull(HlsParameterSetInit.eligibleSegmentUris(mediaPlaylist(ended = false)))
        assertNull(HlsParameterSetInit.eligibleSegmentUris(mediaPlaylist(extraHeader = "#EXT-X-MAP:URI=\"init.mp4\"")))
        assertNull(HlsParameterSetInit.eligibleSegmentUris(mediaPlaylist(extraHeader = "#EXT-X-KEY:METHOD=AES-128,URI=\"k\"")))
        assertNull(HlsParameterSetInit.eligibleSegmentUris(mediaPlaylist(extraHeader = "#EXT-X-DISCONTINUITY")))
        assertNull(
            HlsParameterSetInit.eligibleSegmentUris(
                "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,CODECS=\"avc1.640028\"\nindex.m3u8\n"
            )
        )
    }
}
