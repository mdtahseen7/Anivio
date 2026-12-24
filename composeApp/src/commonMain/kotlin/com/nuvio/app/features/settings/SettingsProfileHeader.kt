package com.nuvio.app.features.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.features.anilist.timeAgo
import com.nuvio.app.features.profile.ProfileStatsRepository
import com.nuvio.app.features.profiles.ActiveProfileMiniAvatar
import com.nuvio.app.features.profiles.AvatarRepository
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ProfileRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_settings_root_switch_profile_title
import nuvio.composeapp.generated.resources.profile_you
import nuvio.composeapp.generated.resources.settings_profile_synced
import org.jetbrains.compose.resources.stringResource

private const val AVATAR_SIZE = 84
private val RingSize = 100.dp
private val RingWidth = 3.5.dp

/** Whose settings these are. The ring fills up toward the profile's next level, and the name switches profile. */
@Composable
internal fun SettingsProfileHeader(onSwitchProfile: (() -> Unit)?, modifier: Modifier = Modifier) {
    val profile = ProfileRepository.state.collectAsStateWithLifecycle().value.activeProfile
    val avatars by AvatarRepository.avatars.collectAsStateWithLifecycle()
    val stats by ProfileStatsRepository.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { ProfileStatsRepository.start() }
    val white = MaterialTheme.nuvio.colors.textPrimary
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.clip(MaterialTheme.nuvio.shapes.card)
                .then(
                    if (onSwitchProfile == null) {
                        Modifier
                    } else {
                        Modifier.clickable(
                            onClickLabel = stringResource(Res.string.compose_settings_root_switch_profile_title),
                            role = Role.Button,
                            onClick = onSwitchProfile,
                        )
                    },
                )
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(RingSize), contentAlignment = Alignment.Center) {
                val progress = if (stats.isReady) stats.stats.level.progress.coerceIn(0f, 1f) else 0f
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = Stroke(RingWidth.toPx(), cap = StrokeCap.Round)
                    val inset = stroke.width / 2
                    val arcSize = Size(size.width - stroke.width, size.height - stroke.width)
                    drawArc(white.copy(alpha = 0.26f), 0f, 360f, useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = stroke)
                    if (progress > 0f) {
                        drawArc(white, -90f, 360f * progress, useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = stroke)
                    }
                }
                ActiveProfileMiniAvatar(profile = profile, avatars = avatars, selected = false, size = AVATAR_SIZE)
            }
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                // As wide as the arrow, so that the name itself stays in the middle.
                if (onSwitchProfile != null) Spacer(Modifier.width(26.dp))
                Text(
                    profile?.name?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.profile_you),
                    Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.headlineLarge.copy(fontSize = 29.sp, lineHeight = 36.sp),
                    fontWeight = FontWeight.Bold,
                    color = white,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (onSwitchProfile != null) {
                    Icon(SettingsIcons.ChevronDown, null, Modifier.padding(start = 6.dp).size(20.dp), tint = white)
                }
            }
            profileSyncLine(profile)?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun profileSyncLine(profile: NuvioProfile?): String? {
    val auth by AuthRepository.state.collectAsStateWithLifecycle()
    val userId = (auth as? AuthState.Authenticated)?.takeUnless { it.isAnonymous }?.userId
    if (userId == null || profile == null) return null
    val sync = profileSyncState(userId, profile)
    return sync.status?.let { stringResource(it) }
        ?: sync.lastSyncEpochMs?.let { stringResource(Res.string.settings_profile_synced, timeAgo(it / 1000L)) }
}
