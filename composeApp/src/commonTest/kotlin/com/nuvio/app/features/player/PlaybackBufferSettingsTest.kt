package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals

class PlaybackBufferSettingsTest {
    @Test
    fun startTimesNeverExceedTheMinimumBuffer() {
        val settings = PlaybackBufferSettings(
            minBufferMs = 5_000,
            maxBufferMs = 20_000,
            bufferForPlaybackMs = 30_000,
            bufferForPlaybackAfterRebufferMs = 60_000,
        ).sanitized(nativeMemory = false, maxTargetMb = 200)
        assertEquals(5_000, settings.bufferForPlaybackMs)
        assertEquals(5_000, settings.bufferForPlaybackAfterRebufferMs)
    }

    @Test
    fun heapBuffersStayWithinTheirLimits() {
        val settings = PlaybackBufferSettings(minBufferMs = 600_000, maxBufferMs = 900_000, targetBufferSizeMb = 2_000)
        val heap = settings.sanitized(nativeMemory = false, maxTargetMb = 150)
        assertEquals(120_000, heap.minBufferMs)
        assertEquals(120_000, heap.maxBufferMs)
        assertEquals(150, heap.targetBufferSizeMb)
        val native = settings.sanitized(nativeMemory = true, maxTargetMb = 1_000)
        assertEquals(600_000, native.minBufferMs)
        assertEquals(900_000, native.maxBufferMs)
        assertEquals(1_000, native.targetBufferSizeMb)
    }

    @Test
    fun maximumNeverFallsBelowMinimum() {
        val settings = PlaybackBufferSettings(minBufferMs = 40_000, maxBufferMs = 10_000).sanitized(false, 100)
        assertEquals(40_000, settings.maxBufferMs)
    }
}
