package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MpvPlaybackErrorsTest {
    @Test
    fun `the http status is read from the log and cleared for the next file`() {
        val log = MpvErrorLog()
        log.onLog("https: HTTP error 403 Forbidden\n")
        log.onLog("Failed to open https://cdn.example.com/404.mkv.")
        assertEquals(403, log.httpStatus())
        log.clear()
        assertNull(log.httpStatus())
    }

    @Test
    fun `a stream that stops midway is an error and not the end`() {
        val url = "https://cdn.example.com/episode.mkv"
        val duration = 24 * 60_000L
        assertTrue(isEarlyMpvEnd(url, positionMs = 10 * 60_000L, durationMs = duration))
        assertFalse(isEarlyMpvEnd(url, positionMs = duration - 500L, durationMs = duration))
        // Credits cut short, short clips, unknown lengths and local files end normally.
        assertFalse(isEarlyMpvEnd(url, positionMs = duration - 90_000L, durationMs = duration))
        assertFalse(isEarlyMpvEnd(url, positionMs = 5_000L, durationMs = 50_000L))
        assertFalse(isEarlyMpvEnd(url, positionMs = 60_000L, durationMs = 0L))
        assertFalse(isEarlyMpvEnd("file:///storage/episode.mkv", positionMs = 60_000L, durationMs = duration))
        assertFalse(isEarlyMpvEnd(null, positionMs = 60_000L, durationMs = duration))
    }

    @Test
    fun `a saved position wins over a saved percentage`() {
        assertEquals("start=754.250", mpvStartOption(754_250L, 0.5f))
        assertEquals("start=25.0000%", mpvStartOption(0L, 0.25f))
        assertNull(mpvStartOption(0L, null))
    }

    @Test
    fun `header fields leave out the user agent and escape separators`() {
        assertEquals(
            """Referer: https://a.example/?q=1\,2,X-Path: C:\\dir""",
            mpvHeaderFields(
                linkedMapOf(
                    "Referer" to "https://a.example/?q=1,2",
                    "user-agent" to "Mozilla/5.0",
                    "X-Path" to "C:\\dir",
                ),
            ),
        )
        assertEquals("", mpvHeaderFields(emptyMap()))
    }
}
