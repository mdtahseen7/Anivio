package com.nuvio.app.features.player

import com.nuvio.app.core.anilist.AniZipEpisode
import com.nuvio.app.core.anilist.AniZipResponse
import com.nuvio.app.features.addons.AddonResource
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SubtitleLookupTest {
    private val mapping = AniZipResponse(
        episodes = mapOf("1" to AniZipEpisode(seasonNumber = 3, episodeNumber = 12)),
        mappings = buildJsonObject {
            put("anilist_id", 123)
            put("imdb_id", "tt12345")
        },
    )

    @Test
    fun mapsToTheProvidersEpisodeNumberAndSeason() {
        assertEquals("tt12345:3:12", mapping.subtitleImdbVideoId(123, "series", 1))
        assertNull(mapping.subtitleImdbVideoId(123, "series", 2))
        assertNull(mapping.subtitleImdbVideoId(456, "series", 1))
        assertEquals("tt12345", mapping.subtitleImdbVideoId(123, "movie", null))
    }

    @Test
    fun recognizesTvResourcesWithoutIgnoringTheirIdPrefixes() {
        val resource = AddonResource(name = "subtitles", types = listOf("tv"), idPrefixes = listOf("tt"))
        assertTrue(resource.isCompatibleSubtitleResource("series", "tt12345:3:12"))
        assertFalse(resource.isCompatibleSubtitleResource("series", "anilist:123:1:1"))
    }
}
