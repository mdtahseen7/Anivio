package com.nuvio.app.features.discordrpc

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.discord.DiscordAuthController
import com.nuvio.app.features.discord.DiscordAuthUiState
import com.nuvio.app.features.discord.DiscordConnectionMode
import com.nuvio.app.features.discord.DiscordUser
import com.nuvio.app.features.discord.DiscordWatchingActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private val discordUserId = Regex("[0-9]{17,20}")
private val discordAvatarHash = Regex("(a_)?[0-9a-f]{32}")

/**
 * The Discord account on a PC, for the pages the phone shows its Discord sign-in on.
 *
 * It comes from the Discord app running next to Anivio, so there is nothing to sign in to here. The
 * last account is kept, so a profile that uses Discord's picture still has it at the next start,
 * before Discord has answered, and while Discord is closed.
 */
internal object DesktopDiscordAuth : DiscordAuthController {
    private const val idKey = "id"
    private const val nameKey = "name"
    private const val globalNameKey = "global_name"
    private const val avatarKey = "avatar"

    private val store get() = DesktopStorage.store("nuvio_discord_account")
    private val state by lazy { MutableStateFlow(DiscordAuthUiState(user = loadUser())) }

    override val uiState: StateFlow<DiscordAuthUiState> get() = state.asStateFlow()

    /** Takes the user object from Discord's answer to the handshake. */
    fun connected(answer: JsonObject?) {
        val id = answer.text(idKey)?.takeIf(discordUserId::matches)
        val user = id?.let {
            val avatar = answer.text(avatarKey)?.takeIf(discordAvatarHash::matches)
            store.putString(idKey, it)
            store.putString(nameKey, answer.text("username"))
            store.putString(globalNameKey, answer.text(globalNameKey))
            store.putString(avatarKey, avatar)
            loadUser()
        }
        state.update { it.copy(mode = DiscordConnectionMode.CONNECTED, user = user ?: it.user) }
    }

    fun disconnected() = state.update { it.copy(mode = DiscordConnectionMode.DISCONNECTED) }

    private fun loadUser(): DiscordUser? {
        val id = store.getString(idKey)?.takeIf(discordUserId::matches) ?: return null
        val avatar = store.getString(avatarKey)?.takeIf(discordAvatarHash::matches)
        return DiscordUser(
            id = id,
            username = store.getString(nameKey).orEmpty(),
            globalName = store.getString(globalNameKey),
            avatarUrl = if (avatar != null) {
                "https://cdn.discordapp.com/avatars/$id/$avatar.png?size=256"
            } else {
                // The picture Discord itself shows for an account without one.
                "https://cdn.discordapp.com/embed/avatars/${(id.toULong() shr 22) % 6uL}.png"
            },
        )
    }

    private fun JsonObject?.text(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull

    // Signing in and the "watching" status belong to the phone. On a PC, DiscordPresenceManager does that.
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
