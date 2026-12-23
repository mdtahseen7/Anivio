package com.nuvio.app.core.anilist

import com.nuvio.app.features.addons.RawHttpResponse
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AniListRequestThrottleTest {
    @Test
    fun honoursBothResetHeadersAcrossClientRestarts() = runTest {
        var time = 1_700_000_000_000L
        var savedUntil = 0L
        fun throttle() = AniListRequestThrottle(
            nowMs = { time },
            loadCooldown = { savedUntil },
            saveCooldown = { savedUntil = it },
        )
        val first = throttle()
        first.awaitSendSlot()
        first.record(response(429, "Retry-After" to "30", "X-RateLimit-Reset" to "1700000060"))
        assertEquals(time + 60_000L, savedUntil)
        assertEquals(savedUntil, first.rateLimitUntilMs.value)

        val restarted = throttle()
        time += 15_000L
        assertFailsWith<AniListRateLimitedException> { restarted.awaitSendSlot() }
        assertEquals(savedUntil, restarted.rateLimitUntilMs.value)
        time = savedUntil
        restarted.awaitSendSlot()
    }

    @Test
    fun requestWaitingForSpacingRechecksNewCooldown() = runTest {
        var time = 1_700_000_000_000L
        lateinit var throttle: AniListRequestThrottle
        throttle = AniListRequestThrottle(nowMs = { time })
        val pause: suspend (Long) -> Unit = { wait ->
            time += wait
            throttle.record(response(429))
        }
        throttle.awaitSendSlot(pause)
        assertFailsWith<AniListRateLimitedException> { throttle.awaitSendSlot(pause) }
        assertEquals(time + 60_000L, throttle.rateLimitUntilMs.value)
    }

    @Test
    fun zeroRemainingBlocksTheNextRequestWithoutReportingA429() = runTest {
        var time = 1_700_000_000_000L
        val throttle = AniListRequestThrottle(nowMs = { time })
        throttle.awaitSendSlot()
        throttle.record(response(200, "x-ratelimit-remaining" to "0", "x-ratelimit-reset" to "1700000010"))
        assertEquals(0L, throttle.rateLimitUntilMs.value)
        assertFailsWith<AniListRateLimitedException> { throttle.awaitSendSlot() }
        assertEquals(0L, throttle.rateLimitUntilMs.value)
        time += 10_000L
        throttle.awaitSendSlot()
    }

    @Test
    fun advertisedLowerBudgetAppliesToTheRollingWindow() = runTest {
        var time = 1_700_000_000_000L
        val start = time
        val throttle = AniListRequestThrottle(nowMs = { time })
        throttle.awaitSendSlot { time += it }
        throttle.record(response(200, "X-RateLimit-Limit" to "2"))
        throttle.awaitSendSlot { time += it }
        assertEquals(start + 1_250L, time)
        throttle.awaitSendSlot { time += it }
        assertEquals(start + 60_000L, time)
    }

    @Test
    fun lowRemainingBudgetSlowsTheNextRequest() = runTest {
        val start = 1_700_000_000_000L
        var time = start
        val throttle = AniListRequestThrottle(nowMs = { time })
        throttle.awaitSendSlot { time += it }
        throttle.record(response(200, "X-RateLimit-Remaining" to "2"))
        throttle.awaitSendSlot { time += it }
        assertEquals(start + 5_000L, time)
        throttle.record(response(200, "X-RateLimit-Remaining" to "20"))
        throttle.awaitSendSlot { time += it }
        assertEquals(start + 6_250L, time)
    }

    @Test
    fun normalBurstStaysBelowAdvertisedMinuteBudget() = runTest {
        val start = 1_700_000_000_000L
        var time = start
        val throttle = AniListRequestThrottle(nowMs = { time })
        repeat(MAX_REQUESTS_PER_WINDOW) {
            throttle.awaitSendSlot { time += it }
            throttle.record(response(200, "X-RateLimit-Limit" to "30"))
            assertEquals(start + it * 1_250L, time)
        }
        assertTrue(MAX_REQUESTS_PER_WINDOW < 15, "AniList stops answering at 15 a minute")
        throttle.awaitSendSlot { time += it }
        assertEquals(start + 60_000L, time)
        assertEquals(0L, throttle.rateLimitUntilMs.value)
    }

    @Test
    fun `GraphQL errors carry rate limits even if HTTP returns OK`() {
        assertTrue("""{"data":null,"errors":[{"status":429,"message":"Too Many Requests"}]}""".hasAniListRateLimitError())
        assertTrue("""{"errors":[{"message":"Too Many Requests."}]}""".hasAniListRateLimitError())
        assertFalse("""{"errors":[{"status":403}]}""".hasAniListRateLimitError())
        assertFalse("""{"data":{"status":429}}""".hasAniListRateLimitError())
    }

    @Test
    fun backgroundWorkLeavesSlotsForTheUser() = runTest {
        val start = 1_700_000_000_000L
        var time = start
        val throttle = AniListRequestThrottle(nowMs = { time })
        repeat(MAX_REQUESTS_PER_WINDOW - SLOTS_KEPT_FOR_USER) {
            assertEquals(0L, throttle.reserve(background = true))
            time += 1_250L
        }
        assertEquals(start + 60_000L - time, throttle.reserve(background = true))
        repeat(SLOTS_KEPT_FOR_USER) {
            assertEquals(0L, throttle.reserve())
            time += 1_250L
        }
        assertEquals(start + 60_000L - time, throttle.reserve())
    }

    private suspend fun AniListRequestThrottle.awaitSendSlot(pause: suspend (Long) -> Unit = { delay(it) }) {
        while (true) {
            val wait = reserve()
            if (wait <= 0L) return
            pause(wait)
        }
    }

    private fun response(status: Int, vararg headers: Pair<String, String>) =
        RawHttpResponse(status, "", "https://graphql.anilist.co", "", mapOf(*headers))
}
