package com.nuvio.app.features.details

import com.nuvio.app.features.details.components.DesktopCommunityComments
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAddCheckCircle
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioAsyncImage as AsyncImage
import co.touchlab.kermit.Logger
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.build.TrailerPlaybackMode
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.ui.NuvioBackButton
import com.nuvio.app.core.ui.NuvioDesktopVerticalScrollbar
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.NuvioPosterZoomActionOverlay
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.PosterZoomAnchor
import com.nuvio.app.core.ui.PosterZoomAnchorHolder
import com.nuvio.app.core.ui.PosterZoomOverlayAction
import com.nuvio.app.core.ui.desktopPageHorizontalPaddingForWidth
import com.nuvio.app.core.ui.windowsSmoothWheelScroll
import com.nuvio.app.core.ui.nuvioDesktopDragScroll
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.TrackingListPickerDialog
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.rememberHeroStretchState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import com.nuvio.app.features.details.components.AnimeSeasonsUi
import com.nuvio.app.features.details.components.DetailAnimeSeasons
import com.nuvio.app.features.details.components.DetailActionButtons
import com.nuvio.app.features.details.components.DetailSecondaryAction
import com.nuvio.app.features.details.components.DetailAdditionalInfoSection
import com.nuvio.app.features.details.components.DetailCastSection
import com.nuvio.app.features.details.components.DetailCommentsSection
import com.nuvio.app.features.anilist.aniListReviewMediaArgument
import com.nuvio.app.features.anilist.parseAniListMediaId
import com.nuvio.app.features.details.components.DantotsuCommentEditDialog
import com.nuvio.app.features.details.components.dantotsuCommentsItems
import com.nuvio.app.core.ui.ArtworkBackdrop
import com.nuvio.app.core.ui.rememberArtworkBackdrop
import com.nuvio.app.core.ui.textVeilFor
import com.nuvio.app.features.details.components.DetailFloatingHeader
import com.nuvio.app.features.details.components.DetailHero
import com.nuvio.app.features.details.components.DetailMetaInfo
import com.nuvio.app.features.details.components.DetailPosterRailSection
import com.nuvio.app.features.details.components.FranchiseWatchOrderSection
import com.nuvio.app.features.details.components.DetailProductionSection
import com.nuvio.app.features.details.components.DetailSeriesContent
import com.nuvio.app.features.details.components.DesktopDetailBackdrop
import com.nuvio.app.features.details.components.DesktopDetailHero
import com.nuvio.app.features.details.components.DetailSeriesListEpisode
import com.nuvio.app.features.details.components.DetailSeriesListHeader
import com.nuvio.app.features.details.components.EpisodeRangePills
import com.nuvio.app.features.details.components.episodeRangesForDisplay
import com.nuvio.app.features.details.components.preferredEpisodeRange
import com.nuvio.app.features.details.components.DetailTrailersSection
import com.nuvio.app.features.details.components.EpisodeDownloadSheet
import com.nuvio.app.features.details.components.EpisodeWatchedActionSheet
import com.nuvio.app.features.details.components.SeasonWatchedActionSheet
import com.nuvio.app.features.details.components.TrailerPlayerPopup
import com.nuvio.app.features.details.components.notOutYetLabel
import com.nuvio.app.features.details.components.rememberAnimeSeasonsUi
import com.nuvio.app.features.anilist.AniListListRepository
import com.nuvio.app.features.anilist.aniListMediaIdOf
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsRepository
import com.nuvio.app.features.library.PendingTrackingMembershipRemoval
import com.nuvio.app.features.library.TrackingMembershipRemovalConfirmationHost
import com.nuvio.app.features.library.executeTrackingMembershipOperation
import com.nuvio.app.features.library.showTrackingMembershipRewriteFeedback
import com.nuvio.app.features.library.toLibraryItem
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.shuffle.EpisodeShuffleRepository
import com.nuvio.app.features.shuffle.EpisodeShuffleSheet
import com.nuvio.app.features.shuffle.ShuffleSurface
import com.nuvio.app.features.shuffle.rememberShuffleSave
import com.nuvio.app.features.shuffle.shufflePrimaryAction
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.streams.rememberPlaybackAvailability
import com.nuvio.app.features.streams.StreamAutoPlayPolicy
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tmdb.TmdbService
import com.nuvio.app.features.tmdb.originalTmdbImageUrl
import com.nuvio.app.features.tracking.TrackingLibraryTab
import com.nuvio.app.features.tracking.TrackingMembershipApplyResult
import com.nuvio.app.features.tracking.toggleTrackingLibraryMembership
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watched.previousReleasedEpisodesBefore
import com.nuvio.app.features.watched.releasedPlayableEpisodes
import com.nuvio.app.features.watched.releasedEpisodesForSeason
import com.nuvio.app.features.watched.watchedItemKey
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.WatchProgressClock
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.buildPlaybackVideoId
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watching.application.WatchingActions
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.isDesktop
import com.kmpalette.rememberDominantColorState
import com.kmpalette.extensions.painter.rememberPainterDominantColorState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private val watchedMarkerDiagnosticLog = Logger.withTag("WatchedMarkerDiag")
private const val DetailScrolledBackgroundDefaultMaxAlpha = 0.86f
private const val DetailScrolledBackgroundCinematicMaxAlpha = 0.70f
private const val DetailScrolledBackgroundFadeHeroFraction = 0.75f

internal fun detailScrolledBackgroundProgress(scrollOffsetPx: Float, heroHeightPx: Int): Float {
    if (scrollOffsetPx <= 0f || heroHeightPx <= 0) return 0f
    val fadeDistancePx = heroHeightPx * DetailScrolledBackgroundFadeHeroFraction
    return (scrollOffsetPx / fadeDistancePx).coerceIn(0f, 1f)
}

internal fun detailScrolledBackgroundAlpha(
    scrollOffsetPx: Float,
    heroHeightPx: Int,
    maxAlpha: Float = DetailScrolledBackgroundDefaultMaxAlpha,
): Float {
    return detailScrolledBackgroundProgress(scrollOffsetPx, heroHeightPx) * maxAlpha.coerceIn(0f, 1f)
}

@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
fun MetaDetailsScreen(
    type: String,
    id: String,
    onBack: () -> Unit,
    onPlay: ((type: String, videoId: String, parentMetaId: String, parentMetaType: String, title: String, logo: String?, poster: String?, background: String?, seasonNumber: Int?, episodeNumber: Int?, episodeTitle: String?, episodeThumbnail: String?, pauseDescription: String?, resumePositionMs: Long?) -> Unit)? = null,
    onPlayManually: ((type: String, videoId: String, parentMetaId: String, parentMetaType: String, title: String, logo: String?, poster: String?, background: String?, seasonNumber: Int?, episodeNumber: Int?, episodeTitle: String?, episodeThumbnail: String?, pauseDescription: String?, resumePositionMs: Long?) -> Unit)? = null,
    onOpenMeta: ((MetaPreview) -> Unit)? = null,
    onCastClick: ((MetaPerson, String?) -> Unit)? = null,
    onCompanyClick: ((MetaCompany, String) -> Unit)? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier,
    focusEpisode: Int? = null,
    focusSeason: Int? = null,
) {
    val playbackAvailability = rememberPlaybackAvailability()
    val shuffleProfile by remember {
        EpisodeShuffleRepository.ensureLoaded()
        EpisodeShuffleRepository.uiState
    }.collectAsStateWithLifecycle()
    val shuffleProfileId = ProfileRepository.activeProfileId
    var shuffleVisit by remember(type, id, shuffleProfileId) { mutableStateOf(WatchProgressClock.nowEpochMs()) }
    var shuffleWasInactive by remember(type, id, shuffleProfileId) { mutableStateOf(false) }
    var showShuffle by remember(type, id, shuffleProfileId) { mutableStateOf(false) }
    ScreenActivityEffect(type, id, shuffleProfileId) { active ->
        if (active && shuffleWasInactive) shuffleVisit += 1
        shuffleWasInactive = !active
    }
    val uiState by MetaDetailsRepository.uiState.collectAsStateWithLifecycle()
    val displayedMeta = uiState.meta?.takeIf { it.type == type && it.id == id }
        ?: MetaDetailsRepository.peek(type, id)
    val metaScreenSettingsUiState by remember {
        MetaScreenSettingsRepository.ensureLoaded()
        MetaScreenSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val mdbListSettings by remember {
        MdbListSettingsRepository.ensureLoaded()
        MdbListSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val trackingSettingsUiState by remember {
        TrackingSettingsRepository.ensureLoaded()
        TrackingSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val tmdbSettingsUiState by remember {
        TmdbSettingsRepository.ensureLoaded()
        TmdbSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val libraryUiState by remember {
        LibraryRepository.ensureLoaded()
        LibraryRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    val episodeNotificationsUiState by remember {
        EpisodeReleaseNotificationsRepository.ensureLoaded()
        EpisodeReleaseNotificationsRepository.uiState
    }.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val watchProgressUiState by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    val progressByVideoId = remember(watchProgressUiState.entries, id) {
        watchProgressUiState.byVideoIdForContent(id)
    }
    val playerSettingsUiState by remember {
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val networkStatusUiState by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()
    val seasonsUi = rememberAnimeSeasonsUi(displayedMeta)
    // The title that the episodes on the page belong to: this one, or another season chosen in the tabs.
    val episodesMeta = seasonsUi?.meta ?: displayedMeta
    val episodesProgress = remember(watchProgressUiState.entries, progressByVideoId, episodesMeta?.id) {
        if (episodesMeta == null || episodesMeta.id == displayedMeta?.id) progressByVideoId
        else watchProgressUiState.byVideoIdForContent(episodesMeta.id)
    }
    var autoLoadAttempted by remember(type, id) { mutableStateOf(false) }
    var observedOfflineState by remember(type, id) { mutableStateOf(false) }
    var selectedEpisodeForActions by remember(type, id) { mutableStateOf<MetaVideo?>(null) }
    var selectedEpisodeZoomAnchor by remember(type, id) { mutableStateOf<PosterZoomAnchor?>(null) }
    val episodeOverlayHazeState = rememberHazeState()
    var selectedSeasonForActions by remember(type, id) { mutableStateOf<Int?>(null) }
    val detailsScope = rememberCoroutineScope()
    val shareDetail = rememberDetailShareAction()
    var showLibraryListPicker by remember(type, id) { mutableStateOf(false) }
    var pickerTabs by remember(type, id) { mutableStateOf<List<TrackingLibraryTab>>(emptyList()) }
    var pickerMembership by remember(type, id) { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var pickerPending by remember(type, id) { mutableStateOf(false) }
    var pickerError by remember(type, id) { mutableStateOf<String?>(null) }
    var pendingTrackingRemoval by remember(type, id) {
        mutableStateOf<PendingTrackingMembershipRemoval?>(null)
    }
    val trackingListsUpdateFailedMessage = stringResource(Res.string.tracking_lists_update_failed)
    var episodeImdbRatings by remember(type, id, episodesMeta?.id) { mutableStateOf<Map<Pair<Int, Int>, Double>>(emptyMap()) }
    var deferredMetaWorkAllowed by remember(type, id) { mutableStateOf(false) }
    var showDownloadPicker by remember(type, id) { mutableStateOf(false) }

    LaunchedEffect(
        displayedMeta?.id,
        displayedMeta?.type,
        displayedMeta?.name,
        displayedMeta?.videos,
        watchedUiState.items,
        watchedUiState.isLoaded,
        watchedUiState.hasLoadedRemoteItems,
        fullyWatchedSeriesKeys,
        watchProgressUiState.entries,
        trackingSettingsUiState.watchProgressSource,
    ) {
        val meta = displayedMeta ?: return@LaunchedEffect
        val posterKey = watchedItemKey(meta.type, meta.id)
        val expectedEpisodeKeys = meta.videos.map { episode ->
            watchedItemKey(meta.type, meta.id, episode.season, episode.episode)
        }
        val matchedEpisodeKeys = expectedEpisodeKeys.filter(watchedUiState.watchedKeys::contains)
        val completedProgressMatches = meta.videos.count { episode ->
            val videoId = buildPlaybackVideoId(
                parentMetaId = meta.id,
                seasonNumber = episode.season,
                episodeNumber = episode.episode,
                fallbackVideoId = episode.id,
            )
            progressByVideoId[videoId]?.isEffectivelyCompleted == true
        }
        val directItemKeys = watchedUiState.items
            .asSequence()
            .filter { item -> item.id == meta.id }
            .take(10)
            .joinToString(separator = ",") { item ->
                watchedItemKey(item.type, item.id, item.season, item.episode)
            }
        val titleCandidateKeys = watchedUiState.items
            .asSequence()
            .filter { item -> item.name.equals(meta.name, ignoreCase = true) }
            .take(10)
            .joinToString(separator = ",") { item ->
                watchedItemKey(item.type, item.id, item.season, item.episode)
            }
        watchedMarkerDiagnosticLog.i {
            "marker state requestedSource=${trackingSettingsUiState.watchProgressSource} " +
                "content=${meta.type}:${meta.id} repositoryLoaded=${watchedUiState.isLoaded} " +
                "remoteLoaded=${watchedUiState.hasLoadedRemoteItems} repositoryItems=${watchedUiState.items.size} " +
                "posterKey=$posterKey posterInWatched=${posterKey in watchedUiState.watchedKeys} " +
                "posterInFullyWatched=${posterKey in fullyWatchedSeriesKeys} videos=${meta.videos.size} " +
                "episodeMarkerMatches=${matchedEpisodeKeys.size} completedProgressMatches=$completedProgressMatches " +
                "directItemKeys=[$directItemKeys] titleCandidateKeys=[$titleCandidateKeys] " +
                "expectedEpisodeKeys=[${expectedEpisodeKeys.take(10).joinToString(",")}] " +
                "repositoryKeySample=[${watchedUiState.watchedKeys.take(10).joinToString(",")}]"
        }
    }

    LaunchedEffect(displayedMeta?.id) {
        deferredMetaWorkAllowed = false
        if (displayedMeta != null) {
            delay(250)
            deferredMetaWorkAllowed = true
        }
    }

    LaunchedEffect(
        episodesMeta?.id,
        episodesMeta?.videos,
        deferredMetaWorkAllowed,
        metaScreenSettingsUiState.episodeRatingsVisibility,
    ) {
        if (!metaScreenSettingsUiState.episodeRatingsVisibility.showRatings) {
            episodeImdbRatings = emptyMap()
            return@LaunchedEffect
        }
        val metaForRatings = episodesMeta
        val id = if (episodesMeta?.id == displayedMeta?.id) id else episodesMeta?.id.orEmpty()
        if (!deferredMetaWorkAllowed) return@LaunchedEffect
        if (metaForRatings == null || !metaForRatings.isSeriesLikeForEpisodeRatings()) {
            episodeImdbRatings = emptyMap()
            return@LaunchedEffect
        }

        val imdbId = extractImdbId(metaForRatings.id) ?: extractImdbId(id) ?: metaForRatings.imdbId
        val tmdbId = extractTmdbId(metaForRatings.id)
            ?: extractTmdbId(id)
            ?: TmdbService.ensureTmdbId(metaForRatings.id, metaForRatings.type, fallbackImdbId = metaForRatings.imdbId)?.toIntOrNull()
            ?: TmdbService.ensureTmdbId(id, type, fallbackImdbId = metaForRatings.imdbId)?.toIntOrNull()

        if (imdbId == null && tmdbId == null) {
            episodeImdbRatings = emptyMap()
            return@LaunchedEffect
        }

        episodeImdbRatings = ImdbEpisodeRatingsRepository.getEpisodeRatings(
            imdbId = imdbId,
            tmdbId = tmdbId,
        )
    }

    LaunchedEffect(type, id, displayedMeta, uiState.isLoading, autoLoadAttempted) {
        if (!autoLoadAttempted && displayedMeta == null && !uiState.isLoading) {
            autoLoadAttempted = true
            MetaDetailsRepository.load(type, id)
        }
    }

    LaunchedEffect(
        type,
        id,
        displayedMeta?.id,
        uiState.isLoading,
        tmdbSettingsUiState.enabled,
        tmdbSettingsUiState.useMoreLikeThis,
        tmdbSettingsUiState.language,
        mdbListSettings,
    ) {
        if (displayedMeta != null && !uiState.isLoading) {
            MetaDetailsRepository.load(type, id)
        }
    }

    LaunchedEffect(networkStatusUiState.condition, displayedMeta, uiState.isLoading, type, id) {
        when (networkStatusUiState.condition) {
            NetworkCondition.NoInternet,
            NetworkCondition.ServersUnreachable,
            -> {
                observedOfflineState = true
            }

            NetworkCondition.Online -> {
                if (!observedOfflineState) return@LaunchedEffect
                observedOfflineState = false
                if (displayedMeta == null && !uiState.isLoading) {
                    MetaDetailsRepository.load(type, id)
                }
            }

            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> Unit
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (selectedEpisodeZoomAnchor != null) {
                        Modifier.hazeSource(state = episodeOverlayHazeState)
                    } else {
                        Modifier
                    },
                )
                .background(MaterialTheme.colorScheme.background),
        ) {
            when {
            displayedMeta == null && uiState.isLoading -> {
                NuvioLoadingIndicator(
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            displayedMeta == null && uiState.errorMessage != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.details_failed_to_load),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = when (networkStatusUiState.condition) {
                            NetworkCondition.NoInternet -> stringResource(Res.string.details_check_connection)
                            NetworkCondition.ServersUnreachable -> stringResource(Res.string.details_servers_unreachable)
                            else -> uiState.errorMessage.orEmpty()
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = {
                            NetworkStatusRepository.requestRefresh(force = true)
                            MetaDetailsRepository.load(type, id)
                        },
                    ) {
                        Text(stringResource(Res.string.action_retry))
                    }
                }
            }

            displayedMeta != null -> {
                val meta = displayedMeta
                val metaPreview = remember(meta) { meta.toMetaPreview() }
                val todayIsoDate = CurrentDateProvider.todayIsoDate()
                val isSaved = remember(
                    libraryUiState.items,
                    libraryUiState.sections,
                    libraryUiState.sourceMode,
                    meta.id,
                    meta.type,
                ) {
                    LibraryRepository.isSaved(meta.id, meta.type)
                }
                val isWatched = remember(watchedUiState.watchedKeys, fullyWatchedSeriesKeys, metaPreview) {
                    WatchingState.isPosterWatched(
                        watchedKeys = watchedUiState.watchedKeys,
                        item = metaPreview,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    )
                }
                // Only a show with episodes still to come has anything to announce. `hasScheduledVideos`
                // is AniList's `nextAiringEpisode`, so it is exactly "still airing"; an unaired episode
                // date covers shows between cours where AniList has dropped the next-airing pointer.
                val canNotifyNewEpisodes = remember(meta.id, meta.type, meta.videos, todayIsoDate) {
                    !meta.type.equals("movie", ignoreCase = true) && (
                        meta.hasScheduledVideos ||
                            meta.videos.any { video ->
                                video.airingAtEpochMs != null ||
                                    (video.released?.takeIf { it.isNotBlank() }?.let { it > todayIsoDate } == true)
                            }
                        )
                }
                val isNotifySubscribed = remember(
                    episodeNotificationsUiState.subscribedShowKeys,
                    meta.id,
                    meta.type,
                ) {
                    EpisodeReleaseNotificationsRepository.isSubscribed(meta.type, meta.id)
                }
                val toggleEpisodeNotifications: (() -> Unit)? = if (!canNotifyNewEpisodes) {
                    null
                } else {
                    remember(meta.id, meta.type, isNotifySubscribed) {
                        {
                            EpisodeReleaseNotificationsRepository.setSubscribed(
                                contentType = meta.type,
                                contentId = meta.id,
                                subscribed = !isNotifySubscribed,
                                title = meta.name,
                                posterUrl = meta.poster,
                                backdropUrl = meta.background,
                            )
                            Unit
                        }
                    }
                }
                val openLibraryListPicker = remember(meta) {
                    {
                        val libraryItem = meta.toLibraryItem(savedAtEpochMs = 0L)
                        pickerTabs = LibraryRepository.libraryListTabs(libraryItem)
                        pickerMembership = pickerTabs.associate { it.key to false }
                        pickerPending = true
                        pickerError = null
                        showLibraryListPicker = true
                        detailsScope.launch {
                            runCatching {
                                val snapshot = LibraryRepository.getMembershipSnapshot(libraryItem)
                                val tabs = LibraryRepository.libraryListTabs(libraryItem)
                                pickerTabs = tabs
                                pickerMembership = tabs.associate { tab ->
                                    tab.key to (snapshot[tab.key] == true)
                                }
                            }.onFailure { error ->
                                pickerError = error.message ?: getString(Res.string.trakt_lists_load_failed)
                            }
                            pickerPending = false
                        }
                        Unit
                    }
                }
                val toggleSaved = remember(meta, trackingListsUpdateFailedMessage) {
                    {
                        val item = meta.toLibraryItem(savedAtEpochMs = 0L)
                        detailsScope.launch {
                            val toggleMembership: suspend (Set<TrackingProviderId>) ->
                                TrackingMembershipApplyResult = { confirmedProviders ->
                                LibraryRepository.toggleSaved(
                                    item = item,
                                    confirmedRemovalProviders = confirmedProviders,
                                )
                            }
                            executeTrackingMembershipOperation(
                                operation = { toggleMembership(emptySet()) },
                                onSuccess = { result ->
                                    if (result.requiresRemovalConfirmation) {
                                        pendingTrackingRemoval = PendingTrackingMembershipRemoval(
                                            itemTitle = item.name,
                                            confirmations = result.requiredRemovalConfirmations,
                                            retry = toggleMembership,
                                            onApplied = ::showTrackingMembershipRewriteFeedback,
                                            onFailure = { error ->
                                                NuvioToastController.show(
                                                    error.message ?: trackingListsUpdateFailedMessage,
                                                )
                                            },
                                        )
                                    } else {
                                        showTrackingMembershipRewriteFeedback(result)
                                    }
                                },
                                onFailure = { error ->
                                    NuvioToastController.show(
                                        error.message ?: trackingListsUpdateFailedMessage,
                                    )
                                },
                            )
                        }
                        Unit
                    }
                }
                val toggleWatched = remember(metaPreview) {
                    {
                        detailsScope.launch {
                            WatchingActions.togglePosterWatched(metaPreview)
                        }
                        Unit
                    }
                }
                LaunchedEffect(meta.id, meta.type, watchProgressUiState.hasLoadedRemoteProgress) {
                    if (meta.type.lowercase() in setOf("series", "show", "tv", "tvshow")) {
                        WatchProgressRepository.refreshEpisodeProgress(meta.id)
                    }
                }
                LaunchedEffect(
                    meta.id,
                    meta.type,
                    todayIsoDate,
                    watchedUiState.isLoaded,
                    watchProgressUiState.hasLoadedRemoteProgress,
                    watchedUiState.watchedKeys,
                    watchProgressUiState.entries,
                ) {
                    if (watchedUiState.isLoaded && watchProgressUiState.hasLoadedRemoteProgress) {
                        WatchingActions.reconcileSeriesWatchedState(
                            meta = meta,
                            todayIsoDate = todayIsoDate,
                        )
                    }
                }
                val movieProgress = progressByVideoId[meta.id]
                    ?.takeUnless { it.isCompleted }
                val focusedEpisode = focusEpisode?.let { requested ->
                    if (focusSeason != null) {
                        val season = normalizeSeasonNumber(focusSeason)
                        meta.videos.firstOrNull { video ->
                            normalizeSeasonNumber(video.season) == season && video.episode == requested
                        }
                    } else {
                        meta.videos.singleOrNull { it.episode == requested && it.season != 0 }
                    }
                }
                val cwPrefs by ContinueWatchingPreferencesRepository.uiState.collectAsStateWithLifecycle()
                val shuffleSettings = shuffleProfile.settings(meta.id, meta.type)
                val hasShuffleEpisodes = remember(meta.videos) {
                    meta.videos.any { (it.season ?: 0) > 0 && (it.episode ?: 0) > 0 }
                }
                val showShuffleButton = shuffleProfile.available &&
                    meta.type.lowercase() in setOf("series", "tv", "show", "tvshow") &&
                    (shuffleSettings.enabled || hasShuffleEpisodes)
                val saveShuffle = rememberShuffleSave(meta.id, shuffleProfileId, shuffleSettings)
                val seriesAction = remember(watchProgressUiState.entries, watchedUiState.items, meta, todayIsoDate, cwPrefs.upNextFromFurthestEpisode, watchedUiState.watchedKeys, focusedEpisode, shuffleSettings, shuffleVisit, shuffleProfileId) {
                    focusedEpisode?.takeIf { it.isReleasedBy(todayIsoDate) }?.let { video ->
                        val videoId = buildPlaybackVideoId(
                            parentMetaId = meta.id,
                            seasonNumber = video.season,
                            episodeNumber = video.episode,
                            fallbackVideoId = video.id,
                        )
                        val progress = watchProgressUiState.progressForVideo(video.id, meta.id, video.season, video.episode)
                            ?.takeUnless { it.isCompleted }
                        return@remember SeriesPrimaryAction(
                            label = video.copy(season = video.seasonForDisplay).playLabel(),
                            videoId = videoId,
                            seasonNumber = video.season,
                            episodeNumber = video.episode,
                            episodeTitle = video.title,
                            episodeThumbnail = video.thumbnail,
                            resumePositionMs = progress?.lastPositionMs,
                        )
                    }
                    if (shuffleSettings.enabled) meta.shufflePrimaryAction(
                        profileId = shuffleProfileId,
                        settings = shuffleSettings,
                        entries = watchProgressUiState.entries,
                        watchedKeys = watchedUiState.watchedKeys,
                        visit = shuffleVisit,
                    ) else {
                        EpisodeShuffleRepository.shuffle.clearSelection(shuffleProfileId, meta.id, ShuffleSurface.DETAIL)
                        meta.seriesPrimaryAction(
                            entries = watchProgressUiState.entries,
                            watchedItems = watchedUiState.items,
                            todayIsoDate = todayIsoDate,
                            preferFurthestEpisode = cwPrefs.upNextFromFurthestEpisode,
                            watchedKeys = watchedUiState.watchedKeys,
                            allowRewatch = true,
                        )
                    }
                }
                // Where to pick up in another season chosen in the tabs, so that its list starts there.
                val isOtherSeason = episodesMeta != null && episodesMeta.id != meta.id
                val otherSeasonAction = remember(episodesMeta, isOtherSeason, watchProgressUiState.entries, watchedUiState.items, watchedUiState.watchedKeys, todayIsoDate, cwPrefs.upNextFromFurthestEpisode) {
                    episodesMeta?.takeIf { isOtherSeason }?.seriesPrimaryAction(
                        entries = watchProgressUiState.entries,
                        watchedItems = watchedUiState.items,
                        todayIsoDate = todayIsoDate,
                        preferFurthestEpisode = cwPrefs.upNextFromFurthestEpisode,
                        watchedKeys = watchedUiState.watchedKeys,
                    )
                }
                val seriesActionVideo = remember(seriesAction, meta.id, meta.videos) {
                    val action = seriesAction ?: return@remember null
                    meta.videos.firstOrNull { video ->
                        if (action.seasonNumber != null && action.episodeNumber != null) {
                            video.season == action.seasonNumber &&
                                video.episode == action.episodeNumber
                        } else {
                            buildPlaybackVideoId(
                                parentMetaId = meta.id,
                                seasonNumber = video.season,
                                episodeNumber = video.episode,
                                fallbackVideoId = video.id,
                            ) == action.videoId || video.id == action.videoId
                        }
                    }
                }
                val seriesPauseDescription = remember(seriesActionVideo) {
                    seriesActionVideo?.overview
                }
                val seriesStreamVideoId = remember(seriesAction, seriesActionVideo) {
                    val action = seriesAction ?: return@remember null
                    seriesActionVideo?.id?.takeIf { it.isNotBlank() } ?: action.videoId
                }
                val hasEpisodes = meta.videos.any { it.season != null || it.episode != null }
                val episodeListMeta = episodesMeta ?: meta
                val episodeListGroupedEpisodes = remember(
                    episodeListMeta.videos,
                    episodeListMeta.type,
                    metaScreenSettingsUiState.episodeCardStyle,
                ) {
                    if (metaScreenSettingsUiState.episodeCardStyle == MetaEpisodeCardStyle.List) {
                        episodeListMeta.groupedEpisodesForDisplay()
                    } else {
                        emptyMap()
                    }
                }
                val episodeListSeasons = remember(episodeListGroupedEpisodes) {
                    episodeListGroupedEpisodes.keys.sortedBy(::seasonSortKey)
                }
                var selectedEpisodeListSeason by rememberSaveable(episodeListMeta.id) {
                    mutableStateOf<Int?>(null)
                }
                val episodeListAction = if (isOtherSeason) otherSeasonAction else seriesAction
                val defaultEpisodeListSeason = (focusedEpisode?.season.takeUnless { isOtherSeason } ?: episodeListAction?.seasonNumber)
                    ?.takeIf { it in episodeListGroupedEpisodes }
                    ?: episodeListSeasons.firstOrNull()
                val currentEpisodeListSeason = selectedEpisodeListSeason
                    ?.takeIf { it in episodeListGroupedEpisodes }
                    ?: defaultEpisodeListSeason
                val listEpisodeRanges = remember(episodeListGroupedEpisodes, currentEpisodeListSeason) {
                    episodeListGroupedEpisodes[currentEpisodeListSeason].orEmpty().episodeRangesForDisplay()
                }
                val preferredListEpisode = focusedEpisode
                    ?.takeIf { !isOtherSeason && it.season == currentEpisodeListSeason }?.episode
                    ?: episodeListAction?.takeIf { it.seasonNumber == currentEpisodeListSeason }?.episodeNumber
                var listRangeOverride by rememberSaveable(episodeListMeta.id, currentEpisodeListSeason) { mutableStateOf<Int?>(null) }
                val listEpisodeRange = listRangeOverride?.takeIf { it in listEpisodeRanges.indices }
                    ?: remember(listEpisodeRanges, preferredListEpisode) { listEpisodeRanges.preferredEpisodeRange(preferredListEpisode) }
                val hasProductionSection = remember(meta) {
                    meta.productionCompanies.isNotEmpty() || meta.networks.isNotEmpty()
                }
                val hasAdditionalInfoSection = remember(meta) {
                    meta.status != null ||
                        meta.releaseInfo != null ||
                        meta.runtime != null ||
                        meta.ageRating != null ||
                        meta.country != null ||
                        meta.language != null
                }
                val hasCollectionSection = remember(meta) {
                    meta.collectionName != null && meta.collectionItems.isNotEmpty()
                }
                val hasMoreLikeThisSection = remember(meta) {
                    meta.moreLikeThis.isNotEmpty()
                }
                val hasTrailersSection = remember(meta) {
                    meta.trailers.isNotEmpty()
                }
                val uriHandler = LocalUriHandler.current
                val trailerPlaybackMode = AppFeaturePolicy.trailerPlaybackMode
                val inAppTrailerPlaybackEnabled = trailerPlaybackMode == TrailerPlaybackMode.IN_APP
                val trailerScope = rememberCoroutineScope()
                var selectedTrailer by remember(meta.id) { mutableStateOf<MetaTrailer?>(null) }
                var trailerPlaybackSource by remember(meta.id) { mutableStateOf<TrailerPlaybackSource?>(null) }
                var trailerLoading by remember(meta.id) { mutableStateOf(false) }
                var trailerErrorMessage by remember(meta.id) { mutableStateOf<String?>(null) }
                var trailerRequestToken by remember(meta.id) { mutableIntStateOf(0) }
                var isLeavingDetails by remember(meta.id) { mutableStateOf(false) }
                val heroTrailerCandidate = remember(meta.trailers) {
                    selectHeroTrailer(meta.trailers)
                }
                val heroTrailerPlaybackEnabled = AppFeaturePolicy.heroTrailerPlaybackSupported &&
                    inAppTrailerPlaybackEnabled &&
                    metaScreenSettingsUiState.heroTrailerPlayback
                var heroTrailerPlaybackSource by remember(meta.id, heroTrailerCandidate?.id) { mutableStateOf<TrailerPlaybackSource?>(null) }
                var heroTrailerReady by remember(meta.id, heroTrailerCandidate?.id) { mutableStateOf(false) }
                var heroTrailerFinished by remember(meta.id, heroTrailerCandidate?.id) { mutableStateOf(false) }
                val heroTrailerMuted by HeroTrailerAudioState.muted.collectAsStateWithLifecycle()
                LaunchedEffect(
                    heroTrailerPlaybackEnabled,
                    heroTrailerCandidate?.id,
                    heroTrailerCandidate?.key,
                    deferredMetaWorkAllowed,
                ) {
                    heroTrailerPlaybackSource = null
                    heroTrailerReady = false
                    heroTrailerFinished = false
                    if (!deferredMetaWorkAllowed || !heroTrailerPlaybackEnabled || heroTrailerCandidate == null) {
                        return@LaunchedEffect
                    }
                    val resolvedSource = runCatching {
                        TrailerPlaybackResolver.resolveFromYouTubeUrl(heroTrailerCandidate.youtubePlaybackUrl())
                    }.getOrNull()
                    if (resolvedSource == null) {
                        heroTrailerFinished = true
                    } else {
                        heroTrailerPlaybackSource = resolvedSource
                    }
                }
                val onBackFromDetails: () -> Unit = {
                    isLeavingDetails = true
                    heroTrailerReady = false
                    heroTrailerFinished = true
                    onBack()
                }
                val resolveTrailer: (MetaTrailer) -> Unit = remember(meta.id, trailerPlaybackMode, uriHandler) {
                    { trailer ->
                        val youtubeUrl = trailer.youtubePlaybackUrl()
                        when (trailerPlaybackMode) {
                            TrailerPlaybackMode.EXTERNAL -> runCatching { uriHandler.openUri(youtubeUrl) }
                            TrailerPlaybackMode.IN_APP -> {
                                selectedTrailer = trailer
                                trailerPlaybackSource = null
                                trailerErrorMessage = null
                                trailerLoading = true
                                trailerRequestToken += 1
                                val currentRequestToken = trailerRequestToken
                                trailerScope.launch {
                                    val resolvedSource = runCatching {
                                        TrailerPlaybackResolver.resolveFromYouTubeUrl(youtubeUrl)
                                    }.getOrNull()
                                    if (currentRequestToken != trailerRequestToken) {
                                        return@launch
                                    }
                                    trailerPlaybackSource = resolvedSource
                                    trailerErrorMessage = if (resolvedSource == null) {
                                        getString(Res.string.trailer_no_playable_stream)
                                    } else {
                                        null
                                    }
                                    trailerLoading = false
                                }
                            }
                        }
                    }
                }
                val primaryVideoId = seriesStreamVideoId ?: seriesAction?.videoId ?: meta.id
                val shufflePoolEmpty = shuffleSettings.enabled && seriesAction == null
                val isPrimaryPlayEnabled = shufflePoolEmpty || playbackAvailability.canPlay(
                    type = meta.type,
                    videoId = primaryVideoId,
                    parentMetaId = meta.id,
                    seasonNumber = seriesAction?.seasonNumber,
                    episodeNumber = seriesAction?.episodeNumber,
                )
                val playText = stringResource(Res.string.action_play)
                val resumeText = stringResource(Res.string.action_resume)
                val chooseEpisodesText = stringResource(Res.string.shuffle_change_selection)
                val readText = stringResource(Res.string.action_read)
                val isMangaDetails = meta.mangaInfo != null
                // With no released episode left to offer, the button is about the next one still to come.
                val upcomingEpisode = remember(seriesAction, meta.videos, todayIsoDate) {
                    if (seriesAction != null) null else meta.nextEpisodeToCome(todayIsoDate)
                }
                val isTitleNotOut = !hasEpisodes && movieProgress == null &&
                    meta.releaseState() == ReleaseState.NOT_OUT
                val notOutLabel = when {
                    isMangaDetails -> null
                    upcomingEpisode != null -> upcomingEpisode.notOutYetLabel()
                    isTitleNotOut -> notOutYetLabel(meta.releaseHold?.expected)
                    else -> null
                }
                val playButtonLabel = remember(movieProgress, seriesAction, meta.type, hasEpisodes, playText, resumeText, readText, isMangaDetails, notOutLabel, shufflePoolEmpty, chooseEpisodesText) {
                    when {
                        shufflePoolEmpty -> chooseEpisodesText
                        isMangaDetails -> readText
                        notOutLabel != null -> notOutLabel
                        (meta.type == "series" || hasEpisodes) && seriesAction != null ->
                            seriesAction.label
                        meta.type != "series" && !hasEpisodes && movieProgress != null ->
                            resumeText
                        else -> playText
                    }
                }
                val onPrimaryPlayClick: () -> Unit = {
                    when {
                        shufflePoolEmpty -> showShuffle = true
                        (meta.type == "series" || hasEpisodes) && seriesAction != null -> {
                            onPlay?.invoke(
                                meta.type,
                                seriesStreamVideoId ?: seriesAction.videoId,
                                meta.id,
                                meta.type,
                                meta.name,
                                meta.logo,
                                meta.poster,
                                meta.background,
                                seriesAction.seasonNumber,
                                seriesAction.episodeNumber,
                                seriesAction.episodeTitle,
                                seriesAction.episodeThumbnail,
                                seriesPauseDescription,
                                seriesAction.resumePositionMs,
                            )
                        }

                        upcomingEpisode != null -> {
                            onPlay?.invoke(
                                meta.type,
                                upcomingEpisode.id,
                                meta.id,
                                meta.type,
                                meta.name,
                                meta.logo,
                                meta.poster,
                                meta.background,
                                upcomingEpisode.season,
                                upcomingEpisode.episode,
                                upcomingEpisode.title,
                                upcomingEpisode.thumbnail,
                                upcomingEpisode.overview,
                                null,
                            )
                        }

                        else -> {
                            onPlay?.invoke(
                                meta.type,
                                meta.id,
                                meta.id,
                                meta.type,
                                meta.name,
                                meta.logo,
                                meta.poster,
                                meta.background,
                                null,
                                null,
                                null,
                                null,
                                meta.description,
                                movieProgress?.lastPositionMs,
                            )
                        }
                    }
                }
                val manualPlayHandler = onPlayManually
                val showManualPlayOption = manualPlayHandler != null && StreamAutoPlayPolicy.isEffectivelyEnabled(playerSettingsUiState)
                val onPrimaryPlayLongClick: (() -> Unit)? = manualPlayHandler
                    ?.takeIf { !shufflePoolEmpty && showManualPlayOption && notOutLabel == null && playbackAvailability.canStream(meta.type, primaryVideoId) }
                    ?.let { manualPlay ->
                        {
                            when {
                                (meta.type == "series" || hasEpisodes) && seriesAction != null -> {
                                    manualPlay(
                                        meta.type,
                                        seriesStreamVideoId ?: seriesAction.videoId,
                                        meta.id,
                                        meta.type,
                                        meta.name,
                                        meta.logo,
                                        meta.poster,
                                        meta.background,
                                        seriesAction.seasonNumber,
                                        seriesAction.episodeNumber,
                                        seriesAction.episodeTitle,
                                        seriesAction.episodeThumbnail,
                                        seriesPauseDescription,
                                        seriesAction.resumePositionMs,
                                    )
                                }

                                else -> {
                                    manualPlay(
                                        meta.type,
                                        meta.id,
                                        meta.id,
                                        meta.type,
                                        meta.name,
                                        meta.logo,
                                        meta.poster,
                                        meta.background,
                                        null,
                                        null,
                                        null,
                                        null,
                                        meta.description,
                                        movieProgress?.lastPositionMs,
                                    )
                                }
                            }
                        }
                    }
                val onEpisodePlayClick: (MetaVideo) -> Unit = { video ->
                    val meta = episodesMeta ?: meta
                    val season = video.season
                    val episode = video.episode
                    val playbackVideoId = buildPlaybackVideoId(
                        parentMetaId = meta.id,
                        seasonNumber = season,
                        episodeNumber = episode,
                        fallbackVideoId = video.id,
                    )
                    val streamVideoId = video.id.takeIf { it.isNotBlank() } ?: playbackVideoId
                    val savedProgress = watchProgressUiState.progressForVideo(
                        videoId = streamVideoId,
                        parentMetaId = meta.id,
                        seasonNumber = season,
                        episodeNumber = episode,
                    )
                        ?.takeUnless { it.isCompleted }
                    onPlay?.invoke(
                        meta.type,
                        streamVideoId,
                        meta.id,
                        meta.type,
                        meta.name,
                        meta.logo,
                        meta.poster,
                        meta.background,
                        season,
                        episode,
                        video.title,
                        video.thumbnail,
                        video.overview,
                        savedProgress?.lastPositionMs,
                    )
                }
                val onEpisodeManualPlayClick: (MetaVideo) -> Unit = { video ->
                    val meta = episodesMeta ?: meta
                    val season = video.season
                    val episode = video.episode
                    val playbackVideoId = buildPlaybackVideoId(
                        parentMetaId = meta.id,
                        seasonNumber = season,
                        episodeNumber = episode,
                        fallbackVideoId = video.id,
                    )
                    val streamVideoId = video.id.takeIf { it.isNotBlank() } ?: playbackVideoId
                    val savedProgress = watchProgressUiState.progressForVideo(
                        videoId = streamVideoId,
                        parentMetaId = meta.id,
                        seasonNumber = season,
                        episodeNumber = episode,
                    )
                        ?.takeUnless { it.isCompleted }
                    onPlayManually?.invoke(
                        meta.type,
                        streamVideoId,
                        meta.id,
                        meta.type,
                        meta.name,
                        meta.logo,
                        meta.poster,
                        meta.background,
                        season,
                        episode,
                        video.title,
                        video.thumbnail,
                        video.overview,
                        savedProgress?.lastPositionMs,
                    )
                }
                if (showShuffle && showShuffleButton) {
                    EpisodeShuffleSheet(
                        meta = meta,
                        settings = shuffleSettings,
                        onSave = saveShuffle,
                        watchedKeys = watchedUiState.watchedKeys,
                        progressEntries = watchProgressUiState.entries,
                        blurUnwatchedEpisodes = metaScreenSettingsUiState.blurUnwatchedEpisodes,
                        onDismiss = { showShuffle = false },
                        onPlay = onEpisodePlayClick,
                        onPlayManually = onEpisodeManualPlayClick.takeIf { showManualPlayOption },
                        onStartFromBeginning = { video ->
                            onPlay?.invoke(meta.type, video.id, meta.id, meta.type, meta.name, meta.logo,
                                meta.poster, meta.background, video.season, video.episode, video.title,
                                video.thumbnail, video.overview, 0L)
                        },
                    )
                }
                val listState = rememberLazyListState()
                val heroStretchState = rememberHeroStretchState(listState)
                val density = LocalDensity.current
                val safeAreaTopPx = with(density) {
                    WindowInsets.statusBars
                        .asPaddingValues()
                        .calculateTopPadding()
                        .toPx()
                }
                val heroHeightPx = rememberSaveable(meta.id) { mutableIntStateOf(0) }
                // Keep pixel-by-pixel list state reads out of this composition.
                val detailScrollOffsetPx = remember(listState, heroHeightPx) {
                    {
                        if (listState.firstVisibleItemIndex == 0) {
                            listState.firstVisibleItemScrollOffset.toFloat()
                        } else {
                            heroHeightPx.intValue.toFloat() + listState.firstVisibleItemScrollOffset
                        }
                    }
                }
                val heroScrollOffset = remember(detailScrollOffsetPx) {
                    { detailScrollOffsetPx().toInt() }
                }
                val isHeroCollapsed = remember(listState, heroHeightPx, safeAreaTopPx) {
                    derivedStateOf {
                        if (listState.firstVisibleItemIndex > 0) {
                            true
                        } else {
                            val measuredHeroHeightPx = heroHeightPx.intValue
                            val thresholdPx = (measuredHeroHeightPx - safeAreaTopPx).coerceAtLeast(0f)
                            measuredHeroHeightPx > 0 && detailScrollOffsetPx() > thresholdPx
                        }
                    }
                }
                val heroTrailerSourceUrl = heroTrailerPlaybackSource
                    ?.videoUrl
                    ?.takeIf { it.isNotBlank() && heroTrailerPlaybackEnabled && !heroTrailerFinished && !isLeavingDetails }
                val heroTrailerSourceAudioUrl = heroTrailerPlaybackSource
                    ?.audioUrl
                    ?.takeIf { heroTrailerSourceUrl != null && it.isNotBlank() }
                val heroTrailerPlayWhenReady = heroTrailerSourceUrl != null &&
                    !isLeavingDetails &&
                    !isHeroCollapsed.value
                val headerTarget = if (isHeroCollapsed.value) 1f else 0f
                val headerProgressState = animateFloatAsState(
                    targetValue = headerTarget,
                    animationSpec = tween(
                        durationMillis = if (headerTarget > 0f) 150 else 100,
                        easing = LinearOutSlowInEasing,
                    ),
                    label = "detail_floating_header_progress",
                )
                val headerProgressProvider = remember(headerProgressState) {
                    { headerProgressState.value }
                }
                val animatedShowHeroBackButton by remember(headerProgressState) {
                    derivedStateOf { headerProgressState.value <= 0.05f }
                }
                val showHeroBackButton = if (isDesktop) {
                    !isHeroCollapsed.value
                } else {
                    animatedShowHeroBackButton
                }
                val headerInteractive by remember(headerProgressState) {
                    derivedStateOf { headerProgressState.value > 0.05f }
                }

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val colorScheme = MaterialTheme.colorScheme
                    val screenMaxWidth = maxWidth
                    val isTablet = screenMaxWidth >= 720.dp
                    val useDesktopDetailLayout = isDesktop && screenMaxWidth >= 1000.dp
                    val viewportHeight = maxHeight
                    val desktopPageHorizontalPadding = desktopPageHorizontalPaddingForWidth(screenMaxWidth.value)
                    val contentHorizontalPadding = if (isDesktop) {
                        desktopPageHorizontalPadding
                    } else if (isTablet) {
                        32.dp
                    } else {
                        18.dp
                    }
                    val contentMaxWidth = detailTabletContentMaxWidth(screenMaxWidth, isTablet)
                    val backdropUrl = meta.background ?: meta.poster
                    val backgroundMode = metaScreenSettingsUiState.backgroundMode
                    val dominantColorEnabled = backgroundMode == MetaScreenBackgroundMode.DominantColor &&
                        deferredMetaWorkAllowed &&
                        !backdropUrl.isNullOrBlank()
                    val adaptiveScrollbarColorEnabled = useDesktopDetailLayout &&
                        deferredMetaWorkAllowed &&
                        !backdropUrl.isNullOrBlank()
                    val backdropColorExtractionEnabled = dominantColorEnabled || adaptiveScrollbarColorEnabled
                    var dominantBackdropPainter by remember(meta.id, backdropUrl) {
                        mutableStateOf<Painter?>(null)
                    }
                    var dominantBackdropImageBitmap by remember(meta.id, backdropUrl) {
                        mutableStateOf<ImageBitmap?>(null)
                    }
                    val dominantImageBitmapColorState = rememberDominantColorState(
                        defaultColor = colorScheme.background,
                        defaultOnColor = colorScheme.onBackground,
                    )
                    val dominantPainterColorState = rememberPainterDominantColorState(
                        defaultColor = colorScheme.background,
                        defaultOnColor = colorScheme.onBackground,
                    )
                    LaunchedEffect(backdropColorExtractionEnabled, dominantBackdropImageBitmap, dominantBackdropPainter) {
                        val imageBitmap = dominantBackdropImageBitmap
                        val painter = dominantBackdropPainter
                        if (backdropColorExtractionEnabled) {
                            when {
                                imageBitmap != null -> runCatching {
                                    dominantImageBitmapColorState.updateFrom(imageBitmap)
                                }
                                painter != null -> runCatching {
                                    dominantPainterColorState.updateFrom(painter)
                                }
                            }
                        }
                    }
                    val extractedDominantColor = if (dominantBackdropImageBitmap != null) {
                        dominantImageBitmapColorState.color
                    } else {
                        dominantPainterColorState.color
                    }
                    val dominantBackdropTargetColor = if (dominantColorEnabled) {
                        dominantBackdropBlendColor(extractedDominantColor, colorScheme.background)
                    } else {
                        colorScheme.background
                    }
                    val dominantBackdropColor by animateColorAsState(
                        targetValue = dominantBackdropTargetColor,
                        animationSpec = tween(
                            durationMillis = 320,
                            easing = LinearOutSlowInEasing,
                        ),
                        label = "detail_dominant_backdrop_color",
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .detailsContentReveal(metaScreenSettingsUiState.posterTransitionEnabled),
                    ) {
                        when (backgroundMode) {
                            MetaScreenBackgroundMode.Normal -> Unit
                            MetaScreenBackgroundMode.Cinematic -> if (!useDesktopDetailLayout && deferredMetaWorkAllowed && backdropUrl != null) {
                                AsyncImage(
                                    model = if (isDesktop) originalTmdbImageUrl(backdropUrl) else backdropUrl,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .blur(30.dp),
                                    contentScale = ContentScale.Crop,
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            colorScheme.background.copy(
                                                alpha = if (isDesktop) 0.48f else 0.92f,
                                            ),
                                        ),
                                )
                            }
                            MetaScreenBackgroundMode.DominantColor -> if (deferredMetaWorkAllowed) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(dominantBackdropColor),
                                )
                            }
                        }
                        if (useDesktopDetailLayout) {
                            DesktopDetailBackdrop(
                                meta = meta,
                                heroTrailerSourceUrl = heroTrailerSourceUrl,
                                heroTrailerSourceAudioUrl = heroTrailerSourceAudioUrl,
                                heroTrailerReady = heroTrailerReady,
                                heroTrailerPlayWhenReady = heroTrailerPlayWhenReady,
                                heroTrailerMuted = heroTrailerMuted,
                                heroGradientColor = dominantBackdropColor.takeIf { dominantColorEnabled },
                                onBackdropLoaded = { painter -> dominantBackdropPainter = painter },
                                onHeroTrailerReady = {
                                    if (!heroTrailerFinished) heroTrailerReady = true
                                },
                                onHeroTrailerEnded = {
                                    heroTrailerReady = false
                                    heroTrailerFinished = true
                                },
                                onHeroTrailerError = {
                                    heroTrailerReady = false
                                    heroTrailerFinished = true
                                },
                            )

                            if (backgroundMode == MetaScreenBackgroundMode.Cinematic) {
                                DesktopDetailBackdrop(
                                    meta = meta,
                                    heroTrailerSourceUrl = null,
                                    heroTrailerSourceAudioUrl = null,
                                    heroTrailerReady = false,
                                    heroTrailerPlayWhenReady = false,
                                    heroTrailerMuted = true,
                                    blurBackdrop = true,
                                    onHeroTrailerReady = {},
                                    onHeroTrailerEnded = {},
                                    onHeroTrailerError = {},
                                    modifier = Modifier
                                        .zIndex(0.25f)
                                        .graphicsLayer {
                                            alpha = detailScrolledBackgroundProgress(
                                                scrollOffsetPx = detailScrollOffsetPx(),
                                                heroHeightPx = heroHeightPx.intValue,
                                            )
                                        },
                                )
                            }

                            val scrolledBackgroundColor = if (dominantColorEnabled) {
                                dominantBackdropColor
                            } else {
                                colorScheme.background
                            }
                            Box(
                                modifier = Modifier
                                    .zIndex(0.5f)
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        alpha = detailScrolledBackgroundAlpha(
                                            scrollOffsetPx = detailScrollOffsetPx(),
                                            heroHeightPx = heroHeightPx.intValue,
                                            maxAlpha = if (backgroundMode == MetaScreenBackgroundMode.Cinematic) {
                                                DetailScrolledBackgroundCinematicMaxAlpha
                                            } else {
                                                DetailScrolledBackgroundDefaultMaxAlpha
                                            },
                                        )
                                    }
                                    .background(scrolledBackgroundColor),
                            )
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .windowsSmoothWheelScroll(listState)
                                .nestedScroll(heroStretchState.nestedScrollConnection)
                                .zIndex(1f),
                        ) {
                            if (useDesktopDetailLayout) {
                                item(
                                    key = "detail-desktop-hero",
                                    contentType = "detail-hero",
                                ) {
                                    DesktopDetailHero(
                                        meta = meta,
                                        viewportHeight = viewportHeight,
                                        showOverallRatings = metaScreenSettingsUiState.showOverallRatings,
                                        isMdbListActive = mdbListSettings.isActive,
                                        playButtonLabel = playButtonLabel,
                                        isPrimaryPlayEnabled = isPrimaryPlayEnabled,
                                        isPrimaryPlayable = notOutLabel == null,
                                        isSaved = isSaved,
                                        isWatched = isWatched,
                                        onHeightChanged = { heroHeightPx.intValue = it },
                                        heroTrailerSourceUrl = heroTrailerSourceUrl,
                                        heroTrailerReady = heroTrailerReady,
                                        heroTrailerMuted = heroTrailerMuted,
                                        onHeroTrailerMuteToggle = {
                                            HeroTrailerAudioState.toggleMuted()
                                        },
                                        onPlayClick = onPrimaryPlayClick,
                                        onPlayLongClick = if (showManualPlayOption) onPrimaryPlayLongClick else null,
                                        onShuffleClick = if (showShuffleButton) ({
                                            if (shuffleSettings.enabled) saveShuffle(shuffleSettings.copy(enabled = false)) else showShuffle = true
                                        }) else null,
                                        shuffleEnabled = shuffleSettings.enabled,
                                        onWatchedClick = toggleWatched,
                                        onDownloadClick = if (hasEpisodes && AppFeaturePolicy.downloadsEnabled) {
                                            { showDownloadPicker = true }
                                        } else null,
                                        onSaveClick = toggleSaved,
                                        onSaveLongClick = openLibraryListPicker,
                                        isNotifySubscribed = isNotifySubscribed,
                                        onNotifyClick = toggleEpisodeNotifications,
                                        onShareClick = { shareDetail(meta, null) },
                                    )
                                }
                                configuredMetaSectionItems(
                                    settings = metaScreenSettingsUiState.copy(
                                        items = metaScreenSettingsUiState.items.filterNot {
                                            it.key in desktopHeroOwnedMetaSectionKeys
                                        },
                                    ),
                                    isMdbListActive = mdbListSettings.isActive,
                                    meta = meta,
                                    isTablet = true,
                                    contentHorizontalPadding = desktopPageHorizontalPadding,
                                    contentMaxWidth = Dp.Unspecified,
                                    playButtonLabel = playButtonLabel,
                                    isPrimaryPlayEnabled = isPrimaryPlayEnabled,
                                    isPrimaryPlayable = notOutLabel == null,
                                    isSaved = isSaved,
                                    isWatched = isWatched,
                                    onPrimaryPlayClick = onPrimaryPlayClick,
                                    onShuffleClick = if (showShuffleButton) ({
                                        if (shuffleSettings.enabled) saveShuffle(shuffleSettings.copy(enabled = false)) else showShuffle = true
                                    }) else null,
                                    shuffleEnabled = shuffleSettings.enabled,
                                    isNotifySubscribed = isNotifySubscribed,
                                    onPrimaryPlayLongClick = onPrimaryPlayLongClick,
                                    onSaveClick = toggleSaved,
                                    onSaveLongClick = openLibraryListPicker,
                                    onWatchedClick = toggleWatched,
                                    onNotifyClick = toggleEpisodeNotifications,
                                    onDownloadClick = { showDownloadPicker = true },
                                    showManualPlayOption = showManualPlayOption,
                                    preferredEpisodeSeasonNumber = if (isOtherSeason) otherSeasonAction?.seasonNumber
                                        else focusedEpisode?.season ?: seriesAction?.seasonNumber,
                                    preferredEpisodeNumber = if (isOtherSeason) otherSeasonAction?.episodeNumber
                                        else focusedEpisode?.episode ?: seriesAction?.episodeNumber,
                                    hasProductionSection = hasProductionSection,
                                    hasTrailersSection = hasTrailersSection,
                                    hasEpisodes = hasEpisodes,
                                    hasAdditionalInfoSection = hasAdditionalInfoSection,
                                    hasCollectionSection = hasCollectionSection,
                                    hasMoreLikeThisSection = hasMoreLikeThisSection,
                                    episodeImdbRatings = episodeImdbRatings,
                                    episodeListGroupedEpisodes = episodeListGroupedEpisodes,
                                    episodeListSeasons = episodeListSeasons,
                                    episodeListCurrentSeason = currentEpisodeListSeason,
                                    onEpisodeListSeasonSelect = { selectedEpisodeListSeason = it },
                                    episodeListRanges = listEpisodeRanges,
                                    episodeListRange = listEpisodeRange,
                                    onEpisodeListRangeSelect = { listRangeOverride = it },
                                    onTrailerClick = resolveTrailer,
                                    progressByVideoId = episodesProgress,
                                    seasonsUi = seasonsUi,
                                    watchedKeys = watchedUiState.watchedKeys,
                                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                    blurUnwatchedEpisodes = metaScreenSettingsUiState.blurUnwatchedEpisodes,
                                    onEpisodeClick = onEpisodePlayClick,
                                    onEpisodeLongPress = { video ->
                                        selectedEpisodeZoomAnchor = PosterZoomAnchorHolder.consume()
                                        selectedEpisodeForActions = video
                                    },
                                    onSeasonLongPress = { season -> selectedSeasonForActions = season },
                                    onOpenMeta = onOpenMeta,
                                    onCastClick = onCastClick,
                                    onCompanyClick = onCompanyClick,
                                    sharedTransitionScope = sharedTransitionScope,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                )
                            } else {
                                item(
                                    key = "detail-hero",
                                    contentType = "detail-hero",
                                ) {
                                    DetailHero(
                                        meta = meta,
                                        isTablet = isTablet,
                                        contentMaxWidth = contentMaxWidth,
                                        viewportHeight = viewportHeight,
                                        scrollOffset = heroScrollOffset,
                                        stretchPx = { heroStretchState.stretchPx },
                                        onHeightChanged = { heroHeightPx.intValue = it },
                                        heroTrailerSourceUrl = heroTrailerSourceUrl,
                                        heroTrailerSourceAudioUrl = heroTrailerSourceAudioUrl,
                                        heroTrailerReady = heroTrailerReady,
                                        heroTrailerPlayWhenReady = { heroTrailerPlayWhenReady },
                                        heroTrailerMuted = heroTrailerMuted,
                                        heroGradientColor = dominantBackdropColor.takeIf { dominantColorEnabled },
                                        onBackdropLoaded = { painter, imageBitmap ->
                                            dominantBackdropPainter = painter
                                            dominantBackdropImageBitmap = imageBitmap
                                        },
                                        onHeroTrailerMuteToggle = {
                                            HeroTrailerAudioState.toggleMuted()
                                        },
                                        onHeroTrailerReady = {
                                            if (!heroTrailerFinished) {
                                                heroTrailerReady = true
                                            }
                                        },
                                        onHeroTrailerEnded = {
                                            heroTrailerReady = false
                                            heroTrailerFinished = true
                                        },
                                        onHeroTrailerError = {
                                            heroTrailerReady = false
                                            heroTrailerFinished = true
                                        },
                                    )
                                }

                                configuredMetaSectionItems(
                                    settings = metaScreenSettingsUiState,
                                    isMdbListActive = mdbListSettings.enabled && mdbListSettings.hasApiKey,
                                    meta = meta,
                                    isTablet = isTablet,
                                    contentHorizontalPadding = contentHorizontalPadding,
                                    contentMaxWidth = if (isTablet) contentMaxWidth else Dp.Unspecified,
                                    playButtonLabel = playButtonLabel,
                                    isPrimaryPlayEnabled = isPrimaryPlayEnabled,
                                    isPrimaryPlayable = notOutLabel == null,
                                    isSaved = isSaved,
                                    isWatched = isWatched,
                                    onShuffleClick = if (showShuffleButton) ({
                                        if (shuffleSettings.enabled) saveShuffle(shuffleSettings.copy(enabled = false)) else showShuffle = true
                                    }) else null,
                                    shuffleEnabled = shuffleSettings.enabled,
                                    onPrimaryPlayClick = onPrimaryPlayClick,
                                    onPrimaryPlayLongClick = onPrimaryPlayLongClick,
                                    onSaveClick = toggleSaved,
                                    onSaveLongClick = openLibraryListPicker,
                                    onWatchedClick = toggleWatched,
                                    isNotifySubscribed = isNotifySubscribed,
                                    onNotifyClick = toggleEpisodeNotifications,
                                    onDownloadClick = { showDownloadPicker = true },
                                    showManualPlayOption = showManualPlayOption,
                                    preferredEpisodeSeasonNumber = if (isOtherSeason) otherSeasonAction?.seasonNumber
                                        else focusedEpisode?.season ?: seriesAction?.seasonNumber,
                                    preferredEpisodeNumber = if (isOtherSeason) otherSeasonAction?.episodeNumber
                                        else focusedEpisode?.episode ?: seriesAction?.episodeNumber,
                                    hasProductionSection = hasProductionSection,
                                    hasTrailersSection = hasTrailersSection,
                                    hasEpisodes = hasEpisodes,
                                    hasAdditionalInfoSection = hasAdditionalInfoSection,
                                    hasCollectionSection = hasCollectionSection,
                                    hasMoreLikeThisSection = hasMoreLikeThisSection,
                                    episodeImdbRatings = episodeImdbRatings,
                                    episodeListGroupedEpisodes = episodeListGroupedEpisodes,
                                    episodeListSeasons = episodeListSeasons,
                                    episodeListCurrentSeason = currentEpisodeListSeason,
                                    onEpisodeListSeasonSelect = { selectedEpisodeListSeason = it },
                                    episodeListRanges = listEpisodeRanges,
                                    episodeListRange = listEpisodeRange,
                                    onEpisodeListRangeSelect = { listRangeOverride = it },
                                    onTrailerClick = resolveTrailer,
                                    progressByVideoId = episodesProgress,
                                    seasonsUi = seasonsUi,
                                    watchedKeys = watchedUiState.watchedKeys,
                                    blurUnwatchedEpisodes = metaScreenSettingsUiState.blurUnwatchedEpisodes,
                                    onEpisodeClick = onEpisodePlayClick,
                                    onEpisodeLongPress = { video -> selectedEpisodeForActions = video },
                                    onSeasonLongPress = { season -> selectedSeasonForActions = season },
                                    onOpenMeta = onOpenMeta,
                                    onCastClick = onCastClick,
                                    onCompanyClick = onCompanyClick,
                                    sharedTransitionScope = sharedTransitionScope,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                )

                                item(key = "detail-bottom-spacer") {
                                    Spacer(modifier = Modifier.height(nuvioSafeBottomPadding(32.dp)))
                                }
                            }

                            item(
                                key = "detail-bottom-spacer",
                                contentType = "detail-spacer",
                            ) {
                                Spacer(modifier = Modifier.height(nuvioSafeBottomPadding(32.dp)))
                            }
                        }
                        NuvioDesktopVerticalScrollbar(
                            state = listState,
                            backgroundColor = extractedDominantColor.takeIf { adaptiveScrollbarColorEnabled },
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .padding(vertical = 8.dp, horizontal = 4.dp)
                                .zIndex(2f),
                        )

                        if (!useDesktopDetailLayout && backgroundMode.usesBackdropBackground &&
                            deferredMetaWorkAllowed && heroHeightPx.intValue > 0
                        ) {
                            val blendColor = dominantBackdropColor.takeIf { dominantColorEnabled }
                                ?: colorScheme.background
                            Box(
                                modifier = Modifier
                                    .zIndex(0.5f)
                                    .fillMaxWidth()
                                    .height(132.dp)
                                    .graphicsLayer {
                                        translationY = heroHeightPx.intValue.toFloat() - detailScrollOffsetPx()
                                    }
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                blendColor.copy(alpha = 0.98f),
                                                blendColor.copy(alpha = 0.84f),
                                                blendColor.copy(alpha = 0.52f),
                                                Color.Transparent,
                                            ),
                                        ),
                                )
                            )
                        }

                        if (!isDesktop && !useDesktopDetailLayout && showHeroBackButton) {
                            NuvioBackButton(
                                onClick = onBackFromDetails,
                                modifier = Modifier.padding(
                                    start = 12.dp,
                                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp,
                                ).zIndex(2f),
                                containerColor = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onBackground,
                            )
                        }

                        if (isDesktop) {
                            NuvioBackButton(
                                onClick = onBackFromDetails,
                                modifier = Modifier
                                    .statusBarsPadding()
                                    .padding(start = desktopPageHorizontalPadding, top = 32.dp)
                                    .zIndex(2f),
                                containerColor = Color.Black.copy(alpha = 0.34f),
                                showContainerOnDesktop = true,
                                contentColor = MaterialTheme.colorScheme.onBackground,
                                buttonSize = 48.dp,
                                iconSize = 24.dp,
                            )
                        }

                        if (!isDesktop) {
                            DetailFloatingHeader(
                                meta = meta,
                                isSaved = isSaved,
                                progressProvider = headerProgressProvider,
                                interactive = headerInteractive,
                                backgroundColor = dominantBackdropColor.takeIf { dominantColorEnabled },
                                onBack = onBackFromDetails,
                                onToggleSaved = toggleSaved,
                                modifier = Modifier.zIndex(2f),
                            )
                        }

                        selectedEpisodeForActions
                            ?.takeIf { selectedEpisodeZoomAnchor == null }
                            ?.let { selectedEpisode ->
                            val meta = episodesMeta ?: meta
                            val isSelectedEpisodeWatched = remember(meta, selectedEpisode, watchedUiState.watchedKeys, episodesProgress) {
                                isEpisodeWatchedForActions(
                                    meta = meta,
                                    episode = selectedEpisode,
                                    watchedKeys = watchedUiState.watchedKeys,
                                    progressByVideoId = episodesProgress,
                                )
                            }
                            val previousEpisodes = remember(meta, selectedEpisode, todayIsoDate) {
                                meta.previousReleasedEpisodesBefore(
                                    target = selectedEpisode,
                                    todayIsoDate = todayIsoDate,
                                )
                            }
                            val seasonEpisodes = remember(meta, selectedEpisode, todayIsoDate) {
                                meta.releasedEpisodesForSeason(
                                    seasonNumber = selectedEpisode.season,
                                    todayIsoDate = todayIsoDate,
                                )
                            }
                            val arePreviousEpisodesWatched = remember(previousEpisodes, watchedUiState.watchedKeys, episodesProgress) {
                                areEpisodesWatchedForActions(
                                    meta = meta,
                                    episodes = previousEpisodes,
                                    watchedKeys = watchedUiState.watchedKeys,
                                    progressByVideoId = episodesProgress,
                                )
                            }
                            val isSeasonWatched = remember(seasonEpisodes, watchedUiState.watchedKeys, episodesProgress) {
                                areEpisodesWatchedForActions(
                                    meta = meta,
                                    episodes = seasonEpisodes,
                                    watchedKeys = watchedUiState.watchedKeys,
                                    progressByVideoId = episodesProgress,
                                )
                            }
                            EpisodeWatchedActionSheet(
                                episode = selectedEpisode,
                                seasonLabel = selectedEpisode.seasonForDisplay?.let {
                                    stringResource(Res.string.episodes_season, it)
                                } ?: stringResource(Res.string.episodes_specials),
                                isEpisodeWatched = isSelectedEpisodeWatched,
                                canMarkPreviousEpisodes = previousEpisodes.isNotEmpty(),
                                arePreviousEpisodesWatched = arePreviousEpisodesWatched,
                                isSeasonWatched = isSeasonWatched,
                                onDismiss = { selectedEpisodeForActions = null },
                                onToggleWatched = {
                                    WatchingActions.toggleEpisodeWatched(
                                        meta = meta,
                                        episode = selectedEpisode,
                                        isCurrentlyWatched = isSelectedEpisodeWatched,
                                    )
                                },
                                onTogglePreviousWatched = {
                                    WatchingActions.togglePreviousEpisodesWatched(
                                        meta = meta,
                                        episodes = previousEpisodes,
                                        areCurrentlyWatched = arePreviousEpisodesWatched,
                                    )
                                },
                                onToggleSeasonWatched = {
                                    WatchingActions.toggleSeasonWatched(
                                        meta = meta,
                                        episodes = seasonEpisodes,
                                        areCurrentlyWatched = isSeasonWatched,
                                    )
                                },
                                showPlayManually = showManualPlayOption,
                                onPlayManually = {
                                    onEpisodeManualPlayClick(selectedEpisode)
                                },
                                onShare = if (selectedEpisode.episode != null) {
                                    { shareDetail(meta, selectedEpisode) }
                                } else {
                                    null
                                },
                            )
                        }

                        selectedSeasonForActions?.let { selectedSeason ->
                            val meta = episodesMeta ?: meta
                            val seasonLabel = selectedSeasonLabel(meta.seasonForDisplay(selectedSeason) ?: selectedSeason)
                            val seasonEpisodes = remember(meta, selectedSeason, todayIsoDate) {
                                meta.releasedEpisodesForSeason(
                                    seasonNumber = selectedSeason,
                                    todayIsoDate = todayIsoDate,
                                )
                            }
                            val previousSeasonEpisodes = remember(meta, selectedSeason, todayIsoDate) {
                                val normalizedSelectedSeason = selectedSeason.coerceAtLeast(0)
                                meta.releasedPlayableEpisodes(todayIsoDate)
                                    .filter { episode ->
                                        val season = episode.season?.coerceAtLeast(0) ?: 0
                                        season > 0 && season < normalizedSelectedSeason
                                    }
                            }
                            val isSeasonWatched = remember(seasonEpisodes, watchedUiState.watchedKeys, episodesProgress) {
                                areEpisodesWatchedForActions(
                                    meta = meta,
                                    episodes = seasonEpisodes,
                                    watchedKeys = watchedUiState.watchedKeys,
                                    progressByVideoId = episodesProgress,
                                )
                            }
                            val canMarkPreviousSeasons = remember(previousSeasonEpisodes, watchedUiState.watchedKeys, episodesProgress) {
                                previousSeasonEpisodes.any { episode ->
                                    !isEpisodeWatchedForActions(
                                        meta = meta,
                                        episode = episode,
                                        watchedKeys = watchedUiState.watchedKeys,
                                        progressByVideoId = episodesProgress,
                                    )
                                }
                            }
                            SeasonWatchedActionSheet(
                                seasonLabel = seasonLabel,
                                isSeasonWatched = isSeasonWatched,
                                canMarkPreviousSeasons = canMarkPreviousSeasons,
                                onDismiss = { selectedSeasonForActions = null },
                                onToggleSeasonWatched = {
                                    WatchingActions.toggleSeasonWatched(
                                        meta = meta,
                                        episodes = seasonEpisodes,
                                        areCurrentlyWatched = isSeasonWatched,
                                    )
                                },
                                onMarkPreviousSeasonsWatched = {
                                    WatchingActions.togglePreviousEpisodesWatched(
                                        meta = meta,
                                        episodes = previousSeasonEpisodes,
                                        areCurrentlyWatched = false,
                                    )
                                },
                            )
                        }

                        if (inAppTrailerPlaybackEnabled) {
                            TrailerPlayerPopup(
                                visible = selectedTrailer != null,
                                trailerTitle = selectedTrailer?.displayName ?: selectedTrailer?.name.orEmpty(),
                                trailerType = selectedTrailer?.type.orEmpty(),
                                contentTitle = meta.name,
                                playbackSource = trailerPlaybackSource,
                                isLoading = trailerLoading,
                                errorMessage = trailerErrorMessage,
                                onDismiss = {
                                    trailerRequestToken += 1
                                    trailerLoading = false
                                    trailerPlaybackSource = null
                                    trailerErrorMessage = null
                                    selectedTrailer = null
                                },
                                onRetry = selectedTrailer?.let { trailer ->
                                    { resolveTrailer(trailer) }
                                },
                            )
                        }

                        TrackingListPickerDialog(
                            visible = showLibraryListPicker,
                            title = meta.name,
                            tabs = pickerTabs,
                            membership = pickerMembership,
                            isPending = pickerPending,
                            errorMessage = pickerError,
                            onToggle = { listKey ->
                                pickerMembership = toggleTrackingLibraryMembership(
                                    tabs = pickerTabs,
                                    membership = pickerMembership,
                                    key = listKey,
                                )
                            },
                            onDismiss = {
                                if (!pickerPending) {
                                    showLibraryListPicker = false
                                }
                            },
                            onSave = {
                                detailsScope.launch {
                                    pickerPending = true
                                    pickerError = null
                                    val item = meta.toLibraryItem(savedAtEpochMs = 0L)
                                    val desiredMembership = pickerMembership.toMap()
                                    val applyMembership: suspend (Set<TrackingProviderId>) ->
                                        TrackingMembershipApplyResult = { confirmedProviders ->
                                        LibraryRepository.applyMembershipChanges(
                                            item = item,
                                            desiredMembership = desiredMembership,
                                            confirmedRemovalProviders = confirmedProviders,
                                        )
                                    }
                                    val completeMembershipUpdate: suspend (TrackingMembershipApplyResult) -> Unit = { result ->
                                        showTrackingMembershipRewriteFeedback(result)
                                        showLibraryListPicker = false
                                    }
                                    executeTrackingMembershipOperation(
                                        operation = { applyMembership(emptySet()) },
                                        onSuccess = { result ->
                                            if (result.requiresRemovalConfirmation) {
                                                pendingTrackingRemoval = PendingTrackingMembershipRemoval(
                                                    itemTitle = item.name,
                                                    confirmations = result.requiredRemovalConfirmations,
                                                    retry = applyMembership,
                                                    onApplied = completeMembershipUpdate,
                                                    onFailure = { error ->
                                                        pickerError = error.message
                                                            ?: trackingListsUpdateFailedMessage
                                                    },
                                                )
                                            } else {
                                                completeMembershipUpdate(result)
                                            }
                                        },
                                        onFailure = { error ->
                                            pickerError = error.message ?: trackingListsUpdateFailedMessage
                                        },
                                    )
                                    pickerPending = false
                                }
                            },
                        )

                        TrackingMembershipRemovalConfirmationHost(
                            pending = pendingTrackingRemoval,
                            onPendingChange = { pendingTrackingRemoval = it },
                        )

                        displayedMeta?.let { downloadMeta ->
                            if (showDownloadPicker) {
                                EpisodeDownloadSheet(
                                    meta = downloadMeta,
                                    onDismiss = { showDownloadPicker = false },
                                )
                            }
                        }

                    }
                }
            }
        }

        if (displayedMeta == null) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val loadingBackButtonStartPadding = if (isDesktop) {
                    desktopPageHorizontalPaddingForWidth(maxWidth.value)
                } else {
                    12.dp
                }
                val loadingBackButtonTopPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + if (isDesktop) {
                    32.dp
                } else {
                    8.dp
                }
                NuvioBackButton(
                    onClick = onBack,
                    modifier = Modifier.padding(
                        start = loadingBackButtonStartPadding,
                        top = loadingBackButtonTopPadding,
                    ),
                    containerColor = if (isDesktop) Color.Black.copy(alpha = 0.34f) else Color.Transparent,
                    showContainerOnDesktop = isDesktop,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    buttonSize = if (isDesktop) 48.dp else 40.dp,
                    iconSize = 24.dp,
                )
            }
        }
        }

        val meta = episodesMeta
        val selectedEpisode = selectedEpisodeForActions
        val zoomAnchor = selectedEpisodeZoomAnchor
        if (meta != null && selectedEpisode != null && zoomAnchor != null) {
            val todayIsoDate = CurrentDateProvider.todayIsoDate()
            val isSelectedEpisodeWatched = remember(meta, selectedEpisode, watchedUiState.watchedKeys, episodesProgress) {
                isEpisodeWatchedForActions(
                    meta = meta,
                    episode = selectedEpisode,
                    watchedKeys = watchedUiState.watchedKeys,
                    progressByVideoId = episodesProgress,
                )
            }
            val previousEpisodes = remember(meta, selectedEpisode, todayIsoDate) {
                meta.previousReleasedEpisodesBefore(
                    target = selectedEpisode,
                    todayIsoDate = todayIsoDate,
                )
            }
            val seasonEpisodes = remember(meta, selectedEpisode, todayIsoDate) {
                meta.releasedEpisodesForSeason(
                    seasonNumber = selectedEpisode.season,
                    todayIsoDate = todayIsoDate,
                )
            }
            val arePreviousEpisodesWatched = remember(previousEpisodes, watchedUiState.watchedKeys, episodesProgress) {
                areEpisodesWatchedForActions(
                    meta = meta,
                    episodes = previousEpisodes,
                    watchedKeys = watchedUiState.watchedKeys,
                    progressByVideoId = episodesProgress,
                )
            }
            val isSeasonWatched = remember(seasonEpisodes, watchedUiState.watchedKeys, episodesProgress) {
                areEpisodesWatchedForActions(
                    meta = meta,
                    episodes = seasonEpisodes,
                    watchedKeys = watchedUiState.watchedKeys,
                    progressByVideoId = episodesProgress,
                )
            }
            val seasonLabel = selectedEpisode.seasonForDisplay?.let {
                stringResource(Res.string.episodes_season, it)
            } ?: stringResource(Res.string.episodes_specials)
            NuvioPosterZoomActionOverlay(
                imageUrl = zoomAnchor.imageUrl ?: selectedEpisode.thumbnail ?: meta.background ?: meta.poster,
                title = selectedEpisode.title,
                subtitle = localizedSeasonEpisodeCode(selectedEpisode.seasonForDisplay, selectedEpisode.episode) ?: seasonLabel,
                isWatched = isSelectedEpisodeWatched,
                blurred = metaScreenSettingsUiState.blurUnwatchedEpisodes && !isSelectedEpisodeWatched,
                depthSurface = NuvioCardDepthSurface.EpisodeCards,
                anchor = zoomAnchor,
                actions = buildList {
                    add(
                        PosterZoomOverlayAction(
                            icon = Icons.Default.CheckCircle,
                            label = if (isSelectedEpisodeWatched) {
                                stringResource(Res.string.episode_mark_unwatched)
                            } else {
                                stringResource(Res.string.episode_mark_watched)
                            },
                            onSelected = {
                                WatchingActions.toggleEpisodeWatched(
                                    meta = meta,
                                    episode = selectedEpisode,
                                    isCurrentlyWatched = isSelectedEpisodeWatched,
                                )
                            },
                        ),
                    )
                    if (previousEpisodes.isNotEmpty()) {
                        add(
                            PosterZoomOverlayAction(
                                icon = Icons.Default.DoneAll,
                                label = if (arePreviousEpisodesWatched) {
                                    stringResource(Res.string.episode_mark_previous_unwatched)
                                } else {
                                    stringResource(Res.string.episode_mark_previous_watched)
                                },
                                onSelected = {
                                    WatchingActions.togglePreviousEpisodesWatched(
                                        meta = meta,
                                        episodes = previousEpisodes,
                                        areCurrentlyWatched = arePreviousEpisodesWatched,
                                    )
                                },
                            ),
                        )
                    }
                    add(
                        PosterZoomOverlayAction(
                            icon = Icons.Default.PlaylistAddCheckCircle,
                            label = if (isSeasonWatched) {
                                stringResource(Res.string.episode_mark_season_unwatched, seasonLabel)
                            } else {
                                stringResource(Res.string.episode_mark_season_watched, seasonLabel)
                            },
                            onSelected = {
                                WatchingActions.toggleSeasonWatched(
                                    meta = meta,
                                    episodes = seasonEpisodes,
                                    areCurrentlyWatched = isSeasonWatched,
                                )
                            },
                        ),
                    )
                    if (onPlayManually != null && StreamAutoPlayPolicy.isEffectivelyEnabled(playerSettingsUiState)) {
                        add(
                            PosterZoomOverlayAction(
                                icon = Icons.Default.PlayArrow,
                                label = stringResource(Res.string.play_manually),
                                onSelected = {
                                    val playbackVideoId = buildPlaybackVideoId(
                                        parentMetaId = meta.id,
                                        seasonNumber = selectedEpisode.season,
                                        episodeNumber = selectedEpisode.episode,
                                        fallbackVideoId = selectedEpisode.id,
                                    )
                                    val streamVideoId = selectedEpisode.id.takeIf { it.isNotBlank() } ?: playbackVideoId
                                    val savedProgress = episodesProgress[streamVideoId]
                                        ?.takeUnless { it.isCompleted }
                                    onPlayManually.invoke(
                                        meta.type,
                                        streamVideoId,
                                        meta.id,
                                        meta.type,
                                        meta.name,
                                        meta.logo,
                                        meta.poster,
                                        meta.background,
                                        selectedEpisode.season,
                                        selectedEpisode.episode,
                                        selectedEpisode.title,
                                        selectedEpisode.thumbnail,
                                        selectedEpisode.overview,
                                        savedProgress?.lastPositionMs,
                                    )
                                },
                            ),
                        )
                    }
                    if (selectedEpisode.episode != null) {
                        add(
                            PosterZoomOverlayAction(
                                icon = DetailShareIcon,
                                label = stringResource(Res.string.details_share_episode),
                                onSelected = { shareDetail(meta, selectedEpisode) },
                            ),
                        )
                    }
                },
                hazeState = episodeOverlayHazeState,
                onDismissed = {
                    selectedEpisodeForActions = null
                    selectedEpisodeZoomAnchor = null
                },
            )
        }
    }
}

private fun MetaDetails.isSeriesLikeForEpisodeRatings(): Boolean {
    val normalizedType = type.trim().lowercase()
    val hasNumberedEpisodes = videos.any { it.season != null && it.episode != null }
    return hasNumberedEpisodes && normalizedType in setOf("series", "show", "tv", "tvshow")
}

@Composable
private fun selectedSeasonLabel(season: Int): String =
    if (season == 0) {
        stringResource(Res.string.episodes_specials)
    } else {
        stringResource(Res.string.episodes_season, season)
    }

private fun isEpisodeWatchedForActions(
    meta: MetaDetails,
    episode: MetaVideo,
    watchedKeys: Set<String>,
    progressByVideoId: Map<String, WatchProgressEntry>,
): Boolean {
    val episodeVideoId = buildPlaybackVideoId(
        parentMetaId = meta.id,
        seasonNumber = episode.season,
        episodeNumber = episode.episode,
        fallbackVideoId = episode.id,
    )
    return progressByVideoId[episodeVideoId]?.isEffectivelyCompleted == true ||
        WatchingState.isEpisodeWatched(
            watchedKeys = watchedKeys,
            metaType = meta.type,
            metaId = meta.id,
            episode = episode,
        )
}

private fun areEpisodesWatchedForActions(
    meta: MetaDetails,
    episodes: Collection<MetaVideo>,
    watchedKeys: Set<String>,
    progressByVideoId: Map<String, WatchProgressEntry>,
): Boolean = episodes.isNotEmpty() && episodes.all { episode ->
    isEpisodeWatchedForActions(
        meta = meta,
        episode = episode,
        watchedKeys = watchedKeys,
        progressByVideoId = progressByVideoId,
    )
}

private fun extractImdbId(value: String?): String? =
    value
        ?.trim()
        ?.split(':', '/', '?', '&')
        ?.firstOrNull { part -> part.startsWith("tt", ignoreCase = true) }
        ?.takeIf { it.length > 2 }

private fun extractTmdbId(value: String?): Int? {
    val trimmed = value?.trim().orEmpty()
    if (trimmed.isBlank()) return null
    return trimmed
        .takeIf { it.startsWith("tmdb:", ignoreCase = true) }
        ?.substringAfter(':')
        ?.substringBefore(':')
        ?.substringBefore('/')
        ?.toIntOrNull()
}

internal fun MetaDetails.toMetaPreview(): MetaPreview =
    MetaPreview(
        id = id,
        type = type,
        name = name,
        poster = poster,
        banner = background,
        logo = logo,
        description = description,
        releaseInfo = releaseInfo,
        imdbRating = imdbRating,
        ratingSource = ratingSource,
        genres = genres,
    )

private fun LazyListScope.configuredMetaSectionItems(
    settings: MetaScreenSettingsUiState,
    isMdbListActive: Boolean,
    meta: MetaDetails,
    isTablet: Boolean,
    contentHorizontalPadding: Dp,
    contentMaxWidth: Dp,
    playButtonLabel: String,
    isPrimaryPlayEnabled: Boolean,
    isPrimaryPlayable: Boolean,
    isSaved: Boolean,
    isWatched: Boolean,
    isNotifySubscribed: Boolean,
    onPrimaryPlayClick: () -> Unit,
    onShuffleClick: (() -> Unit)?,
    shuffleEnabled: Boolean,
    onPrimaryPlayLongClick: (() -> Unit)?,
    onSaveClick: () -> Unit,
    onSaveLongClick: (() -> Unit)?,
    onWatchedClick: () -> Unit,
    /** Null hides the entry â€” nothing to notify about for a film or a finished-and-dated show. */
    onNotifyClick: (() -> Unit)?,
    onDownloadClick: (() -> Unit)?,
    showManualPlayOption: Boolean,
    preferredEpisodeSeasonNumber: Int?,
    preferredEpisodeNumber: Int?,
    hasProductionSection: Boolean,
    hasTrailersSection: Boolean,
    hasEpisodes: Boolean,
    hasAdditionalInfoSection: Boolean,
    hasCollectionSection: Boolean,
    hasMoreLikeThisSection: Boolean,
    episodeImdbRatings: Map<Pair<Int, Int>, Double>,
    episodeListGroupedEpisodes: Map<Int, List<MetaVideo>>,
    episodeListSeasons: List<Int>,
    episodeListCurrentSeason: Int?,
    onEpisodeListSeasonSelect: (Int) -> Unit,
    episodeListRanges: List<List<MetaVideo>>,
    episodeListRange: Int,
    onEpisodeListRangeSelect: (Int) -> Unit,
    onTrailerClick: (MetaTrailer) -> Unit,
    progressByVideoId: Map<String, WatchProgressEntry>,
    seasonsUi: AnimeSeasonsUi?,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String> = emptySet(),
    blurUnwatchedEpisodes: Boolean,
    onEpisodeClick: (MetaVideo) -> Unit,
    onEpisodeLongPress: (MetaVideo) -> Unit,
    onSeasonLongPress: (Int) -> Unit,
    onOpenMeta: ((MetaPreview) -> Unit)?,
    onCastClick: ((MetaPerson, String?) -> Unit)?,
    onCompanyClick: ((MetaCompany, String) -> Unit)?,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
) {
    val enabledItems = settings.items.filter { it.enabled }
    fun sectionHasContent(key: MetaScreenSectionKey): Boolean =
        metaSectionHasContent(
            key = key,
            meta = meta,
            hasProductionSection = hasProductionSection,
            hasTrailersSection = hasTrailersSection,
            hasEpisodes = hasEpisodes,
            hasAdditionalInfoSection = hasAdditionalInfoSection,
            hasCollectionSection = hasCollectionSection,
            hasMoreLikeThisSection = hasMoreLikeThisSection,
        )

    fun addSectionItem(
        key: String,
        sectionItems: List<MetaScreenSectionItem>,
        forceTabLayout: Boolean = settings.tabLayout,
    ) {
        item(key = key) {
            DetailSectionContainer(
                horizontalPadding = contentHorizontalPadding,
                contentMaxWidth = contentMaxWidth,
            ) {
                ConfiguredMetaSections(
                    settings = settings.copy(
                        items = sectionItems,
                        tabLayout = forceTabLayout,
                    ),
                    isMdbListActive = isMdbListActive,
                    meta = meta,
                    isTablet = isTablet,
                    horizontalScrollPadding = contentHorizontalPadding,
                    playButtonLabel = playButtonLabel,
                    isPrimaryPlayEnabled = isPrimaryPlayEnabled,
                    isPrimaryPlayable = isPrimaryPlayable,
                    isSaved = isSaved,
                    isWatched = isWatched,
                    isNotifySubscribed = isNotifySubscribed,
                    onPrimaryPlayClick = onPrimaryPlayClick,
                    onShuffleClick = onShuffleClick,
                    shuffleEnabled = shuffleEnabled,
                    onPrimaryPlayLongClick = onPrimaryPlayLongClick,
                    onSaveClick = onSaveClick,
                    onSaveLongClick = onSaveLongClick,
                    onWatchedClick = onWatchedClick,
                    onNotifyClick = onNotifyClick,
                    onDownloadClick = onDownloadClick,
                    showManualPlayOption = showManualPlayOption,
                    preferredEpisodeSeasonNumber = preferredEpisodeSeasonNumber,
                    preferredEpisodeNumber = preferredEpisodeNumber,
                    hasProductionSection = hasProductionSection,
                    hasTrailersSection = hasTrailersSection,
                    hasEpisodes = hasEpisodes,
                    hasAdditionalInfoSection = hasAdditionalInfoSection,
                    hasCollectionSection = hasCollectionSection,
                    hasMoreLikeThisSection = hasMoreLikeThisSection,
                    episodeImdbRatings = episodeImdbRatings,
                    onTrailerClick = onTrailerClick,
                    progressByVideoId = progressByVideoId,
                    seasonsUi = seasonsUi,
                    watchedKeys = watchedKeys,
                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                    onEpisodeClick = onEpisodeClick,
                    onEpisodeLongPress = onEpisodeLongPress,
                    onSeasonLongPress = onSeasonLongPress,
                    onOpenMeta = onOpenMeta,
                    onCastClick = onCastClick,
                    onCompanyClick = onCompanyClick,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                )
            }
        }
    }

    fun addLazyEpisodeListItems(key: String) {
        // Another season of the anime can be chosen on the page: its episodes are then the ones listed.
        val listMeta = if (seasonsUi != null) seasonsUi.meta ?: meta else meta
        val currentSeason = episodeListCurrentSeason ?: if (seasonsUi != null) 1 else return
        val episodes = if (seasonsUi != null && (seasonsUi.isLoading || seasonsUi.meta == null)) emptyList()
            else episodeListRanges.getOrNull(episodeListRange).orEmpty()
        if (episodes.isEmpty() && seasonsUi == null) return

        item(
            key = "$key-header",
            contentType = "detail-episode-header",
        ) {
            DetailSectionContainer(
                horizontalPadding = contentHorizontalPadding,
                contentMaxWidth = contentMaxWidth,
                bottomPadding = 12.dp,
            ) {
                if (seasonsUi != null) {
                    DetailAnimeSeasons(
                        ui = seasonsUi,
                        horizontalScrollPadding = contentHorizontalPadding,
                        onSeasonLongPress = onSeasonLongPress,
                    ) { _, _ ->
                        EpisodeRangePills(episodeListRanges, episodeListRange, onEpisodeListRangeSelect)
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        DetailSeriesListHeader(
                            meta = meta,
                            groupedEpisodes = episodeListGroupedEpisodes,
                            seasons = episodeListSeasons,
                            currentSeason = currentSeason,
                            horizontalScrollPadding = contentHorizontalPadding,
                            onSeasonSelect = onEpisodeListSeasonSelect,
                            onSeasonLongPress = onSeasonLongPress,
                        )
                        EpisodeRangePills(episodeListRanges, episodeListRange, onEpisodeListRangeSelect)
                    }
                }
            }
        }
        itemsIndexed(
            items = episodes,
            key = { index, episode ->
                "$key-episode-$currentSeason-${episode.episode}-${episode.id}-$index"
            },
            contentType = { _, _ -> "detail-episode" },
        ) { index, episode ->
            DetailSectionContainer(
                horizontalPadding = contentHorizontalPadding,
                contentMaxWidth = contentMaxWidth,
                bottomPadding = if (index == episodes.lastIndex) 20.dp else 12.dp,
            ) {
                DetailSeriesListEpisode(
                    meta = listMeta,
                    episode = episode,
                    progressByVideoId = progressByVideoId,
                    watchedKeys = watchedKeys,
                    episodeRatings = episodeImdbRatings,
                    episodeRatingsVisibility = settings.episodeRatingsVisibility,
                    blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                    onEpisodeClick = onEpisodeClick,
                    onEpisodeLongPress = onEpisodeLongPress,
                )
            }
        }
    }

    fun addStandaloneSection(
        section: MetaScreenSectionItem,
        key: String,
        forceTabLayout: Boolean = false,
    ) {
        if (section.key == MetaScreenSectionKey.EPISODES && settings.episodeCardStyle == MetaEpisodeCardStyle.List) {
            addLazyEpisodeListItems(key)
        } else {
            addSectionItem(
                key = key,
                sectionItems = listOf(section),
                forceTabLayout = forceTabLayout,
            )
        }
    }

    if (!settings.tabLayout) {
        enabledItems
            .filter { sectionHasContent(it.key) }
            .forEach { section ->
                addStandaloneSection(
                    section = section,
                    key = "detail-section-${section.key.name}",
                )
            }
        return
    }

    val processedGroups = mutableSetOf<Int>()
    enabledItems.forEach { section ->
        val groupId = section.tabGroupForRendering(settings.episodeCardStyle)
        if (groupId == null) {
            if (sectionHasContent(section.key)) {
                addStandaloneSection(
                    section = section,
                    key = "detail-section-${section.key.name}",
                    forceTabLayout = true,
                )
            }
        } else if (groupId !in processedGroups) {
            processedGroups.add(groupId)
            val groupMembers = enabledItems.filter { item ->
                item.tabGroupForRendering(settings.episodeCardStyle) == groupId && sectionHasContent(item.key)
            }
            if (groupMembers.isNotEmpty()) {
                if (groupMembers.size == 1) {
                    addStandaloneSection(
                        section = groupMembers.single(),
                        key = "detail-section-group-$groupId",
                    )
                } else {
                    addSectionItem(
                        key = "detail-section-group-$groupId",
                        sectionItems = groupMembers,
                        forceTabLayout = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailSectionContainer(
    horizontalPadding: Dp,
    contentMaxWidth: Dp,
    bottomPadding: Dp = 20.dp,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .padding(bottom = bottomPadding),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (contentMaxWidth == Dp.Unspecified) {
                        Modifier
                    } else {
                        Modifier.widthIn(max = contentMaxWidth)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

private fun metaSectionHasContent(
    key: MetaScreenSectionKey,
    meta: MetaDetails,
    hasProductionSection: Boolean,
    hasTrailersSection: Boolean,
    hasEpisodes: Boolean,
    hasAdditionalInfoSection: Boolean,
    hasCollectionSection: Boolean,
    hasMoreLikeThisSection: Boolean,
): Boolean =
    when (key) {
        MetaScreenSectionKey.ACTIONS -> true
        MetaScreenSectionKey.OVERVIEW -> true
        MetaScreenSectionKey.PRODUCTION -> hasProductionSection
        MetaScreenSectionKey.CAST -> meta.cast.isNotEmpty()
        MetaScreenSectionKey.COMMENTS -> meta.animeReviews.isNotEmpty() || aniListReviewMediaArgument(meta.id) != null
        MetaScreenSectionKey.TRAILERS -> hasTrailersSection
        MetaScreenSectionKey.EPISODES -> hasEpisodes
        MetaScreenSectionKey.DETAILS -> hasAdditionalInfoSection
        MetaScreenSectionKey.RELATED -> meta.relatedTitles.isNotEmpty()
        MetaScreenSectionKey.COLLECTION -> !hasEpisodes && hasCollectionSection
        MetaScreenSectionKey.MORE_LIKE_THIS -> hasMoreLikeThisSection
    }

@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
private fun ConfiguredMetaSections(
    settings: MetaScreenSettingsUiState,
    isMdbListActive: Boolean,
    meta: MetaDetails,
    isTablet: Boolean,
    horizontalScrollPadding: Dp,
    playButtonLabel: String,
    isPrimaryPlayEnabled: Boolean,
    isPrimaryPlayable: Boolean,
    isSaved: Boolean,
    isWatched: Boolean,
    isNotifySubscribed: Boolean,
    onPrimaryPlayClick: () -> Unit,
    onShuffleClick: (() -> Unit)?,
    shuffleEnabled: Boolean,
    onPrimaryPlayLongClick: (() -> Unit)?,
    onSaveClick: () -> Unit,
    onSaveLongClick: (() -> Unit)?,
    onWatchedClick: () -> Unit,
    onNotifyClick: (() -> Unit)?,
    onDownloadClick: (() -> Unit)?,
    showManualPlayOption: Boolean,
    preferredEpisodeSeasonNumber: Int?,
    preferredEpisodeNumber: Int?,
    hasProductionSection: Boolean,
    hasTrailersSection: Boolean,
    hasEpisodes: Boolean,
    hasAdditionalInfoSection: Boolean,
    hasCollectionSection: Boolean,
    hasMoreLikeThisSection: Boolean,
    episodeImdbRatings: Map<Pair<Int, Int>, Double>,
    onTrailerClick: (MetaTrailer) -> Unit,
    progressByVideoId: Map<String, WatchProgressEntry>,
    seasonsUi: AnimeSeasonsUi?,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String> = emptySet(),
    blurUnwatchedEpisodes: Boolean,
    onEpisodeClick: (MetaVideo) -> Unit,
    onEpisodeLongPress: (MetaVideo) -> Unit,
    onSeasonLongPress: (Int) -> Unit,
    onOpenMeta: ((MetaPreview) -> Unit)?,
    onCastClick: ((MetaPerson, String?) -> Unit)?,
    onCompanyClick: ((MetaCompany, String) -> Unit)?,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
) {
    val enabledItems = settings.items.filter { it.enabled }

    // Helper to check if a section actually has content to show
    val sectionHasContent: (MetaScreenSectionKey) -> Boolean = { key ->
        when (key) {
            MetaScreenSectionKey.ACTIONS -> true
            MetaScreenSectionKey.OVERVIEW -> true
            MetaScreenSectionKey.PRODUCTION -> hasProductionSection
            MetaScreenSectionKey.CAST -> meta.cast.isNotEmpty()
            MetaScreenSectionKey.COMMENTS -> meta.animeReviews.isNotEmpty() || aniListReviewMediaArgument(meta.id) != null
            MetaScreenSectionKey.TRAILERS -> hasTrailersSection
            MetaScreenSectionKey.EPISODES -> hasEpisodes
            MetaScreenSectionKey.DETAILS -> hasAdditionalInfoSection
            MetaScreenSectionKey.RELATED -> meta.relatedTitles.isNotEmpty()
            MetaScreenSectionKey.COLLECTION -> !hasEpisodes && hasCollectionSection
            MetaScreenSectionKey.MORE_LIKE_THIS -> hasMoreLikeThisSection
        }
    }

    @Composable
    fun RenderSection(key: MetaScreenSectionKey, showHeader: Boolean = true) {
        when (key) {
            MetaScreenSectionKey.ACTIONS -> {
                val shuffleAction = onShuffleClick?.let { onClick ->
                    DetailSecondaryAction(
                        label = stringResource(if (shuffleEnabled) Res.string.shuffle_stop else Res.string.random_episode_title),
                        icon = Icons.Default.Shuffle,
                        isActive = shuffleEnabled,
                        onClick = onClick,
                    )
                }
                DetailActionButtons(
                    playLabel = if (isPrimaryPlayEnabled) playButtonLabel else stringResource(Res.string.playback_unavailable),
                    playEnabled = isPrimaryPlayEnabled,
                    pinnedAction = shuffleAction?.takeIf { shuffleEnabled },
                    secondaryActions = buildList {
                        if (!shuffleEnabled) shuffleAction?.let(::add)
                        add(DetailSecondaryAction(
                            label = if (isWatched) {
                                stringResource(Res.string.hero_mark_unwatched)
                            } else {
                                stringResource(Res.string.hero_mark_watched)
                            },
                            shortLabel = if (isWatched) {
                                stringResource(Res.string.hero_short_watched)
                            } else {
                                stringResource(Res.string.hero_short_unwatched)
                            },
                            icon = if (isWatched) {
                                Icons.Default.CheckCircle
                            } else {
                                Icons.Default.CheckCircleOutline
                            },
                            isActive = isWatched,
                            onClick = onWatchedClick,
                        ))
                        add(DetailSecondaryAction(
                            label = if (isSaved) {
                                stringResource(Res.string.hero_remove_from_library)
                            } else {
                                stringResource(Res.string.hero_add_to_library)
                            },
                            shortLabel = stringResource(Res.string.hero_short_library),
                            icon = if (isSaved) {
                                Icons.Default.Check
                            } else {
                                Icons.Default.Add
                            },
                            isActive = isSaved,
                            onClick = onSaveClick,
                            onLongClick = onSaveLongClick,
                        ))
                        if (onNotifyClick != null) {
                            add(DetailSecondaryAction(
                                label = if (isNotifySubscribed) {
                                    stringResource(Res.string.details_notify_subscribed)
                                } else {
                                    stringResource(Res.string.details_notify_new_episodes)
                                },
                                shortLabel = stringResource(Res.string.hero_short_notify),
                                icon = if (isNotifySubscribed) {
                                    Icons.Default.NotificationsActive
                                } else {
                                    Icons.Default.NotificationsNone
                                },
                                isActive = isNotifySubscribed,
                                onClick = onNotifyClick,
                            ))
                        }
                        if (hasEpisodes && onDownloadClick != null) {
                            add(DetailSecondaryAction(
                                label = stringResource(Res.string.hero_download_episodes),
                                shortLabel = stringResource(Res.string.hero_short_download),
                                icon = Icons.Default.Download,
                                onClick = onDownloadClick,
                            ))
                        }
                    },
                    isTablet = isTablet,
                    isPlayable = isPrimaryPlayable,
                    onPlayClick = onPrimaryPlayClick,
                    onPlayLongClick = if (showManualPlayOption) onPrimaryPlayLongClick else null,
                )
            }
            MetaScreenSectionKey.OVERVIEW -> {
                DetailMetaInfo(
                    meta = meta,
                    showOverallRatings = settings.showOverallRatings,
                    isMdbListActive = isMdbListActive,
                    horizontalScrollPadding = horizontalScrollPadding,
                )
            }
            MetaScreenSectionKey.PRODUCTION -> {
                if (hasProductionSection) {
                    DetailProductionSection(meta = meta, showHeader = showHeader, onCompanyClick = onCompanyClick)
                }
            }
            MetaScreenSectionKey.CAST -> {
                DetailCastSection(
                    cast = meta.cast,
                    showHeader = showHeader,
                    horizontalScrollPadding = horizontalScrollPadding,
                    onCastClick = onCastClick,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                )
            }
            MetaScreenSectionKey.COMMENTS -> {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (parseAniListMediaId(meta.id) != null) {
                        DesktopCommunityComments(meta.id)
                    }
                    DetailCommentsSection(
                        mediaId = meta.id,
                        initialReviews = meta.animeReviews,
                        showHeader = showHeader,
                        horizontalScrollPadding = horizontalScrollPadding,
                    )
                }
            }
            MetaScreenSectionKey.TRAILERS -> {
                if (hasTrailersSection) {
                    DetailTrailersSection(
                        trailers = meta.trailers,
                        onTrailerClick = onTrailerClick,
                        showHeader = showHeader,
                        horizontalScrollPadding = horizontalScrollPadding,
                    )
                }
            }
            MetaScreenSectionKey.EPISODES -> {
                if (hasEpisodes) {
                    val episodes: @Composable (MetaDetails, String?) -> Unit = { season, seasonName ->
                        DetailSeriesContent(
                            meta = season,
                            showHeader = showHeader,
                            horizontalScrollPadding = horizontalScrollPadding,
                            preferredSeasonNumber = preferredEpisodeSeasonNumber,
                            preferredEpisodeNumber = preferredEpisodeNumber,
                            episodeCardStyle = settings.episodeCardStyle,
                            progressByVideoId = progressByVideoId,
                            watchedKeys = watchedKeys,
                            episodeRatings = episodeImdbRatings,
                            episodeRatingsVisibility = settings.episodeRatingsVisibility,
                            blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                            onEpisodeClick = onEpisodeClick,
                            onEpisodeLongPress = onEpisodeLongPress,
                            onSeasonLongPress = onSeasonLongPress,
                            seasonName = seasonName,
                        )
                    }
                    if (seasonsUi != null) {
                        DetailAnimeSeasons(
                            ui = seasonsUi,
                            horizontalScrollPadding = horizontalScrollPadding,
                            onSeasonLongPress = onSeasonLongPress,
                            content = episodes,
                        )
                    } else {
                        episodes(meta, null)
                    }
                }
            }
            MetaScreenSectionKey.DETAILS -> {
                if (hasAdditionalInfoSection) {
                    DetailAdditionalInfoSection(meta = meta, showHeader = showHeader)
                }
            }
            MetaScreenSectionKey.RELATED -> {
                val hasWatchOrder = FranchiseWatchOrderSection(
                    meta = meta,
                    watchedKeys = watchedKeys,
                    showHeader = showHeader,
                    horizontalScrollPadding = horizontalScrollPadding,
                    onOpenMeta = onOpenMeta,
                )
                if (!hasWatchOrder && meta.relatedTitles.isNotEmpty()) {
                    DetailPosterRailSection(
                        title = stringResource(Res.string.meta_section_related_title),
                        items = meta.relatedTitles,
                        watchedKeys = watchedKeys,
                        showHeader = showHeader,
                        horizontalScrollPadding = horizontalScrollPadding,
                        onPosterClick = onOpenMeta,
                    )
                }
            }
            MetaScreenSectionKey.COLLECTION -> {
                if (!hasEpisodes && hasCollectionSection) {
                    DetailPosterRailSection(
                        title = meta.collectionName.orEmpty(),
                        items = meta.collectionItems,
                        watchedKeys = watchedKeys,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                        showHeader = showHeader,
                        horizontalScrollPadding = horizontalScrollPadding,
                        onPosterClick = onOpenMeta,
                    )
                }
            }
            MetaScreenSectionKey.MORE_LIKE_THIS -> {
                if (hasMoreLikeThisSection) {
                    val sourceLabel = when (meta.moreLikeThisSource) {
                        MoreLikeThisSource.TMDB -> stringResource(Res.string.detail_more_like_this_powered_by_tmdb)
                        MoreLikeThisSource.ANILIST ->
                            stringResource(Res.string.detail_more_like_this_powered_by_anilist)
                        MoreLikeThisSource.ANIVIO ->
                            stringResource(Res.string.detail_more_like_this_powered_by_anivio)
                        null -> null
                    }
                    DetailPosterRailSection(
                        title = stringResource(Res.string.details_more_like_this),
                        items = meta.moreLikeThis,
                        watchedKeys = watchedKeys,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                        showHeader = showHeader,
                        horizontalScrollPadding = horizontalScrollPadding,
                        sourceLabel = sourceLabel,
                        onPosterClick = onOpenMeta,
                    )
                }
            }
        }
    }

    if (!settings.tabLayout) {
        // Standard mode: render sections individually in order
        enabledItems.forEach { section -> RenderSection(section.key) }
    } else {
        // Tab layout mode: group sections by tabGroup, render grouped ones as tabs
        val processedGroups = mutableSetOf<Int>()

        enabledItems.forEach { section ->
            val groupId = section.tabGroup
            if (groupId == null) {
                // Standalone section
                RenderSection(section.key)
            } else if (groupId !in processedGroups) {
                // First encounter of this group â€” render the whole tabbed group
                processedGroups.add(groupId)
                val groupMembers = enabledItems
                    .filter { it.tabGroup == groupId && sectionHasContent(it.key) }
                if (groupMembers.isEmpty()) return@forEach
                if (groupMembers.size == 1) {
                    // Only one member with content â€” render standalone
                    RenderSection(groupMembers.first().key)
                } else {
                    TabbedSectionGroup(
                        tabs = groupMembers.map { it.key to it.title },
                    ) { activeKey ->
                        RenderSection(activeKey, showHeader = false)
                    }
                }
            }
            // else: already processed as part of group, skip
        }
    }
}

@Composable
private fun TabbedSectionGroup(
    tabs: List<Pair<MetaScreenSectionKey, String>>,
    content: @Composable (MetaScreenSectionKey) -> Unit,
) {
    if (tabs.isEmpty()) return

    var selectedIndex by remember { mutableIntStateOf(0) }
    val clampedIndex = selectedIndex.coerceIn(0, tabs.lastIndex)
    if (clampedIndex != selectedIndex) selectedIndex = clampedIndex

    val headerColor = MaterialTheme.colorScheme.onBackground

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Tab row using the same style as DetailSectionTitle
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val titleSize = if (maxWidth >= 720.dp) 22.sp else 20.sp
            val headerStyle = MaterialTheme.typography.titleLarge.copy(
                fontSize = titleSize,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                tabs.forEachIndexed { index, (_, title) ->
                    if (index > 0) {
                        Text(
                            text = "|",
                            style = headerStyle,
                            color = headerColor.copy(alpha = 0.45f),
                            modifier = Modifier.padding(horizontal = 10.dp),
                        )
                    }

                    Text(
                        text = title,
                        style = headerStyle,
                        color = if (index == selectedIndex) {
                            headerColor
                        } else {
                            headerColor.copy(alpha = 0.55f)
                        },
                        maxLines = 1,
                        modifier = Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { selectedIndex = index },
                    )
                }
            }
        }

        // Content with crossfade
        Crossfade(
            targetState = tabs[selectedIndex].first,
            animationSpec = tween(durationMillis = 200),
            label = "tabbedSectionCrossfade",
        ) { activeKey ->
            content(activeKey)
        }
    }
}

private fun detailTabletContentMaxWidth(maxWidth: Dp, isTablet: Boolean): Dp =
    if (!isTablet) {
        maxWidth
    } else {
        (maxWidth * 0.6f).coerceIn(520.dp, 680.dp)
    }

private fun dominantBackdropBlendColor(dominantColor: Color, backgroundColor: Color): Color =
    backgroundColor.blendTowards(dominantColor, fraction = 0.42f)

private fun Color.blendTowards(target: Color, fraction: Float): Color {
    val clamped = fraction.coerceIn(0f, 1f)
    return Color(
        red = red + (target.red - red) * clamped,
        green = green + (target.green - green) * clamped,
        blue = blue + (target.blue - blue) * clamped,
        alpha = alpha + (target.alpha - alpha) * clamped,
    )
}
