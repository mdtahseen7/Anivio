package com.nuvio.app.core.anilist

import com.nuvio.app.features.anime.animeDisplaySeason
import com.nuvio.app.features.anime.forEntry
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class FribbFallbackTest {
    // The Iceblade Sorcerer Shall Rule the World II, as ani.zip and Fribb's list had it on 21 Dec 2026.
    private val icebladeTwo = 212503
    private val icebladeTwoMal = 64254

    private val icebladeTwoRow = FribbEntry(
        type = "TV",
        anilistId = icebladeTwo,
        malId = icebladeTwoMal,
        kitsuId = 50723,
        tvdbId = 419502,
        tmdb = FribbTmdbIds(tv = 200777),
        season = FribbSeasonNumbers(tvdb = 2, tmdb = 2),
    )

    /** ani.zip knew the entry but had no TheTVDB/TMDB link, no episodes and no artwork. */
    private val icebladeTwoAniZip = AniZipResponse(
        mappings = buildJsonObject {
            put("kitsu_id", 50723)
            put("mal_id", icebladeTwoMal)
            put("anilist_id", icebladeTwo)
        },
    )

    private fun episodesInSeason(season: Int, count: Int = 12) =
        (1..count).associate { n -> n.toString() to AniZipEpisode(seasonNumber = season, episodeNumber = n) }

    @Test
    fun fillsSequelLinksWithItsOwnSeason() {
        val merged = assertNotNull(mergeFribbFallback(icebladeTwoAniZip, icebladeTwoRow, icebladeTwo, isMovie = false))
        assertEquals("419502", merged.tvdbId())
        assertEquals("200777", merged.tmdbId())
        assertEquals(2, merged.mappedSeasonNumber())
        assertEquals(2, merged.tmdbSeasonNumber())
        assertTrue(merged.isLaterSeason())
        // ani.zip's own ids are kept as they were, and nothing show-level is borrowed for IMDb.
        assertEquals("50723", merged.kitsuId())
        assertNull(merged.imdbId())
    }

    @Test
    fun buildsADocumentWhenAniZipGaveNone() {
        val merged = assertNotNull(mergeFribbFallback(null, icebladeTwoRow, icebladeTwo, isMovie = false))
        assertEquals("419502", merged.tvdbId())
        assertEquals("200777", merged.tmdbId())
        assertEquals("50723", merged.kitsuId())
        assertEquals(icebladeTwo.toString(), merged.anilistId())
        assertEquals(2, merged.mappedSeasonNumber())
        assertTrue(merged.episodes.isEmpty())
    }

    @Test
    fun titleInNeitherSourceStaysAsItWas() {
        assertNull(mergeFribbFallback(null, null, icebladeTwo, isMovie = false))
        assertSame(icebladeTwoAniZip, mergeFribbFallback(icebladeTwoAniZip, null, icebladeTwo, isMovie = false))
    }

    @Test
    fun rowForAnotherAniListEntryIsIgnored() {
        val seasonOneRow = icebladeTwoRow.copy(anilistId = 148116, season = FribbSeasonNumbers(1, 1))
        assertSame(icebladeTwoAniZip, mergeFribbFallback(icebladeTwoAniZip, seasonOneRow, icebladeTwo, isMovie = false))
    }

    @Test
    fun rowThatDisagreesWithAniZipIsNotUsedAtAll() {
        val zipWithTvdb = icebladeTwoAniZip.copy(
            mappings = buildJsonObject {
                put("anilist_id", icebladeTwo)
                put("thetvdb_id", 999)
            },
        )
        assertSame(zipWithTvdb, mergeFribbFallback(zipWithTvdb, icebladeTwoRow, icebladeTwo, isMovie = false))

        val zipWithOtherMal = icebladeTwoAniZip.copy(mappings = buildJsonObject { put("mal_id", 1) })
        assertSame(zipWithOtherMal, mergeFribbFallback(zipWithOtherMal, icebladeTwoRow, icebladeTwo, isMovie = false))

        val zipWithOtherTmdb = icebladeTwoAniZip.copy(mappings = buildJsonObject { put("themoviedb_id", "1") })
        assertSame(zipWithOtherTmdb, mergeFribbFallback(zipWithOtherTmdb, icebladeTwoRow, icebladeTwo, isMovie = false))
    }

    @Test
    fun aniZipEpisodeSeasonBeatsTheListsSeason() {
        // ani.zip already maps the episodes to TheTVDB season 3 but has no TMDB link.
        val zip = AniZipResponse(
            episodes = episodesInSeason(3),
            mappings = buildJsonObject {
                put("anilist_id", icebladeTwo)
                put("thetvdb_id", 419502)
            },
        )
        val merged = assertNotNull(mergeFribbFallback(zip, icebladeTwoRow, icebladeTwo, isMovie = false))
        assertEquals(3, merged.mappedSeasonNumber())
        assertEquals("200777", merged.tmdbId())
        assertEquals(2, merged.tmdbSeasonNumber())
        assertNull(merged.fallback?.tvdbSeason)
    }

    @Test
    fun linkedButEpisodelessAniZipGetsTheSeasonFromAMatchingRow() {
        val zip = AniZipResponse(
            mappings = buildJsonObject {
                put("anilist_id", icebladeTwo)
                put("thetvdb_id", 419502)
                put("themoviedb_id", "200777")
            },
        )
        val merged = assertNotNull(mergeFribbFallback(zip, icebladeTwoRow, icebladeTwo, isMovie = false))
        assertEquals(2, merged.mappedSeasonNumber())
        assertEquals(2, merged.tmdbSeasonNumber())
    }

    @Test
    fun specialsAndUnknownSeasonsBorrowNoSeriesIds() {
        // An OVA filed under TheTVDB/TMDB specials, and a long-running show with no season at all:
        // borrowing the series ids would show the whole show's data as this entry's.
        listOf(FribbSeasonNumbers(0, 0), null).forEach { season ->
            val row = icebladeTwoRow.copy(type = "OVA", kitsuId = null, season = season)
            val merged = mergeFribbFallback(null, row, icebladeTwo, isMovie = false)
            assertNull(merged, "season $season")
        }
        // A per-entry Kitsu id is still worth taking for its episode stills.
        val withKitsu = assertNotNull(
            mergeFribbFallback(null, icebladeTwoRow.copy(season = FribbSeasonNumbers(0, 0)), icebladeTwo, isMovie = false),
        )
        assertEquals("50723", withKitsu.kitsuId())
        assertNull(withKitsu.tvdbId())
        assertNull(withKitsu.tmdbId())
        assertNull(withKitsu.mappedSeasonNumber())
    }

    @Test
    fun onlyOneSiteHasASeason() {
        val row = icebladeTwoRow.copy(season = FribbSeasonNumbers(tvdb = 2, tmdb = null))
        val merged = assertNotNull(mergeFribbFallback(null, row, icebladeTwo, isMovie = false))
        assertEquals("419502", merged.tvdbId())
        assertNull(merged.tmdbId())
        assertEquals(2, merged.mappedSeasonNumber())
    }

    @Test
    fun filmsBorrowASingleTmdbMovieIdAndNoTvdbId() {
        val film = FribbEntry(
            type = "MOVIE", anilistId = 1, tvdbId = 70900,
            tmdb = FribbTmdbIds(movie = listOf(1390599)), season = FribbSeasonNumbers(tvdb = 0),
        )
        val merged = assertNotNull(mergeFribbFallback(null, film, 1, isMovie = true))
        assertEquals("1390599", merged.tmdbId())
        assertNull(merged.tvdbId())
        assertNull(merged.mappedSeasonNumber())
        assertFalse(merged.isLaterSeason())

        val ambiguous = film.copy(tmdb = FribbTmdbIds(movie = listOf(1, 2)))
        assertNull(mergeFribbFallback(null, ambiguous, 1, isMovie = true))

        // A film whose row only has a TV id gets nothing.
        val tvOnly = film.copy(tmdb = FribbTmdbIds(tv = 5))
        assertNull(mergeFribbFallback(null, tvOnly, 1, isMovie = true))
    }

    @Test
    fun tvdbAndTmdbSeasonsAreKeptApart() {
        // Re:ZERO's second season: TheTVDB season 2, but TMDB season 1 from episode 27.
        val row = FribbEntry(
            anilistId = 108632, tvdbId = 305089, tmdb = FribbTmdbIds(tv = 65942),
            season = FribbSeasonNumbers(tvdb = 2, tmdb = 1), episodeOffset = FribbSeasonNumbers(tmdb = 26),
        )
        val merged = assertNotNull(mergeFribbFallback(null, row, 108632, isMovie = false))
        assertEquals(2, merged.mappedSeasonNumber())
        assertEquals(1, merged.tmdbSeasonNumber())
        assertEquals(26, merged.fallback?.tmdbEpisodeOffset)
        assertEquals(0, merged.fallback?.tvdbEpisodeOffset)
        assertTrue(merged.isLaterSeason())
    }

    @Test
    fun secondCourInTheSameTvdbSeasonIsRenumbered() {
        val row = icebladeTwoRow.copy(season = FribbSeasonNumbers(2, 2), episodeOffset = FribbSeasonNumbers(12, 12))
        val merged = assertNotNull(mergeFribbFallback(null, row, icebladeTwo, isMovie = false))
        val tvdbSeason = (1..24).map { n -> TvdbEpisode(number = n, seasonNumber = 2, title = "tvdb $n") }
        val shifted = tvdbSeason.forEntry(merged, expectedEpisodeCount = 12)
        assertEquals((1..12).toSet(), shifted.keys)
        assertEquals("tvdb 13", shifted[1]?.title)
        assertEquals(1, shifted[1]?.number)
        assertEquals("tvdb 24", shifted[12]?.title)
    }

    @Test
    fun aniZipSeasonIsNeverOffset() {
        val zip = AniZipResponse(
            episodes = episodesInSeason(2),
            fallback = FallbackSeasonMapping(tvdbSeason = 2, tvdbEpisodeOffset = 12),
        )
        val tvdbSeason = (1..12).map { n -> TvdbEpisode(number = n, seasonNumber = 2, title = "tvdb $n") }
        val own = tvdbSeason.forEntry(zip, expectedEpisodeCount = 12)
        assertEquals(tvdbSeason.associateBy { it.number }, own)
    }

    @Test
    fun displaySeasonComesFromTheListWhenAniZipHasNoEpisodes() {
        val merged = assertNotNull(mergeFribbFallback(icebladeTwoAniZip, icebladeTwoRow, icebladeTwo, isMovie = false))
        assertEquals(2, animeDisplaySeason("The Iceblade Sorcerer Shall Rule the World II", merged))
        assertNull(animeDisplaySeason("The Iceblade Sorcerer Shall Rule the World II", icebladeTwoAniZip))
    }

    @Test
    fun indexFindsByAniListThenByMal() {
        val index = FribbIndex(listOf(icebladeTwoRow, icebladeTwoRow.copy(anilistId = null, malId = 7)), fetchedAtMs = 0)
        assertEquals(icebladeTwoRow, index.find(icebladeTwo, null))
        assertEquals(icebladeTwoRow, index.find(icebladeTwo, 1))
        // A MAL row that names a different AniList entry is not this entry.
        assertNull(index.find(1, icebladeTwoMal))
        assertNotNull(index.find(1, 7))
        assertNotNull(index.find(null, icebladeTwoMal))
        assertNull(index.find(2, null))
    }

    @Test
    fun indexDropsRowsWithNothingToLink() {
        val kitsuOnly = FribbEntry(anilistId = 5, kitsuId = 9)
        val noAnimeIds = FribbEntry(tvdbId = 3)
        val index = FribbIndex(listOf(icebladeTwoRow, kitsuOnly, noAnimeIds), fetchedAtMs = 0)
        assertEquals(listOf(icebladeTwoRow), index.entries)
    }

    @Test
    fun parsesTheListsOwnFormat() {
        val payload = """
            [{"type":"TV","anidb_id":20065,"anilist_id":212503,"anime-planet_id":"x","imdb_id":["tt25531288"],
              "kitsu_id":50723,"mal_id":64254,"themoviedb_id":{"tv":200777},"tvdb_id":419502,
              "season":{"tvdb":2,"tmdb":2}},
             {"type":"OVA","anilist_id":190,"mal_id":190,"themoviedb_id":{"tv":30992},"tvdb_id":70861,
              "season":{"tvdb":0,"tmdb":0},"episode_offset":{"tvdb":2,"tmdb":2}},
             {"type":"MOVIE","anilist_id":821,"themoviedb_id":{"movie":[1390599]},"tvdb_id":70900,"season":{"tvdb":0}},
             {"type":"SPECIAL","mal_id":5}]
        """.trimIndent()
        val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
        val index = FribbIndex(json.decodeFromString<List<FribbEntry>>(payload), fetchedAtMs = 0)
        assertEquals(3, index.entries.size)
        assertEquals(icebladeTwoRow, index.find(icebladeTwo, null))
        assertEquals(FribbSeasonNumbers(2, 2), index.find(190, null)?.episodeOffset)
        assertEquals(listOf(1390599), index.find(821, null)?.tmdb?.movie)
    }

    @Test
    fun diskFormatRoundTrips() {
        val rows = listOf(
            icebladeTwoRow,
            FribbEntry(anilistId = 821, tvdbId = 70900, tmdb = FribbTmdbIds(movie = listOf(1, 2)), season = FribbSeasonNumbers(tvdb = 0)),
            FribbEntry(malId = 7, tmdb = FribbTmdbIds(tv = 3), season = FribbSeasonNumbers(tmdb = 1), episodeOffset = FribbSeasonNumbers(tmdb = 26)),
        )
        val index = FribbIndex(rows, fetchedAtMs = 1_766_300_000_000)
        val decoded = assertNotNull(FribbIndexDiskCache.decode(FribbIndexDiskCache.encode(index)))
        assertEquals(index.fetchedAtMs, decoded.fetchedAtMs)
        // `type` is not stored: the merge never reads it.
        assertEquals(rows.map { it.copy(type = null) }, decoded.entries)
    }

    @Test
    fun unreadableDiskPayloadIsDiscarded() {
        assertNull(FribbIndexDiskCache.decode(""))
        assertNull(FribbIndexDiskCache.decode("fribb-v0\n1\n1|||||||||"))
        assertNull(FribbIndexDiskCache.decode("fribb-v1\nnot-a-time\n"))
        assertNull(FribbIndexDiskCache.decode("fribb-v1\n1\n"))
    }
}
