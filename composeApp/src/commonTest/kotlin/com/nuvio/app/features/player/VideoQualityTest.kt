package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VideoQualityTest {

    @Test
    fun sortsBestFirstAndLabelsByHeight() {
        val options = buildVideoQualityOptions(
            listOf(
                variant(id = "0:2", width = 854, height = 480, bitrate = 1_200_000),
                variant(id = "0:0", width = 1920, height = 1080, bitrate = 5_000_000),
                variant(id = "0:1", width = 1280, height = 720, bitrate = 2_800_000),
            ),
        )

        assertEquals(listOf("1080p", "720p", "480p"), options.map { it.label })
        assertEquals(listOf("0:0", "0:1", "0:2"), options.map { it.id })
        assertEquals(listOf(1080, 720, 480), options.map { it.height })
    }

    @Test
    fun dropsUnknownSizesAndVariantsAboveTheCap() {
        val options = buildVideoQualityOptions(
            variants = listOf(
                variant(id = "a", width = 1920, height = 1080),
                variant(id = "b", width = 1280, height = 720),
                variant(id = "c", width = 640, height = 360),
                variant(id = "d", width = 0, height = 0),
            ),
            cap = VideoSizeCap(maxWidth = 1280, maxHeight = 720),
        )

        assertEquals(listOf("b", "c"), options.map { it.id })
    }

    @Test
    fun capCanLeaveNothingToPick() {
        val options = buildVideoQualityOptions(
            variants = listOf(variant(id = "a", width = 1920, height = 1080)),
            cap = VideoSizeCap(maxWidth = 1280, maxHeight = 720),
        )

        assertTrue(options.isEmpty())
    }

    @Test
    fun addsBitrateOnlyWhereOneHeightHasSeveralBitrates() {
        val options = buildVideoQualityOptions(
            listOf(
                variant(id = "low", width = 1920, height = 1080, bitrate = 3_100_000),
                variant(id = "high", width = 1920, height = 1080, bitrate = 5_200_000),
                variant(id = "sd", width = 1280, height = 720, bitrate = 2_000_000),
            ),
        )

        assertEquals(listOf("1080p · 5.2 Mbps", "1080p · 3.1 Mbps", "720p"), options.map { it.label })
        assertEquals(listOf("high", "low", "sd"), options.map { it.id })
    }

    @Test
    fun mergesIndistinguishableVariantsKeepingThePinnedOne() {
        val options = buildVideoQualityOptions(
            listOf(
                variant(id = "first", width = 1280, height = 720, bitrate = 2_000_000),
                variant(id = "pinned", width = 1280, height = 720, bitrate = 2_000_000, isSelected = true),
                variant(id = "sd", width = 640, height = 360, bitrate = 800_000),
            ),
        )

        assertEquals(listOf("pinned", "sd"), options.map { it.id })
        assertEquals(listOf("720p", "360p"), options.map { it.label })
        assertTrue(options.first().isSelected)
    }

    @Test
    fun keepsTheSelectionFlagOfEachVariant() {
        val options = buildVideoQualityOptions(
            listOf(
                variant(id = "hd", width = 1920, height = 1080, isSelected = true),
                variant(id = "sd", width = 1280, height = 720),
            ),
        )

        assertEquals(listOf(true, false), options.map { it.isSelected })
    }

    @Test
    fun qualityHeightUsesTheShortSideLiftedForWideFrames() {
        assertEquals(1080, videoQualityHeight(width = 1920, height = 1080))
        assertEquals(1080, videoQualityHeight(width = 1920, height = 800))
        assertEquals(720, videoQualityHeight(width = 1280, height = 534))
        assertEquals(1080, videoQualityHeight(width = 1440, height = 1080))
        assertEquals(1080, videoQualityHeight(width = 1080, height = 1920))
        assertEquals(480, videoQualityHeight(width = 854, height = 480))
        assertEquals(720, videoQualityHeight(width = 0, height = 720))
        assertEquals(0, videoQualityHeight(width = 1920, height = 0))
    }

    @Test
    fun formatsBitrateCompactly() {
        assertEquals("800 kbps", formatVideoBitrate(800_000))
        assertEquals("1 Mbps", formatVideoBitrate(999_600))
        assertEquals("5 Mbps", formatVideoBitrate(5_000_000))
        assertEquals("5.2 Mbps", formatVideoBitrate(5_200_000))
        assertEquals("12.5 Mbps", formatVideoBitrate(12_460_000))
    }

    private fun variant(
        id: String,
        width: Int,
        height: Int,
        bitrate: Int? = null,
        isSelected: Boolean = false,
    ) = VideoVariant(
        id = id,
        width = width,
        height = height,
        bitrate = bitrate,
        isSelected = isSelected,
    )
}
