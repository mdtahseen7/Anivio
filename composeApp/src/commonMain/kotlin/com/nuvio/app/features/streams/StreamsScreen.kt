package com.nuvio.app.features.streams

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.ui.NuvioAsyncImage as AsyncImage
import com.nuvio.app.core.ui.NuvioBackButton
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioBottomSheetDivider
import com.nuvio.app.core.ui.NuvioDesktopVerticalScrollbar
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.desktopPageHorizontalPaddingForWidth
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.shimmer
import com.nuvio.app.core.ui.withDuplicateSafeLazyKeys
import com.nuvio.app.features.anime.animeEpisodeSeasonForDisplay
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DirectDebridPlayableResult
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.debrid.toastMessage
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaScreenBackgroundMode
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.details.NotOutYet
import com.nuvio.app.features.details.seasonForDisplay
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.profile.components.ClockLight
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watched.watchedItemKeys
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.isDesktop
import com.nuvio.app.navigation.LocalUseNativeNavigation
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource


// ---------------------------------------------------------------------------
// Streams Screen
// ---------------------------------------------------------------------------

@Composable
fun StreamsScreen(
    type: String,
    videoId: String,
    parentMetaId: String,
    parentMetaType: String,
    title: String,
    logo: String? = null,
    poster: String? = null,
    background: String? = null,
    seasonNumber: Int? = null,
    episodeNumber: Int? = null,
    episodeTitle: String? = null,
    episodeThumbnail: String? = null,
    resumePositionMs: Long? = null,
    resumeProgressFraction: Float? = null,
    manualSelection: Boolean = false,
    startFromBeginning: Boolean = false,
    notOutYet: NotOutYet? = null,
    onStreamSelected: (stream: StreamItem, resumePositionMs: Long?, resumeProgressFraction: Float?) -> Unit = { _, _, _ -> },
    onStreamActionOpen: (
        stream: StreamItem,
        openExternally: Boolean,
        resumePositionMs: Long?,
        resumeProgressFraction: Float?,
    ) -> Unit = { _, _, _, _ -> },
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onSetupSources: (() -> Unit)? = null,
    /** The loading page is over this one, so nothing here is drawn. */
    showLoadingScreen: Boolean = false,
) {
    val useNativeNavigation = LocalUseNativeNavigation.current
    val searchState by StreamsRepository.uiState.collectAsStateWithLifecycle()
    val uiState = if (notOutYet == null) {
        searchState
    } else {
        StreamsUiState(
            emptyStateReason = StreamsEmptyStateReason.NotOutYet,
            expectedRelease = notOutYet.expected,
        )
    }
    val playerSettings by remember {
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val debridSettings by remember {
        DebridSettingsRepository.ensureLoaded()
        DebridSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchProgressUiState by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    val metaScreenSettings by remember {
        MetaScreenSettingsRepository.ensureLoaded()
        MetaScreenSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    remember {
        if (AppFeaturePolicy.downloadsEnabled) DownloadsRepository.ensureLoaded()
    }
    val dominantColorEnabled = isDesktop &&
        metaScreenSettings.backgroundMode == MetaScreenBackgroundMode.DominantColor
    val isEpisode = seasonNumber != null && episodeNumber != null
    val displaySeason = remember(parentMetaType, parentMetaId, title, seasonNumber) {
        MetaDetailsRepository.peek(parentMetaType, parentMetaId)?.seasonForDisplay(seasonNumber)
            ?: animeEpisodeSeasonForDisplay(parentMetaId, title, seasonNumber)
    }
    val clipboardManager = LocalClipboardManager.current
    val streamLinkCopiedText = stringResource(Res.string.streams_link_copied)
    val noDirectStreamLinkText = stringResource(Res.string.streams_no_direct_link)
    var streamActionsTarget by remember(videoId) { mutableStateOf<StreamActionsTarget?>(null) }
    val downloadScope = rememberCoroutineScope()
    val downloadsUiState by remember {
        DownloadsRepository.refreshMissingFiles()
        DownloadsRepository.uiState
    }.collectAsStateWithLifecycle()
    val downloadedVideoIds = remember(downloadsUiState) {
        downloadsUiState.availableItems.mapNotNullTo(mutableSetOf()) { item ->
            item.videoId.takeIf { it.isNotBlank() }
        }
    }

    fun subtitleBaseFileName(): String = buildString {
        append(parentMetaId.filter { it.isLetterOrDigit() }.take(40))
        seasonNumber?.let { append("_s").append(it) }
        episodeNumber?.let { append("_e").append(it) }
    }

    fun handleDownloadStream(stream: StreamItem) {
        val baseFileName = subtitleBaseFileName()
        if (DirectDebridPlaybackResolver.shouldResolveToPlayableStream(stream)) {
            downloadScope.launch {
                val resolved = DirectDebridPlaybackResolver.resolveToPlayableStream(
                    stream = stream,
                    season = seasonNumber,
                    episode = episodeNumber,
                )
                when (resolved) {
                    is DirectDebridPlayableResult.Success -> {
                        // Hand off to the repository's long-lived scope so subtitle saving + enqueue
                        // survive this screen leaving composition.
                        DownloadsRepository.enqueueFromStreamWithSubtitles(
                            contentType = type,
                            videoId = videoId,
                            parentMetaId = parentMetaId,
                            parentMetaType = parentMetaType,
                            title = title,
                            logo = logo,
                            poster = poster,
                            background = background,
                            seasonNumber = seasonNumber,
                            episodeNumber = episodeNumber,
                            episodeTitle = episodeTitle,
                            episodeThumbnail = episodeThumbnail,
                            stream = resolved.stream,
                            streamCarriedSubtitles = resolved.stream.externalSubtitles,
                            subtitleBaseFileName = baseFileName,
                            onResult = { NuvioToastController.show(it.toastMessage()) },
                        )
                    }
                    else -> {
                        val message = resolved.toastMessage()
                        if (message != null) {
                            NuvioToastController.show(message)
                        }
                    }
                }
            }
        } else {
            DownloadsRepository.enqueueFromStreamWithSubtitles(
                contentType = type,
                videoId = videoId,
                parentMetaId = parentMetaId,
                parentMetaType = parentMetaType,
                title = title,
                logo = logo,
                poster = poster,
                background = background,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                episodeTitle = episodeTitle,
                episodeThumbnail = episodeThumbnail,
                stream = stream,
                streamCarriedSubtitles = stream.externalSubtitles,
                subtitleBaseFileName = baseFileName,
                onResult = { NuvioToastController.show(it.toastMessage()) },
            )
        }
    }

    var preferredFilterApplied by remember(videoId) { mutableStateOf(false) }
    var autoPlayOverlayLogoLoadError by remember(logo) { mutableStateOf(false) }
    val autoPlayOverlayLogoUrl = logo?.takeIf { it.isNotBlank() }
    val episodeProgress = watchProgressUiState.progressForVideo(
        videoId = videoId,
        parentMetaId = parentMetaId,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
    )
    val storedProgress = if (startFromBeginning) {
        null
    } else {
        episodeProgress
    }
    val resumeState = resolveStreamResumeState(
        progress = episodeProgress,
        initialPositionMs = resumePositionMs,
        initialProgressFraction = resumeProgressFraction,
        startFromBeginning = startFromBeginning,
    )
    val effectiveResumePositionMs = resumeState.positionMs
    val effectiveResumeProgressFraction = resumeState.progressFraction

    LaunchedEffect(type, videoId, seasonNumber, episodeNumber, manualSelection, notOutYet) {
        if (notOutYet != null) {
            StreamsRepository.clear()
            return@LaunchedEffect
        }
        StreamsRepository.load(
            type = type,
            videoId = videoId,
            parentMetaId = parentMetaId,
            season = seasonNumber,
            episode = episodeNumber,
            manualSelection = manualSelection,
        )
    }

    LaunchedEffect(uiState.groups, storedProgress?.providerAddonId, preferredFilterApplied) {
        if (preferredFilterApplied) return@LaunchedEffect
        val preferredAddonId = storedProgress?.providerAddonId ?: return@LaunchedEffect
        if (uiState.groups.any { it.addonId == preferredAddonId }) {
            StreamsRepository.selectFilter(preferredAddonId)
            preferredFilterApplied = true
        }
    }

    val heroArtwork = if (isEpisode) {
        episodeThumbnail ?: background ?: poster
    } else {
        background ?: poster
    }
    val isEpisodeWatched = episodeProgress?.isEffectivelyCompleted == true || watchedItemKeys(
        type = parentMetaType,
        id = parentMetaId,
        season = seasonNumber,
        episode = episodeNumber,
    ).any(watchedUiState.watchedKeys::contains)
    val blurEpisodeThumbnail = metaScreenSettings.blurUnwatchedEpisodes &&
        isEpisode &&
        !isEpisodeWatched &&
        !episodeThumbnail.isNullOrBlank()
    val reloadStreams: () -> Unit = reload@{
        if (notOutYet != null) return@reload
        StreamsRepository.reload(
            type = type,
            videoId = videoId,
            parentMetaId = parentMetaId,
            season = seasonNumber,
            episode = episodeNumber,
            manualSelection = manualSelection,
        )
    }

    val badgeSettings by remember {
        StreamBadgeSettingsRepository.ensureLoaded()
        StreamBadgeSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val torrentNotSupportedText = stringResource(Res.string.streams_torrent_not_supported)
    val debridEnabled = debridSettings.canResolvePlayableLinks
    fun isUnsupportedTorrent(stream: StreamItem): Boolean =
        stream.needsLocalDebridResolve && !AppFeaturePolicy.p2pEnabled && !(debridEnabled && stream.isAddonDebridCandidate)
    val sharedStream = LocalSharedStream.current
    val actions = StreamPickerActions(
        isEnabled = { it.isSelectableForPlayback(debridEnabled) || isUnsupportedTorrent(it) },
        isDownloaded = { it.url in downloadedVideoIds || it.playableDirectUrl in downloadedVideoIds },
        onSelected = { stream ->
            if (stream === sharedStream?.stream || stream.isSelectableForPlayback(debridEnabled)) {
                onStreamSelected(stream, effectiveResumePositionMs, effectiveResumeProgressFraction)
            } else if (isUnsupportedTorrent(stream)) {
                NuvioToastController.show(torrentNotSupportedText)
            }
        },
        onLongPress = { stream ->
            if (stream.playableDirectUrl != null || stream.shouldOpenExternally || stream.isAddonDebridCandidate) {
                streamActionsTarget = StreamActionsTarget(stream = stream)
            }
        },
        onSecondaryClick = { stream, position ->
            if (stream.playableDirectUrl != null || stream.shouldOpenExternally || stream.isAddonDebridCandidate) {
                streamActionsTarget = StreamActionsTarget(stream = stream, anchorInRoot = position)
            }
        },
        onDownload = { stream ->
            if (stream.playableDirectUrl != null || stream.isAddonDebridCandidate) {
                handleDownloadStream(stream)
            } else {
                NuvioToastController.show(noDirectStreamLinkText)
            }
        },
    )
    if (showLoadingScreen) return

    val appendInstantService = debridEnabled && !debridSettings.hasCustomStreamFormatting

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val isTabletLayout = maxWidth >= 768.dp

        if (isTabletLayout) {
            TabletStreamsLayout(
                isEpisode = isEpisode,
                title = title,
                logo = logo,
                poster = poster,
                background = background,
                seasonNumber = displaySeason,
                episodeNumber = episodeNumber,
                episodeTitle = episodeTitle,
                uiState = uiState,
                badges = badgeSettings,
                appendInstantService = appendInstantService,
                shared = sharedStream,
                actions = actions,
                resumePositionMs = effectiveResumePositionMs,
                resumeProgressFraction = effectiveResumeProgressFraction,
                onRefresh = reloadStreams,
                onSetupSources = onSetupSources,
                dominantColorEnabled = dominantColorEnabled,
            )
        } else {
            val namedEpisode = isEpisode && displaySeason != null
            StreamPickerPage(
                artwork = heroArtwork,
                hideArtwork = blurEpisodeThumbnail,
                heading = StreamPickerHeading(
                    title = if (namedEpisode) episodeTitle ?: title else title,
                    detail = if (namedEpisode) {
                        stringResource(Res.string.picker_episode_line, title, displaySeason, episodeNumber)
                    } else {
                        null
                    },
                    logo = logo?.takeIf { !namedEpisode && it.isNotBlank() },
                    resume = streamResumeText(effectiveResumePositionMs, effectiveResumeProgressFraction),
                ),
                uiState = uiState,
                badges = badgeSettings,
                appendInstantService = appendInstantService,
                shared = sharedStream,
                actions = actions,
                onFilterSelected = StreamsRepository::selectFilter,
                onSetupSources = onSetupSources,
                barTop = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding() + if (useNativeNavigation) 52.dp else 8.dp,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .padding(
                    start = if (isDesktop) desktopPageHorizontalPaddingForWidth(this@BoxWithConstraints.maxWidth.value) else 12.dp,
                    end = 12.dp,
                    top = if (isDesktop) 32.dp else if (useNativeNavigation) 52.dp else 8.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NuvioBackButton(
                onClick = onBack,
                modifier = if (isDesktop) Modifier else Modifier.size(40.dp),
                containerColor = if (isDesktop) Color.Black.copy(alpha = 0.34f) else MaterialTheme.colorScheme.background.copy(alpha = 0.45f),
                showContainerOnDesktop = true,
                buttonSize = if (isDesktop) 48.dp else 40.dp,
                iconSize = if (isDesktop) 24.dp else 20.dp,
                contentColor = MaterialTheme.colorScheme.onBackground,
            )
            // On a tablet the panel with the sources takes the right side, and has its own way to refresh.
            if (!isTabletLayout) Spacer(Modifier.weight(1f))
            if (!isTabletLayout && notOutYet == null) {
                FloatingBarButton(Icons.Rounded.Refresh, stringResource(Res.string.streams_refresh), reloadStreams)
            }
        }

        AnimatedVisibility(
            visible = !isDesktop && uiState.showDirectAutoPlayOverlay,
            enter = fadeIn(animationSpec = tween(250)),
            exit = fadeOut(animationSpec = tween(200)),
            modifier = Modifier.fillMaxSize(),
        ) {
            com.nuvio.app.features.player.OpeningOverlay(
                artwork = background ?: poster,
                logo = logo,
                title = title,
                onBack = onBack,
                horizontalSafePadding = 0.dp,
                message = uiState.overlayMessage ?: stringResource(Res.string.streams_finding_source),
                modifier = Modifier.fillMaxSize(),
            )
        }

        StreamActionsHost(
            target = streamActionsTarget,
            useDesktopContextMenu = isDesktop,
            externalPlayerSupported = AppFeaturePolicy.externalPlayerSupported,
            externalPlayerEnabled = AppFeaturePolicy.externalPlayerSupported && playerSettings.externalPlayerEnabled,
            showDownloadAction = AppFeaturePolicy.downloadsEnabled,
            onDismiss = { streamActionsTarget = null },
            onCopyLink = { stream ->
                val directUrl = stream.playableDirectUrl ?: stream.externalOpenUrl
                if (!directUrl.isNullOrBlank()) {
                    clipboardManager.setText(AnnotatedString(directUrl))
                    NuvioToastController.show(streamLinkCopiedText)
                } else if (DirectDebridPlaybackResolver.shouldResolveToPlayableStream(stream)) {
                    downloadScope.launch {
                        val resolved = DirectDebridPlaybackResolver.resolveToPlayableStream(
                            stream = stream,
                            season = seasonNumber,
                            episode = episodeNumber,
                        )
                        when (resolved) {
                            is DirectDebridPlayableResult.Success -> {
                                val resolvedUrl = resolved.stream.playableDirectUrl
                                if (!resolvedUrl.isNullOrBlank()) {
                                    clipboardManager.setText(AnnotatedString(resolvedUrl))
                                    NuvioToastController.show(streamLinkCopiedText)
                                } else {
                                    NuvioToastController.show(noDirectStreamLinkText)
                                }
                            }
                            else -> {
                                val message = resolved.toastMessage()
                                if (message != null) {
                                    NuvioToastController.show(message)
                                }
                            }
                        }
                    }
                } else {
                    NuvioToastController.show(noDirectStreamLinkText)
                }
            },
            onDownload = ::handleDownloadStream,
            onOpen = { stream, openExternally ->
                onStreamActionOpen(
                    stream,
                    openExternally,
                    effectiveResumePositionMs,
                    effectiveResumeProgressFraction,
                )
            },
        )
    }
}

@Composable
private fun FloatingBarButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    FilledIconButton(
        onClick = onClick,
        modifier = Modifier.size(40.dp),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0.45f),
            contentColor = MaterialTheme.colorScheme.onBackground,
        ),
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun streamResumeText(positionMs: Long?, progressFraction: Float?): String? = when {
    progressFraction != null && progressFraction > 0f ->
        stringResource(Res.string.streams_resume_from_percent, (progressFraction * 100f).roundToInt())
    positionMs != null && positionMs > 0L ->
        stringResource(Res.string.streams_resume_from_time, positionMs.toPlaybackClock())
    else -> null
}

@Composable
internal fun ResumeBanner(positionMs: Long?, progressFraction: Float?, modifier: Modifier = Modifier) {
    val resumeText = streamResumeText(positionMs, progressFraction) ?: return
    Text(
        text = resumeText,
        modifier = modifier,
        style = MaterialTheme.typography.labelLarge,
        color = ClockLight,
        fontWeight = FontWeight.SemiBold,
    )
}

internal data class StreamResumeState(
    val positionMs: Long? = null,
    val progressFraction: Float? = null,
)

internal fun resolveStreamResumeState(
    progress: WatchProgressEntry?,
    initialPositionMs: Long?,
    initialProgressFraction: Float?,
    startFromBeginning: Boolean,
): StreamResumeState {
    if (startFromBeginning || progress?.isResumable == false) return StreamResumeState()
    val fraction = (if (progress != null) progress.progressPercent?.div(100f) else initialProgressFraction)
        ?.takeIf { it > 0f }?.coerceIn(0f, 1f)
    val position = if (fraction != null) null
        else (progress?.lastPositionMs ?: initialPositionMs)?.takeIf { it > 0L }
    return StreamResumeState(positionMs = position, progressFraction = fraction)
}

private data class StreamActionsTarget(
    val stream: StreamItem,
    val anchorInRoot: Offset? = null,
)

@Composable
private fun StreamActionsHost(
    target: StreamActionsTarget?,
    useDesktopContextMenu: Boolean,
    externalPlayerSupported: Boolean,
    externalPlayerEnabled: Boolean,
    showDownloadAction: Boolean,
    onDismiss: () -> Unit,
    onCopyLink: (StreamItem) -> Unit,
    onDownload: (StreamItem) -> Unit,
    onOpen: (StreamItem, openExternally: Boolean) -> Unit,
) {
    if (target == null) return

    if (useDesktopContextMenu) {
        val anchor = target.anchorInRoot ?: return
        DesktopStreamActionsMenu(
            stream = target.stream,
            anchorInRoot = anchor,
            externalPlayerSupported = externalPlayerSupported,
            externalPlayerEnabled = externalPlayerEnabled,
            showDownloadAction = showDownloadAction,
            onDismiss = onDismiss,
            onCopyLink = onCopyLink,
            onDownload = onDownload,
            onOpen = onOpen,
        )
    } else {
        StreamActionsSheet(
            stream = target.stream,
            externalPlayerSupported = externalPlayerSupported,
            externalPlayerEnabled = externalPlayerEnabled,
            showDownloadAction = showDownloadAction,
            onDismiss = onDismiss,
            onCopyLink = onCopyLink,
            onDownload = onDownload,
            onOpen = onOpen,
        )
    }
}

private data class DesktopStreamAction(
    val icon: ImageVector,
    val title: String,
    val onClick: () -> Unit,
)

@Composable
private fun DesktopStreamActionsMenu(
    stream: StreamItem,
    anchorInRoot: Offset,
    externalPlayerSupported: Boolean,
    externalPlayerEnabled: Boolean,
    showDownloadAction: Boolean,
    onDismiss: () -> Unit,
    onCopyLink: (StreamItem) -> Unit,
    onDownload: (StreamItem) -> Unit,
    onOpen: (StreamItem, openExternally: Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val edgeMarginPx = with(density) { 8.dp.roundToPx() }
    val menuShape = RoundedCornerShape(8.dp)
    val actions = buildList {
        add(
            DesktopStreamAction(
                icon = Icons.Rounded.ContentCopy,
                title = stringResource(Res.string.streams_copy_link),
                onClick = { onCopyLink(stream) },
            ),
        )
        if (externalPlayerSupported) {
            add(
                DesktopStreamAction(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    title = stringResource(
                        if (externalPlayerEnabled) {
                            Res.string.streams_open_internal_player
                        } else {
                            Res.string.streams_open_external_player
                        },
                    ),
                    onClick = { onOpen(stream, !externalPlayerEnabled) },
                ),
            )
        }
        if (showDownloadAction) {
            add(
                DesktopStreamAction(
                    icon = Icons.Rounded.Download,
                    title = stringResource(Res.string.streams_download_file),
                    onClick = { onDownload(stream) },
                ),
            )
        }
    }

    Popup(
        popupPositionProvider = remember(anchorInRoot, edgeMarginPx) {
            StreamActionsPopupPositionProvider(
                pointerPosition = IntOffset(
                    x = anchorInRoot.x.roundToInt(),
                    y = anchorInRoot.y.roundToInt(),
                ),
                edgeMarginPx = edgeMarginPx,
            )
        },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            modifier = Modifier
                .width(244.dp)
                .shadow(elevation = 14.dp, shape = menuShape)
                .clip(menuShape)
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    shape = menuShape,
                )
                .padding(4.dp),
        ) {
            actions.forEach { action ->
                DesktopStreamActionRow(
                    action = action,
                    onSelected = {
                        onDismiss()
                        action.onClick()
                    },
                )
            }
        }
    }
}

@Composable
private fun DesktopStreamActionRow(
    action: DesktopStreamAction,
    onSelected: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val rowShape = RoundedCornerShape(5.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(rowShape)
            .background(
                if (isHovered) {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f)
                } else {
                    Color.Transparent
                },
            )
            .hoverable(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onSelected,
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = action.icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(17.dp),
        )
        Text(
            text = action.title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal class StreamActionsPopupPositionProvider(
    private val pointerPosition: IntOffset,
    private val edgeMarginPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset = IntOffset(
        x = positionContextMenuAxis(
            pointer = pointerPosition.x,
            popupExtent = popupContentSize.width,
            windowExtent = windowSize.width,
            edgeMargin = edgeMarginPx,
        ),
        y = positionContextMenuAxis(
            pointer = pointerPosition.y,
            popupExtent = popupContentSize.height,
            windowExtent = windowSize.height,
            edgeMargin = edgeMarginPx,
        ),
    )
}

internal fun positionContextMenuAxis(
    pointer: Int,
    popupExtent: Int,
    windowExtent: Int,
    edgeMargin: Int,
): Int {
    val minimum = edgeMargin
    val maximum = (windowExtent - popupExtent - edgeMargin).coerceAtLeast(minimum)
    val preferred = if (pointer + popupExtent <= windowExtent - edgeMargin) {
        pointer
    } else {
        pointer - popupExtent
    }
    return preferred.coerceIn(minimum, maximum)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamActionsSheet(
    stream: StreamItem?,
    externalPlayerSupported: Boolean,
    externalPlayerEnabled: Boolean,
    showDownloadAction: Boolean,
    onDismiss: () -> Unit,
    onCopyLink: (StreamItem) -> Unit,
    onDownload: (StreamItem) -> Unit,
    onOpen: (StreamItem, openExternally: Boolean) -> Unit,
) {
    if (stream == null) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

    NuvioModalBottomSheet(
        onDismissRequest = {
            coroutineScope.launch {
                dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
            }
        },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = nuvioSafeBottomPadding(16.dp)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stream.streamLabel,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                stream.streamSubtitle
                    ?.takeIf { it.isNotBlank() }
                    ?.let { subtitle ->
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
            }

            NuvioBottomSheetDivider()
            NuvioBottomSheetActionRow(
                icon = Icons.Rounded.ContentCopy,
                title = stringResource(Res.string.streams_copy_link),
                onClick = {
                    onCopyLink(stream)
                    coroutineScope.launch {
                        dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                    }
                },
            )
            if (externalPlayerSupported) {
                NuvioBottomSheetActionRow(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    title = stringResource(
                        if (externalPlayerEnabled) {
                            Res.string.streams_open_internal_player
                        } else {
                            Res.string.streams_open_external_player
                        },
                    ),
                    onClick = {
                        onOpen(stream, !externalPlayerEnabled)
                        coroutineScope.launch {
                            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                        }
                    },
                )
            }
            if (showDownloadAction) {
                NuvioBottomSheetActionRow(
                    icon = Icons.Rounded.Download,
                    title = stringResource(Res.string.streams_download_file),
                    onClick = {
                        onDownload(stream)
                        coroutineScope.launch {
                            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                        }
                    },
                )
            }
        }
    }
}

private fun Long.toPlaybackClock(): String {
    val totalSeconds = (this / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        buildString {
            append(hours)
            append(':')
            append(minutes.toString().padStart(2, '0'))
            append(':')
            append(seconds.toString().padStart(2, '0'))
        }
    } else {
        buildString {
            append(minutes)
            append(':')
            append(seconds.toString().padStart(2, '0'))
        }
    }
}

// ---------------------------------------------------------------------------
// State blocks
// ---------------------------------------------------------------------------

@Composable
internal fun EmptyStateBlock(
    reason: StreamsEmptyStateReason?,
    expectedRelease: String? = null,
    modifier: Modifier = Modifier,
    onSetupSources: (() -> Unit)? = null,
) {
    val title: String
    val message: String

    when (reason) {
        StreamsEmptyStateReason.NoAddonsInstalled -> {
            title = stringResource(Res.string.compose_search_empty_no_active_addons_title)
            message = stringResource(Res.string.streams_empty_no_addons_message)
        }

        StreamsEmptyStateReason.NoCompatibleAddons -> {
            title = stringResource(Res.string.streams_empty_no_stream_addon_title)
            message = stringResource(Res.string.streams_empty_no_stream_addon_message)
        }

        StreamsEmptyStateReason.StreamFetchFailed -> {
            title = stringResource(Res.string.streams_empty_load_failed_title)
            message = stringResource(Res.string.streams_empty_load_failed_message)
        }

        StreamsEmptyStateReason.NotOutYet -> {
            title = stringResource(Res.string.release_not_out_yet)
            message = expectedRelease
                ?.let { stringResource(Res.string.streams_empty_not_out_expected_message, formatReleaseDateForDisplay(it)) }
                ?: stringResource(Res.string.streams_empty_not_out_message)
        }

        StreamsEmptyStateReason.NoStreamsFound, null -> {
            title = stringResource(Res.string.compose_player_no_streams_found)
            message = stringResource(Res.string.streams_empty_no_streams_message)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = if (reason == StreamsEmptyStateReason.NotOutYet) Icons.Rounded.Schedule else Icons.Rounded.SearchOff,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f),
            textAlign = TextAlign.Center,
        )
        if (
            onSetupSources != null &&
            (reason == StreamsEmptyStateReason.NoAddonsInstalled || reason == StreamsEmptyStateReason.NoCompatibleAddons)
        ) {
            TextButton(onClick = onSetupSources) { Text("Set up playback") }
        }
    }
}

@Composable
internal fun FooterLoadingBlock(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NuvioLoadingIndicator(
            modifier = Modifier.size(14.dp),
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(Res.string.streams_checking_more_addons),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}
