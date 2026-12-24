package com.nuvio.app.features.anime

import com.nuvio.app.core.anilist.FribbEntry
import com.nuvio.app.core.anilist.FribbIndex
import com.nuvio.app.core.anilist.FribbIndexDiskCache
import com.nuvio.app.core.anilist.FribbSeasonNumbers
import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AnimeSeasonsTest {
    // Attack on Titan, Bleach and D.C. as Anivio's list had them on 24 Dec 2026.
    private val index = FribbIndex(
        listOf(
            row(131681, 267440, 4, 16), row(104578, 267440, 3, 12), row(16498, 267440, 1), row(20958, 267440, 2),
            row(99147, 267440, 3), row(110277, 267440, 4),
            row(18397, 267440, 0, type = "OVA"), row(119113, 267440, 0, type = "MOVIE"), row(146984, 267440, 4, 28, "SPECIAL"),
            row(269, 74796, null), row(116674, 74796, 17), row(159322, 74796, 17, 13),
            row(62, 84187, 1), row(2595, 84187, 1), row(291, 84187, 2),
            row(154, 79824, 1),
        ),
        fetchedAtMs = 1,
    )

    private fun seasons(id: Int, index: FribbIndex = this.index) =
        index.seasonsOf(id, null)?.let { animeSeasonsFromList(it, "anilist:$id", id, null) }

    @Test
    fun listsSeasonsAndPartsInOrderWithoutFilmsAndSpecials() {
        val expected = listOf(
            season(16498, 1), season(20958, 2), season(99147, 3), season(104578, 3, 2), season(110277, 4), season(131681, 4, 2),
        )
        assertEquals(expected, seasons(16498))
        assertEquals(expected, seasons(104578))
        // The kind of each row has to survive the copy on disk, or its films would come back as seasons.
        assertEquals(expected, seasons(110277, FribbIndexDiskCache.decode(FribbIndexDiskCache.encode(index))!!))
    }

    @Test
    fun aFilmOrSpecialIsNotASeasonAndAnUnknownTitleIsLeftToAniList() {
        assertEquals(emptyList(), seasons(119113))
        assertEquals(emptyList(), seasons(18397))
        assertEquals(1, seasons(154)?.size)
        assertNull(seasons(999))
    }

    @Test
    fun longRunningShowComesBeforeItsLaterSeason() {
        assertEquals(listOf(season(269, 1), season(116674, 17), season(159322, 17, 2)), seasons(116674))
    }

    @Test
    fun theOpenTitleKeepsItsPlaceWhenARemakeClaimsItToo() {
        assertEquals(listOf(season(2595, 1), season(291, 2)), seasons(2595))
        assertEquals(listOf(season(62, 1), season(291, 2)), seasons(291))
    }

    @Test
    fun aTitleFoundByItsMalIdKeepsTheIdItWasOpenedWith() {
        val rows = listOf(row(1, 5, 1).copy(malId = 10), row(2, 5, 2).copy(malId = 20))
        assertEquals(
            listOf(AnimeSeason("mal:10", 1), season(2, 2)),
            animeSeasonsFromList(rows, "mal:10", aniListId = null, malId = 10),
        )
    }

    @Test
    fun watchOrderNumbersOnlySeasons() {
        val titles = listOf(
            title(1, "Show"),
            title(2, "Show the Movie", "MOVIE", "movie"),
            title(3, "Show Part 2"),
            title(4, "Show OVA", "OVA"),
            title(5, "Show: New Arc"),
            title(6, "Show Season 4"),
        )
        assertEquals(
            listOf(season(1, 1), season(3, 1, 2), season(5, 2), season(6, 4)),
            animeSeasonsFromTitles(titles, "anilist:1"),
        )
    }

    private fun season(id: Int, number: Int, part: Int = 1) = AnimeSeason("anilist:$id", number, part)
    private fun row(id: Int, show: Int, season: Int?, offset: Int? = null, type: String = "TV") = FribbEntry(
        type = type,
        anilistId = id,
        tvdbId = show,
        season = season?.let { FribbSeasonNumbers(tvdb = it) },
        episodeOffset = offset?.let { FribbSeasonNumbers(tvdb = it) },
    )
    private fun title(id: Int, name: String, format: String = "TV", type: String = "series") =
        MetaPreview("anilist:$id", type, name, mediaFormat = format)
}
