package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MpvStartupWatchdogTest {
    /** Milliseconds until the watchdog gives up, or null within [limitMs]. */
    private fun givesUpAfterMs(
        limitMs: Long = 60_000L,
        input: (elapsedMs: Long) -> Triple<Boolean, Boolean, Boolean>,
    ): Long? {
        var counters = MpvStartupWatchdog.Counters()
        var elapsed = 0L
        while (elapsed < limitMs) {
            elapsed += MpvStartupWatchdog.POLL_INTERVAL_MS
            val (waiting, idle, progressing) = input(elapsed)
            val step = MpvStartupWatchdog.step(waiting, idle, progressing, counters)
            if (step.gaveUp) return elapsed
            counters = step.counters
        }
        return null
    }

    @Test
    fun `an idle player is given up quickly`() {
        assertEquals(4_000L, givesUpAfterMs { Triple(true, true, false) })
    }

    @Test
    fun `a server that sends nothing is given up after 20 seconds`() {
        assertEquals(20_000L, givesUpAfterMs { Triple(true, false, false) })
    }

    @Test
    fun `incoming data keeps it alive but not forever`() {
        assertEquals(30_000L, givesUpAfterMs { elapsed -> Triple(true, false, elapsed % 2_500L == 0L) })
    }

    @Test
    fun `a paused or opened stream never times out and starts the clock over`() {
        assertEquals(null, givesUpAfterMs { Triple(false, true, false) })
        assertEquals(39_000L, givesUpAfterMs { elapsed -> Triple(elapsed != 19_000L, false, false) })
    }

    @Test
    fun `only real cache growth counts as progress`() {
        assertTrue(MpvStartupWatchdog.cacheIsProgressing(1.0, 1.5))
        assertFalse(MpvStartupWatchdog.cacheIsProgressing(1.0, 1.1))
        assertFalse(MpvStartupWatchdog.cacheIsProgressing(1.0, 0.0))
    }
}
