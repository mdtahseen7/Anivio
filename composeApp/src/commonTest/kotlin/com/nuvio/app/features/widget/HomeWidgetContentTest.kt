package com.nuvio.app.features.widget

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeWidgetContentTest {
    private val hour = 60 * 60_000L
    private val dayStart = 1_000 * 24 * hour
    private val dayEnd = dayStart + 24 * hour
    private val now = dayStart + 12 * hour

    @Test
    fun `nothing of a hidden profile is shown`() {
        for (access in listOf(HomeWidgetAccess.Locked, HomeWidgetAccess.Incognito, HomeWidgetAccess.NotReady)) {
            val content = contentOf(snapshot(resume = listOf(resume("anilist:1")), releases = listOf(release("anilist:2", now))).copy(access = access))
            assertEquals(access, content.access)
            assertTrue(content.resume.isEmpty() && content.today.isEmpty() && content.next == null)
            assertTrue(homeWidgetPanels(content, 5, now).isEmpty())
        }
    }

    @Test
    fun `a widget added before the app has run asks to open it`() {
        assertEquals(HomeWidgetAccess.NotReady, contentOf(null).access)
    }

    @Test
    fun `today is the phone's own day in air order without what was watched`() {
        val content = contentOf(
            snapshot(
                releases = listOf(
                    release("late", dayEnd - 1),
                    release("yesterday", dayStart - 1),
                    release("early", dayStart),
                    release("seen", now).copy(watched = true),
                    release("tomorrow", dayEnd),
                ),
            ),
        )
        assertEquals(listOf("early", "late"), content.today.map { it.contentId })
        assertEquals("tomorrow", content.next?.contentId)
        assertEquals(HomeWidgetToday.Episodes, content.todayStatus)
    }

    @Test
    fun `an empty day says why it is empty`() {
        assertEquals(HomeWidgetToday.Unknown, contentOf(snapshot().copy(releasesFetchedAtMs = 0L)).todayStatus)
        assertEquals(HomeWidgetToday.FollowsNothing, contentOf(snapshot().copy(followsShows = false)).todayStatus)
        assertEquals(HomeWidgetToday.Nothing, contentOf(snapshot()).todayStatus)
        assertEquals(
            HomeWidgetToday.AllWatched,
            contentOf(snapshot(releases = listOf(release("a", now).copy(watched = true)))).todayStatus,
        )
        // The app has not been opened for longer than the calendar reached.
        assertEquals(HomeWidgetToday.Unknown, contentOf(snapshot().copy(releasesUntilMs = dayStart)).todayStatus)
    }

    @Test
    fun `the page is redrawn when the next episode airs and otherwise at midnight`() {
        val airing = snapshot(releases = listOf(release("out", now - hour), release("soon", now + hour), release("later", now + 2 * hour)))
        assertEquals(now + hour, contentOf(airing).changesAtMs)
        assertEquals(dayEnd, contentOf(snapshot(releases = listOf(release("out", now - hour)))).changesAtMs)
    }

    @Test
    fun `an up next episode that is not out stays off the widget until it airs`() {
        val waiting = snapshot(resume = listOf(resume("anilist:1").copy(isNextUp = true, availableAtMs = now + hour)))
        val before = contentOf(waiting)
        assertTrue(before.resume.isEmpty())
        assertEquals(now + hour, before.changesAtMs)
        assertEquals(1, homeWidgetContent(waiting, now + hour, dayStart, dayEnd).resume.size)
    }

    @Test
    fun `panels lead with what is being watched then what is out then what is coming`() {
        val content = contentOf(
            snapshot(
                resume = listOf(resume("w1"), resume("w2")),
                releases = listOf(release("first", now - 3 * hour), release("newest", now - hour), release("coming", now + hour)),
            ),
        )
        assertEquals(listOf("w1", "newest", "first", "coming", "w2"), homeWidgetPanels(content, 5, now).map { it.contentId })
        assertEquals(listOf("w1", "newest"), homeWidgetPanels(content, 2, now).map { it.contentId })
    }

    @Test
    fun `an episode being watched is not listed again as out today`() {
        val content = contentOf(
            snapshot(resume = listOf(resume("anilist:1", episode = 4)), releases = listOf(release("anilist:1", now - hour, episode = 4))),
        )
        assertEquals(1, homeWidgetPanels(content, 3, now).size)
    }

    @Test
    fun `a quiet day keeps the last panel for the next episode`() {
        val content = contentOf(
            snapshot(resume = listOf("a", "b", "c", "d").map { resume(it) }, releases = listOf(release("next", dayEnd + hour))),
        )
        val panels = homeWidgetPanels(content, 3, now)
        assertEquals(listOf("a", "b", "next"), panels.map { it.contentId })
        assertFalse((panels.last() as HomeWidgetPanel.Release).isToday)
        // With room for one, going on watching is worth more.
        assertEquals(listOf("a"), homeWidgetPanels(content, 1, now).map { it.contentId })
    }

    @Test
    fun `an episode that is not out cannot be played from a tap`() {
        val tap = release("anilist:7", now + hour, episode = 3).toTap(profileId = 2)
        assertFalse(tap.canPlay(now))
        assertTrue(tap.canPlay(now + hour))
        assertEquals("anilist:7:1:3", tap.videoId)
        assertEquals(1, tap.season)
        assertEquals(2, tap.profileId)
    }

    @Test
    fun `a film has neither a season nor an episode`() {
        val tap = release("anilist:7", now, episode = null).toTap(profileId = 1)
        assertEquals("anilist:7", tap.videoId)
        assertNull(tap.season)
        assertNull(tap.episode)
    }

    private fun contentOf(snapshot: HomeWidgetSnapshot?) = homeWidgetContent(snapshot, now, dayStart, dayEnd)

    private fun snapshot(resume: List<HomeWidgetResumeItem> = emptyList(), releases: List<HomeWidgetRelease> = emptyList()) =
        HomeWidgetSnapshot(
            access = HomeWidgetAccess.Open,
            profileId = 1,
            resume = resume,
            releases = releases,
            followsShows = true,
            releasesFetchedAtMs = 1L,
            releasesUntilMs = dayEnd + 6 * 24 * hour,
        )

    private fun resume(id: String, episode: Int = 1) =
        HomeWidgetResumeItem(contentId = id, contentType = "series", videoId = "$id:1:$episode", title = id, season = 1, episode = episode)

    private fun release(id: String, airAtMs: Long, episode: Int? = 1) =
        HomeWidgetRelease(contentId = id, contentType = "series", title = id, episode = episode, airAtMs = airAtMs)
}
