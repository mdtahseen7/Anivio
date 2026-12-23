package com.nuvio.app.features.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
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
import com.nuvio.app.core.ui.ArtworkBackdrop
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.rememberArtworkBackdrop
import com.nuvio.app.core.ui.textVeilFor
import com.nuvio.app.navigation.LocalNativeNavigationBarHidden
import com.nuvio.app.navigation.LocalUseNativeNavigation
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val PagePadding = 20.dp
private val PageMaxWidth = 720.dp

/** The frosted grey of every control on this page. It takes on the artwork behind it. */
private val frosted: Color
    @Composable get() = MaterialTheme.nuvio.colors.textPrimary.copy(alpha = 0.13f)

private val pageDetailColor: Color
    @Composable get() = MaterialTheme.nuvio.colors.textPrimary.copy(alpha = 0.72f)

/** A page with its rows straight on the blurred artwork, under a header that stays in place. */
@Composable
internal fun DownloadsPage(
    artwork: String?,
    listState: LazyListState,
    header: @Composable ColumnScope.() -> Unit,
    content: LazyListScope.() -> Unit,
) {
    val backdrop = rememberArtworkBackdrop(artwork)
    val veil = remember(backdrop) { backdrop?.let(::textVeilFor) ?: 0f }
    Box(Modifier.fillMaxSize()) {
        ArtworkBackdrop(image = backdrop, veil = { veil })
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = PageMaxWidth).fillMaxSize()) {
            header()
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().fadeUnderHeader(listState),
                contentPadding = PaddingValues(top = 12.dp, bottom = nuvioSafeBottomPadding(24.dp)),
                content = content,
            )
        }
    }
}

/** Rows fade out below the header instead of being cut off by a line. */
private fun Modifier.fadeUnderHeader(listState: LazyListState): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        if (listState.canScrollBackward) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = 24.dp.toPx()),
                blendMode = BlendMode.DstIn,
            )
        }
    }

@Composable
internal fun DownloadsHeader(
    title: String,
    onBack: () -> Unit,
    /** True on a page the system's own navigation bar knows nothing about, so it can't offer a way back. */
    alwaysShowBack: Boolean = false,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = MaterialTheme.nuvio.colors
    val nativeHeader = LocalUseNativeNavigation.current && !LocalNativeNavigationBarHidden.current
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(if (nativeHeader) Modifier else Modifier.statusBarsPadding())
            .padding(start = 8.dp, end = PagePadding, top = 8.dp, bottom = 8.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!nativeHeader || alwaysShowBack) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.action_back), tint = colors.textPrimary)
            }
        }
        Text(
            if (nativeHeader) "" else title,
            modifier = Modifier.weight(1f).padding(start = 4.dp),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (actions != null) {
            Row(Modifier.clip(CircleShape).background(frosted).padding(horizontal = 4.dp), content = actions)
        }
    }
}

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
internal fun DownloadsTabs(selectedIndex: Int, size: String?, onSelected: (Int) -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = PagePadding).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(Res.string.downloads_tab_anime, Res.string.downloads_tab_manga).forEachIndexed { index, label ->
            val selected = selectedIndex == index
            Box(
                Modifier.clip(CircleShape)
                    .background(if (selected) colors.textPrimary else frosted)
                    .selectable(selected = selected, role = Role.Tab) { onSelected(index) }
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) colors.background else colors.textPrimary,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (size != null) Text(size, style = MaterialTheme.nuvioTypeScale.bodySm, color = pageDetailColor)
    }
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
        Modifier.fillMaxWidth().padding(horizontal = PagePadding).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title, Modifier.weight(1f), style = MaterialTheme.nuvioTypeScale.bodyMd, fontWeight = FontWeight.SemiBold,
            color = pageDetailColor, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (summary != null && actions != null) {
            if (summary.activeCount + summary.queuedCount > 0) {
                DownloadsPill(stringResource(Res.string.downloads_pause_all), actions.onPause)
            }
            if (summary.pausedCount > 0) DownloadsPill(stringResource(Res.string.downloads_resume_all), actions.onResume)
            if (summary.failedCount > 0) DownloadsPill(stringResource(Res.string.downloads_retry_all), actions.onRetry)
        }
    }
}

@Composable
internal fun DownloadsPill(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier.clip(CircleShape).background(frosted).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 36.dp).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = MaterialTheme.nuvioTypeScale.bodySm, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.nuvio.colors.textPrimary, maxLines = 1,
        )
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
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = PagePadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DownloadArtwork(artwork, width = 62.dp, height = 88.dp, manga = manga)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            RowTitle(title, maxLines = 2)
            RowDetail(detail, isError)
        }
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(22.dp), tint = pageDetailColor)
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
        contentPadding = PaddingValues(horizontal = PagePadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(chapters, key = { it.id }) { chapter ->
            val label = stringResource(Res.string.downloads_chapter, chapter.chapterNumber)
            val isNext = chapter.id == next?.id
            Box(
                Modifier.height(40.dp).widthIn(min = 46.dp).clip(RoundedCornerShape(13.dp))
                    .background(if (isNext) colors.textPrimary else frosted)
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
                        else -> pageDetailColor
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
        Modifier.fillMaxWidth().padding(horizontal = PagePadding).padding(bottom = 20.dp),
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
            .padding(start = PagePadding, end = 8.dp, top = 6.dp, bottom = 6.dp)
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
            Text(trailing, Modifier.padding(start = 12.dp), style = MaterialTheme.nuvioTypeScale.bodySm, color = pageDetailColor)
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
            LinearProgressIndicator(modifier = track, color = colors.textPrimary, trackColor = frosted)
        } else {
            LinearProgressIndicator(
                progress = { progress ?: 0f }, modifier = track,
                color = if (moving) colors.textPrimary else pageDetailColor, trackColor = frosted, drawStopIndicator = {},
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
        Modifier.padding(start = 14.dp).size(40.dp).clip(CircleShape).background(frosted)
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
            Icon(Icons.Rounded.MoreHoriz, stringResource(Res.string.downloads_item_actions), Modifier.size(20.dp), tint = pageDetailColor)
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
    color = if (isError) MaterialTheme.colorScheme.error else pageDetailColor,
    maxLines = if (isError) 4 else 2, overflow = TextOverflow.Ellipsis,
)

@Composable
internal fun DownloadArtwork(url: String?, width: Dp, height: Dp, manga: Boolean = false) {
    Box(
        Modifier.size(width, height).clip(RoundedCornerShape(12.dp)).background(frosted),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (manga) Icons.AutoMirrored.Rounded.MenuBook else Icons.Rounded.PlayArrow, null, tint = pageDetailColor)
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
            null, Modifier.padding(bottom = 8.dp).size(34.dp), tint = pageDetailColor,
        )
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, textAlign = TextAlign.Center)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = pageDetailColor, textAlign = TextAlign.Center)
    }
}
