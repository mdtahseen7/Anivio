package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals

class StreamOrderTest {
    private fun group(addon: String, vararg streams: Pair<String, String>, sourceName: String? = null) = AddonStreamGroup(
        addonName = addon, addonId = addon, isLoading = false,
        streams = streams.mapIndexed { index, (name, detail) ->
            StreamItem(name = name, description = detail, url = "https://x/$addon/$index", addonName = addon, addonId = addon, sourceName = sourceName)
        },
    )

    private fun rows(vararg groups: AddonStreamGroup) =
        orderedStreams(groups.toList()).map { "${it.stream.name} ${it.stream.description}" }

    @Test
    fun eachAddonKeepsItsSourcesTogetherInTheOrderOfTheFilters() {
        val rows = rows(
            group("MegaPlay", "MegaPlay (Dub)" to "auto", "MegaPlay (Sub)" to "auto"),
            group("AniLab", "AniLab" to "auto", "AniLab" to "360p", "AniLab" to "1080p", "AniLab" to "720p"),
            group("AniZone", "AniZone" to "auto"),
        )
        assertEquals(
            listOf(
                "MegaPlay (Sub) auto", "MegaPlay (Dub) auto",
                "AniLab 1080p", "AniLab 720p", "AniLab 360p", "AniLab auto",
                "AniZone auto",
            ),
            rows,
        )
    }

    @Test
    fun pictureCountsBeforeSubOrDubAndEqualsKeepTheirOrder() {
        val rows = rows(group("a", "B Sub" to "720p", "A Dub" to "1080p", "D" to "1080p", "C Sub" to "1080p", "E Dual Audio" to "4K"))
        assertEquals(listOf("E Dual Audio 4K", "D 1080p", "C Sub 1080p", "A Dub 1080p", "B Sub 720p"), rows)
    }

    @Test
    fun sitesInsideOneProviderSetStayTogether() {
        val set = group("Set", "Z" to "1080p", "Z" to "auto", sourceName = "Zoro").streams +
            group("Set", "K" to "720p", sourceName = "Kite").streams
        val rows = rows(AddonStreamGroup(addonName = "Set", addonId = "Set", streams = set, isLoading = false))
        assertEquals(listOf("K 720p", "Z 1080p", "Z auto"), rows)
    }
}
