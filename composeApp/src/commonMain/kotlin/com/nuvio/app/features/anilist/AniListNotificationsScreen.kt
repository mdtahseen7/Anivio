package com.nuvio.app.features.anilist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.anilist.AniListBackgroundWork
import com.nuvio.app.core.anilist.AniListMediaSummaryDiskCache
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.OpenPage
import com.nuvio.app.core.ui.OpenPageHeader
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.OpenPagePill
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.features.streams.runCatchingUnlessCancelled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The signed-in AniList account's notification feed: new episodes as a row of stories, and everything
 * else in one list under it. "New" means newer than the last time the feed was cleared rather than a
 * server flag, because AniList's notification union carries no per-item unread marker.
 */
@Composable
fun AniListNotificationsScreen(
    modifier: Modifier = Modifier,
    listState: LazyListState,
    onBack: () -> Unit,
    onPosterClick: ((mediaId: Int, title: String?) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val session by AniListAuthRepository.session.collectAsStateWithLifecycle()
    val feedState by AniListNotificationsRepository.uiState.collectAsStateWithLifecycle()
    val uiState = feedState.forSession(session)

    // Runs again when the account changes while the screen is open.
    LaunchedEffect(session) {
        AniListNotificationsRepository.refresh()
    }
    NotificationsPage(
        uiState = uiState,
        covers = rememberMissingCovers(uiState.items),
        listState = listState,
        onBack = onBack,
        onMarkAllRead = {
            scope.launch {
                AniListNotificationsRepository.markAllRead(nowEpochSec = EpisodeReleaseDatePlatform.nowEpochMs() / 1000L)
            }
        },
        onRetry = { scope.launch { AniListNotificationsRepository.refresh() } },
        onLoadMore = { scope.launch { AniListNotificationsRepository.loadMore() } },
        onOpenShow = { notification ->
            notification.mediaId?.let { onPosterClick?.invoke(it, notification.mediaTitle) }
        },
        modifier = modifier,
    )
}

/** Covers for notifications that name a show without its picture, as comments do. Saved copies come first. */
@Composable
private fun rememberMissingCovers(items: List<AniListNotification>): Map<Int, String> {
    val ids = remember(items) { items.filter { it.mediaCover == null }.mapNotNull { it.mediaId }.toSet() }
    val covers by produceState(emptyMap<Int, String>(), ids) {
        if (ids.isEmpty()) return@produceState
        fun saved() = ids.mapNotNull { id ->
            AniListMediaSummaryDiskCache.peek(id, EpisodeReleaseDatePlatform.nowEpochMs())?.detail?.coverImage
                ?.let { it.large ?: it.extraLarge }?.let { id to it }
        }.toMap()
        value = withContext(Dispatchers.Default) { saved() }
        val missing = ids - value.keys
        if (missing.isNotEmpty()) {
            value = withContext(Dispatchers.Default) {
                runCatchingUnlessCancelled { withContext(AniListBackgroundWork) { AniListMediaSummaries.load(missing) } }
                saved()
            }
        }
    }
    return covers
}

@Composable
internal fun NotificationsPage(
    uiState: AniListNotificationsUiState,
    covers: Map<Int, String>,
    listState: LazyListState,
    onBack: () -> Unit,
    onMarkAllRead: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenShow: (AniListNotification) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.nuvio.colors
    val phase = uiState.phase
    val episodes = remember(uiState.items) { uiState.items.filter { it.type == "AIRING" } }
    val others = remember(uiState.items) { uiState.items.filter { it.type != "AIRING" } }
    var filterIndex by rememberSaveable { mutableStateOf(0) }
    val filter = NotificationFilter.entries[filterIndex]
    var story by remember { mutableStateOf<EpisodeStory?>(null) }

    Box(modifier.fillMaxSize()) {
        OpenPage(
            artwork = episodes.firstOrNull()?.let { it.mediaArtwork ?: it.mediaCover },
            listState = listState,
            header = {
                OpenPageHeader(
                    title = stringResource(Res.string.notifications_title),
                    onBack = onBack,
                    actions = if (uiState.unreadCount > 0) {
                        {
                            IconButton(onClick = onMarkAllRead) {
                                Icon(
                                    Icons.Rounded.DoneAll, stringResource(Res.string.notifications_mark_all_read),
                                    tint = colors.textPrimary,
                                )
                            }
                        }
                    } else null,
                )
            },
        ) {
            if (uiState.items.isEmpty()) {
                item(key = "message") {
                    when (phase) {
                        AniListFeedPhase.LOADING -> Box(Modifier.fillMaxWidth().height(240.dp), Alignment.Center) { NuvioLoadingIndicator() }
                        AniListFeedPhase.NOT_CONNECTED -> PageMessage(stringResource(Res.string.notifications_connect))
                        AniListFeedPhase.FAILED -> PageMessage(uiState.error.orEmpty(), onRetry)
                        else -> PageMessage(stringResource(Res.string.notifications_none))
                    }
                }
                return@OpenPage
            }
            uiState.error?.let { error -> item(key = "refresh-error") { PageMessage(error, onRetry, compact = true) } }
            if (episodes.isNotEmpty()) {
                item(key = "episodes") {
                    SectionTitle(stringResource(Res.string.notifications_new_episodes))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = OpenPagePadding - 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(episodes, key = { it.id }) { episode ->
                            EpisodeCircle(episode, isNew = uiState.isNew(episode)) {
                                val together = episodes.filter { uiState.isNew(it) == uiState.isNew(episode) }
                                story = episodeStory(together, episode)
                            }
                        }
                    }
                }
            }
            item(key = "others") {
                SectionTitle(
                    stringResource(Res.string.notifications_everything_else),
                    Modifier.padding(top = if (episodes.isEmpty()) 0.dp else 22.dp),
                )
                FilterRow(filterIndex) { filterIndex = it }
            }
            val rows = others.filter { filter.accepts(it.type) }
            if (rows.isEmpty()) {
                item(key = "empty-filter") { PageMessage(stringResource(Res.string.notifications_none_here), compact = true) }
            } else {
                items(rows, key = { "${it.source}:${it.id}" }) { notification ->
                    NotificationRow(
                        notification = notification,
                        cover = notification.mediaCover ?: notification.mediaId?.let(covers::get),
                        isNew = uiState.isNew(notification),
                        onClick = if (notification.mediaId != null) ({ onOpenShow(notification) }) else null,
                    )
                }
            }
            if (!uiState.hasReachedEnd) {
                uiState.loadMoreError?.let { error -> item(key = "load-more-error") { PageMessage(error, compact = true) } }
                item(key = "load-more") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), Alignment.Center) {
                        if (uiState.isLoadingMore) NuvioLoadingIndicator()
                        else OpenPagePill(stringResource(Res.string.notifications_load_more), onLoadMore)
                    }
                }
            }
        }
        EpisodeStoryOverlay(
            story = story,
            onMove = { story = it },
            onClose = { story = null },
            onOpenShow = {
                story = null
                onOpenShow(it)
            },
        )
    }
}

private val StoryRed = Color(0xFFE8412C)

@Composable
private fun EpisodeCircle(episode: AniListNotification, isNew: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    val newLabel = stringResource(Res.string.notifications_unseen)
    Column(
        Modifier.width(96.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { if (isNew) stateDescription = newLabel }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(84.dp)
                .border(2.5.dp, if (isNew) StoryRed else colors.textPrimary.copy(alpha = 0.3f), CircleShape)
                .padding(5.dp),
        ) {
            AsyncImage(
                model = episode.mediaArtwork ?: episode.mediaCover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize().clip(CircleShape).background(openPageFrosted).alpha(if (isNew) 1f else 0.6f),
            )
        }
        Text(
            episode.mediaTitle.orEmpty(), Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp),
            style = MaterialTheme.nuvioTypeScale.labelSm, color = colors.textPrimary.copy(alpha = if (isNew) 1f else 0.72f),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (episode.episode != null) {
            Text(
                stringResource(Res.string.notifications_episode_short, episode.episode),
                style = MaterialTheme.nuvioTypeScale.labelSm, fontWeight = FontWeight.Normal, color = openPageDetailColor, maxLines = 1,
            )
        }
    }
}

@Composable
private fun NotificationRow(notification: AniListNotification, cover: String?, isNew: Boolean, onClick: (() -> Unit)?) {
    val colors = MaterialTheme.nuvio.colors
    val newLabel = stringResource(Res.string.notifications_unseen)
    val name = notification.userName ?: notification.mediaTitle ?: "AniList"
    // Comments come without a time of their own.
    val time = notification.createdAtEpochSec?.takeIf { notification.source != NotificationSource.DANTOTSU }?.let(::relativeTime)
    val what = describe(notification).replaceFirstChar { it.uppercase() }
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { if (isNew) stateDescription = newLabel }
            .padding(horizontal = OpenPagePadding, vertical = 9.dp).alpha(if (isNew) 1f else 0.7f),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val avatar = notification.userAvatar ?: cover.takeIf { notification.userName == null }
        Box(Modifier.size(46.dp).clip(CircleShape).background(openPageFrosted), contentAlignment = Alignment.Center) {
            if (avatar != null) {
                AsyncImage(avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Text(
                    name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, color = colors.textPrimary,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (time != null) stringResource(Res.string.notifications_with_time, what, time) else what,
                style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        if (cover != null && avatar != cover) {
            AsyncImage(
                cover, null, Modifier.size(36.dp, 48.dp).clip(RoundedCornerShape(8.dp)).background(openPageFrosted),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.padding(horizontal = OpenPagePadding).padding(bottom = 10.dp),
        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.nuvio.colors.textPrimary,
    )
}

@Composable
private fun FilterRow(selectedIndex: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup()
            .padding(start = OpenPagePadding, end = OpenPagePadding, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        NotificationFilter.entries.forEachIndexed { index, filter ->
            val selected = index == selectedIndex
            Box(
                Modifier.clip(CircleShape).background(if (selected) colors.textPrimary else openPageFrosted)
                    .selectable(selected = selected, role = Role.Tab) { onSelect(index) }
                    .heightIn(min = 36.dp).padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(filter.label), style = MaterialTheme.nuvioTypeScale.bodySm, fontWeight = FontWeight.SemiBold,
                    color = if (selected) colors.background else colors.textPrimary, maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PageMessage(text: String, onRetry: (() -> Unit)? = null, compact: Boolean = false) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = if (compact) 18.dp else 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = openPageDetailColor, textAlign = TextAlign.Center)
        if (onRetry != null) OpenPagePill(stringResource(Res.string.action_retry), onRetry)
    }
}

/** What the list under the stories can be narrowed to. */
internal enum class NotificationFilter(val label: StringResource) {
    ALL(Res.string.notifications_all),
    COMMENTS(Res.string.notifications_comments),
    ACTIVITY(Res.string.notifications_activity),
    FORUM(Res.string.notifications_forum),
    UPDATES(Res.string.notifications_updates);

    fun accepts(type: String): Boolean = this == ALL || this == of(type)

    companion object {
        fun of(type: String): NotificationFilter = when (type) {
            "DANTOTSU_COMMENT_REPLY", "DANTOTSU_COMMENT_LIKE", "DANTOTSU_COMMENT_WARNING" -> COMMENTS
            "THREAD_COMMENT_MENTION", "THREAD_COMMENT_REPLY", "THREAD_COMMENT_SUBSCRIBED",
            "THREAD_COMMENT_LIKE", "THREAD_LIKE" -> FORUM
            "MEDIA_DELETION", "MEDIA_DATA_CHANGE", "MEDIA_MERGE" -> UPDATES
            // FOLLOWING and every ACTIVITY_* (plus anything unrecognised) is social activity.
            else -> ACTIVITY
        }
    }
}

private fun describe(notification: AniListNotification): String = when (notification.type) {
    "DANTOTSU_COMMENT_REPLY" -> "replied to your comment"
    "DANTOTSU_COMMENT_LIKE" -> "liked your comment"
    "DANTOTSU_COMMENT_WARNING" -> notification.message ?: "your comment received a warning"
    "FOLLOWING" -> "followed you"
    "ACTIVITY_MESSAGE" -> notification.message ?: "sent you a message"
    "ACTIVITY_MENTION" -> "mentioned you in an activity"
    "ACTIVITY_REPLY" -> "replied to your activity"
    "ACTIVITY_REPLY_SUBSCRIBED" -> "replied to an activity you follow"
    "ACTIVITY_LIKE" -> "liked your activity"
    "ACTIVITY_REPLY_LIKE" -> "liked your reply"
    "THREAD_COMMENT_MENTION" -> "mentioned you in ${notification.context ?: "a thread"}"
    "THREAD_COMMENT_REPLY" -> "replied to you in a thread"
    "THREAD_COMMENT_SUBSCRIBED" -> "commented in a thread you follow"
    "THREAD_COMMENT_LIKE" -> "liked your comment in a thread"
    "THREAD_LIKE" -> "liked your thread"
    "MEDIA_DELETION" -> notification.message?.let { "$it was removed from AniList" } ?: "a title was removed from AniList"
    "MEDIA_DATA_CHANGE" -> notification.message?.let { "entry changed: $it" } ?: "its AniList entry changed"
    "MEDIA_MERGE" -> notification.message?.let { "merged with $it" } ?: "its AniList entry was merged"
    else -> notification.context ?: notification.message ?: "new activity"
}

private fun relativeTime(createdAtEpochSec: Long): String {
    val nowSec = EpisodeReleaseDatePlatform.nowEpochMs() / 1000L
    val deltaSec = (nowSec - createdAtEpochSec).coerceAtLeast(0)
    return when {
        deltaSec < 60 -> "now"
        deltaSec < 3600 -> "${deltaSec / 60}m"
        deltaSec < 86_400 -> "${deltaSec / 3600}h"
        deltaSec < 604_800 -> "${deltaSec / 86_400}d"
        deltaSec < 2_592_000 -> "${deltaSec / 604_800}w"
        else -> "${deltaSec / 2_592_000}mo"
    }
}
