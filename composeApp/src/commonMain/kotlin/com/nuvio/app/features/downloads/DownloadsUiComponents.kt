package com.nuvio.app.features.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.OpenPagePill
import com.nuvio.app.core.ui.OpenPageTabs
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DownloadsHeaderButton(icon: ImageVector, label: String, marked: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp)) {
        Box {
            Icon(icon, label, Modifier.size(22.dp), tint = colors.textPrimary)
            if (marked) Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(colors.accent, CircleShape))
        }
    }
}

/** Anime or manga, with how much space the chosen one takes up. */
@Composable
internal fun DownloadsTabs(selectedIndex: Int, size: String?, showManga: Boolean, onSelected: (Int) -> Unit) {
    OpenPageTabs(
        labels = listOfNotNull(
            stringResource(Res.string.downloads_tab_anime),
            stringResource(Res.string.downloads_tab_manga).takeIf { showManga },
        ),
        selectedIndex = selectedIndex,
        trailing = size,
        onSelected = onSelected,
    )
}

/** What acting on a whole tab offers, depending on what its unfinished downloads are doing. */
internal class DownloadBulkActions(val onPause: () -> Unit, val onResume: () -> Unit, val onRetry: () -> Unit)

@Composable
internal fun DownloadsSectionTitle(
    title: String,
    summary: DownloadsStorageSummary? = null,
    actions: DownloadBulkActions? = null,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = OpenPagePadding).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title, Modifier.weight(1f), style = MaterialTheme.nuvioTypeScale.bodyMd, fontWeight = FontWeight.SemiBold,
            color = openPageDetailColor, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (summary != null && actions != null) {
            if (summary.activeCount + summary.queuedCount > 0) {
                OpenPagePill(stringResource(Res.string.downloads_pause_all), actions.onPause)
            }
            if (summary.pausedCount > 0) OpenPagePill(stringResource(Res.string.downloads_resume_all), actions.onResume)
            if (summary.failedCount > 0) OpenPagePill(stringResource(Res.string.downloads_retry_all), actions.onRetry)
        }
    }
}

/** A show or a manga: its cover, what is saved of it, and a way in. */
@Composable
internal fun DownloadedTitleRow(
    title: String,
    detail: String,
    artwork: String?,
    manga: Boolean,
    onClick: () -> Unit,
    isError: Boolean = false,
) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = OpenPagePadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DownloadArtwork(artwork, width = 62.dp, height = 88.dp, manga = manga)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            RowTitle(title, maxLines = 2)
            RowDetail(detail, isError)
        }
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(22.dp), tint = openPageDetailColor)
    }
}

/** The chapters of one manga side by side. A chapter that isn't finished fills up as its pages arrive. */
@Composable
internal fun MangaChapterChips(
    chapters: List<MangaDownloadItem>,
    next: MangaDownloadItem?,
    onOpen: (MangaDownloadItem) -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    val fill = colors.textPrimary.copy(alpha = 0.26f)
    val errorColor = MaterialTheme.colorScheme.error
    val state = rememberLazyListState((chapters.indexOf(next) - 1).coerceAtLeast(0))
    LazyRow(
        state = state,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
        contentPadding = PaddingValues(horizontal = OpenPagePadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(chapters, key = { it.id }) { chapter ->
            val label = stringResource(Res.string.downloads_chapter, chapter.chapterNumber)
            val isNext = chapter.id == next?.id
            Box(
                Modifier.height(40.dp).widthIn(min = 46.dp).clip(RoundedCornerShape(13.dp))
                    .background(if (isNext) colors.textPrimary else openPageFrosted)
                    .drawBehind {
                        if (!chapter.isPlayable) drawRect(fill, size = Size(size.width * chapter.progressFraction, size.height))
                    }
                    .clickable(role = Role.Button) { onOpen(chapter) }
                    .semantics { contentDescription = label }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    chapter.chapterNumber,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        isNext -> colors.background
                        chapter.status == DownloadStatus.Failed -> errorColor
                        chapter.isPlayable -> colors.textPrimary
                        else -> openPageDetailColor
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

/** The top of a show's or a manga's own page. */
@Composable
internal fun DownloadedTitleHeader(
    title: String,
    detail: String,
    artwork: String?,
    manga: Boolean,
    openLabel: String?,
    onOpen: () -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = OpenPagePadding).padding(bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DownloadArtwork(artwork, width = 92.dp, height = 130.dp, manga = manga)
        Column(Modifier.weight(1f)) {
            Text(
                title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold,
                color = colors.textPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            RowDetail(detail)
            if (openLabel != null) {
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.clip(CircleShape).background(colors.textPrimary).clickable(role = Role.Button, onClick = onOpen)
                        .heightIn(min = 42.dp).padding(start = 14.dp, end = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (manga) Icons.AutoMirrored.Rounded.MenuBook else Icons.Rounded.PlayArrow,
                        null, Modifier.size(20.dp), tint = colors.background,
                    )
                    Text(
                        openLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                        color = colors.background, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** One episode, film or chapter. Only what still needs something from the user shows a button of its own. */
@Composable
internal fun DownloadItemRow(
    title: String,
    detail: String?,
    status: DownloadStatus,
    onOpen: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    playable: Boolean,
    /** How far a download is, or null when that isn't known. */
    progress: Float? = null,
    trailing: String? = null,
    artwork: @Composable (() -> Unit)? = null,
) {
    val failed = status == DownloadStatus.Failed
    val unfinished = status != DownloadStatus.Completed && !failed
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = playable, onClick = onOpen)
            .padding(start = OpenPagePadding, end = 8.dp, top = 6.dp, bottom = 6.dp)
            .heightIn(min = 46.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (artwork != null) {
            Box(Modifier.alpha(if (failed) 0.5f else 1f)) { artwork() }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            RowTitle(title, maxLines = if (artwork != null) 2 else 1)
            if (!detail.isNullOrBlank()) RowDetail(detail, isError = failed)
            val moving = status == DownloadStatus.Downloading
            if (unfinished && (moving || progress != null)) DownloadProgress(progress, moving)
        }
        if (trailing != null) {
            Text(trailing, Modifier.padding(start = 12.dp), style = MaterialTheme.nuvioTypeScale.bodySm, color = openPageDetailColor)
        }
        when (status) {
            DownloadStatus.Downloading, DownloadStatus.Queued ->
                RowButton(Icons.Rounded.Pause, stringResource(Res.string.compose_action_pause), onPause)
            DownloadStatus.Paused -> RowButton(Icons.Rounded.PlayArrow, stringResource(Res.string.action_resume), onResume)
            DownloadStatus.Failed -> RowButton(Icons.Rounded.Refresh, stringResource(Res.string.action_retry), onRetry)
            DownloadStatus.Completed -> Unit
        }
        DownloadItemMenu(onDelete)
    }
}

@Composable
private fun DownloadProgress(progress: Float?, moving: Boolean) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val track = Modifier.weight(1f).height(4.dp).clip(CircleShape)
        if (progress == null && moving) {
            LinearProgressIndicator(modifier = track, color = colors.textPrimary, trackColor = openPageFrosted)
        } else {
            LinearProgressIndicator(
                progress = { progress ?: 0f }, modifier = track,
                color = if (moving) colors.textPrimary else openPageDetailColor, trackColor = openPageFrosted, drawStopIndicator = {},
            )
        }
        if (progress != null) {
            Text(
                "${(progress * 100).toInt().coerceIn(0, 100)}%", style = MaterialTheme.nuvioTypeScale.bodySm,
                fontWeight = FontWeight.SemiBold, color = colors.textPrimary,
            )
        }
    }
}

@Composable
private fun RowButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(start = 14.dp).size(40.dp).clip(CircleShape).background(openPageFrosted)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(20.dp), tint = MaterialTheme.nuvio.colors.textPrimary)
    }
}

@Composable
private fun DownloadItemMenu(onDelete: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Rounded.MoreHoriz, stringResource(Res.string.downloads_item_actions), Modifier.size(20.dp), tint = openPageDetailColor)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.action_delete)) },
                leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                onClick = { expanded = false; onDelete() },
            )
        }
    }
}

@Composable
private fun RowTitle(text: String, maxLines: Int) = Text(
    text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
    color = MaterialTheme.nuvio.colors.textPrimary, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
)

@Composable
private fun RowDetail(text: String, isError: Boolean = false) = Text(
    text, style = MaterialTheme.nuvioTypeScale.bodySm,
    color = if (isError) MaterialTheme.colorScheme.error else openPageDetailColor,
    maxLines = if (isError) 4 else 2, overflow = TextOverflow.Ellipsis,
)

@Composable
internal fun DownloadArtwork(url: String?, width: Dp, height: Dp, manga: Boolean = false) {
    Box(
        Modifier.size(width, height).clip(RoundedCornerShape(12.dp)).background(openPageFrosted),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (manga) Icons.AutoMirrored.Rounded.MenuBook else Icons.Rounded.PlayArrow, null, tint = openPageDetailColor)
        if (!url.isNullOrBlank()) {
            AsyncImage(model = url, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
internal fun DownloadEmptyState(title: String, subtitle: String, manga: Boolean = false) {
    val colors = MaterialTheme.nuvio.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            if (manga) Icons.AutoMirrored.Rounded.MenuBook else Icons.Rounded.Download,
            null, Modifier.padding(bottom = 8.dp).size(34.dp), tint = openPageDetailColor,
        )
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, textAlign = TextAlign.Center)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = openPageDetailColor, textAlign = TextAlign.Center)
    }
}
