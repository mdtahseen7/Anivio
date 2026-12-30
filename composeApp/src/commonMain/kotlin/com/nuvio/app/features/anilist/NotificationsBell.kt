package com.nuvio.app.features.anilist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notifications_title
import org.jetbrains.compose.resources.stringResource

/** True while the connected AniList account has something new. Always false without one. */
@Composable
internal fun rememberHasUnreadNotifications(): Boolean {
    val unread by remember {
        val aniList = AniListListRepository.uiState.map { (it.snapshot.unreadNotificationCount ?: 0) > 0 }
        val comments = combine(AniListNotificationsRepository.uiState, ProfileRepository.state) { feed, profiles ->
            feed.profileId == (profiles.activeProfile?.profileIndex ?: 1) &&
                feed.items.any { it.source == NotificationSource.DANTOTSU && feed.isNew(it) }
        }
        combine(AniListAuthRepository.isAuthenticated, aniList, comments) { connected, fromAniList, fromComments ->
            connected && (fromAniList || fromComments)
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    return unread
}

/** The bell, with a dot while something is new. */
@Composable
internal fun NotificationsBellIcon(tint: Color = Color.White) {
    val unread = rememberHasUnreadNotifications()
    Box(contentAlignment = Alignment.Center) {
        Icon(
            imageVector = Icons.Rounded.Notifications,
            contentDescription = stringResource(Res.string.notifications_title),
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
        if (unread) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 1.dp, end = 1.dp)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.nuvio.colors.accent),
            )
        }
    }
}
