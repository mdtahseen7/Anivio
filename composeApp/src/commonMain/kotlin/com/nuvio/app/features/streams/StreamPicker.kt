package com.nuvio.app.features.streams

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.OpenPagePadding
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.core.ui.openPageDetailColor
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.core.ui.rememberArtworkBackdrop
import com.nuvio.app.features.profile.components.ClockLight
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** What opens the page: the episode or film the sources are for. */
internal data class StreamPickerHeading(
    val title: String,
    /** The show and episode number, or null for a film. */
    val detail: String?,
    /** The film's own lettering, shown in place of [title]. */
    val logo: String?,
    val resume: String?,
)

/** What the list needs to know about a source, and what can be done with it. */
internal class StreamPickerActions(
    val isEnabled: (StreamItem) -> Boolean,
    val isDownloaded: (StreamItem) -> Boolean,
    val onSelected: (StreamItem) -> Unit,
    val onLongPress: (StreamItem) -> Unit,
    val onDownload: (StreamItem) -> Unit,
)

private sealed interface PickerEntry {
    val band: Int
    val key: String

    data class Heading(override val band: Int = 0) : PickerEntry { override val key = "heading" }
    data class Shared(val shared: SharedStream, override val band: Int = 0) : PickerEntry { override val key = "shared_stream" }
    data class BandTitle(override val band: Int, val height: Int?, val count: Int, val onlyBand: Boolean) : PickerEntry {
        override val key = "band_$height"
    }
    data class Source(override val band: Int, val stream: StreamItem, override val key: String) : PickerEntry
    data class Searching(override val band: Int = 0) : PickerEntry { override val key = "searching" }
    data class Nothing(override val band: Int = 0) : PickerEntry { override val key = "nothing" }
    data class StillSearching(override val band: Int) : PickerEntry { override val key = "still_searching" }
}

private fun pickerEntries(
    bands: List<StreamQualityBand>,
    searching: Boolean,
    withHeading: Boolean,
    shared: SharedStream?,
): List<PickerEntry> = buildList {
    if (withHeading) add(PickerEntry.Heading())
    if (shared != null) add(PickerEntry.Shared(shared))
    if (bands.isEmpty()) {
        add(if (searching) PickerEntry.Searching() else PickerEntry.Nothing())
        return@buildList
    }
    // Two add-ons can return the very same link, and a list can't hold one key twice.
    val seen = mutableMapOf<String, Int>()
    bands.forEachIndexed { index, band ->
        add(PickerEntry.BandTitle(index, band.height, band.streams.size, onlyBand = bands.size == 1))
        band.streams.forEach { stream ->
            val link = stream.url ?: stream.infoHash ?: stream.clientResolve?.infoHash ?: stream.externalUrl ?: stream.streamLabel
            val id = "${stream.addonId}:${stream.originName}:$link:${stream.fileIdx}"
            val copy = seen.getOrElse(id) { 0 }
            seen[id] = copy + 1
            add(PickerEntry.Source(index, stream, "$id:$copy"))
        }
    }
    if (searching) add(PickerEntry.StillSearching(bands.lastIndex))
}

/**
 * The sources of one episode or film, best picture first, straight on its own artwork. Each quality has the
 * artwork as clear as its sources are, so it turns to coarser and coarser squares on the way down.
 */
@Composable
internal fun StreamPickerPage(
    artwork: String?,
    /** Keeps an unwatched episode's picture unreadable. */
    hideArtwork: Boolean,
    heading: StreamPickerHeading,
    uiState: StreamsUiState,
    badges: StreamBadgeSettingsUiState,
    appendInstantService: Boolean,
    shared: SharedStream?,
    actions: StreamPickerActions,
    onFilterSelected: (String?) -> Unit,
    onSetupSources: (() -> Unit)?,
    /** Where the page's floating buttons start, below the status bar. */
    barTop: Dp,
    modifier: Modifier = Modifier,
) {
    val bands = remember(uiState.filteredGroups) { streamQualityBands(uiState.filteredGroups) }
    val searching = uiState.filteredGroups.any { it.isLoading } || (uiState.isAnyLoading && bands.isEmpty())
    val entries = remember(bands, searching, shared) { pickerEntries(bands, searching, withHeading = true, shared) }
    val pictures = remember(bands, searching) { pictureSharpness(bands, searching) }
    val listState = rememberLazyListState()
    val barBottom = barTop + PickerBarHeight

    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.nuvio.colors.background)) {
        val pictureHeight = (maxWidth * 0.8f).coerceAtMost(maxHeight * 0.62f)
        val headingSpace = (maxHeight * 0.2f).coerceIn(barBottom + 16.dp, maxOf(barBottom + 16.dp, 176.dp))
        if (artwork != null) {
            pictures.forEachIndexed { index, sharpness ->
                key(index) { BandPicture(artwork, sharpness, hideArtwork, index, entries, listState, pictureHeight) }
            }
        }
        LazyColumn(
            Modifier.fillMaxSize().fadeUnderBar(listState, barBottom, headingSpace),
            state = listState,
            contentPadding = PaddingValues(bottom = nuvioSafeBottomPadding(56.dp)),
        ) {
            pickerItems(entries, uiState, badges, appendInstantService, actions, onSetupSources) {
                PickerHeading(heading, uiState, onFilterSelected, Modifier.padding(top = headingSpace))
            }
        }
        PickerBarTitle(heading.title, listState, barTop)
    }
}

/** The same list with nothing behind it, for a panel that has its own artwork and heading. */
@Composable
internal fun StreamPickerList(
    uiState: StreamsUiState,
    badges: StreamBadgeSettingsUiState,
    appendInstantService: Boolean,
    shared: SharedStream?,
    actions: StreamPickerActions,
    onSetupSources: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val bands = remember(uiState.filteredGroups) { streamQualityBands(uiState.filteredGroups) }
    val searching = uiState.filteredGroups.any { it.isLoading } || (uiState.isAnyLoading && bands.isEmpty())
    val entries = remember(bands, searching, shared) { pickerEntries(bands, searching, withHeading = false, shared) }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = nuvioSafeBottomPadding(56.dp))) {
        pickerItems(entries, uiState, badges, appendInstantService, actions, onSetupSources) {}
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.pickerItems(
    entries: List<PickerEntry>,
    uiState: StreamsUiState,
    badges: StreamBadgeSettingsUiState,
    appendInstantService: Boolean,
    actions: StreamPickerActions,
    onSetupSources: (() -> Unit)?,
    heading: @Composable () -> Unit,
) {
    itemsIndexed(entries, key = { _, entry -> entry.key }, contentType = { _, entry -> entry::class }) { _, entry ->
        when (entry) {
            is PickerEntry.Heading -> heading()
            is PickerEntry.Shared -> Column {
                Text(
                    entry.shared.label, Modifier.padding(start = OpenPagePadding, end = OpenPagePadding, top = 20.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.titleMedium.onPicture(), color = ClockLight,
                )
                StreamRow(entry.shared.stream, badges, appendInstantService = false, actions, canDownload = false, alwaysOpens = true)
            }
            is PickerEntry.BandTitle -> BandTitle(entry)
            is PickerEntry.Source -> StreamRow(entry.stream, badges, appendInstantService, actions)
            is PickerEntry.Searching -> Searching(uiState, Modifier.fillParentMaxHeight(0.5f))
            is PickerEntry.Nothing -> EmptyStateBlock(
                reason = uiState.emptyStateReason, expectedRelease = uiState.expectedRelease, onSetupSources = onSetupSources,
            )
            is PickerEntry.StillSearching -> FooterLoadingBlock()
        }
    }
}

private val PickerBarHeight = 48.dp

/** Rows fade out behind the floating buttons, but only once the heading has moved up to them. */
private fun Modifier.fadeUnderBar(listState: LazyListState, barBottom: Dp, headingSpace: Dp): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val distance = (headingSpace - barBottom).toPx().coerceAtLeast(1f)
        val hidden = if (listState.firstVisibleItemIndex > 0) 1f else (listState.firstVisibleItemScrollOffset / distance).coerceIn(0f, 1f)
        if (hidden > 0f) {
            val edge = barBottom.toPx()
            drawRect(
                Brush.verticalGradient(
                    listOf(Color.Black.copy(alpha = 1f - hidden), Color.Black),
                    startY = edge - 10.dp.toPx(), endY = edge + 14.dp.toPx(),
                ),
                blendMode = BlendMode.DstIn,
            )
        }
    }

@Composable
private fun PickerBarTitle(title: String, listState: LazyListState, barTop: Dp) {
    val shown by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    AnimatedVisibility(shown, enter = fadeIn(tween(180)), exit = fadeOut(tween(120))) {
        Box(
            Modifier.fillMaxWidth().padding(start = 64.dp, end = 116.dp, top = barTop).height(40.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                color = MaterialTheme.nuvio.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The artwork behind one band. It starts where the band starts, and stays at the top of the screen while the band
 * is scrolled through, until the next band's picture comes up over it.
 */
@Composable
private fun BandPicture(
    artwork: String,
    sharpness: PictureSharpness,
    hidden: Boolean,
    band: Int,
    entries: List<PickerEntry>,
    listState: LazyListState,
    height: Dp,
) {
    val page = MaterialTheme.nuvio.colors.background
    Box(
        Modifier.fillMaxSize().drawWithContent {
            val visible = listState.layoutInfo.visibleItemsInfo
            val first = visible.firstOrNull { entries.getOrNull(it.index)?.band == band } ?: return@drawWithContent
            val startsHere = first.index == 0 || entries[first.index - 1].band != band
            val start = if (startsHere) first.offset.toFloat() else -size.height * 4
            val end = visible.firstOrNull { (entries.getOrNull(it.index)?.band ?: band) > band }?.offset?.toFloat() ?: size.height
            val top = start.coerceAtLeast(0f)
            if (end <= top) return@drawWithContent
            val picture = height.toPx()
            clipRect(top = top, bottom = end) {
                translate(top = top) { this@drawWithContent.drawContent() }
                drawRect(Brush.verticalGradient(listOf(page.copy(alpha = 0f), page), startY = top + picture * 0.5f, endY = top + picture))
                // Text sits on the picture, so it darkens on the way from the band's start to its first source.
                drawRect(
                    if (band == 0) {
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.46f),
                            0.3f to Color.Black.copy(alpha = 0.06f),
                            0.6f to Color.Black.copy(alpha = 0.32f),
                            1f to Color.Black.copy(alpha = 0.68f),
                            startY = start, endY = start + first.size.takeIf { startsHere }.let { it?.toFloat() ?: 1f },
                        )
                    } else {
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.34f), 1f to Color.Black.copy(alpha = 0.66f),
                            startY = start, endY = start + 84.dp.toPx(),
                        )
                    },
                )
            }
        },
    ) {
        Crossfade(sharpness, animationSpec = tween(420), label = "band_picture") { shown ->
            val image = Modifier.fillMaxWidth().height(height)
            if (hidden || shown == PictureSharpness.Fog) FoggedArtwork(artwork, image) else SquaredArtwork(artwork, shown.blocks, image)
        }
    }
}

@Composable
private fun FoggedArtwork(url: String, modifier: Modifier) {
    val image = rememberArtworkBackdrop(url) ?: return
    Image(image, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
}

/** [url] drawn as large squares, [blocks] of them across, or as it is when that is null. */
@Composable
private fun SquaredArtwork(url: String, blocks: Int?, modifier: Modifier) {
    AsyncImage(
        model = if (blocks == null) url else rememberTinyArtwork(url, blocks),
        contentDescription = null,
        modifier = modifier,
        contentScale = ContentScale.Crop,
        filterQuality = if (blocks == null) FilterQuality.Low else FilterQuality.None,
    )
}

private fun TextStyle.onPicture(): TextStyle = copy(shadow = Shadow(Color.Black.copy(alpha = 0.55f), blurRadius = 10f))

@Composable
private fun PickerHeading(
    heading: StreamPickerHeading,
    uiState: StreamsUiState,
    onFilterSelected: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.nuvio.colors
    var logoFailed by remember(heading.logo) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        if (heading.logo != null && !logoFailed) {
            AsyncImage(
                heading.logo, contentDescription = heading.title,
                modifier = Modifier.padding(horizontal = OpenPagePadding).fillMaxWidth(0.7f).height(76.dp),
                alignment = Alignment.BottomStart, contentScale = ContentScale.Fit, onError = { logoFailed = true },
            )
        } else {
            Text(
                heading.title, Modifier.padding(horizontal = OpenPagePadding).semantics { heading() },
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 30.sp, lineHeight = 35.sp).onPicture(),
                fontWeight = FontWeight.Bold, color = colors.textPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
        if (heading.detail != null || heading.resume != null) {
            Row(
                Modifier.fillMaxWidth().padding(start = OpenPagePadding, end = OpenPagePadding, top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val style = MaterialTheme.typography.bodyMedium.onPicture()
                Text(
                    heading.detail.orEmpty(), Modifier.weight(1f), style = style, fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (heading.resume != null) Text(heading.resume, style = style, fontWeight = FontWeight.SemiBold, color = ClockLight, maxLines = 1)
            }
        }
        PickerFilters(uiState, onFilterSelected, Modifier.padding(top = 16.dp))
    }
}

@Composable
private fun PickerFilters(uiState: StreamsUiState, onFilterSelected: (String?) -> Unit, modifier: Modifier = Modifier) {
    val groups = uiState.groups.filter { it.streams.isNotEmpty() || it.isLoading }
    if (groups.isEmpty()) return
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = OpenPagePadding).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PickerFilter(stringResource(Res.string.collections_tab_all), uiState.selectedFilter == null) { onFilterSelected(null) }
        groups.forEach { group ->
            PickerFilter(group.addonName, uiState.selectedFilter == group.addonId) { onFilterSelected(group.addonId) }
        }
    }
}

@Composable
private fun PickerFilter(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.nuvio.colors
    Box(
        Modifier.clip(CircleShape).background(if (selected) colors.textPrimary else openPageFrosted)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = 38.dp).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
            color = if (selected) colors.background else colors.textPrimary, maxLines = 1,
        )
    }
}

@Composable
private fun BandTitle(band: PickerEntry.BandTitle) {
    val colors = MaterialTheme.nuvio.colors
    val count = pluralStringResource(Res.plurals.picker_source_count, band.count, band.count)
    // With no quality given anywhere there is nothing to name, so only the count is left to say.
    val alone = band.onlyBand && band.height == null
    val title = when {
        alone -> count
        band.height == null -> stringResource(Res.string.picker_quality_unknown)
        band.height >= 2160 -> stringResource(Res.string.picker_quality_4k)
        else -> stringResource(Res.string.picker_quality_height, band.height)
    }
    Column(Modifier.fillMaxWidth().padding(start = OpenPagePadding, end = OpenPagePadding, top = 22.dp, bottom = 6.dp)) {
        Row {
            Text(
                title, Modifier.alignByBaseline().semantics { heading() },
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 33.sp, lineHeight = 40.sp).onPicture(),
                fontWeight = FontWeight.Bold, color = colors.textPrimary, maxLines = 1,
            )
            if (!alone) {
                Text(
                    count, Modifier.alignByBaseline().padding(start = 12.dp),
                    style = MaterialTheme.typography.bodyMedium.onPicture(), color = colors.textPrimary.copy(alpha = 0.88f), maxLines = 1,
                )
            }
        }
        if (band.height == null && !alone) {
            Text(
                stringResource(Res.string.picker_quality_unknown_note),
                style = MaterialTheme.typography.bodyMedium.onPicture(), color = colors.textPrimary.copy(alpha = 0.88f),
            )
        }
    }
}

@Composable
private fun StreamRow(
    stream: StreamItem,
    badges: StreamBadgeSettingsUiState,
    appendInstantService: Boolean,
    actions: StreamPickerActions,
    canDownload: Boolean = true,
    /** The host's own stream, which has been opened for everyone already. */
    alwaysOpens: Boolean = false,
) {
    val colors = MaterialTheme.nuvio.colors
    val detail = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp).onPicture()
    val images = stream.badges.filter { it.imageURL.isNotBlank() }
    val size = stream.behaviorHints.videoSize?.takeIf { badges.showFileSizeBadges }
    val origin = stream.originName.takeIf { name ->
        listOfNotNull(stream.streamLabel, stream.streamSubtitle).none { it.contains(name, ignoreCase = true) }
    }
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(
                enabled = alwaysOpens || actions.isEnabled(stream),
                role = Role.Button,
                onClick = { actions.onSelected(stream) },
                onLongClick = if (alwaysOpens) null else ({ actions.onLongPress(stream) }),
            )
            .heightIn(min = 58.dp)
            .padding(start = OpenPagePadding, end = if (canDownload) OpenPagePadding - 10.dp else OpenPagePadding, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (badges.showAddonLogo && !stream.addonLogo.isNullOrBlank()) {
            AsyncImage(
                stream.addonLogo, contentDescription = stream.addonName,
                modifier = Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Fit,
            )
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            if (badges.badgePlacement == StreamBadgePlacement.TOP) BadgeImages(images, Modifier.padding(bottom = 5.dp))
            StreamNameWithInstantService(
                stream = stream,
                appendInstantServiceToDefaultName = appendInstantService,
                nameStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold).onPicture(),
            ) {
                LocalStreamHighlight.current(stream)?.let { label ->
                    Text(label, Modifier.padding(start = 8.dp), style = detail, fontWeight = FontWeight.SemiBold, color = ClockLight, maxLines = 1)
                }
            }
            if (origin != null) {
                Text(origin, style = detail, fontWeight = FontWeight.SemiBold, color = colors.textPrimary.copy(alpha = 0.86f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            stream.streamSubtitle?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = detail, color = colors.textPrimary.copy(alpha = 0.8f))
            }
            if (badges.badgePlacement == StreamBadgePlacement.BOTTOM) BadgeImages(images, Modifier.padding(top = 5.dp))
        }
        if (size != null) {
            Text(
                streamFileSizeLabel(size), Modifier.padding(start = 12.dp),
                style = detail, fontWeight = FontWeight.SemiBold, color = colors.textPrimary.copy(alpha = 0.92f), maxLines = 1,
            )
        }
        if (canDownload) {
            val downloaded = actions.isDownloaded(stream)
            IconButton(onClick = { actions.onDownload(stream) }, modifier = Modifier.padding(start = 2.dp).size(40.dp)) {
                Icon(
                    if (downloaded) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                    contentDescription = stringResource(if (downloaded) Res.string.downloads_section_active else Res.string.streams_download_file),
                    tint = if (downloaded) ClockLight else colors.textPrimary.copy(alpha = 0.86f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun BadgeImages(badges: List<StreamBadge>, modifier: Modifier) {
    if (badges.isEmpty()) return
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        badges.forEach { StreamBadgeImage(it) }
    }
}

@Composable
private fun Searching(uiState: StreamsUiState, modifier: Modifier) {
    val colors = MaterialTheme.nuvio.colors
    val names = uiState.filteredGroups.filter { it.isLoading }.map { it.addonName }.distinct()
    Column(
        modifier.fillMaxWidth().padding(horizontal = OpenPagePadding),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        NuvioLoadingIndicator(color = colors.textPrimary, modifier = Modifier.size(28.dp))
        Text(
            stringResource(Res.string.streams_finding_streams), Modifier.padding(top = 16.dp),
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp).onPicture(),
            fontWeight = FontWeight.Bold, color = colors.textPrimary, textAlign = TextAlign.Center,
        )
        Text(
            stringResource(Res.string.picker_searching_note), Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodyMedium.onPicture(), color = colors.textPrimary.copy(alpha = 0.9f), textAlign = TextAlign.Center,
        )
        if (names.isNotEmpty()) {
            Text(
                names.joinToString(", "), Modifier.padding(top = 10.dp), style = MaterialTheme.nuvioTypeScale.bodySm.onPicture(),
                color = openPageDetailColor, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
