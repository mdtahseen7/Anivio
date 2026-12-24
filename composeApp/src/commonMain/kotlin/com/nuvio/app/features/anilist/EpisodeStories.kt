package com.nuvio.app.features.anilist

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.ui.EntryButton
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** New episodes opened one after another, with [index] on screen. */
internal data class EpisodeStory(val episodes: List<AniListNotification>, val index: Int) {
    val current: AniListNotification get() = episodes[index]
    val next: AniListNotification? get() = episodes.getOrNull(index + 1)

    fun forward(): EpisodeStory? = if (next == null) null else copy(index = index + 1)
    fun back(): EpisodeStory = copy(index = (index - 1).coerceAtLeast(0))
}

/** More than this, and the marks at the top would be too thin to read. */
private const val MAX_STORY_EPISODES = 12

/** Opens [tapped] among [episodes], in groups small enough for the marks at the top. */
internal fun episodeStory(episodes: List<AniListNotification>, tapped: AniListNotification): EpisodeStory {
    val index = episodes.indexOfFirst { it.id == tapped.id }.coerceAtLeast(0)
    return EpisodeStory(episodes.chunked(MAX_STORY_EPISODES)[index / MAX_STORY_EPISODES], index % MAX_STORY_EPISODES)
}

/** The whole screen for one new episode. The right side goes on to the next one, the left side back. */
@Composable
internal fun EpisodeStoryOverlay(
    story: EpisodeStory?,
    onMove: (EpisodeStory) -> Unit,
    onClose: () -> Unit,
    onOpenShow: (AniListNotification) -> Unit,
) {
    PlatformBackHandler(enabled = story != null, onBack = onClose)
    // Stays drawn while it fades away.
    var last by remember { mutableStateOf(story) }
    if (story != null && story != last) last = story
    AnimatedVisibility(
        visible = story != null,
        enter = fadeIn(tween(220)) + scaleIn(tween(260), initialScale = 0.94f),
        exit = fadeOut(tween(180)) + scaleOut(tween(200), targetScale = 0.96f),
    ) {
        last?.let { shown -> EpisodeStoryContent(shown, onMove, onClose, onOpenShow) }
    }
}

@Composable
internal fun EpisodeStoryContent(
    story: EpisodeStory,
    onMove: (EpisodeStory) -> Unit,
    onClose: () -> Unit,
    onOpenShow: (AniListNotification) -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AnimatedContent(story.current, transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(260)) }) { episode ->
            AsyncImage(
                model = episode.mediaArtwork ?: episode.mediaCover ?: episode.mediaBanner,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.62f), 0.2f to Color.Transparent,
                    0.48f to Color.Transparent, 0.78f to Color.Black.copy(alpha = 0.78f), 1f to Color.Black.copy(alpha = 0.92f),
                ),
            ),
        )
        Row(Modifier.fillMaxSize()) {
            StorySide(stringResource(Res.string.notifications_story_previous), 0.32f) { onMove(story.back()) }
            StorySide(stringResource(Res.string.notifications_story_next), 0.68f) { story.forward()?.let(onMove) ?: onClose() }
        }
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = 720.dp).fillMaxSize().statusBarsPadding()
                .padding(top = 10.dp, bottom = nuvioSafeBottomPadding(20.dp)),
        ) {
            Row(Modifier.padding(horizontal = OpenPagePadding), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(story.episodes.size) { index ->
                    Box(
                        Modifier.weight(1f).height(3.dp).clip(CircleShape)
                            .background(Color.White.copy(alpha = if (index <= story.index) 1f else 0.35f)),
                    )
                }
            }
            Row(Modifier.padding(start = OpenPagePadding, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    story.current.createdAtEpochSec?.let { timeAgo(it) }.orEmpty(), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium, color = Color.White,
                )
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, stringResource(Res.string.action_close), Modifier.size(28.dp), tint = Color.White)
                }
            }
            Spacer(Modifier.weight(1f))
            Column(Modifier.padding(horizontal = OpenPagePadding)) {
                Text(
                    story.current.mediaTitle.orEmpty(),
                    style = MaterialTheme.typography.headlineLarge.copy(fontSize = 40.sp, lineHeight = 44.sp),
                    fontWeight = FontWeight.Bold, color = Color.White, maxLines = 4, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    story.current.episode?.let { stringResource(Res.string.notifications_episode_out, it) }
                        ?: stringResource(Res.string.notifications_new_episode_out),
                    Modifier.padding(top = 4.dp, bottom = 24.dp),
                    style = MaterialTheme.typography.titleMedium, color = Color.White,
                )
                if (story.current.mediaId != null) {
                    EntryButton(stringResource(Res.string.notifications_open_show), onClick = { onOpenShow(story.current) })
                }
                Text(
                    story.next?.mediaTitle?.let { stringResource(Res.string.notifications_next_story, it) }.orEmpty(),
                    Modifier.fillMaxWidth().padding(top = 16.dp),
                    style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun RowScope.StorySide(label: String, share: Float, onClick: () -> Unit) {
    Box(
        Modifier.weight(share).fillMaxHeight()
            .clickable(interactionSource = null, indication = null, onClickLabel = label, role = Role.Button, onClick = onClick),
    )
}

@Composable
internal fun timeAgo(createdAtEpochSec: Long): String {
    val minutes = ((EpisodeReleaseDatePlatform.nowEpochMs() / 1000L - createdAtEpochSec) / 60).coerceAtLeast(0).toInt()
    return when {
        minutes < 1 -> stringResource(Res.string.notifications_just_now)
        minutes < 60 -> pluralStringResource(Res.plurals.notifications_minutes_ago, minutes, minutes)
        minutes < 24 * 60 -> pluralStringResource(Res.plurals.notifications_hours_ago, minutes / 60, minutes / 60)
        else -> (minutes / (24 * 60)).let { days -> pluralStringResource(Res.plurals.notifications_days_ago, days, days) }
    }
}
