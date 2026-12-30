package com.nuvio.app.features.anilist

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails

class AniListDiscoverFiltersTest {

    @Test
    fun `combined response yields genres and the curated tags in curated order`() {
        val data = data(
            """
            {
                "GenreCollection": ["Action", "", "Comedy"],
                "MediaTagCollection": [
                    {"name": "School", "isAdult": false, "isGeneralSpoiler": false},
                    {"name": "Isekai", "isAdult": false, "isGeneralSpoiler": false},
                    {"name": "Not Curated", "isAdult": false, "isGeneralSpoiler": false},
                    {"name": "Magic", "isAdult": true, "isGeneralSpoiler": false},
                    {"name": "Revenge", "isAdult": false, "isGeneralSpoiler": true},
                    {"name": "", "isAdult": false, "isGeneralSpoiler": false}
                ]
            }
            """,
        )

        assertEquals(listOf("Action", "Comedy"), parseAniListGenreCollection(data))
        assertEquals(listOf("Isekai", "School"), parseAniListCuratedTags(data))
    }

    @Test
    fun `a null collection fails only its own half`() {
        val data = data(
            """
            {
                "GenreCollection": null,
                "MediaTagCollection": [{"name": "Isekai", "isAdult": false, "isGeneralSpoiler": false}]
            }
            """,
        )

        assertFails { parseAniListGenreCollection(data) }
        assertEquals(listOf("Isekai"), parseAniListCuratedTags(data))
    }

    @Test
    fun `missing collections read as empty`() {
        val data = data("{}")

        assertEquals(emptyList(), parseAniListGenreCollection(data))
        assertEquals(emptyList(), parseAniListCuratedTags(data))
    }

    private fun data(raw: String): JsonObject = Json.parseToJsonElement(raw).jsonObject
}
