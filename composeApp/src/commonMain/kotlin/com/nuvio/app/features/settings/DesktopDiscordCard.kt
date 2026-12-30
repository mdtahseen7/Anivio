package com.nuvio.app.features.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.features.discord.DiscordAuth
import com.nuvio.app.features.discord.DiscordConnectionMode
import com.nuvio.app.features.discord.DiscordUser
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.app_icon_anivio
import nuvio.composeapp.generated.resources.compose_player_episode_title_format
import nuvio.composeapp.generated.resources.discord_desktop_card_off
import nuvio.composeapp.generated.resources.discord_desktop_card_preview
import nuvio.composeapp.generated.resources.discord_desktop_card_preview_empty
import nuvio.composeapp.generated.resources.discord_desktop_card_time_left
import nuvio.composeapp.generated.resources.discord_desktop_presence_connected
import nuvio.composeapp.generated.resources.discord_desktop_presence_incognito
import nuvio.composeapp.generated.resources.discord_desktop_presence_unconfigured
import nuvio.composeapp.generated.resources.discord_desktop_presence_waiting
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val CardShape = RoundedCornerShape(NuvioTokens.Radius.xl)
private val Online = Color(0xFF3BA55D)
private val Waiting = Color(0xFFFAA61A)
private val Offline = Color(0xFF747F8D)

/**
 * Discord on a PC: who is signed in to the Discord app, whether Anivio reaches it, and what friends see.
 * There is nothing to sign in to or out of here, so it has the switch and no buttons.
 */
@Composable
internal fun DesktopDiscordCard(
    enabled: Boolean,
    connected: Boolean,
    incognito: Boolean,
    configured: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val account by DiscordAuth.uiState.collectAsStateWithLifecycle()
    val progress by WatchProgressRepository.uiState.collectAsStateWithLifecycle()
    val lastWatched = remember(progress.entries) { progress.entries.maxByOrNull { it.lastUpdatedEpochMs } }
    val running = connected || account.mode == DiscordConnectionMode.CONNECTED
    val (status, dot) = when {
        !configured -> Res.string.discord_desktop_presence_unconfigured to Offline
        !enabled -> Res.string.discord_desktop_card_off to Offline
        incognito -> Res.string.discord_desktop_presence_incognito to Offline
        running -> Res.string.discord_desktop_presence_connected to Online
        else -> Res.string.discord_desktop_presence_waiting to Waiting
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(
                Brush.linearGradient(
                    0f to Color(0xFF0D0E15),
                    0.55f to Color(0xFF191B2C),
                    1f to Color(0xFF3C449F),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.1f), CardShape),
    ) {
        Image(
            painter = discordLogoPainter(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp).size(150.dp).alpha(0.1f),
        )
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AccountPicture(account.user, dot)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = account.user?.shownName ?: "Discord",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    account.user?.username?.takeIf { it.isNotBlank() && it != account.user?.shownName }?.let {
                        Text("@$it", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.6f))
                    }
                    Text(stringResource(status), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f))
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                    enabled = configured,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = Color.White,
                        checkedThumbColor = DiscordBrandColor,
                        checkedBorderColor = Color.Transparent,
                        uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                        uncheckedThumbColor = Color.White,
                        uncheckedBorderColor = Color.Transparent,
                    ),
                )
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
            Preview(lastWatched, Modifier.alpha(if (enabled) 1f else 0.5f))
        }
    }
}

private val DiscordUser.shownName: String?
    get() = globalName?.takeIf { it.isNotBlank() } ?: username.takeIf { it.isNotBlank() }

/** The account's picture with Discord's own dot on its corner. */
@Composable
private fun AccountPicture(user: DiscordUser?, dot: Color) {
    Box(Modifier.size(72.dp)) {
        val picture = user?.avatarUrl
        if (picture.isNullOrBlank()) {
            Box(
                Modifier.size(68.dp).clip(CircleShape).background(DiscordBrandColor),
                contentAlignment = Alignment.Center,
            ) {
                Image(discordLogoPainter(), contentDescription = null, modifier = Modifier.size(36.dp))
            }
        } else {
            AsyncImage(
                model = picture,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(68.dp).clip(CircleShape),
            )
        }
        Box(
            Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape).background(Color(0xFF12131D)).padding(4.dp)
                .clip(CircleShape).background(dot),
        )
    }
}

/** The last thing watched, laid out like the activity on a Discord profile. */
@Composable
private fun Preview(entry: WatchProgressEntry?, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(Res.string.discord_desktop_card_preview),
            style = MaterialTheme.typography.labelLarge,
            color = Color.White.copy(alpha = 0.6f),
        )
        if (entry == null) {
            Text(
                text = stringResource(Res.string.discord_desktop_card_preview_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.8f),
            )
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(80.dp)) {
                AsyncImage(
                    model = entry.poster,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(76.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f)),
                )
                // The badge that Discord puts on the poster's corner.
                Image(
                    painter = painterResource(Res.drawable.app_icon_anivio),
                    contentDescription = null,
                    modifier = Modifier.align(Alignment.BottomEnd).size(28.dp).clip(CircleShape).background(Color(0xFF12131D))
                        .padding(3.dp).clip(CircleShape),
                )
            }
            Column(Modifier.widthIn(max = 420.dp).weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val season = entry.seasonNumber
                val episode = entry.episodeNumber
                if (season != null && episode != null) {
                    Text(
                        text = stringResource(
                            Res.string.compose_player_episode_title_format, season, episode, entry.episodeTitle.orEmpty(),
                        ).trimEnd(' ', '•'),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (entry.durationMs > 0L) TimeBar(entry)
            }
        }
    }
}

@Composable
private fun TimeBar(entry: WatchProgressEntry) {
    Row(
        Modifier.padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(entry.progressFraction.coerceIn(0f, 1f)).background(Color.White))
        }
        val left = (entry.durationMs - entry.lastPositionMs).coerceAtLeast(0L) / 1_000L
        val clock = "${left / 60}:${(left % 60).toString().padStart(2, '0')}"
        Text(
            text = stringResource(Res.string.discord_desktop_card_time_left, clock),
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.7f),
        )
    }
}
