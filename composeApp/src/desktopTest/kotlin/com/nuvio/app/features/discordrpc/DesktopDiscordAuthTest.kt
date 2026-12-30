package com.nuvio.app.features.discordrpc

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.discord.DiscordAuth
import com.nuvio.app.features.discord.DiscordConnectionMode
import com.nuvio.app.features.profiles.DISCORD_AVATAR_MARKER
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.profileAvatarImageUrl
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopDiscordAuthTest {
    // The test shares its storage with an app installed on the same computer.
    private val store = DesktopStorage.store("nuvio_discord_account")
    private val saved = listOf("id", "name", "global_name", "avatar").associateWith(store::getString)

    @AfterTest
    fun restoreAccount() = saved.forEach(store::putString)

    @Test
    fun profileKeepsDiscordsPictureAfterDiscordCloses() {
        val hash = "0123456789abcdef0123456789abcdef"
        val url = "https://cdn.discordapp.com/avatars/123456789012345678/$hash.png?size=256"
        DiscordAuth.install(DesktopDiscordAuth)

        DesktopDiscordAuth.connected(
            buildJsonObject {
                put("id", "123456789012345678")
                put("username", "kiri")
                put("avatar", hash)
            },
        )
        assertEquals(DiscordConnectionMode.CONNECTED, DiscordAuth.uiState.value.mode)
        DesktopDiscordAuth.disconnected()

        val profile = NuvioProfile(profileIndex = 1, name = "Kiri", avatarUrl = DISCORD_AVATAR_MARKER)
        assertEquals(url, profileAvatarImageUrl(profile, null))
        assertEquals(DiscordConnectionMode.DISCONNECTED, DiscordAuth.uiState.value.mode)
    }
}
