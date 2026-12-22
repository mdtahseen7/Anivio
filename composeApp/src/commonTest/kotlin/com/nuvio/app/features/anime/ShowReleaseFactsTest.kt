package com.nuvio.app.features.anime

import com.nuvio.app.core.anilist.AniListAiringScheduleConnection
import com.nuvio.app.core.anilist.AniListAiringScheduleNode
import com.nuvio.app.core.anilist.AniListFuzzyDate
import com.nuvio.app.core.anilist.AniListMediaDetail
import com.nuvio.app.core.anilist.AniListNextAiringEpisode
import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.ReleaseState
import com.nuvio.app.features.details.ReleaseState.MAYBE_OUT
import com.nuvio.app.features.details.ReleaseState.NOT_OUT
import com.nuvio.app.features.details.ReleaseState.OUT
import com.nuvio.app.features.details.expectedRelease
import com.nuvio.app.features.details.hasOutdatedReleaseHold
import com.nuvio.app.features.details.isAvailableByDate
import com.nuvio.app.features.details.notOutYet
import com.nuvio.app.features.details.releaseState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** One test per row of the "when is it out" table. */
class ShowReleaseFactsTest {
    private val now = at("2026-12-22T09:30:00Z")
    private val hour = 60L * 60 * 1000
    private val day = 24 * hour

    private fun at(iso: String): Long = assertNotNull(parseEpisodeReleaseEpochMs(iso))

    private fun episodes(vararg dates: String?): List<MetaVideo> = dates.mapIndexed { index, date ->
        MetaVideo(
            id = "anilist:1:1:${index + 1}",
            title = "Episode ${index + 1}",
            season = 1,
            episode = index + 1,
            released = date,
        )
    }

    private fun facts(
        phase: ShowReleasePhase,
        episodeCount: Int? = null,
        startDate: String? = null,
        airing: Map<Int, Long> = emptyMap(),
    ) = ShowReleaseFacts(phase, episodeCount, startDate, airing, checkedAtEpochMs = now)

    private fun List<MetaVideo>.states(atEpochMs: Long = now): List<ReleaseState> = map { it.releaseState(atEpochMs) }

    // Not released yet

    @Test
    fun `an announced season with no dates has no episode out`() {
        // Alya season 2 as reported: a count, no dates, "2027" at most.
        for (startDate in listOf(null, "2027", "2027-04")) {
            val videos = episodes(null, null, null)
                .withReleaseFacts(facts(ShowReleasePhase.NOT_YET_RELEASED, 3, startDate), now)
            assertEquals(listOf(NOT_OUT, NOT_OUT, NOT_OUT), videos.states())
            assertEquals(startDate, videos.first().expectedRelease)
            assertNull(videos.last().expectedRelease)
            assertFalse(videos.first().isAvailableByDate)
        }
    }

    @Test
    fun `an announced season with a start date opens on that date`() {
        val videos = episodes(null, null)
            .withReleaseFacts(facts(ShowReleasePhase.NOT_YET_RELEASED, 2, "2027-01-05"), now)

        assertEquals("2027-01-05", videos[0].expectedRelease)
        assertEquals(listOf(NOT_OUT, NOT_OUT), videos.states())
        assertEquals(listOf(NOT_OUT, NOT_OUT), videos.states(at("2027-01-04T09:00:00Z")))
        // 14 hours before midnight UTC the day has begun somewhere.
        assertEquals(listOf(MAYBE_OUT, MAYBE_OUT), videos.states(at("2027-01-04T10:00:00Z")))
        assertEquals(OUT, videos[0].releaseState(at("2027-01-05T00:00:00Z")))
    }

    @Test
    fun `dates of an earlier season do not make an announced one out`() {
        val videos = episodes("2024-07-03", "2024-07-10")
            .withReleaseFacts(facts(ShowReleasePhase.NOT_YET_RELEASED, 2), now)
        assertEquals(listOf(NOT_OUT, NOT_OUT), videos.states())
        assertNull(videos.first().released)
    }

    @Test
    fun `an announced season keeps its own episode dates`() {
        val videos = episodes("2027-01-05", "2027-01-12", null)
            .withReleaseFacts(facts(ShowReleasePhase.NOT_YET_RELEASED, 3, "2027-01-05"), now)
        assertEquals(listOf("2027-01-05", "2027-01-12", null), videos.map { it.released })
        assertEquals(listOf(NOT_OUT, NOT_OUT, NOT_OUT), videos.states())
    }

    // Airing

    @Test
    fun `the schedule decides for an airing show`() {
        val next = now + 2 * day
        val videos = episodes(null, "2026-12-15", null, null, "2027-01-07")
            .withReleaseFacts(facts(ShowReleasePhase.RELEASING, 5, airing = mapOf(3 to next)), now)

        assertEquals(listOf(OUT, OUT, NOT_OUT, NOT_OUT, NOT_OUT), videos.states())
        assertEquals("2026-12-24T09:30:00Z", videos[2].released)
        assertEquals(next, videos[2].airingAtEpochMs)
        // Shortly before the broadcast it can be opened; at the broadcast it is out.
        assertEquals(NOT_OUT, videos[2].releaseState(next - 4 * hour))
        assertEquals(MAYBE_OUT, videos[2].releaseState(next - 2 * hour))
        assertEquals(OUT, videos[2].releaseState(next))
        // Episode 4 has no date. Once 3 has aired the record is old, so it is no longer blocked.
        assertEquals(MAYBE_OUT, videos[3].releaseState(next + hour))
    }

    @Test
    fun `an episode before the next one is out even if its date is wrong`() {
        val videos = episodes("2027-06-01", null)
            .withReleaseFacts(facts(ShowReleasePhase.RELEASING, 2, airing = mapOf(2 to now + day)), now)
        assertEquals(OUT, videos[0].releaseState(now))
    }

    @Test
    fun `a source that dates an episode well before its broadcast leaves it possible to open`() {
        val videos = episodes("2026-12-01", "2026-12-20", "2026-12-23")
            .withReleaseFacts(
                facts(ShowReleasePhase.RELEASING, 3, airing = mapOf(2 to now + 5 * day, 3 to now + day)),
                now,
            )
        assertEquals(listOf(OUT, MAYBE_OUT, NOT_OUT), videos.states())
        assertEquals("2026-12-27T09:30:00Z", videos[1].released)
    }

    @Test
    fun `without a schedule an undated episode waits for the dated one before it`() {
        val airing = facts(ShowReleasePhase.RELEASING)
        val videos = episodes("2026-12-15", null, "2026-12-29", null).withReleaseFacts(airing, now)
        assertEquals(listOf(OUT, OUT, NOT_OUT, NOT_OUT), videos.states())
        assertEquals(MAYBE_OUT, videos[3].releaseState(at("2026-12-29T01:00:00Z")))
    }

    @Test
    fun `an undated episode before one that has aired stays out`() {
        val videos = episodes("2027-03-01", null, "2026-12-15").withReleaseFacts(facts(ShowReleasePhase.RELEASING), now)
        assertEquals(OUT, videos[1].releaseState(now))
    }

    @Test
    fun `an airing show with no dates at all stays playable`() {
        for (phase in listOf(ShowReleasePhase.RELEASING, ShowReleasePhase.OTHER)) {
            assertEquals(listOf(OUT, OUT), episodes(null, null).withReleaseFacts(facts(phase), now).states())
        }
    }

    @Test
    fun `no facts leave every episode to its date`() {
        val videos = episodes(null, "2027-01-01")
        assertEquals(videos, videos.withReleaseFacts(null, now))
        assertEquals(listOf(OUT, NOT_OUT), videos.states())
    }

    // Finished

    @Test
    fun `a finished show is playable with missing or wrong dates`() {
        val videos = episodes(null, "2024-01-01", "2030-01-01")
            .withReleaseFacts(facts(ShowReleasePhase.FINISHED, 3), now)
        assertEquals(listOf(OUT, OUT, OUT), videos.states())
    }

    @Test
    fun `a finished cour does not vouch for the episodes of the next one`() {
        val videos = episodes("2026-10-01", "2027-04-01")
            .withReleaseFacts(facts(ShowReleasePhase.FINISHED, 1), now)
        assertEquals(listOf(OUT, NOT_OUT), videos.states())
    }

    // Films and whole titles

    @Test
    fun `a film that is not released is blocked as a whole and has no hold afterwards`() {
        val film = MetaDetails(
            id = "anilist:2",
            type = "movie",
            name = "Film",
            releaseHold = facts(ShowReleasePhase.NOT_YET_RELEASED, startDate = "2027-02-11").titleHold(),
        )
        assertEquals("2027-02-11", film.notOutYet("anilist:2", null, null, now)?.expected)
        assertEquals(MAYBE_OUT, film.releaseState(at("2027-02-11T00:00:00Z")))
        assertNull(film.notOutYet("anilist:2", null, null, at("2027-02-11T00:00:00Z")))
        assertNull(facts(ShowReleasePhase.FINISHED).titleHold())
        assertNull(facts(ShowReleasePhase.RELEASING).titleHold())
    }

    @Test
    fun `the gate finds the episode and lets unknown ones of a started show through`() {
        val show = MetaDetails(
            id = "anilist:1",
            type = "series",
            name = "Show",
            videos = episodes("2026-12-15", "2026-12-29"),
        )
        assertNull(show.notOutYet("anilist:1:1:1", 1, 1, now))
        assertEquals("2026-12-29", show.notOutYet("anilist:1:1:2", 1, 2, now)?.expected)
        assertEquals("2026-12-29", show.notOutYet("anilist:1:1:2", null, null, now)?.expected)
        assertNull(show.notOutYet("anilist:1:1:3", 1, 3, now))
        val announced = show.copy(
            videos = emptyList(),
            releaseHold = facts(ShowReleasePhase.NOT_YET_RELEASED, startDate = "2027").titleHold(),
        )
        assertEquals("2027", announced.notOutYet("anilist:1", null, null, now)?.expected)
    }

    @Test
    fun `an add-on that only flags an episode unavailable does not block it`() {
        val video = episodes(null).single().copy(available = false)
        assertEquals(MAYBE_OUT, video.releaseState(now))
    }

    // Old records

    @Test
    fun `an old record without a date stops blocking and asks to be reloaded`() {
        val videos = episodes(null).withReleaseFacts(facts(ShowReleasePhase.NOT_YET_RELEASED, 1), now)
        val show = MetaDetails(id = "anilist:1", type = "series", name = "Show", videos = videos)
        assertFalse(show.hasOutdatedReleaseHold(now + hour))
        assertTrue(show.hasOutdatedReleaseHold(now + 25 * hour))
        assertEquals(NOT_OUT, videos.single().releaseState(now + 6 * day))
        assertEquals(MAYBE_OUT, videos.single().releaseState(now + 8 * day))
    }

    @Test
    fun `a stored record is overtaken once what it waited for has passed`() {
        val airing = facts(ShowReleasePhase.RELEASING, airing = mapOf(4 to now + hour))
        assertFalse(airing.isOvertaken(now))
        assertTrue(airing.isOvertaken(now + 2 * hour))
        val announced = facts(ShowReleasePhase.NOT_YET_RELEASED, startDate = "2027-01-05")
        assertFalse(announced.isOvertaken(at("2027-01-04T00:00:00Z")))
        assertTrue(announced.isOvertaken(at("2027-01-05T00:00:00Z")))
        assertFalse(facts(ShowReleasePhase.NOT_YET_RELEASED, startDate = "2027").isOvertaken(at("2028-01-01T00:00:00Z")))
    }

    // Sources

    @Test
    fun `status names of every source are read`() {
        assertEquals(ShowReleasePhase.NOT_YET_RELEASED, ShowReleasePhase.of("NOT_YET_RELEASED"))
        assertEquals(ShowReleasePhase.NOT_YET_RELEASED, ShowReleasePhase.of("not_yet_aired"))
        assertEquals(ShowReleasePhase.RELEASING, ShowReleasePhase.of("currently_airing"))
        assertEquals(ShowReleasePhase.FINISHED, ShowReleasePhase.of("finished_airing"))
        for (status in listOf("HIATUS", "CANCELLED", "Returning Series", "", null)) {
            assertEquals(ShowReleasePhase.OTHER, ShowReleasePhase.of(status))
        }
    }

    @Test
    fun `AniList's record becomes facts`() {
        val facts = AniListMediaDetail(
            id = 1,
            status = "RELEASING",
            episodes = 12,
            startDate = AniListFuzzyDate(year = 2026, month = 10),
            nextAiringEpisode = AniListNextAiringEpisode(airingAt = 1_800_000_000, episode = 5),
            airingSchedule = AniListAiringScheduleConnection(
                listOf(AniListAiringScheduleNode(episode = 6, airingAt = 1_800_604_800)),
            ),
        ).releaseFacts(checkedAtEpochMs = now)

        assertEquals("2026-10", facts.startDate)
        assertEquals(mapOf(5 to 1_800_000_000_000L, 6 to 1_800_604_800_000L), facts.airingAtByEpisode)
        assertEquals(12, facts.episodeCount)
    }

    @Test
    fun `MAL is filled in from a second source and not overruled into hiding episodes`() {
        val mal = facts(ShowReleasePhase.NOT_YET_RELEASED, startDate = "2027")
        val filled = mal.supplementedBy(
            facts(ShowReleasePhase.NOT_YET_RELEASED, 12, "2027-01-05", mapOf(1 to now + 14 * day)),
        )
        assertEquals("2027-01-05", filled.startDate)
        assertEquals(12, filled.episodeCount)
        assertEquals(setOf(1), filled.airingAtByEpisode.keys)
        assertEquals(ShowReleasePhase.RELEASING, mal.supplementedBy(facts(ShowReleasePhase.RELEASING)).phase)
        assertEquals(
            ShowReleasePhase.FINISHED,
            facts(ShowReleasePhase.FINISHED).supplementedBy(facts(ShowReleasePhase.NOT_YET_RELEASED)).phase,
        )
        assertEquals(mal, mal.supplementedBy(null))
    }
}
