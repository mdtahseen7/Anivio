package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals

class StreamQualityBandsTest {
    private fun stream(name: String, addon: String = "a") = StreamItem(name = name, url = "https://x/$name", addonName = addon, addonId = addon)

    private fun group(vararg streams: StreamItem) =
        AddonStreamGroup(addonName = "a", addonId = "a", streams = streams.toList(), isLoading = false)

    @Test
    fun bestPictureComesFirstAndUnstatedLast() {
        val bands = streamQualityBands(listOf(group(stream("Mirror"), stream("Show 720p"), stream("Show 1080p"), stream("Show 4K"))))
        assertEquals(listOf(2160, 1080, 720, null), bands.map { it.height })
        assertEquals(
            listOf(PictureSharpness.Sharp, PictureSharpness.Sharp, PictureSharpness.Fine, PictureSharpness.Fog),
            pictureSharpness(bands, searching = false),
        )
    }

    @Test
    fun aPageWithNothingToCompareKeepsItsPicture() {
        val bands = streamQualityBands(listOf(group(stream("Mirror"))))
        assertEquals(listOf(PictureSharpness.Sharp), pictureSharpness(bands, searching = false))
        assertEquals(listOf(PictureSharpness.Searching), pictureSharpness(emptyList(), searching = true))
    }
}
