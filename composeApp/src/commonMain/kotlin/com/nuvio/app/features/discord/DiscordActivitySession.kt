package com.nuvio.app.features.discord

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** What Discord said to one request. [status] is 0 when no answer came. */
internal data class DiscordReply(val status: Int, val body: String = "") {
    val isSuccess: Boolean get() = status in 200..299
    val isRefused: Boolean get() = status == 401 || status == 403
}

/**
 * Shows one activity on the profile of someone who signed in with Discord.
 *
 * Discord keeps the activity as a "headless session": one request puts it up, the token that comes
 * back changes or removes it, and Discord drops it by itself after 20 minutes. There is no open
 * connection to look after, so nothing can hang on "Connecting".
 *
 * Changes go out one at a time and only the newest one waits, because Discord takes about 5 of
 * them in 20 seconds.
 *
 * @param post sends a JSON body to a path of Discord's API with the person's login.
 * @param saveSessionToken keeps the token, so that an activity left behind by a closed app can be
 *   removed when the app starts again.
 */
internal class DiscordActivitySession(
    private val scope: CoroutineScope,
    private val post: suspend (path: String, body: JsonObject) -> DiscordReply,
    private val onReply: (DiscordReply) -> Unit,
    private val saveSessionToken: (String?) -> Unit = {},
    leftoverSessionToken: String? = null,
) {
    private sealed interface Change {
        data class Show(val activity: JsonObject) : Change
        data object Clear : Change
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val changes = Channel<Change>(Channel.CONFLATED)
    private var sessionToken: String? = leftoverSessionToken
    private var worker: Job? = null

    fun start() {
        if (worker?.isActive == true) return
        if (sessionToken != null) changes.trySend(Change.Clear)
        worker = scope.launch { run() }
    }

    fun show(activity: JsonObject) {
        changes.trySend(Change.Show(activity))
    }

    fun clear() {
        changes.trySend(Change.Clear)
    }

    /** Stops without a word to Discord, for a login that is no longer the one in use. */
    fun stop() {
        worker?.cancel()
        worker = null
        remember(null)
    }

    /** Takes the activity down and stops. */
    suspend fun close() {
        worker?.cancel()
        worker?.join()
        worker = null
        remove()
    }

    private suspend fun run() {
        var shown: Change.Show? = null
        var unsent: Change? = null
        while (true) {
            val newest = changes.tryReceive().getOrNull() ?: unsent
            val next = newest ?: when (val current = shown) {
                null -> changes.receive()
                // Put the same activity up again before Discord drops it.
                else -> withTimeoutOrNull(KEEP_ALIVE_MS) { changes.receive() } ?: current
            }
            unsent = null
            val reply = when (next) {
                is Change.Show -> show(next)
                Change.Clear -> remove()
            }
            if (reply == null) {
                shown = null
                continue
            }
            shown = (next as? Change.Show)?.takeUnless { reply.isRefused }
            onReply(reply)
            when {
                reply.status == HTTP_TOO_MANY_REQUESTS -> {
                    unsent = next
                    delay(retryAfterMs(reply))
                }
                reply.status == 0 || reply.status >= 500 -> {
                    unsent = next
                    delay(RETRY_MS)
                }
                else -> delay(MIN_GAP_MS)
            }
        }
    }

    private suspend fun show(change: Change.Show): DiscordReply {
        var reply = put(change.activity, sessionToken)
        if (reply.status in RETRY_AS_NEW && sessionToken != null) {
            // Discord has already dropped the old one.
            remember(null)
            reply = put(change.activity, null)
        }
        // Better the title without its button, or without its picture, than nothing at all.
        var activity: Map<String, JsonElement> = change.activity
        for (extras in listOf(setOf("buttons", "metadata"), setOf("assets"))) {
            if (reply.status != HTTP_BAD_REQUEST || extras.none { it in activity }) continue
            activity = activity - extras
            reply = put(JsonObject(activity), null)
        }
        if (reply.isSuccess) {
            remember(
                runCatching {
                    json.parseToJsonElement(reply.body).jsonObject["token"]?.jsonPrimitive?.contentOrNull
                }.getOrNull() ?: sessionToken,
            )
        }
        return reply
    }

    private suspend fun put(activity: JsonObject, token: String?): DiscordReply = request(
        SESSIONS_PATH,
        buildJsonObject {
            put("activities", JsonArray(listOf(activity)))
            token?.let { put("token", JsonPrimitive(it)) }
        },
    )

    /** Null when nothing was up. */
    private suspend fun remove(): DiscordReply? {
        val token = sessionToken ?: return null
        val reply = request("$SESSIONS_PATH/delete", buildJsonObject { put("token", token) })
        if (reply.status != 0 && reply.status != HTTP_TOO_MANY_REQUESTS) remember(null)
        return reply
    }

    private suspend fun request(path: String, body: JsonObject): DiscordReply = try {
        post(path, body)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        DiscordReply(status = 0)
    }

    private fun remember(token: String?) {
        sessionToken = token
        saveSessionToken(token)
    }

    private fun retryAfterMs(reply: DiscordReply): Long = runCatching {
        json.parseToJsonElement(reply.body).jsonObject["retry_after"]?.jsonPrimitive?.doubleOrNull
    }.getOrNull()?.let { (it * 1_000).toLong() }?.coerceIn(MIN_GAP_MS, 60_000L) ?: 20_000L

    private companion object {
        const val SESSIONS_PATH = "/users/@me/headless-sessions"
        const val KEEP_ALIVE_MS = 10 * 60 * 1_000L
        const val RETRY_MS = 15_000L
        const val MIN_GAP_MS = 4_500L
        const val HTTP_BAD_REQUEST = 400
        const val HTTP_TOO_MANY_REQUESTS = 429
        val RETRY_AS_NEW = setOf(400, 404, 410)
    }
}
