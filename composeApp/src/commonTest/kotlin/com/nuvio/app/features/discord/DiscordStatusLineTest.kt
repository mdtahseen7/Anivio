package com.nuvio.app.features.discord

import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiscordStatusLineTest {
    private val evening = DiscordLineFacts(hour = 20, episodeNumber = 7)

    @Test
    fun `each line shows only when it is true`() {
        val lines = listOf(
            evening to null,
            evening.copy(partySize = 1) to null,
            evening.copy(partySize = 2) to "watch party, 2 of us",
            evening.copy(partySize = 1, openSeats = 2) to "watch party, 2 seats left",
            evening.copy(partySize = 2, openSeats = 1) to "watch party, 1 seat left",
            evening.copy(isLastEpisode = true, episodesInARow = 4) to "last episode",
            evening.copy(cameOutToday = true) to "came out today",
            evening.copy(hour = 0) to null,
            evening.copy(hour = 3) to "still up at 3 am",
            evening.copy(hour = 3, episodesInARow = 5) to "3 am, 5th episode in a row",
            evening.copy(episodesInARow = 2) to null,
            evening.copy(episodesInARow = 3) to "3rd episode in a row",
            evening.copy(episodesInARow = 11) to "11th in a row, don't ask",
            evening.copy(episodesInARow = 22) to "22nd in a row, don't ask",
            evening.copy(seenBefore = true) to "seen this one before",
            evening.copy(episodeNumber = 1071) to "yeah, episode 1071",
            evening.copy(episodeNumber = 1, isFirstEpisode = true) to "just started this",
            DiscordLineFacts(hour = 20, isMovie = true) to "movie night",
            DiscordLineFacts(hour = 14, isMovie = true) to null,
        )
        lines.forEach { (facts, line) -> assertEquals(line, discordStatusLine(facts), facts.toString()) }
    }

    @Test
    fun `last episode needs a finished show with nothing after it`() {
        fun video(season: Int, episode: Int) = MetaVideo(id = "$season:$episode", title = "", season = season, episode = episode)
        val videos = listOf(video(1, 1), video(1, 2), video(2, 1), video(0, 5))

        assertTrue(isLastEpisode("Finished", videos, 2, 1))
        assertTrue(isLastEpisode("Ended", videos, 2, 1))
        assertFalse(isLastEpisode("Finished", videos, 1, 2))
        assertFalse(isLastEpisode("Releasing", videos, 2, 1))
        assertFalse(isLastEpisode(null, videos, 2, 1))
        assertFalse(isLastEpisode("Finished", listOf(video(1, 1)), 1, 1))
    }

    @Test
    fun `only finished episodes count and a long break starts over`() {
        val minute = 60_000L
        val run = EpisodeRun()
        assertEquals(1, run.playing("one", isFinished = false, nowMs = 100 * minute))
        assertEquals(1, run.playing("two", isFinished = false, nowMs = 101 * minute))
        assertEquals(1, run.playing("two", isFinished = true, nowMs = 125 * minute))
        assertEquals(2, run.playing("three", isFinished = true, nowMs = 130 * minute))
        assertEquals(3, run.playing("four", isFinished = false, nowMs = 150 * minute))
        assertEquals(1, run.playing("four", isFinished = false, nowMs = 250 * minute))
    }

    @Test
    fun `bar follows position, length and speed`() {
        assertEquals(DiscordTimes(400_000L, 1_600_000L), discordTimes(1_000_000L, 600_000L, 1_200_000L, 1f))
        assertEquals(DiscordTimes(700_000L, 1_300_000L), discordTimes(1_000_000L, 600_000L, 1_200_000L, 2f))
        assertEquals(DiscordTimes(400_000L, 1_600_000L), discordTimes(1_000_000L, 600_000L, 1_200_000L, 1.05f))
        assertEquals(DiscordTimes(1_000_000L, 2_200_000L), discordTimes(1_000_000L, 0L, 1_200_000L, 1f))
        assertEquals(DiscordTimes(400_000L, null), discordTimes(1_000_000L, 600_000L, 0L, 1f))
        assertNull(discordTimes(1_000_000L, 0L, 0L, 1f))
    }

    @Test
    fun `a jump in the video counts as a change and a small wobble does not`() {
        val shown = DiscordMoment(line = "last episode", times = DiscordTimes(400_000L, 1_600_000L))
        assertTrue(shown.looksLike(shown.copy(times = DiscordTimes(401_000L, 1_601_000L))))
        assertFalse(shown.looksLike(shown.copy(times = DiscordTimes(370_000L, 1_570_000L))))
        assertFalse(shown.looksLike(shown.copy(times = null)))
        assertFalse(shown.looksLike(shown.copy(line = null)))
        assertFalse(shown.looksLike(shown.copy(inviteUrl = "https://example.com")))
    }
}
