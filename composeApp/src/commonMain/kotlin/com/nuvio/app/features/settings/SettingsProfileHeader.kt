package com.nuvio.app.features.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.sync.SyncManager
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.features.anilist.timeAgo
import com.nuvio.app.features.profile.ProfileStatsRepository
import com.nuvio.app.features.profiles.ActiveProfileMiniAvatar
import com.nuvio.app.features.profiles.AvatarRepository
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.ProfileRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_settings_root_switch_profile_title
import nuvio.composeapp.generated.resources.party_title
import nuvio.composeapp.generated.resources.profile_you
import nuvio.composeapp.generated.resources.settings_account_sync_in_progress
import nuvio.composeapp.generated.resources.settings_account_sync_incomplete
import nuvio.composeapp.generated.resources.settings_account_sync_waiting_for_connection
import nuvio.composeapp.generated.resources.settings_action_search
import nuvio.composeapp.generated.resources.settings_profile_synced
import org.jetbrains.compose.resources.stringResource

private const val AVATAR_SIZE = 84
private val RingSize = 100.dp
private val RingWidth = 3.5.dp

/** What sits at the end of the main page's header: a Watch party and the search field. */
@Composable
internal fun SettingsTopActions(onWatchPartyClick: (() -> Unit)?, onSearchClick: () -> Unit) {
    val white = MaterialTheme.nuvio.colors.textPrimary
    Row(Modifier.clip(CircleShape).background(openPageFrosted).padding(horizontal = 4.dp)) {
        if (onWatchPartyClick != null) {
            IconButton(onClick = onWatchPartyClick) {
                Icon(PartyIcon, contentDescription = stringResource(Res.string.party_title), tint = white)
            }
        }
        IconButton(onClick = onSearchClick) {
            Icon(SearchIcon, contentDescription = stringResource(Res.string.settings_action_search), tint = white)
        }
    }
}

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
                    Icon(ChevronDownIcon, null, Modifier.padding(start = 6.dp).size(20.dp), tint = white)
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
    val syncingProfileId by SyncManager.syncingProfileId.collectAsStateWithLifecycle()
    val syncReports by SyncManager.profileSyncReports.collectAsStateWithLifecycle()
    val network by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()
    val syncKey = SyncManager.profileSyncKey(userId, profile)
    val report = syncReports[syncKey]
    val stored = remember(syncKey) { SyncManager.lastProfileSyncEpochMs(userId, profile) }
    return when {
        syncingProfileId == profile.profileIndex -> stringResource(Res.string.settings_account_sync_in_progress)
        network.isOfflineLike -> stringResource(Res.string.settings_account_sync_waiting_for_connection)
        report?.lastAttemptIncomplete == true -> stringResource(Res.string.settings_account_sync_incomplete)
        else -> (report?.lastSuccessfulSyncEpochMs ?: stored)
            ?.let { stringResource(Res.string.settings_profile_synced, timeAgo(it / 1000L)) }
    }
}

private val PartyIcon by lineIcon(
    "M5.8 8.6A3.2 3.2 0 1 1 12.2 8.6A3.2 3.2 0 1 1 5.8 8.6Z",
    "M3.4 19A5.6 5.6 0 0 1 14.6 19M15.6 5.8A3.1 3.1 0 0 1 15.6 11.6M17.4 14.2A5.6 5.6 0 0 1 20.8 19",
)
private val SearchIcon by lineIcon("M4.6 11A6.4 6.4 0 1 1 17.4 11A6.4 6.4 0 1 1 4.6 11Z", "M15.8 15.8L20 20")
private val ChevronDownIcon by lineIcon("M6.4 9.4L12 15L17.6 9.4")

private fun lineIcon(vararg paths: String): Lazy<ImageVector> = lazy {
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        paths.forEach { path ->
            addPath(
                pathData = addPathNodes(path),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()
}
