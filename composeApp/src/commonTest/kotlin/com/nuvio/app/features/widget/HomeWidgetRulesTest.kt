package com.nuvio.app.features.widget

import com.nuvio.app.features.search.CalendarMatch
import com.nuvio.app.features.search.CalendarRelease
import com.nuvio.app.features.search.CalendarTrackedTitle
import com.nuvio.app.features.watched.watchedItemKeys
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeWidgetRulesTest {
    @Test
    fun `a PIN outranks incognito and both hide the profile`() {
        assertEquals(HomeWidgetAccess.Locked, homeWidgetAccess(pinEnabled = true, incognito = true))
        assertEquals(HomeWidgetAccess.Incognito, homeWidgetAccess(pinEnabled = false, incognito = true))
        assertEquals(HomeWidgetAccess.Open, homeWidgetAccess(pinEnabled = false, incognito = false))
    }

    @Test
    fun `a hidden or different profile leaves nothing of the last one behind`() {
        val full = open(resume = listOf(card("a", 1)), releases = listOf(release("a", 1)))
        assertEquals(HomeWidgetSnapshot(HomeWidgetAccess.Locked, 1), full.withAccess(HomeWidgetAccess.Locked, 1, full.resume))
        assertEquals(HomeWidgetSnapshot(HomeWidgetAccess.Open, 2), full.withAccess(HomeWidgetAccess.Open, 2, null))
        // Right after a start, Home has not drawn its row yet.
        assertEquals(full, full.withAccess(HomeWidgetAccess.Open, 1, null))
    }

    @Test
    fun `hiding Continue Watching or incognito empties the row and undoing it brings the cards back`() {
        val cards = listOf(card("a", 1))
        val full = open(resume = cards, releases = listOf(release("a", 1)))
        val hidden = full.withAccess(HomeWidgetAccess.Open, 1, emptyList())
        assertTrue(hidden.resume.isEmpty())
        assertEquals(full.releases, hidden.releases)
        assertEquals(cards, hidden.withAccess(HomeWidgetAccess.Open, 1, cards).resume)
        val incognito = full.withAccess(HomeWidgetAccess.Incognito, 1, cards)
        assertTrue(incognito.resume.isEmpty())
        assertEquals(cards, incognito.withAccess(HomeWidgetAccess.Open, 1, cards).resume)
    }

    @Test
    fun `episode pictures stay off the widget when Home hides them or they could spoil`() {
        val item = homeCard(isNextUp = false)
        assertEquals("still", item.toHomeWidgetItem(hidesStills = false).backdrop)
        assertNull(item.toHomeWidgetItem(hidesStills = true).backdrop)
        assertNull(homeCard(isNextUp = true).toHomeWidgetItem(hidesStills = false).backdrop)
    }

    @Test
    fun `progress made since Home was drawn reaches the widget`() {
        val updated = open(resume = listOf(card("a", 1), card("b", 1)))
            .withWatchState(listOf(entry("b", 1, positionMs = 600_000L, updatedAt = 5L)), emptySet(), emptyMap())
        assertEquals(listOf("b", "a"), updated.resume.map { it.contentId })
        assertEquals(600_000L, updated.resume.first().positionMs)
    }

    @Test
    fun `a finished episode leaves the widget and a removed show does not come back`() {
        val updated = open(resume = listOf(card("a", 1), card("b", 1))).withWatchState(
            entries = listOf(
                entry("a", 1, positionMs = 1_400_000L, updatedAt = 9L),
                entry("removed", 3, positionMs = 300_000L, updatedAt = 10L),
            ),
            watchedKeys = emptySet(),
            listProgress = emptyMap(),
        )
        assertEquals(listOf("b"), updated.resume.map { it.contentId })
    }

    @Test
    fun `starting the next episode replaces the old card of the same show`() {
        val updated = open(resume = listOf(card("b", 1), card("a", 1)))
            .withWatchState(listOf(entry("a", 2, positionMs = 300_000L, updatedAt = 9L)), emptySet(), emptyMap())
        assertEquals(listOf("a" to 2, "b" to 1), updated.resume.map { it.contentId to it.episode })
        assertEquals("poster-a", updated.resume.first().poster)
    }

    @Test
    fun `an episode counts as watched from progress from a mark or from the list`() {
        val releases = listOf(release("anilist:1", 4), release("anilist:2", 4), release("anilist:3", 4), release("anilist:4", 4))
        val updated = open(releases = releases).withWatchState(
            entries = listOf(entry("anilist:1", 4, positionMs = 1_400_000L, updatedAt = 1L)),
            watchedKeys = watchedItemKeys("series", "anilist:2", 1, 4),
            listProgress = mapOf(3 to 4, 4 to 3),
        )
        assertEquals(listOf(true, true, true, false), updated.releases.map { it.watched })
    }

    @Test
    fun `only followed shows are listed and once per episode at the subtitled time`() {
        val rows = homeWidgetReleases(
            releases = listOf(
                calendar("one", 1, "raw", 100L),
                calendar("one", 1, "sub", 200L),
                calendar("one", 1, "dub", 50L),
                calendar("two", null, "raw", 10L),
                calendar("stranger", 99, "sub", 5L),
                calendar("one", 1, "sub", null).copy(episode = 9),
            ),
            tracked = listOf(CalendarTrackedTitle("One", 1, null), CalendarTrackedTitle("Two", 2, null)),
            matches = mapOf("two" to CalendarMatch("two", aniListId = 2)),
            artwork = mapOf("anilist:1" to HomeWidgetArtwork("Saved name", "p", "b")),
        )
        assertEquals(listOf("anilist:2" to 10L, "anilist:1" to 200L), rows.map { it.contentId to it.airAtMs })
        assertEquals("Saved name", rows.last().title)
        assertEquals("b", rows.last().backdrop)
    }

    @Test
    fun `a tap resumes from the position saved now and starts a finished episode over`() {
        val tap = card("a", 3).toTap(profileId = 1)
        val resumed = tap.toContinueWatchingItem(entry("a", 3, positionMs = 420_000L, updatedAt = 1L))
        assertEquals(420_000L, resumed.resumePositionMs)
        assertEquals(3, resumed.episodeNumber)
        val again = tap.toContinueWatchingItem(entry("a", 3, positionMs = 1_400_000L, updatedAt = 1L))
        assertEquals(0L, again.resumePositionMs)
        assertEquals("a:1:3", again.videoId)
        assertEquals(0L, tap.toContinueWatchingItem(null).resumePositionMs)
    }

    @Test
    fun `an unreadable snapshot is ignored`() {
        assertNull(decodeHomeWidgetSnapshot("{broken"))
        assertNull(decodeHomeWidgetSnapshot(null))
        assertEquals(HomeWidgetAccess.Open, decodeHomeWidgetSnapshot("""{"access":"Open","later":1}""")?.access)
    }

    private fun open(resume: List<HomeWidgetResumeItem> = emptyList(), releases: List<HomeWidgetRelease> = emptyList()) =
        HomeWidgetSnapshot(access = HomeWidgetAccess.Open, profileId = 1, resume = resume, releases = releases)

    private fun card(id: String, episode: Int) = HomeWidgetResumeItem(
        contentId = id, contentType = "series", videoId = "$id:1:$episode", title = id, season = 1, episode = episode, poster = "poster-$id",
    )

    private fun release(id: String, episode: Int) =
        HomeWidgetRelease(contentId = id, contentType = "series", title = id, episode = episode, airAtMs = 1L)

    private fun entry(id: String, episode: Int, positionMs: Long, updatedAt: Long) = WatchProgressEntry(
        contentType = "series", parentMetaId = id, parentMetaType = "series", videoId = "$id:1:$episode", title = id,
        seasonNumber = 1, episodeNumber = episode, lastPositionMs = positionMs, durationMs = 1_440_000L, lastUpdatedEpochMs = updatedAt,
    )

    private fun homeCard(isNextUp: Boolean) = ContinueWatchingItem(
        parentMetaId = "a", parentMetaType = "series", videoId = "a:1:1", title = "A", subtitle = "", imageUrl = null,
        seasonNumber = 1, episodeNumber = 1, episodeThumbnail = "still", isNextUp = isNextUp,
        resumePositionMs = 0L, durationMs = 0L, progressFraction = 0f,
    )

    private fun calendar(route: String, aniListId: Int?, track: String, airAtMs: Long?) =
        CalendarRelease(route = route, title = route, episode = 5, airType = track, airAtMs = airAtMs, aniListId = aniListId)
}
