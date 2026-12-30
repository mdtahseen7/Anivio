package com.nuvio.app.features.player.skip

import com.nuvio.app.core.anilist.AniZipEpisode
import com.nuvio.app.core.anilist.AniZipResponse
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TheIntroDbTest {
    private val json = Json { ignoreUnknownKeys = true }

    // The second half of a season: its own episode 1 is episode 17 of TheTVDB's season 4.
    private val secondHalf = AniZipResponse(
        episodes = mapOf(
            "1" to AniZipEpisode(tvdbShowId = 267440, tvdbId = 8875501, seasonNumber = 4, episodeNumber = 17),
            "2" to AniZipEpisode(seasonNumber = 4),
        ),
        mappings = buildJsonObject {
            put("thetvdb_id", JsonPrimitive(267440))
            put("themoviedb_id", JsonPrimitive("1429"))
        },
    )

    @Test
    fun `an anime is named by its own entry and episode, and a film without an episode`() {
        assertEquals("anilist_id=21&episode=1000", theIntroDbAnimeQuery("anilist_id", "21", 1000))
        assertEquals("mal_id=199", theIntroDbAnimeQuery("mal_id", "199", null))
    }

    @Test
    fun `an unmapped entry is named by the exact TheTVDB episode`() {
        assertEquals(
            "tvdb_id=267440&season=4&episode=17&mapping=official&tvdb_episode_id=8875501",
            secondHalf.theIntroDbQuery(episode = 1, isMovie = false),
        )
        assertEquals("tmdb_id=1429", secondHalf.theIntroDbQuery(episode = 1, isMovie = true))
    }

    @Test
    fun `an episode that ani zip can't place is not guessed`() {
        assertNull(secondHalf.theIntroDbQuery(episode = 2, isMovie = false))
        assertNull(secondHalf.theIntroDbQuery(episode = 3, isMovie = false))
    }

    @Test
    fun `only an unknown anime is asked about again`() {
        val unknown = theIntroDbErrorCode("""{"error":"Not in the mapping","code":"anime_not_mapped"}""")
        assertTrue(TheIntroDbReply(errorCode = unknown).isAnimeNotMapped)
        assertEquals("no_submissions", theIntroDbErrorCode("""{"error":"None yet","code":"no_submissions"}"""))
        assertNull(theIntroDbErrorCode("""{"error":"No code"}"""))
        assertNull(theIntroDbErrorCode("<html>502</html>"))
        assertNull(theIntroDbErrorCode(""))
    }

    @Test
    fun `v4 times are read and its episode list has none`() {
        val media = json.decodeFromString<TheIntroDbMediaResponse>(
            """{"tvdb_id":267440,"type":"tv","season":4,"episode":17,"intro":[{"start_ms":null,"end_ms":90000}]}""",
        )
        assertEquals(267440L, media.tvdbId)
        assertEquals(listOf(TheIntroDbSpan(startMs = null, endMs = 90_000)), media.intro)
        assertTrue(media.credits.isEmpty())
        val list = json.decodeFromString<TheIntroDbMediaResponse>("""{"tvdb_id":267440,"type":"tv","episodes":[]}""")
        assertTrue(list.intro.isEmpty())
    }
}
