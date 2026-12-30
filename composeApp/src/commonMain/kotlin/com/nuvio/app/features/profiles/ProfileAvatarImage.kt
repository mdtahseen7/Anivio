package com.nuvio.app.features.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.features.discord.DiscordAuth

/** [profileAvatarImageUrl], kept current when Discord's picture arrives or changes while a page is open. */
@Composable
internal fun rememberProfileAvatarImageUrl(profile: NuvioProfile, avatar: AvatarCatalogItem?): String? {
    val discord by DiscordAuth.uiState.collectAsStateWithLifecycle()
    return remember(profile.avatarUrl, avatar, discord.user?.avatarUrl) { profileAvatarImageUrl(profile, avatar) }
}

/** A profile's picture on its own, with no ring or badge. */
@Composable
internal fun ProfileAvatarImage(profile: NuvioProfile, size: Dp, modifier: Modifier = Modifier) {
    val avatars by AvatarRepository.avatars.collectAsStateWithLifecycle()
    val avatar = remember(profile.avatarId, avatars) {
        profile.avatarId?.let { id -> avatars.find { it.id == id } }
    }
    val imageUrl = rememberProfileAvatarImageUrl(profile, avatar)
    val color = remember(profile.avatarColorHex) { parseHexColor(profile.avatarColorHex) }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                if (imageUrl != null) avatar?.bgColor?.let(::parseHexColor) ?: color
                else color.copy(alpha = 0.22f),
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            imageUrl != null -> AsyncImage(
                model = imageUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            profile.name.isNotBlank() -> Text(
                text = profile.name.take(1).uppercase(),
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = (size.value * 0.38f).sp),
                color = color,
                fontWeight = FontWeight.Bold,
            )
            else -> Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(size * 0.46f),
            )
        }
    }
}
