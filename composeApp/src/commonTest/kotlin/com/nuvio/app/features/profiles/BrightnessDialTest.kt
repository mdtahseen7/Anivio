package com.nuvio.app.features.profiles

import kotlin.test.Test
import kotlin.test.assertEquals

class BrightnessDialTest {
    @Test
    fun followsTheFingerInSteps() {
        assertEquals(0.5f, dialBrightness(0.51f, from = 0.45f), 0.001f)
        assertEquals(0.75f, dialBrightness(0.75f, from = null), 0.001f)
    }

    @Test
    fun stopsAtTheTopInsteadOfJumping() {
        assertEquals(1f, dialBrightness(0.04f, from = 0.95f), 0.001f)
        assertEquals(0.2f, dialBrightness(0.97f, from = 0.2f), 0.001f)
    }
}
