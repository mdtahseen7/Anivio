package com.nuvio.app.features.discord

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class DiscordConnectionMode {
    DISCONNECTED,
    CONNECTED,
}

enum class DiscordGatewayStatus {
    OFFLINE,
    CONNECTING,
    ONLINE,
    ERROR,

    /** Discord turned the login down. Nothing is retried until the person signs in again. */
    SIGN_IN_AGAIN,
}

enum class DiscordAuthError {
    TOKEN_INVALID,
    VERIFICATION_FAILED,
    OAUTH_FAILED,

    /** The Discord app behind Anivio may not ask for showing an activity yet (its Social SDK is off). */
    OAUTH_NOT_ENABLED,
    MISSING_CLIENT_ID,
}

data class DiscordUser(
    val id: String,
    val username: String,
    val globalName: String?,
    val avatarUrl: String?,
)

data class DiscordAuthUiState(
    val mode: DiscordConnectionMode = DiscordConnectionMode.DISCONNECTED,
    val isVerifying: Boolean = false,
    val rpcEnabled: Boolean = true,
    val gatewayStatus: DiscordGatewayStatus = DiscordGatewayStatus.OFFLINE,
    val user: DiscordUser? = null,
    val error: DiscordAuthError? = null,
)

/** One "watching" push from the player; the Android implementation translates it into presence. */
data class DiscordWatchingActivity(
    val contentTitle: String,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val imageUrl: String? = null,
    val isPlaying: Boolean,
    val moment: DiscordMoment = DiscordMoment(),
)

/** Common settings/player-facing surface implemented by the Android Discord repository. */
interface DiscordAuthController {
    val uiState: StateFlow<DiscordAuthUiState>
    fun ensureLoaded()
    suspend fun refreshUser()
    suspend fun connectWithToken(rawToken: String): Boolean
    fun disconnect()
    fun setRpcEnabled(enabled: Boolean)
    fun updateWatching(activity: DiscordWatchingActivity)
    fun clearWatching()
    fun oAuthAuthorizeUrl(): String?
    fun handleAuthCallback(url: String): Boolean
}

/**
 * Builds the activity object inside a Gateway presence push (op 3) for one watching update.
 *
 * Pure and deterministic so it can be unit-tested; the Android repository embeds it into the
 * full presence envelope and resolves [imageUrl] into an `external-assets` key first. Mirrors
 * Luna-Native's activity shape.
 *
 * @param smallImageKey the round badge on the corner of the large image; left out when there is no
 *   large image, because Discord has nothing to put it on.
 * @param platform where the activity comes from; Discord requires it for a signed-in app's activity.
 */
fun buildDiscordWatchingActivity(
    activity: DiscordWatchingActivity,
    applicationId: String,
    largeImageKey: String?,
    smallImageKey: String? = null,
    platform: String? = null,
): JsonObject {
    val appName = activity.contentTitle.ifBlank { DEFAULT_ACTIVITY_NAME }
    val details = buildList {
        if (activity.episodeNumber != null) {
            add("Episode " + (activity.seasonNumber?.let { "S${it}E" } ?: "") + activity.episodeNumber)
        }
        activity.episodeTitle?.takeIf { it.isNotBlank() }?.let(::add)
    }.filter { it.isNotBlank() }.joinToString(separator = " — ")

    return buildJsonObject {
        put("name", appName)
        put("type", ACTIVITY_TYPE_WATCHING)
        if (details.isNotEmpty()) put("details", details)
        put("state", if (activity.isPlaying) activity.moment.line ?: PLAYING_STATE else PAUSED_STATE)
        put("application_id", applicationId)
        platform?.let { put("platform", it) }
        activity.moment.times?.takeIf { activity.isPlaying }?.let { times ->
            put(
                "timestamps",
                buildJsonObject {
                    put("start", times.startEpochMs)
                    times.endEpochMs?.let { put("end", it) }
                },
            )
        }
        activity.moment.inviteUrl?.let { url ->
            put("buttons", JsonArray(listOf(JsonPrimitive(INVITE_BUTTON))))
            put("metadata", buildJsonObject { put("button_urls", JsonArray(listOf(JsonPrimitive(url)))) })
        }
        if (largeImageKey != null) {
            put(
                "assets",
                buildJsonObject {
                    put("large_image", largeImageKey)
                    put("large_text", appName)
                    if (smallImageKey != null) {
                        put("small_image", smallImageKey)
                        put("small_text", DEFAULT_ACTIVITY_NAME)
                    }
                },
            )
        }
    }
}

/**
 * The アニ badge. It is sent by address, like the posters, so it works with any Discord application
 * and nobody has to upload it as an art asset. Keep the file at this path on main.
 */
const val DISCORD_BADGE_URL =
    "https://raw.githubusercontent.com/mdtahseen7/Anivio/main/design/anivio-branding/anivio-discord-badge.png"

private const val ACTIVITY_TYPE_WATCHING = 3
private const val DEFAULT_ACTIVITY_NAME = "Anivio"
private const val PLAYING_STATE = "Watching on Anivio"
private const val PAUSED_STATE = "Paused"
private const val INVITE_BUTTON = "Watch with me"

/** Installed by Android startup; a no-op elsewhere so common code can call it freely. */
object DiscordAuth {
    private val unavailable = object : DiscordAuthController {
        override val uiState: StateFlow<DiscordAuthUiState> = MutableStateFlow(DiscordAuthUiState())
        override fun ensureLoaded() = Unit
        override suspend fun refreshUser() = Unit
        override suspend fun connectWithToken(rawToken: String): Boolean = false
        override fun disconnect() = Unit
        override fun setRpcEnabled(enabled: Boolean) = Unit
        override fun updateWatching(activity: DiscordWatchingActivity) = Unit
        override fun clearWatching() = Unit
        override fun oAuthAuthorizeUrl(): String? = null
        override fun handleAuthCallback(url: String): Boolean = false
    }

    private var controller: DiscordAuthController = unavailable

    val uiState: StateFlow<DiscordAuthUiState>
        get() = controller.uiState

    fun install(controller: DiscordAuthController) {
        this.controller = controller
        controller.ensureLoaded()
    }

    fun ensureLoaded() = controller.ensureLoaded()
    suspend fun refreshUser() = controller.refreshUser()
    suspend fun connectWithToken(rawToken: String): Boolean = controller.connectWithToken(rawToken)
    fun disconnect() = controller.disconnect()
    fun setRpcEnabled(enabled: Boolean) = controller.setRpcEnabled(enabled)
    fun updateWatching(activity: DiscordWatchingActivity) = controller.updateWatching(activity)
    fun clearWatching() = controller.clearWatching()
    fun oAuthAuthorizeUrl(): String? = controller.oAuthAuthorizeUrl()
    fun handleAuthCallback(url: String): Boolean = controller.handleAuthCallback(url)
}
