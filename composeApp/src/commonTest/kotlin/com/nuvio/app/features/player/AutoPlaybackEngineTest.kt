package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals

class AutoPlaybackEngineTest {
    private fun assertEngine(expected: AndroidPlaybackEngine, vararg texts: String?) =
        assertEquals(expected, resolveAutoPlaybackEngine(*texts), texts.joinToString())

    @Test
    fun `10-bit h264 starts with libmpv`() {
        assertEngine(AndroidPlaybackEngine.Libmpv, "[Group] Show - 05 [BD 1080p Hi10P FLAC].mkv")
        assertEngine(AndroidPlaybackEngine.Libmpv, "Show S01E05 1080p x264 10-bit")
        assertEngine(AndroidPlaybackEngine.Libmpv, "Show", "H.264 10bits AAC")
        assertEngine(AndroidPlaybackEngine.Libmpv, "https://cdn.example/Show_05_x264_10bit.mkv")
    }

    @Test
    fun `old containers start with libmpv`() {
        assertEngine(AndroidPlaybackEngine.Libmpv, "https://cdn.example/show/05.rmvb")
        assertEngine(AndroidPlaybackEngine.Libmpv, "Show 05.wmv", null)
    }

    @Test
    fun `everything else starts with exoplayer`() {
        assertEngine(AndroidPlaybackEngine.ExoPlayer)
        assertEngine(AndroidPlaybackEngine.ExoPlayer, "Server 1", "1080p sub", "https://cdn.example/master.m3u8")
        assertEngine(AndroidPlaybackEngine.ExoPlayer, "Show 1080p HEVC 10bit")
        assertEngine(AndroidPlaybackEngine.ExoPlayer, "Show 1080p x265 10-bit AAC.mkv")
        assertEngine(AndroidPlaybackEngine.ExoPlayer, "Show - 10 x264.mkv")
        assertEngine(AndroidPlaybackEngine.ExoPlayer, "https://cdn.example.rm/video.mp4")
    }

    @Test
    fun `hdr and dolby vision stay on exoplayer`() {
        assertEngine(AndroidPlaybackEngine.ExoPlayer, "Show 2160p HDR10+ 10bit h264")
        assertEngine(AndroidPlaybackEngine.ExoPlayer, "Show Hi10P", "Dolby Vision")
        assertEngine(AndroidPlaybackEngine.ExoPlayer, "Show.2160p.DV.x264.10bit")
    }
}
