package com.nuvio.app.features.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.build.AppVersionConfig
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.features.discord.DiscordAuth
import com.nuvio.app.features.discord.DiscordUser
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun AboutSettingsScreen(
    onBack: () -> Unit,
) {
    SettingsFullScreenPage(title = stringResource(Res.string.compose_settings_page_about), onBack = onBack) {
        aboutContent(isTablet = false)
    }
}

internal fun LazyListScope.aboutContent(
    isTablet: Boolean,
) {
    item {
        AboutBody(isTablet = isTablet)
    }
}

@Composable
private fun AboutBody(
    isTablet: Boolean,
) {
    val ownerProfile = remember { mutableStateOf<DiscordUser?>(null) }
    LaunchedEffect(Unit) {
        DiscordAuth.ensureLoaded()
        while (true) {
            ownerProfile.value = DiscordAuth.fetchUser(DISCORD_OWNER_ID)
                ?: DiscordAuth.uiState.value.user?.takeIf { it.id == DISCORD_OWNER_ID }
            delay(DISCORD_OWNER_REFRESH_INTERVAL_MS)
        }
    }
    val colors = MaterialTheme.nuvio.colors
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsBlock(isTablet) {
            AppBrandMark(Modifier.padding(bottom = 16.dp).height(40.dp))
            Text(
                text = stringResource(Res.string.about_app_name),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(
                    Res.string.about_app_version,
                    AppVersionConfig.VERSION_NAME,
                    AppVersionConfig.VERSION_CODE.toString(),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textPrimary,
            )
            Text(
                text = stringResource(Res.string.about_app_tagline),
                modifier = Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = openPageDetailColor,
            )
        }

        SettingsSection(title = "Creator spotlight", isTablet = isTablet) {
            CreatorSpotlight(owner = ownerProfile.value, isTablet = isTablet)
        }
    }
}

@Composable
private fun CreatorSpotlight(owner: DiscordUser?, isTablet: Boolean) {
    val colors = MaterialTheme.nuvio.colors
    SettingsBlock(isTablet, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                modifier = Modifier.size(76.dp).clip(CircleShape).background(openPageFrosted),
                contentAlignment = Alignment.Center,
            ) {
                owner?.avatarUrl?.let { avatarUrl ->
                    AsyncImage(
                        model = avatarUrl,
                        contentDescription = "Anivio creator profile picture",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } ?: Text(
                    text = "MT",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = owner?.globalName ?: owner?.username ?: "Md Tahseen Hussain",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(text = "Creator of Anivio", style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor)
            }
        }
        Text(
            text = "Building a calmer, more personal way to discover, watch, and share the stories you love.",
            style = MaterialTheme.typography.bodyLarge,
            color = openPageDetailColor,
        )
    }
}

private const val DISCORD_OWNER_ID = "1015817994292711608"
private const val DISCORD_OWNER_REFRESH_INTERVAL_MS = 5 * 60 * 1_000L
