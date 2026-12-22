package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PlayerNowPlayingServiceStartTest {
    private val calls = mutableListOf<String>()

    @Test
    fun aForegroundAppStartsTheServiceNormally() {
        start(foregroundStartAvailable = true)

        assertEquals(listOf("start"), calls)
    }

    @Test
    fun aBlockedBackgroundStartFallsBackToAForegroundStart() {
        start(foregroundStartAvailable = true, normalStartError = IllegalStateException("Not allowed to start service"))

        assertEquals(listOf("start", "foreground-start"), calls)
    }

    @Test
    fun withoutForegroundStartsTheErrorIsReported() {
        assertFailsWith<IllegalStateException> {
            start(foregroundStartAvailable = false, normalStartError = IllegalStateException("blocked"))
        }
        assertEquals(listOf("start"), calls)
    }

    @Test
    fun otherErrorsAreNotRetried() {
        assertFailsWith<SecurityException> {
            start(foregroundStartAvailable = true, normalStartError = SecurityException("denied"))
        }
        assertEquals(listOf("start"), calls)
    }

    private fun start(foregroundStartAvailable: Boolean, normalStartError: RuntimeException? = null) =
        startServicePreferringNormalStart(
            foregroundStartAvailable = foregroundStartAvailable,
            start = {
                calls += "start"
                normalStartError?.let { throw it }
            },
            startForeground = { calls += "foreground-start" },
        )
}
