package com.nuvio.app.features.anime

import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.player.skip.PlayerNextEpisodeRules
import com.nuvio.app.features.streams.StreamItem
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnimeEpisodeAnnotationsTest {
    private val ids = AnimeEpisodeIds(aniListId = 21, malId = 21)

    @Test
    fun fillerPagesAndApiFlagsUseEntryRelativeNumbers() {
        val page = Json { ignoreUnknownKeys = true }.decodeFromString<JikanEpisodePage>(
            """{"data":[{"mal_id":101,"filler":false,"recap":true},{"mal_id":102,"filler":true}]}""",
        )
        assertEquals(listOf(102), page.fillerEpisodes())
        assertEquals(1, fillerPageForEpisode(100))
        assertEquals(2, fillerPageForEpisode(101))
        assertEquals(11, fillerPageForEpisode(1_001))
        val flags = AnimeEpisodeAnnotations(page.fillerEpisodes().toSet())
        assertTrue(flags.annotate(ids, episode(102)).isFiller)
        assertFalse(flags.annotate(ids, episode(102).copy(id = "anilist:70:1:102")).isFiller)
        assertFalse(flags.annotate(ids, episode(102).copy(season = 2)).isFiller)
    }

    @Test
    fun dubCoverageAppliesOnlyToKnownReleasedAudioAndProviderLabelsTakePrecedence() {
        val response = Json.decodeFromString<AniDubResponse>(
            """{"anilistId":21,"dubs":[{"language":"fr","dubbedEpisodes":20},{"language":"en","status":"dubbed","dubbedEpisodes":10}]}""",
        )
        val flags = AnimeEpisodeAnnotations(dubbedThrough = response.englishDubCount())
        assertEquals(true, flags.annotate(ids, episode(10)).hasDub)
        assertEquals(false, flags.annotate(ids, episode(11)).hasDub)
        assertNull(flags.annotate(ids, episode(1).copy(id = "tmdb:21:1:1")).hasDub)
        val subtitled = flags.annotate(ids, episode(2).copy(streams = listOf(stream("Japanese [SUB]"))))
        assertNull(subtitled.hasDub)
        assertEquals(true, subtitled.hasSub)
        assertEquals(true, flags.annotate(ids, episode(12).copy(streams = listOf(stream("Dual Audio")))).hasDub)
        assertEquals(false, flags.annotate(ids, episode(3).copy(hasDub = false)).hasDub)
        assertNull(AniDubResponse(dub = AniDubCoverage("en", "dubbed", null)).englishDubCount())
    }

    @Test
    fun nextEpisodeSkipsConfirmedFillerOnlyWhenEnabled() {
        val episodes = listOf(episode(1), episode(2), episode(3).copy(isFiller = true), episode(4), episode(5))
        val confirmed = setOf(episode(2).id)
        assertEquals(2, PlayerNextEpisodeRules.resolveNextEpisode(episodes, 1, 1)?.episode)
        assertEquals(4, PlayerNextEpisodeRules.resolveNextEpisode(episodes, 1, 1, true, confirmed)?.episode)
        assertEquals(2, PlayerNextEpisodeRules.resolveNextEpisode(episodes, 1, 1, true)?.episode)
        val upcoming = episodes.map { if (it.episode == 2) it.copy(released = "2999-12-01") else it }
        assertEquals(2, PlayerNextEpisodeRules.resolveNextEpisode(upcoming, 1, 1, true, confirmed)?.episode)
    }

    private fun episode(number: Int) = MetaVideo("anilist:21:1:$number", "Episode $number", season = 1, episode = number)
    private fun stream(name: String) = StreamItem(name = name, addonName = "Provider", addonId = "provider")
}
