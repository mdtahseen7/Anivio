package com.nuvio.app.features.downloads

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class DownloadRunsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val runs = DownloadRuns()

    @Test
    fun aNewRunWaitsUntilTheCancelledOneHasFinishedWriting() = runBlocking {
        val events = mutableListOf<String>()
        val started = CompletableDeferred<Unit>()
        val finishWriting = CompletableDeferred<Unit>()
        val first = runs.launch(scope, "a.mp4") {
            withContext(NonCancellable) {
                started.complete(Unit)
                finishWriting.await()
                events += "first"
            }
        }
        started.await()
        first.cancel()
        // Resumed and paused again before the first run ended.
        val second = runs.launch(scope, "a.mp4") { events += "second" }
        second.cancel()
        val third = runs.launch(scope, "a.mp4") { events += "third" }
        val otherFile = runs.launch(scope, "b.mp4") {}

        otherFile.join()
        delay(50)
        assertFalse(third.isCompleted)
        finishWriting.complete(Unit)
        joinAll(first, second, third)

        assertEquals(listOf("first", "third"), events)
    }

    @Test
    fun cleaningUpWaitsForEveryCancelledRun() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finishWriting = CompletableDeferred<Unit>()
        var cleaned = 0
        val first = runs.launch(scope, "a.mp4") {
            withContext(NonCancellable) {
                started.complete(Unit)
                finishWriting.await()
            }
        }
        started.await()
        val second = runs.launch(scope, "a.mp4") {}
        first.cancel()
        second.cancel()
        runs.onCurrentRunEnd("a.mp4") { cleaned++ }

        second.join()
        delay(50)
        assertEquals(0, cleaned)
        finishWriting.complete(Unit)
        first.join()
        delay(50)
        assertEquals(1, cleaned)
    }

    @Test
    fun cleaningUpHappensHappensAfterTheRunEndsButNotUnderANewerRun() = runBlocking {
        val cleaned = mutableListOf<String>()
        runs.onCurrentRunEnd("a.mp4") { cleaned += "nothing is running" }

        val finish = CompletableDeferred<Unit>()
        val first = runs.launch(scope, "a.mp4") { finish.await() }
        runs.onCurrentRunEnd("a.mp4") { cleaned += "first" }
        assertEquals(emptyList(), cleaned)
        finish.complete(Unit)
        first.join()
        delay(50)
        assertEquals(listOf("first"), cleaned)

        val second = runs.launch(scope, "a.mp4") { awaitCancellation() }
        runs.onCurrentRunEnd("a.mp4") { cleaned += "second" }
        val third = runs.launch(scope, "a.mp4") {}
        second.cancel()
        joinAll(second, third)
        delay(50)
        assertEquals(listOf("first"), cleaned)
    }
}
