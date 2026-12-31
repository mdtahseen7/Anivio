package com.nuvio.app.features.discord

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class DiscordActivitySessionTest {
    private val sent = mutableListOf<Pair<String, JsonObject>>()
    private val replies = mutableListOf<Int>()
    private var saved: String? = null

    private fun TestScope.session(leftover: String? = null, answer: (Int, JsonObject) -> DiscordReply) =
        DiscordActivitySession(
            scope = backgroundScope,
            post = { path, body ->
                sent += path to body
                answer(sent.size, body)
            },
            onReply = { replies += it.status },
            saveSessionToken = { saved = it },
            leftoverSessionToken = leftover,
        ).also { it.start() }

    private fun activity(name: String, withPicture: Boolean = false) = buildJsonObject {
        put("name", name)
        if (withPicture) put("assets", buildJsonObject { put("large_image", "x") })
    }

    private fun nameOf(index: Int) =
        sent[index].second["activities"]!!.jsonArray[0].jsonObject["name"]!!.jsonPrimitive.content

    private fun tokenOf(index: Int) = sent[index].second["token"]?.jsonPrimitive?.content

    private val ok = DiscordReply(200, """{"token":"h:1"}""")

    @Test
    fun `shows, changes and removes one activity and sends only the newest change`() = runTest {
        val session = session { _, _ -> ok }
        session.show(activity("one"))
        runCurrent()
        session.show(activity("two"))
        session.show(activity("three"))
        advanceTimeBy(5_000)
        session.clear()
        advanceTimeBy(5_000)

        assertEquals(listOf("one", "three"), listOf(nameOf(0), nameOf(1)))
        assertNull(tokenOf(0))
        assertEquals("h:1", tokenOf(1))
        assertEquals("/users/@me/headless-sessions/delete", sent[2].first)
        assertEquals(3, sent.size)
        assertNull(saved)
    }

    @Test
    fun `puts the activity up again before Discord drops it`() = runTest {
        val session = session { _, _ -> ok }
        session.show(activity("one"))
        advanceTimeBy(19 * 60 * 1_000L)

        assertEquals(2, sent.size)
        assertEquals("one", nameOf(1))
    }

    @Test
    fun `a refused login is not tried again`() = runTest {
        val session = session { _, _ -> DiscordReply(401) }
        session.show(activity("one"))
        advanceTimeBy(60 * 60 * 1_000L)

        assertEquals(1, sent.size)
        assertEquals(listOf(401), replies)
    }

    @Test
    fun `tries again after a lost connection and waits when Discord asks to`() = runTest {
        val session = session { count, _ ->
            when (count) {
                1 -> DiscordReply(0)
                2 -> DiscordReply(429, """{"retry_after":30.0}""")
                else -> ok
            }
        }
        session.show(activity("one"))
        advanceTimeBy(16_000)
        assertEquals(2, sent.size)
        advanceTimeBy(20_000)
        assertEquals(2, sent.size)
        advanceTimeBy(20_000)
        assertEquals(3, sent.size)
        assertEquals("h:1", saved)
    }

    @Test
    fun `starts a new activity when the old one is gone and drops a picture Discord turns down`() = runTest {
        val session = session(leftover = "h:old") { _, body ->
            when {
                "token" in body -> DiscordReply(404)
                "assets" in body["activities"]!!.jsonArray[0].jsonObject -> DiscordReply(400)
                else -> ok
            }
        }
        session.show(activity("one", withPicture = true))
        runCurrent()

        assertEquals(3, sent.size)
        assertEquals(listOf(200), replies)
        assertEquals("h:1", saved)
    }

    @Test
    fun `takes down what a closed app left behind`() = runTest {
        session(leftover = "h:old") { _, _ -> DiscordReply(204) }
        runCurrent()

        assertEquals("/users/@me/headless-sessions/delete", sent.single().first)
        assertEquals("h:old", tokenOf(0))
        assertNull(saved)
    }

    @Test
    fun `a button Discord refuses is left out before the picture is`() = runTest {
        val session = session { _, body ->
            if ("buttons" in body["activities"]!!.jsonArray[0].jsonObject) DiscordReply(400) else ok
        }
        session.show(
            buildJsonObject {
                activity("one", withPicture = true).forEach { (key, value) -> put(key, value) }
                put("buttons", "x")
                put("metadata", "x")
            },
        )
        runCurrent()

        assertEquals(setOf("name", "assets"), sent[1].second["activities"]!!.jsonArray[0].jsonObject.keys)
        assertEquals(listOf(200), replies)
    }
}
