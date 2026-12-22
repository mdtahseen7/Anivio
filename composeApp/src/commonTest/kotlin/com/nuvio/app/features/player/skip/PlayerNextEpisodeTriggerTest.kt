package com.nuvio.app.features.player.skip

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerNextEpisodeTriggerTest {

    // A 24-minute episode. At the default 99% the user's threshold is 14.4 s before the end.
    private val duration = 1_440_000L
    private val userTrigger = 1_425_600L

    private fun trigger(
        intervals: List<SkipInterval>,
        durationMs: Long = duration,
        mode: NextEpisodeThresholdMode = NextEpisodeThresholdMode.PERCENTAGE,
        percent: Float = 99f,
        minutes: Float = 2f,
    ): Long? = PlayerNextEpisodeRules.nextEpisodeTriggerPositionMs(
        durationMs = durationMs,
        skipIntervals = intervals,
        thresholdMode = mode,
        thresholdPercent = percent,
        thresholdMinutesBeforeEnd = minutes,
    )

    private fun show(positionMs: Long, intervals: List<SkipInterval>): Boolean =
        PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
            positionMs = positionMs,
            durationMs = duration,
            skipIntervals = intervals,
            thresholdMode = NextEpisodeThresholdMode.PERCENTAGE,
            thresholdPercent = 99f,
            thresholdMinutesBeforeEnd = 2f,
        )

    private fun seg(type: String, start: Double, end: Double) =
        SkipInterval(startTime = start, endTime = end, type = type, provider = "test")

    @Test
    fun `without outro markers the card follows the user's threshold`() {
        assertEquals(userTrigger, trigger(emptyList()))
        assertFalse(show(userTrigger - 1, emptyList()))
        assertTrue(show(userTrigger, emptyList()))
    }

    @Test
    fun `minutes-before-end threshold counts back from the end`() {
        assertEquals(duration - 120_000L, trigger(emptyList(), mode = NextEpisodeThresholdMode.MINUTES_BEFORE_END))
    }

    @Test
    fun `an outro that runs to the end of the file shows the card at the outro's start`() {
        val intervals = listOf(seg("ed", 1_350.0, 1_440.0))
        assertEquals(1_350_000L, trigger(intervals))
        assertFalse(show(1_349_999L, intervals))
        assertTrue(show(1_350_000L, intervals))
    }

    @Test
    fun `a few leftover seconds after the outro still count as running to the end`() {
        assertEquals(1_350_000L, trigger(listOf(seg("ed", 1_350.0, 1_436.0))))
    }

    @Test
    fun `a short scene after the outro waits for the end of the episode`() {
        // 10 s after the credits, shorter than the 14.4 s threshold: the threshold falls inside the
        // credits, so the card must not cover the scene. Only the ended event shows it.
        val intervals = listOf(seg("ed", 1_340.0, 1_430.0))
        assertNull(trigger(intervals))
        assertFalse(show(1_340_000L, intervals))
        assertFalse(show(duration - 1, intervals))
    }

    @Test
    fun `a long scene after the outro keeps the user's threshold`() {
        val intervals = listOf(seg("ed", 1_290.0, 1_380.0))
        assertEquals(userTrigger, trigger(intervals))
        assertFalse(show(1_290_000L, intervals))
        assertTrue(show(userTrigger, intervals))
    }

    @Test
    fun `a marked post-credits scene holds the card until the scene ends`() {
        val outro = seg("ed", 1_290.0, 1_380.0)
        assertEquals(1_430_000L, trigger(listOf(outro, seg("post-credits", 1_380.0, 1_430.0))))
        // Never earlier than the user's threshold.
        assertEquals(userTrigger, trigger(listOf(outro, seg("post-credits", 1_380.0, 1_400.0))))
        // A scene that runs to the end leaves only the ended event.
        assertNull(trigger(listOf(outro, seg("post-credits", 1_380.0, 1_440.0))))
    }

    @Test
    fun `an open-ended outro counts as running to the end of the file`() {
        assertEquals(1_350_000L, trigger(listOf(seg("ed", 1_350.0, Double.MAX_VALUE))))
        assertEquals(1_350_000L, trigger(listOf(seg("ed", 1_350.0, Double.POSITIVE_INFINITY))))
    }

    @Test
    fun `an outro end past the file is clamped to the file`() {
        assertEquals(1_350_000L, trigger(listOf(seg("ed", 1_350.0, 1_500.0))))
    }

    @Test
    fun `unusable outro markers are ignored`() {
        assertEquals(userTrigger, trigger(listOf(seg("ed", 1_500.0, 1_590.0))))
        assertEquals(userTrigger, trigger(listOf(seg("ed", Double.NaN, 1_440.0))))
        assertEquals(userTrigger, trigger(listOf(seg("ed", 1_400.0, 1_390.0))))
        assertEquals(userTrigger, trigger(listOf(seg("op", 60.0, 150.0))))
    }

    @Test
    fun `outro types match regardless of case`() {
        assertEquals(1_350_000L, trigger(listOf(seg("ED", 1_350.0, 1_440.0))))
        assertEquals(1_350_000L, trigger(listOf(seg("mixed-ed", 1_350.0, 1_440.0))))
    }

    @Test
    fun `the latest outro decides what follows and the earliest decides the start`() {
        val intervals = listOf(seg("ed", 1_200.0, 1_260.0), seg("outro", 1_350.0, 1_440.0))
        assertEquals(1_200_000L, trigger(intervals))
    }

    @Test
    fun `no usable duration leaves only the ended event`() {
        assertNull(trigger(emptyList(), durationMs = 0L))
        assertNull(trigger(listOf(seg("ed", 1_350.0, 1_440.0)), durationMs = -1L))
    }
}
