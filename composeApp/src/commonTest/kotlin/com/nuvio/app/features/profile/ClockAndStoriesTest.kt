package com.nuvio.app.features.profile

import com.nuvio.app.core.anilist.AniListScoreStat
import com.nuvio.app.features.anilist.AniListNotification
import com.nuvio.app.features.anilist.episodeStory
import com.nuvio.app.features.profile.components.clockBarLength
import com.nuvio.app.features.profile.components.formatHourLabel
import com.nuvio.app.features.profile.components.peakHourStart
import com.nuvio.app.features.stats.scoreHill
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ClockAndStoriesTest {
    private fun hours(vararg counts: Pair<Int, Int>) = List(24) { hour -> counts.toMap()[hour] ?: 0 }

    @Test
    fun bestHoursWrapPastMidnight() {
        assertEquals(23, peakHourStart(hours(23 to 5, 0 to 9, 1 to 6, 14 to 8)))
        assertNull(peakHourStart(hours()))
    }

    @Test
    fun clockBarsMoveEvenlyBetweenHours() {
        val hours = hours(22 to 4, 23 to 10)
        assertEquals(0.4f, clockBarLength(hours, 22f), 0.001f)
        assertEquals(0.7f, clockBarLength(hours, 22.5f), 0.001f)
        assertEquals(0.5f, clockBarLength(hours, 23.5f), 0.001f)
        assertEquals(0f, clockBarLength(hours(), 3f))
    }

    @Test
    fun hourAndNumberLabels() {
        assertEquals(listOf("12am", "9am", "12pm", "3pm", "12am"), listOf(0, 9, 12, 15, 24).map(::formatHourLabel))
        assertEquals(listOf("0", "999", "1,284", "1,000,000"), listOf(0L, 999L, 1284L, 1_000_000L).map(::groupThousands))
    }

    @Test
    fun scoresFallOnTheNearestTen() {
        val hill = scoreHill(listOf(AniListScoreStat(100, 2), AniListScoreStat(84, 3), AniListScoreStat(78, 4), AniListScoreStat(3, 1), AniListScoreStat(0, 9)))
        assertEquals(listOf(1, 0, 0, 0, 0, 0, 0, 7, 0, 2), hill)
    }

    @Test
    fun storiesStopAtBothEndsOfTheirGroup() {
        val episodes = List(14) { AniListNotification(id = it.toLong(), type = "AIRING", createdAtEpochSec = 0) }
        val story = episodeStory(episodes, episodes[11])
        assertEquals(11L, story.current.id)
        assertNull(story.forward())
        assertEquals(10L, story.back().current.id)
        val second = episodeStory(episodes, episodes[12])
        assertEquals(12L, second.back().current.id)
        assertEquals(13L, second.forward()?.current?.id)
    }
}
