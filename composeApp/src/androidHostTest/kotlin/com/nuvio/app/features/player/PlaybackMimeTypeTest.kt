package com.nuvio.app.features.player

import androidx.media3.common.MimeTypes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaybackMimeTypeTest {
    private fun mimeType(url: String, streamType: String? = null) =
        inferPlaybackMimeType(url = url, responseHeaders = emptyMap(), streamType = streamType)

    @Test
    fun `a percent-encoded MIME hint is understood`() {
        for (key in listOf("format", "mime", "mime_type", "content_type", "type")) {
            val url = "https://example.com/playback?$key=application%2Fdash%2Bxml"
            assertEquals(MimeTypes.APPLICATION_MPD, mimeType(url), url)
        }
        assertEquals(
            MimeTypes.APPLICATION_M3U8,
            mimeType("https://example.com/playback?mime=application%2Fvnd.apple.mpegurl"),
        )
    }

    @Test
    fun `a plain hint and an explicit stream type keep working`() {
        assertEquals(MimeTypes.APPLICATION_MPD, mimeType("https://example.com/playback?mime=application/dash+xml"))
        assertEquals(
            MimeTypes.APPLICATION_M3U8,
            mimeType("https://example.com/playback?mime=application%2Fdash%2Bxml", streamType = "hls"),
        )
    }

    @Test
    fun `an invalid escape is no hint`() {
        assertNull(mimeType("https://example.com/playback?mime=%ZZ"))
    }
}
