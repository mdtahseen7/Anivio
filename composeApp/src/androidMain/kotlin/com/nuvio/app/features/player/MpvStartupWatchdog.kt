package com.nuvio.app.features.player

/** Decides when a libmpv load that has not opened its file is given up. */
internal object MpvStartupWatchdog {
    const val POLL_INTERVAL_MS = 500L

    /** Nothing loading at all, although a file was asked for. */
    const val IDLE_TIMEOUT_MS = 4_000L

    /** Loading, but no more data coming in. */
    const val STALL_TIMEOUT_MS = 20_000L

    /** However it goes. */
    const val TOTAL_TIMEOUT_MS = 30_000L

    private const val MIN_CACHE_GROWTH_SEC = 0.25

    data class Counters(val idleMs: Long = 0L, val stallMs: Long = 0L, val totalMs: Long = 0L)

    data class Step(val gaveUp: Boolean, val counters: Counters)

    fun cacheIsProgressing(previousSec: Double, currentSec: Double): Boolean =
        currentSec > previousSec + MIN_CACHE_GROWTH_SEC

    /** One [POLL_INTERVAL_MS]. The clock starts over whenever the load isn't [waiting] any more. */
    fun step(waiting: Boolean, idle: Boolean, cacheProgressing: Boolean, counters: Counters): Step {
        if (!waiting) return Step(gaveUp = false, Counters())
        val next = Counters(
            idleMs = if (idle) counters.idleMs + POLL_INTERVAL_MS else 0L,
            stallMs = if (cacheProgressing) 0L else counters.stallMs + POLL_INTERVAL_MS,
            totalMs = counters.totalMs + POLL_INTERVAL_MS,
        )
        val gaveUp = next.idleMs >= IDLE_TIMEOUT_MS ||
            next.stallMs >= STALL_TIMEOUT_MS ||
            next.totalMs >= TOTAL_TIMEOUT_MS
        return if (gaveUp) Step(gaveUp = true, Counters()) else Step(gaveUp = false, next)
    }
}
