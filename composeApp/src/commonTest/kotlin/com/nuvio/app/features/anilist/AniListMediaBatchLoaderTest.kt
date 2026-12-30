package com.nuvio.app.features.anilist

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class AniListMediaBatchLoaderTest {
    private val batches = mutableListOf<List<Int>>()

    private fun TestScope.loader(fail: () -> Boolean = { false }) = AniListMediaBatchLoader(
        scope = CoroutineScope(backgroundScope.coroutineContext + SupervisorJob()),
        nowMs = { currentTime },
    ) { ids ->
        batches += ids
        delay(500)
        if (fail()) error("AniList is busy")
    }

    @Test
    fun manyTitlesTakeOneRequestPerFifty() = runTest {
        loader().load((1..120).toList())
        assertEquals(listOf(50, 50, 20), batches.map { it.size })
    }

    @Test
    fun titlesAskedForOneByOneShareTheNextRequest() = runTest {
        val loader = loader()
        launch { loader.load(listOf(1)) }
        advanceTimeBy(100)
        (2..20).map { id -> async { loader.load(listOf(id)) } }.awaitAll()
        assertEquals(listOf(listOf(1), (2..20).toList()), batches)
    }

    @Test
    fun leavingTheScreenDoesNotWasteTheRequest() = runTest {
        val loader = loader()
        val screen = launch { loader.load(listOf(1, 2, 3)) }
        advanceTimeBy(100)
        screen.cancel()
        advanceTimeBy(1_000)
        assertEquals(1, batches.size)
        loader.load(listOf(4))
        assertEquals(listOf(listOf(1, 2, 3), listOf(4)), batches)
    }

    @Test
    fun aFailureReachesEveryCallerAndTheNextAskTriesAgain() = runTest {
        var isBusy = true
        val loader = loader { isBusy }
        assertFailsWith<IllegalStateException> { loader.load(listOf(1)) }
        isBusy = false
        loader.load(listOf(1))
        assertEquals(2, batches.size)
    }
}
