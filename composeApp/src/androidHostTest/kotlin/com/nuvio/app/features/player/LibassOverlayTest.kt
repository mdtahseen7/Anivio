package com.nuvio.app.features.player

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibassOverlayTest {
    @Test
    fun letterboxedVideoGetsBarsAsMargins() {
        assertEquals(
            LibassMargins(top = 140, bottom = 140, left = 0, right = 0),
            libassMargins(1920, 1080, 0f, 140f, 1920f, 940f),
        )
    }

    @Test
    fun zoomedVideoReachesPastTheScreen() {
        assertEquals(
            LibassMargins(top = -60, bottom = -60, left = -100, right = -100),
            libassMargins(1920, 1080, -100f, -60f, 2020f, 1140f),
        )
    }

    @Test
    fun marginsWaitForLayout() {
        assertNull(libassMargins(0, 0, 0f, 0f, 1920f, 1080f))
        assertNull(libassMargins(1920, 1080, 0f, 0f, 0f, 0f))
    }

    @Test
    fun renderScaleFallsBackToFullResolution() {
        assertEquals(
            listOf(1f, 0.75f, 0.5f, 0.33f, 0.25f, 1f),
            listOf("FULL", "THREE_QUARTER", "HALF", "THIRD", "QUARTER", "unknown").map(::libassRenderScaleFraction),
        )
    }

    @Test
    fun recognizesAssBeforeAndAfterExtraction() {
        assertTrue(Format.Builder().setSampleMimeType(MimeTypes.TEXT_SSA).build().isAssSubtitleFormat())
        assertTrue(
            Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCodecs(MimeTypes.TEXT_SSA)
                .build()
                .isAssSubtitleFormat(),
        )
        assertFalse(Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).build().isAssSubtitleFormat())
    }

    @Test
    fun attachedSubtitleIdsAreStableAndContainNoColon() {
        val id = attachedSubtitleTrackId("https://example.com/a.ass")
        assertEquals(id, attachedSubtitleTrackId("https://example.com/a.ass"))
        assertNotEquals(id, attachedSubtitleTrackId("https://example.com/b.ass"))
        // libass takes what follows the first colon as the id, because Media3 prefixes "1:" to it.
        assertFalse(':' in id)
    }

    @Test
    fun assContentIsRecognizedWithoutHelpFromTheUrl() {
        val ass = "\uFEFF[Script Info]\nScriptType: v4.00+\n"
        val srt = "1\n00:00:01,000 --> 00:00:02,000\nHello\n"
        assertEquals(MimeTypes.TEXT_SSA, PlayerSubtitleUtils.sniffSubtitleMimeType(ass))
        assertEquals(MimeTypes.APPLICATION_SUBRIP, PlayerSubtitleUtils.sniffSubtitleMimeType(srt))
    }
}
