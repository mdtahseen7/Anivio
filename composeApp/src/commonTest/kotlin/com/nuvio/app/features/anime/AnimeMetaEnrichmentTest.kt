package com.nuvio.app.features.anime

import com.nuvio.app.core.anilist.AniZipEpisode
import com.nuvio.app.core.anilist.AniZipResponse
import com.nuvio.app.core.anilist.FallbackSeasonMapping
import com.nuvio.app.core.anilist.KitsuEpisode
import com.nuvio.app.core.anilist.TvdbEpisode
import com.nuvio.app.features.tmdb.TmdbEpisodeEnrichment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnimeMetaEnrichmentTest {
    @Test
    fun `explicit sequel titles change the label and keep the original video id`() {
        val examples = listOf(
            Triple("anilist:199111", "Grand Blue Dreaming Season 3", 3),
            Triple("anilist:195604", "Black Clover Second Season", 2),
            Triple("mal:100", "Example 3rd Season Part 2", 3),
        )
        for ((id, title, expectedSeason) in examples) {
            val video = buildEnrichedEpisodes(
                videoIdPrefix = id,
                episodeCount = 1,
                enrichment = AnimeEnrichment(),
                seriesPoster = null,
                seriesTitle = title,
                fallbackTitle = { "Episode $it" },
            ).single()
            assertEquals(expectedSeason, video.seasonForDisplay)
            assertEquals(expectedSeason, animeEpisodeSeasonForDisplay(id, title, 1))
            assertEquals(1, video.season)
            assertEquals("$id:1:1", video.id)
        }
    }

    @Test
    fun `only a single mapped season can supply a missing season label`() {
        val regular = "1" to AniZipEpisode(seasonNumber = 4)
        val special = "S1" to AniZipEpisode(seasonNumber = 0)
        assertEquals(4, animeDisplaySeason("Example Arc", AniZipResponse(episodes = mapOf(regular, special))))
        assertEquals(3, animeDisplaySeason("Example Season 3", AniZipResponse(episodes = mapOf(regular))))
        assertNull(animeDisplaySeason("Example Part 2", AniZipResponse(episodes = mapOf(
            regular,
            "2" to AniZipEpisode(seasonNumber = 5),
        ))))
        assertEquals(1, animeEpisodeSeasonForDisplay("tmdb:100", "Example Season 3", 1))
        assertEquals(0, animeEpisodeSeasonForDisplay("anilist:100", "Example Season 3", 0))
    }

    @Test
    fun `airing schedule sizes a season when provider and ani zip counts are missing`() {
        val videos = buildEnrichedEpisodes(
            videoIdPrefix = "anilist:213805",
            episodeCount = null,
            enrichment = AnimeEnrichment(
                airingScheduleByEpisode = mapOf(4 to 1_800_000_000L, 5 to 1_800_086_400_000L),
            ),
            seriesPoster = null,
            fallbackTitle = { number -> "Episode $number" },
        )

        assertEquals(5, videos.size)
        assertEquals("anilist:213805:1:1", videos.first().id)
        assertEquals("anilist:213805:1:5", videos.last().id)
        assertEquals(1_800_086_400_000L, videos.last().airingAtEpochMs)
    }

    private val twoSeasons = listOf(1, 2).flatMap { season ->
        (1..12).map { n -> TvdbEpisode(number = n, seasonNumber = season, overview = "s$season e$n") }
    }

    private fun mapped(season: Int, tvdbNumbers: IntRange) = AniZipResponse(
        episodes = tvdbNumbers.withIndex().associate { (index, number) ->
            "${index + 1}" to AniZipEpisode(seasonNumber = season, episodeNumber = number)
        },
    )

    @Test
    fun `a sequel gets its own season's episodes and never the first season's`() {
        val fromList = AniZipResponse(fallback = FallbackSeasonMapping(tvdbSeason = 2))
        for (aniZip in listOf(mapped(2, 1..12), fromList)) {
            val own = twoSeasons.forEntry(aniZip, expectedEpisodeCount = 12)
            assertEquals((1..12).map { "s2 e$it" }, own.entries.sortedBy { it.key }.map { it.value.overview })
        }
        val firstSeasonOnly = twoSeasons.filter { it.seasonNumber == 1 }
        assertTrue(firstSeasonOnly.forEntry(fromList, expectedEpisodeCount = 12).isEmpty())
        assertTrue(firstSeasonOnly.forEntry(mapped(2, 1..12), expectedEpisodeCount = 12).isEmpty())
    }

    @Test
    fun `a second cour is matched by the episode numbers ani zip gives it`() {
        val season = (1..24).map { n -> TvdbEpisode(number = n, seasonNumber = 1, overview = "e$n") }
        val secondCour = season.forEntry(mapped(1, 13..20), expectedEpisodeCount = 12)
        // Episodes 9 to 12 are not in ani.zip yet and carry on from the ones that are.
        assertEquals((1..12).associateWith { "e${it + 12}" }, secondCour.mapValues { it.value.overview })
        // The first cour stops where its own episodes do.
        assertEquals((1..12).toSet(), season.forEntry(mapped(1, 1..12), expectedEpisodeCount = 12).keys)
    }

    @Test
    fun `synopses come from the first source that has one`() {
        val videos = buildEnrichedEpisodes(
            videoIdPrefix = "anilist:1",
            episodeCount = 5,
            enrichment = AnimeEnrichment(
                aniZip = AniZipResponse(episodes = mapOf("1" to AniZipEpisode(overview = "ani.zip"))),
                tvdbEpisodes = (1..2).associateWith { TvdbEpisode(it, 1, overview = "TheTVDB") },
                kitsuEpisodes = (1..3).associateWith { KitsuEpisode(it, synopsis = "Kitsu") },
                tmdbOverviews = (1..4).associateWith { "TMDB" },
            ),
            seriesPoster = null,
            fallbackTitle = { "Episode $it" },
        )
        assertEquals(listOf("ani.zip", "TheTVDB", "Kitsu", "TMDB", null), videos.map { it.overview })
    }

    private fun tmdb(vararg episodes: Pair<Int, String?>) = episodes.associate { (number, airDate) ->
        number to TmdbEpisodeEnrichment(
            title = null, overview = "tmdb $number", thumbnail = null, airDate = airDate, runtimeMinutes = null,
        )
    }

    @Test
    fun `a TMDB synopsis needs the same air date`() {
        val aniZip = mapped(2, 1..3)
        val dates = mapOf(1 to "2026-10-01T15:30:00Z", 2 to "2026-10-08")
        val picked = pickTmdbOverviews(
            aniZip, listOf(1, 2, 3),
            tmdb(1 to "2026-10-02", 2 to "2023-01-13", 3 to "2026-10-15"),
        ) { dates[it] }
        // 2 aired in another year, so TMDB cuts the seasons elsewhere; 3 cannot be checked.
        assertEquals(mapOf(1 to "tmdb 1"), picked)
    }

    @Test
    fun `a TMDB season named by the list is trusted with its own numbering`() {
        val aniZip = AniZipResponse(fallback = FallbackSeasonMapping(tvdbSeason = 2, tmdbSeason = 1, tmdbEpisodeOffset = 26))
        val picked = pickTmdbOverviews(aniZip, listOf(1, 2), tmdb(1 to null, 27 to null, 28 to "2020-07-15")) { number ->
            "2016-04-04".takeIf { number == 2 }
        }
        assertEquals(mapOf(1 to "tmdb 27"), picked)
    }
}
