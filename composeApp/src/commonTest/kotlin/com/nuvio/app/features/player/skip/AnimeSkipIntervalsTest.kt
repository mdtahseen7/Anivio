package com.nuvio.app.features.player.skip

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AnimeSkipIntervalsTest {

    private fun ts(at: Double, name: String) = AnimeSkipTimestamp(at = at, type = AnimeSkipTimestampType(name))

    @Test
    fun `each segment ends where the next timestamp starts`() {
        val result = animeSkipIntervals(
            listOf(ts(60.0, "Intro"), ts(150.0, "Canon"), ts(1_300.0, "Credits"), ts(1_390.0, "Canon")),
        )
        assertEquals(
            listOf(
                SkipInterval(60.0, 150.0, "op", "animeskip"),
                SkipInterval(1_300.0, 1_390.0, "ed", "animeskip"),
            ),
            result,
        )
    }

    @Test
    fun `credits as the last timestamp are dropped instead of running to the end`() {
        val result = animeSkipIntervals(listOf(ts(60.0, "Intro"), ts(150.0, "Canon"), ts(1_300.0, "Credits")))
        assertEquals(listOf(SkipInterval(60.0, 150.0, "op", "animeskip")), result)
        assertTrue(result.none { !it.endTime.isFinite() || it.endTime == Double.MAX_VALUE })
    }

    @Test
    fun `timestamps are sorted and zero-length segments dropped`() {
        val result = animeSkipIntervals(
            listOf(ts(1_390.0, "Canon"), ts(1_300.0, "Credits"), ts(150.0, "Canon"), ts(150.0, "Recap"), ts(60.0, "New Intro")),
        )
        assertEquals(
            listOf(
                SkipInterval(60.0, 150.0, "op", "animeskip"),
                SkipInterval(1_300.0, 1_390.0, "ed", "animeskip"),
            ),
            result.filter { it.type != "recap" },
        )
        assertTrue(result.all { it.endTime > it.startTime })
    }

    @Test
    fun `no timestamps gives no segments`() {
        assertTrue(animeSkipIntervals(emptyList()).isEmpty())
        assertTrue(animeSkipIntervals(listOf(ts(1_300.0, "Credits"))).isEmpty())
    }

    @Test
    fun `mixed and new markers count as openings and endings`() {
        val result = animeSkipIntervals(
            listOf(
                ts(0.0, "Mixed Intro"), ts(90.0, "Canon"),
                ts(1_200.0, "New Credits"), ts(1_290.0, "Mixed Credits"), ts(1_380.0, "Preview"),
            ),
        )
        assertEquals(listOf("mixed-op", "ed", "mixed-ed"), result.map { it.type })
    }

    private fun episode(vararg timestamps: AnimeSkipTimestamp) =
        AnimeSkipEpisode(number = "5", timestamps = timestamps.toList())

    @Test
    fun `the entry covering the most kinds of segment wins`() {
        val result = bestAnimeSkipIntervals(
            listOf(
                episode(ts(974.0, "Intro")),
                episode(ts(13.0, "Intro"), ts(130.0, "Canon"), ts(600.0, "Intro"), ts(690.0, "Canon")),
                episode(
                    ts(0.0, "Intro"), ts(130.0, "Recap"), ts(300.0, "Canon"),
                    ts(1_300.0, "Credits"), ts(1_395.0, "Preview"),
                ),
            ),
        )
        assertEquals(listOf("op", "recap", "ed"), result.map { it.type })
    }

    @Test
    fun `more segments break a tie and the earlier entry wins a full tie`() {
        val twoOpenings = episode(ts(0.0, "Intro"), ts(30.0, "Canon"), ts(600.0, "Mixed Intro"), ts(650.0, "Canon"))
        val oneOpening = episode(ts(10.0, "Intro"), ts(100.0, "Canon"))
        val otherOpening = episode(ts(20.0, "Intro"), ts(110.0, "Canon"))

        assertEquals(2, bestAnimeSkipIntervals(listOf(oneOpening, twoOpenings)).size)
        assertEquals(10.0, bestAnimeSkipIntervals(listOf(oneOpening, otherOpening)).single().startTime)
    }

    @Test
    fun `an entry with only an open-ended marker is not usable`() {
        assertTrue(bestAnimeSkipIntervals(listOf(episode(ts(22.0, "Credits")), episode())).isEmpty())
        assertTrue(bestAnimeSkipIntervals(emptyList()).isEmpty())
    }
}
