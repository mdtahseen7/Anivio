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
}
