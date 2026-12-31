package com.nuvio.app.features.discordrpc

import com.nuvio.app.core.ui.PresenceSnapshot
import com.nuvio.app.features.discord.DiscordMoment
import com.nuvio.app.features.discord.DiscordTimes
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class DiscordPlayerActivityTest {
    private fun activity(moment: DiscordMoment, isPlaying: Boolean = true, episode: String? = "S1E4 - The Land") =
        PresenceSnapshot.Player("Frieren", episode, null, isPlaying, moment).toDiscordActivity()

    @Test
    fun `line follows the episode and gives way to its title`() {
        assertEquals("S1, E4: The Land", activity(DiscordMoment()).state)
        assertEquals("S1, E4 • last episode", activity(DiscordMoment("last episode")).state)
        assertEquals("S1, E4: The Land • Paused", activity(DiscordMoment("last episode"), isPlaying = false).state)
        assertEquals("movie night", activity(DiscordMoment("movie night"), episode = null).state)
        assertNull(activity(DiscordMoment(), episode = null).state)
    }

    @Test
    fun `bar runs in seconds and stops on pause`() {
        val moment = DiscordMoment(times = DiscordTimes(1_000_000L, 2_440_000L))
        assertEquals(DiscordActivityTimestamps(1_000L, 2_440L), activity(moment).timestamps)
        assertNull(activity(moment, isPlaying = false).timestamps)
    }

    @Test
    fun `button is only sent for an open watch party`() {
        val open = activity(DiscordMoment(inviteUrl = "https://example.com/party?code=ABC234"))
        assertEquals(listOf(DiscordActivityButton("Watch with me", "https://example.com/party?code=ABC234")), open.buttons)
        assertFalse("buttons" in Json.encodeToString(activity(DiscordMoment())))
    }
}
