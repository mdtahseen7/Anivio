package com.nuvio.app.features.player.desktop

import com.nuvio.app.features.player.PlayerControlQualityItem
import com.nuvio.app.features.player.PlayerControlsState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class NativePlayerControlsAudioTest {
    @Test
    fun gainUsesDecibelsAndDelayUsesSignedMilliseconds() {
        val state = PlayerControlsState(audioGainDb = 8f, audioDelayMs = -450)
        val json = Json.parseToJsonElement(state.toControlsJson(isFullscreen = false)).jsonObject
        assertEquals(8.0, json.getValue("audioGainDb").jsonPrimitive.double)
        assertEquals(-450, json.getValue("audioDelayMs").jsonPrimitive.int)
    }

    @Test
    fun titleAtTopAndQualitiesReachTheControls() {
        val state = PlayerControlsState(
            titleAtTop = true,
            videoQualities = listOf(PlayerControlQualityItem("Auto", isSelected = true), PlayerControlQualityItem("720p")),
        )
        val json = Json.parseToJsonElement(state.toControlsJson(isFullscreen = false)).jsonObject
        assertEquals("true", json.getValue("titleAtTop").jsonPrimitive.content)
        val qualities = json.getValue("videoQualities").jsonArray.map { it.jsonObject }
        assertEquals(listOf("Auto", "720p"), qualities.map { it.getValue("label").jsonPrimitive.content })
        assertEquals(listOf("true", "false"), qualities.map { it.getValue("isSelected").jsonPrimitive.content })
    }
}
