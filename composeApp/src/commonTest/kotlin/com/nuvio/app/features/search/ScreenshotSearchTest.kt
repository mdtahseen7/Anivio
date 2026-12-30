package com.nuvio.app.features.search

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ScreenshotSearchTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun selectsTheStrongestResultWithAConfirmedNonAdultFlag() {
        val response = json.decodeFromString<ScreenshotSearchResponse>(
            """
            {"result":[
                {"anilist":{"id":1,"title":{"english":"Unverified"}},"similarity":0.999},
                {"anilist":{"id":2,"title":{"english":"Filtered"},"isAdult":true},"similarity":0.998},
                {"anilist":{"id":3,"title":{"romaji":"Example"},"isAdult":false},
                 "episode":[1,2],"at":279.7795,"from":272.1886,"similarity":0.9922,"image":"ignored"},
                {"anilist":{"id":4,"title":{"english":"Other"},"isAdult":false},"similarity":0.87}
            ]}
            """.trimIndent(),
        )

        val match = response.bestMatch()
        assertEquals(3, match?.anilist?.id)
        assertEquals("Example", match?.anilist?.displayTitle)
        assertEquals("1–2", match?.episodeLabel)
        assertEquals(279L, match?.timestampSeconds)
    }

    @Test
    fun rejectsWeakMatches() {
        val match = ScreenshotMatch(
            anilist = ScreenshotAnime(1, ScreenshotTitles(english = "Example"), isAdult = false),
            similarity = 0.74,
        )

        assertNull(ScreenshotSearchResponse(listOf(match)).bestMatch())
    }
}
