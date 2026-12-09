package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamSubtitle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SeekPreviewIndexTest {
    @Test
    fun readsWebVttSpriteCuesWithoutTreatingDialogueAsImages() {
        val cues = parseSeekPreviewVtt(
            """
            WEBVTT

            00:00.000 --> 00:05.000
            sprite.webp#xywh=0,0,160,90

            00:05.000 --> 00:10.000
            sprite.webp#xywh=160,0,160,90

            00:12.000 --> 00:14.000
            A line of dialogue.
            """.trimIndent(),
            "https://cdn.example.test/show/storyboard.vtt?token=abc",
        )

        assertEquals(2, cues.size)
        assertEquals(
            SeekPreviewFrame("https://cdn.example.test/show/sprite.webp", SeekPreviewTile(160, 0, 160, 90)),
            cues.frameAt(5_000),
        )
        assertEquals(cues.last().frame, cues.frameAt(10_000))
        assertNull(cues.frameAt(11_000))
        assertNull(resolveSeekPreviewUrl("https://cdn.example.test/storyboard.vtt", "file:///sprite.png"))
    }

    @Test
    fun readsHlsTileRowsAndClipsTheLastTileToSegmentEnd() {
        val masterUrl = "https://cdn.example.test/show/master.m3u8"
        val playlist = hlsSeekPreviewPlaylist(
            """#EXT-X-IMAGE-STREAM-INF:BANDWIDTH=12000,RESOLUTION=160x90,URI="images/preview.m3u8" """,
            masterUrl,
        )
        assertEquals("https://cdn.example.test/show/images/preview.m3u8", playlist)
        val text = """
            #EXTM3U
            #EXT-X-IMAGES-ONLY
            #EXTINF:9.5,
            #EXT-X-TILES:RESOLUTION=160x90,LAYOUT=2x2,DURATION=3
            tile.jpg
            #EXT-X-ENDLIST
        """.trimIndent()
        val cues = parseHlsSeekPreviewPlaylist(text, requireNotNull(playlist))

        assertEquals(listOf(0L, 3_000L, 6_000L, 9_000L), cues.map { it.startMs })
        assertEquals(9_500L, cues.last().endMs)
        assertEquals(SeekPreviewTile(0, 90, 160, 90), cues.frameAt(6_100)?.tile)
        assertTrue(parseHlsSeekPreviewPlaylist(text.substringBefore("#EXT-X-ENDLIST"), playlist).isEmpty())
    }

    @Test
    fun findsNamedPreviewTracksButKeepsOrdinarySubtitles() {
        assertTrue(StreamSubtitle("https://cdn.example.test/thumbnail.vtt?sig=1", "und").isSeekPreviewTrack())
        assertFalse(StreamSubtitle("https://cdn.example.test/english.vtt", "en").isSeekPreviewTrack())
    }
}
