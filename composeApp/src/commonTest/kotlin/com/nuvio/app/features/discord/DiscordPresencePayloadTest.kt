package com.nuvio.app.features.discord

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiscordPresencePayloadTest {
    private val applicationId = "1518553737218752574"

    @Test
    fun `playing series episode carries name, episode details, state and assets`() {
        val payload = buildDiscordWatchingActivity(
            activity = DiscordWatchingActivity(
                contentTitle = "Frieren",
                seasonNumber = 1,
                episodeNumber = 12,
                episodeTitle = "A Real Hero",
                imageUrl = null,
                isPlaying = true,
                moment = DiscordMoment(
                    line = "3rd episode in a row",
                    times = DiscordTimes(startEpochMs = 1_000_000L, endEpochMs = 2_440_000L),
                ),
            ),
            applicationId = applicationId,
            largeImageKey = "mp:external/cover",
        )

        assertEquals("Frieren", payload["name"]?.jsonPrimitive?.content)
        assertEquals("3", payload["type"]?.jsonPrimitive?.content)
        assertEquals("Episode S1E12 — A Real Hero", payload["details"]?.jsonPrimitive?.content)
        assertEquals("3rd episode in a row", payload["state"]?.jsonPrimitive?.content)
        assertEquals(applicationId, payload["application_id"]?.jsonPrimitive?.content)
        assertEquals("1000000", payload["timestamps"]!!.jsonObject["start"]?.jsonPrimitive?.content)
        assertEquals("2440000", payload["timestamps"]!!.jsonObject["end"]?.jsonPrimitive?.content)
        val assets = payload["assets"]!!.jsonObject
        assertEquals("mp:external/cover", assets["large_image"]?.jsonPrimitive?.content)
        assertEquals("Frieren", assets["large_text"]?.jsonPrimitive?.content)
    }

    @Test
    fun `episode number without season falls back to plain episode details`() {
        val payload = buildDiscordWatchingActivity(
            activity = DiscordWatchingActivity(
                contentTitle = "Movie Night",
                seasonNumber = null,
                episodeNumber = 5,
                episodeTitle = null,
                isPlaying = false,
            ),
            applicationId = applicationId,
            largeImageKey = null,
        )

        assertEquals("Episode 5", payload["details"]?.jsonPrimitive?.content)
        assertEquals("Paused", payload["state"]?.jsonPrimitive?.content)
    }

    @Test
    fun `missing episode numbers keep details to the episode title only`() {
        val payload = buildDiscordWatchingActivity(
            activity = DiscordWatchingActivity(
                contentTitle = "Interstellar",
                episodeTitle = "Feature Film",
                isPlaying = true,
            ),
            applicationId = applicationId,
            largeImageKey = null,
        )

        assertEquals("Feature Film", payload["details"]?.jsonPrimitive?.content)
        assertEquals("Watching on Anivio", payload["state"]?.jsonPrimitive?.content)
    }

    @Test
    fun `a movie without an episode has no details`() {
        val payload = buildDiscordWatchingActivity(
            activity = DiscordWatchingActivity(
                contentTitle = "Interstellar",
                seasonNumber = null,
                episodeNumber = null,
                episodeTitle = "   ",
                isPlaying = true,
            ),
            applicationId = applicationId,
            largeImageKey = null,
        )

        assertNull(payload["details"])
    }

    @Test
    fun `blank content title falls back to the app name`() {
        val payload = buildDiscordWatchingActivity(
            activity = DiscordWatchingActivity(contentTitle = " ", isPlaying = true),
            applicationId = applicationId,
            largeImageKey = null,
        )

        assertEquals("Anivio", payload["name"]?.jsonPrimitive?.content)
    }

    @Test
    fun `no artwork or elapsed time omits assets and timestamps`() {
        val payload = buildDiscordWatchingActivity(
            activity = DiscordWatchingActivity(contentTitle = "Frieren", isPlaying = true),
            applicationId = applicationId,
            largeImageKey = null,
        )

        assertNull(payload["assets"])
        assertNull(payload["timestamps"])
    }

    @Test
    fun `badge sits on the poster and is dropped when there is no poster`() {
        fun assets(large: String?, small: String?) = buildDiscordWatchingActivity(
            activity = DiscordWatchingActivity(contentTitle = "Frieren", isPlaying = true),
            applicationId = applicationId,
            largeImageKey = large,
            smallImageKey = small,
        )["assets"]?.jsonObject

        val withBadge = assets("mp:external/cover", "mp:external/badge")!!
        assertEquals("mp:external/cover", withBadge["large_image"]?.jsonPrimitive?.content)
        assertEquals("mp:external/badge", withBadge["small_image"]?.jsonPrimitive?.content)
        assertEquals("Anivio", withBadge["small_text"]?.jsonPrimitive?.content)
        assertNull(assets("mp:external/cover", null)!!["small_image"])
        assertNull(assets(null, "mp:external/badge"))
    }

    @Test
    fun `paused playback never sends a start timestamp`() {
        val payload = buildDiscordWatchingActivity(
            activity = DiscordWatchingActivity(contentTitle = "Frieren", isPlaying = false, moment = DiscordMoment("still up at 3 am", DiscordTimes(1L, 2L))),
            applicationId = applicationId,
            largeImageKey = "mp:external/cover",
        )

        assertNull(payload["timestamps"])
        assertEquals("Paused", payload["state"]?.jsonPrimitive?.content)
    }

    @Test
    fun `payload is serializable as a Discord activity object`() {
        val payload = buildDiscordWatchingActivity(
            activity = DiscordWatchingActivity(contentTitle = "Frieren", episodeNumber = 1, isPlaying = true),
            applicationId = applicationId,
            largeImageKey = null,
        )

        val keys = payload.jsonObject.keys
        assertTrue(keys.containsAll(setOf("name", "type", "details", "state", "application_id")))
        assertFalse(payload.toString().isEmpty())
    }

    @Test
    fun `an open watch party adds one button with its address beside it`() {
        fun payload(link: String?) = buildDiscordWatchingActivity(
            activity = DiscordWatchingActivity("Frieren", isPlaying = true, moment = DiscordMoment(inviteUrl = link)),
            applicationId = applicationId,
            largeImageKey = null,
        )

        val open = payload("https://example.com/party?code=ABC234")
        assertEquals("""["Watch with me"]""", open["buttons"].toString())
        assertEquals("""{"button_urls":["https://example.com/party?code=ABC234"]}""", open["metadata"].toString())
        assertNull(payload(null)["buttons"])
        assertNull(payload(null)["metadata"])
    }
}
