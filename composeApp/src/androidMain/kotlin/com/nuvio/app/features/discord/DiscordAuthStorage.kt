package com.nuvio.app.features.discord

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A saved Discord login.
 *
 * @param token what goes in the Authorization header: "Bearer …" after "Sign in with Discord", or
 *   the bare token someone entered by hand.
 * @param refreshToken gets a new [token] when it runs out. Null for a token entered by hand, and for
 *   a "Sign in with Discord" from before 5.3.14, which wasn't allowed to show an activity.
 */
internal data class DiscordLogin(
    val token: String,
    val refreshToken: String? = null,
    val expiresAtMs: Long = 0L,
) {
    val isSignIn: Boolean get() = token.startsWith(BEARER_PREFIX)
    val canShowActivity: Boolean get() = !isSignIn || refreshToken != null

    companion object {
        const val BEARER_PREFIX = "Bearer "
    }
}

/** SharedPreferences-backed Discord session storage. The tokens are sensitive — like a password. */
internal object DiscordAuthStorage {
    private const val preferencesName = "nuvio_discord"
    private const val sessionKey = "session"
    private const val rpcEnabledKey = "rpc_enabled"
    private const val activitySessionKey = "activity_session"

    @Serializable
    private data class StoredSession(
        val token: String,
        val userId: String,
        val username: String,
        val globalName: String? = null,
        val avatarUrl: String? = null,
        val refreshToken: String? = null,
        val expiresAtMs: Long = 0L,
    )

    private var preferences: SharedPreferences? = null
    private val json = Json { ignoreUnknownKeys = true }

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    fun loadSession(): DiscordUser? {
        val raw = preferences?.getString(sessionKey, null)?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            val stored = json.decodeFromString<StoredSession>(raw)
            DiscordUser(
                id = stored.userId,
                username = stored.username,
                globalName = stored.globalName,
                avatarUrl = stored.avatarUrl,
            )
        }.getOrNull()
    }

    fun loadLogin(): DiscordLogin? =
        preferences?.getString(sessionKey, null)
            ?.takeIf { it.isNotBlank() }
            ?.let { raw -> runCatching { json.decodeFromString<StoredSession>(raw) }.getOrNull() }
            ?.takeIf { it.token.isNotBlank() }
            ?.let { DiscordLogin(it.token, it.refreshToken, it.expiresAtMs) }

    fun saveSession(login: DiscordLogin, user: DiscordUser) {
        val payload = json.encodeToString(
            StoredSession.serializer(),
            StoredSession(
                token = login.token,
                userId = user.id,
                username = user.username,
                globalName = user.globalName,
                avatarUrl = user.avatarUrl,
                refreshToken = login.refreshToken,
                expiresAtMs = login.expiresAtMs,
            ),
        )
        preferences?.edit()?.putString(sessionKey, payload)?.apply()
    }

    fun clearSession() {
        preferences?.edit()?.remove(sessionKey)?.apply()
    }

    /** The activity Discord is showing now, kept so the next start can take down one left behind. */
    fun loadActivitySession(): String? = preferences?.getString(activitySessionKey, null)

    fun saveActivitySession(token: String?) {
        preferences?.edit()?.putString(activitySessionKey, token)?.apply()
    }

    fun loadRpcEnabled(): Boolean =
        preferences?.getBoolean(rpcEnabledKey, true) ?: true

    fun saveRpcEnabled(enabled: Boolean) {
        preferences?.edit()?.putBoolean(rpcEnabledKey, enabled)?.apply()
    }
}
