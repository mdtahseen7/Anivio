package com.nuvio.app.core.anilist

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AniListRequestQueueTest {
    private val sent = mutableListOf<Pair<String, Long>>()

    private fun TestScope.queue() = AniListRequestQueue(AniListRequestThrottle(nowMs = { currentTime }))

    private fun TestScope.ask(queue: AniListRequestQueue, name: String, background: Boolean) =
        AniListRequestQueue.Ticket(background).also { ticket ->
            launch { queue.send(ticket) { sent += name to currentTime } }
        }

    @Test
    fun aTapGoesAheadOfBackgroundWorkAlreadyInLine() = runTest {
        val queue = queue()
        repeat(5) { ask(queue, "badge$it", background = true) }
        advanceTimeBy(100)
        ask(queue, "tap", background = false)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("badge0", "tap", "badge1", "badge2", "badge3", "badge4"), sent.map { it.first })
        assertEquals(1_250L, sent[1].second, "only the usual gap after the request before it")
    }

    @Test
    fun aBusyBackgroundNeverMakesATapWaitForTheMinute() = runTest {
        val queue = queue()
        repeat(30) { ask(queue, "badge$it", background = true) }
        advanceTimeBy(20_000)
        repeat(SLOTS_KEPT_FOR_USER) { ask(queue, "tap$it", background = false) }
        advanceTimeBy(10_000)
        val taps = sent.filter { it.first.startsWith("tap") }
        assertEquals((0 until SLOTS_KEPT_FOR_USER).map { "tap$it" }, taps.map { it.first })
        assertTrue(taps.last().second < 27_600L)
        testScheduler.advanceUntilIdle()
        assertEquals(30 + SLOTS_KEPT_FOR_USER, sent.size)
        sent.forEach { (_, at) ->
            assertTrue(sent.count { it.second in at until at + 60_000L } <= MAX_REQUESTS_PER_WINDOW)
        }
    }

    @Test
    fun aBackgroundRequestTheUserNowNeedsMovesAhead() = runTest {
        val queue = queue()
        val tickets = (0..3).map { ask(queue, "badge$it", background = true) }
        advanceTimeBy(100)
        queue.promote(tickets[3])
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("badge0", "badge3", "badge1", "badge2"), sent.map { it.first })
    }

    @Test
    fun aCancelledRequestDoesNotHoldUpTheNext() = runTest {
        val queue = queue()
        ask(queue, "first", background = false)
        val left = launch { queue.send(AniListRequestQueue.Ticket(false)) { sent += "left" to currentTime } }
        ask(queue, "last", background = false)
        advanceTimeBy(100)
        left.cancel()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("first", "last"), sent.map { it.first })
    }
}
