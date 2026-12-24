package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.features.anime.AnimeEpisodeAnnotationsRepository
import com.nuvio.app.features.anime.fillerPageForEpisode
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.expectedRelease
import com.nuvio.app.features.details.isReleasedBy
import com.nuvio.app.features.discord.DiscordAuth
import com.nuvio.app.features.discord.DiscordWatchingActivity
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.p2p.P2pStreamRequest
import com.nuvio.app.features.p2p.P2pStreamingEngine
import com.nuvio.app.features.p2p.P2pStreamingState
import com.nuvio.app.features.player.skip.NextEpisodeHold
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.player.skip.NextEpisodePrompt
import com.nuvio.app.features.player.skip.NextEpisodePromptInput
import com.nuvio.app.features.player.skip.PlayerNextEpisodeRules
import com.nuvio.app.features.player.skip.SkipIntroRepository
import com.nuvio.app.features.player.skip.SkipTimesList
import com.nuvio.app.features.player.skip.mergeSkipTimes
import com.nuvio.app.features.streams.BingeGroupCacheRepository
import com.nuvio.app.features.streams.StreamLinkCacheRepository
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.hasLikelyExpiringPlaybackCredentials
import com.nuvio.app.features.streams.streamServerKey
import com.nuvio.app.features.tracking.TrackingScrobbleAction
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.buildPlaybackVideoId
import com.nuvio.app.features.watching.application.WatchingState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

@Composable
internal fun PlayerScreenRuntime.BindPlayerRuntimeEffects() {
    val audioOutputKey = rememberAudioOutputKey(playerSettingsUiState.rememberAudioDelay)
    LaunchedEffect(audioOutputKey, playerSettingsUiState.rememberAudioDelay) { PlayerSettingsRepository.setActiveAudioDevice(audioOutputKey) }
    LaunchedEffect(Unit) {
        if (!playerSettingsUiState.persistAudioAmplification) PlayerSettingsRepository.setAudioAmplificationDb(0f)
    }
    LaunchedEffect(playerController, playerSettingsUiState) { playerController?.configureAudio(playerSettingsUiState) }
    LaunchedEffect(activeProviderAddonId, activeStreamTitle, playerSettingsUiState.preferSameServer) {
        if (playerSettingsUiState.preferSameServer && !activeProviderAddonId.isNullOrBlank() && !activeStreamTitle.isNullOrBlank()) {
            PlayerSettingsRepository.setDefaultServerKey(
                com.nuvio.app.features.streams.streamServerKey(activeProviderAddonId, activeStreamTitle)
            )
        }
    }
    LaunchedEffect(nextEpisodeInfo?.videoId, playerSettingsUiState.preloadNextEpisode, playerSettingsUiState.dataSaverEnabled) {
        val next = nextEpisodeInfo
        if (playerSettingsUiState.preloadNextEpisode && !playerSettingsUiState.dataSaverEnabled && next?.hasAired == true &&
            playerMetaVideos.none { it.id == next.videoId && !it.isReleasedBy(CurrentDateProvider.todayIsoDate()) }
        ) {
            PlayerStreamsRepository.loadEpisodeStreams(
                type = contentType ?: parentMetaType, videoId = next.videoId,
                season = next.season, episode = next.episode,
            )
        }
    }
    val currentFeedback = liveGestureFeedback ?: gestureFeedback
    LaunchedEffect(currentFeedback) {
        if (currentFeedback != null) {
            renderedGestureFeedback = currentFeedback
        }
    }

    LaunchedEffect(parentMetaType, parentMetaId) {
        val cached = playingSeason ?: MetaDetailsRepository.peek(parentMetaType, parentMetaId)
        playerAnimeEpisodeIds = cached?.animeEpisodeIds
        playerMetaVideos = cached?.videos.orEmpty()
        if (playerMetaVideos.isEmpty()) {
            val loaded = MetaDetailsRepository.fetch(parentMetaType, parentMetaId)
            playerAnimeEpisodeIds = loaded?.animeEpisodeIds
            playerMetaVideos = loaded?.videos.orEmpty()
        }
    }

    LaunchedEffect(metaUiState.meta, parentMetaType, parentMetaId) {
        val currentMeta = metaUiState.meta ?: return@LaunchedEffect
        if (currentMeta.type == parentMetaType && currentMeta.id == parentMetaId) {
            playerAnimeEpisodeIds = currentMeta.animeEpisodeIds
            playerMetaVideos = currentMeta.videos
        }
    }

    LaunchedEffect(showEpisodesPanel, parentMetaId) {
        if (showEpisodesPanel) loadAnimeSeasons()
    }

    LaunchedEffect(currentStreamBingeGroup, parentMetaId) {
        val bg = currentStreamBingeGroup
        if (bg != null && parentMetaId.isNotBlank()) {
            BingeGroupCacheRepository.save(parentMetaId, bg)
        }
    }

    LaunchedEffect(activeSourceUrl, activeSourceAudioUrl, activeSourceHeaders, activeSourceResponseHeaders, playbackRetryAttempt) {
        errorMessage = null
        recoverySourceUnavailable = false
        playerController = null
        playerControllerSourceUrl = null
        playbackSnapshot = PlayerPlaybackSnapshot()
        isScrubbingTimeline = false
        scrubbingPositionMs = null
        liveGestureFeedback = null
        renderedGestureFeedback = null
        lockedOverlayVisible = false
        credentialRefreshJob?.cancel()
        credentialRefreshJob = null
        credentialRefreshAttemptedSourceUrl = null
        initialLoadCompleted = false
        lastProgressPersistEpochMs = 0L
        previousIsPlaying = false
        pendingSeekScrobbleRestart = false
        seekProgressSyncJob?.cancel()
        seekProgressSyncJob = null
        accumulatedSeekResetJob?.cancel()
        accumulatedSeekResetJob = null
        accumulatedSeekState = null
        speedBoostRestoreSpeed = null
        preferredAudioSelectionApplied = false
        preferredSubtitleSelectionApplied = false
        isUserExplicitSubtitleSelection = false
        hasScannedTextTracksOnce = false
        trackPreferenceRestoreApplied = false
        selectedAddonSubtitleId = null
        selectedSubtitleIndex = -1
        useCustomSubtitles = false
        subtitleTracks = emptyList()
        audioTracks = emptyList()
        videoQualities = emptyList()
        subtitleAutoSyncState = SubtitleAutoSyncUiState()
        autoFetchedAddonSubtitlesForKey = null
        showSourcesPanel = false
        showEpisodesPanel = false
        episodeStreamsPanelState = EpisodeStreamsPanelState()
        PlayerStreamsRepository.clearEpisodeStreams()
        SubtitleRepository.clear()
        WatchProgressRepository.ensureLoaded()
        playerController?.clearExternalSubtitle()
    }

    LaunchedEffect(
        activeTorrentInfoHash,
        activeTorrentFileIdx,
        activeTorrentFilename,
        activeTorrentTrackers,
        p2pSettingsUiState.p2pEnabled,
        playbackRetryAttempt,
    ) {
        val infoHash = activeTorrentInfoHash
        if (infoHash == null) {
            p2pResolvedSourceUrl = null
            P2pStreamingEngine.stopStream()
            return@LaunchedEffect
        }
        if (!P2pSettingsRepository.isVisible || !p2pSettingsUiState.p2pEnabled) {
            p2pResolvedSourceUrl = null
            P2pStreamingEngine.stopStream()
            return@LaunchedEffect
        }

        p2pResolvedSourceUrl = null
        val requestedFileIdx = activeTorrentFileIdx
        val requestedFilename = activeTorrentFilename
        val requestedTrackers = activeTorrentTrackers
        errorMessage = null
        playerController = null
        playerControllerSourceUrl = null
        playbackSnapshot = PlayerPlaybackSnapshot()
        initialLoadCompleted = false

        try {
            val localUrl = P2pStreamingEngine.startStream(
                P2pStreamRequest(
                    infoHash = infoHash,
                    fileIdx = requestedFileIdx,
                    filename = requestedFilename,
                    trackers = requestedTrackers,
                ),
            )
            if (activeTorrentInfoHash == infoHash && activeTorrentFileIdx == requestedFileIdx) {
                activeSourceAudioUrl = null
                activeSourceHeaders = emptyMap()
                activeSourceResponseHeaders = emptyMap()
                p2pResolvedSourceUrl = localUrl
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            handlePlaybackFailure(
                message = getString(
                    Res.string.player_error_failed_start_torrent,
                    error.message ?: genericUnknownLabel,
                ),
                engineFailed = false,
            )
        }
    }

    LaunchedEffect(p2pStreamingState, activeTorrentInfoHash) {
        val state = p2pStreamingState
        if (activeTorrentInfoHash != null && state is P2pStreamingState.Error) {
            captureSameEpisodeResumePosition()
            p2pResolvedSourceUrl = null
            playerController = null
            playerControllerSourceUrl = null
            handlePlaybackFailure(
                message = getString(Res.string.player_error_torrent, state.message),
                engineFailed = false,
            )
        }
    }

    LaunchedEffect(playbackSession.videoId) {
        subtitleDelayMs = PlayerTrackPreferenceStorage.loadSubtitleDelayMs(playbackSession.videoId) ?: 0
        subtitleAutoSyncState = SubtitleAutoSyncUiState()
    }

    LaunchedEffect(playerController, subtitleDelayMs) {
        playerController?.setSubtitleDelayMs(subtitleDelayMs)
    }

    LaunchedEffect(selectedAddonSubtitleId, useCustomSubtitles, activeSourceUrl) {
        subtitleAutoSyncState = SubtitleAutoSyncUiState()
    }

    val activeStyle = activeSubtitleStyle
    LaunchedEffect(playerController, activeStyle) {
        playerController?.applySubtitleStyle(activeStyle)
    }

    val subtitlePreferenceKey = listOf(
        playerSettingsUiState.preferredSubtitleLanguage,
        playerSettingsUiState.secondaryPreferredSubtitleLanguage.orEmpty(),
        subtitleStyle.useForcedSubtitles,
    ).joinToString("|")
    var lastSubtitlePreferenceKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(
        playerController,
        subtitlePreferenceKey,
        preferredSubtitleSelectionApplied,
        selectedSubtitleIndex,
        selectedAddonSubtitleId,
        useCustomSubtitles,
    ) {
        val controller = playerController ?: return@LaunchedEffect
        val preferenceChanged = lastSubtitlePreferenceKey != null &&
            lastSubtitlePreferenceKey != subtitlePreferenceKey
        lastSubtitlePreferenceKey = subtitlePreferenceKey

        controller.applySubtitlePreferences(
            preferredLanguage = playerSettingsUiState.preferredSubtitleLanguage,
            secondaryPreferredLanguage = playerSettingsUiState.secondaryPreferredSubtitleLanguage,
            useForcedSubtitles = subtitleStyle.useForcedSubtitles,
            autoSelectionApplied = preferredSubtitleSelectionApplied,
            hasActiveSubtitle = selectedSubtitleIndex >= 0 || selectedAddonSubtitleId != null,
            useCustomSubtitles = useCustomSubtitles,
        )

        if (preferenceChanged) {
            preferredSubtitleSelectionApplied = false
            refreshTracks()
        }
    }

    LaunchedEffect(
        playerController,
        playerControllerSourceUrl,
        activeSourceUrl,
        title,
        activeStreamTitle,
        activeSeasonNumber,
        activeEpisodeNumber,
        activeEpisodeTitle,
        poster,
        background,
    ) {
        val controller = playerController ?: return@LaunchedEffect
        if (playerControllerSourceUrl != activeSourceUrl) return@LaunchedEffect
        controller.updateNowPlayingMetadata(buildNowPlayingInfo())
    }

    LaunchedEffect(
        activeSourceUrl,
        addonSubtitleFetchKey,
        playerController,
        playerControllerSourceUrl,
    ) {
        val fetchKey = addonSubtitleFetchKey ?: return@LaunchedEffect
        if (autoFetchedAddonSubtitlesForKey == fetchKey) return@LaunchedEffect
        autoFetchedAddonSubtitlesForKey = fetchKey
        fetchAddonSubtitlesForActiveItem()
    }

    LaunchedEffect(playbackSnapshot.isLoading, playerController) {
        if (!playbackSnapshot.isLoading && playerController != null) {
            refreshTracks()
        }
    }

    LaunchedEffect(
        playerController,
        playbackSnapshot.isLoading,
        preferredAudioSelectionApplied,
        preferredSubtitleSelectionApplied,
        addonSubtitles,
        isLoadingAddonSubtitles,
    ) {
        if (playerController == null || playbackSnapshot.isLoading) {
            return@LaunchedEffect
        }
        if (preferredAudioSelectionApplied && preferredSubtitleSelectionApplied) {
            return@LaunchedEffect
        }

        repeat(10) {
            refreshTracks()
            if (preferredAudioSelectionApplied && preferredSubtitleSelectionApplied) {
                return@LaunchedEffect
            }
            delay(300)
        }
    }

    LaunchedEffect(
        playerController,
        playerControllerSourceUrl,
        playbackSnapshot.isLoading,
        playbackSnapshot.durationMs,
        activeInitialPositionMs,
        activeInitialProgressFraction,
        initialSeekApplied,
    ) {
        val controller = playerController ?: return@LaunchedEffect
        if (playerControllerSourceUrl != activeSourceUrl) return@LaunchedEffect
        if (initialSeekApplied || playbackSnapshot.isLoading) return@LaunchedEffect

        val progressFraction = activeInitialProgressFraction
            ?.takeIf { it > 0f }
            ?.coerceIn(0f, 1f)
        val targetPositionMs = when {
            activeInitialPositionMs > 0L -> activeInitialPositionMs
            progressFraction != null && playbackSnapshot.durationMs > 0L -> {
                (playbackSnapshot.durationMs.toDouble() * progressFraction.toDouble()).toLong()
            }
            progressFraction != null -> return@LaunchedEffect
            else -> 0L
        }
        if (targetPositionMs <= 0L) {
            initialSeekApplied = true
            return@LaunchedEffect
        }

        controller.seekTo(targetPositionMs)
        initialSeekApplied = true
    }

    LaunchedEffect(activePlaybackKey) {
        var waitedMs = 0L
        while (true) {
            delay(1_000L)
            if (initialLoadCompleted || errorMessage != null || isFallingBackToNextSource) return@LaunchedEffect
            val isWaiting = shouldPlay && !partyAppInBackground && credentialRefreshJob?.isActive != true
            if (!isWaiting || !canGiveUpOnSlowStart) continue
            waitedMs += 1_000L
            if (waitedMs >= if (playbackSnapshot.durationMs > 0L) SLOW_START_OPENED_MS else SLOW_START_MS) {
                handlePlaybackFailure(message = null, failure = PlaybackFailure.SlowStart)
                return@LaunchedEffect
            }
        }
    }

    LaunchedEffect(activePlaybackKey, playbackSnapshot.isPlaying) {
        if (!playbackSnapshot.isPlaying) return@LaunchedEffect
        delay(SOURCE_WORKS_AFTER_MS)
        sourceFallbackHistory.fallbackCount = 0
        linkRefreshedServers.clear()
    }

    BindPlayerUiVisibilityEffects()
    BindPlayerMetadataAndSkipEffects()
    BindDiscordRichPresenceEffects()
    BindPartyEffects()

    if (showSourcesPanel) {
        DisposableEffect(Unit) {
            onDispose { onSourcesPanelClosed() }
        }
    }

    DisposableEffect(playbackSession.videoId, activeSourceUrl, activeSourceAudioUrl) {
        val effectVideoId = playbackSession.videoId
        val effectSourceUrl = activeSourceUrl
        val effectSourceAudioUrl = activeSourceAudioUrl
        onDispose {
            if (
                playbackSession.videoId == effectVideoId &&
                activeSourceUrl == effectSourceUrl &&
                activeSourceAudioUrl == effectSourceAudioUrl
            ) {
                flushWatchProgress()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            playerController?.clearNowPlayingInfo()
            P2pStreamingEngine.shutdown()
            PlayerStreamsRepository.clearAll()
        }
    }
}

@Composable
private fun PlayerScreenRuntime.BindPlayerUiVisibilityEffects() {
    LaunchedEffect(
        controlsVisible,
        controlsActivityTick,
        isScrubbingTimeline,
        playbackSnapshot.isPlaying,
        playbackSnapshot.isLoading,
        showParentalGuide,
        errorMessage,
    ) {
        if (
            !controlsVisible ||
            isScrubbingTimeline ||
            !playbackSnapshot.isPlaying ||
            playbackSnapshot.isLoading ||
            showParentalGuide ||
            errorMessage != null
        ) {
            return@LaunchedEffect
        }
        delay(3500)
        controlsVisible = false
    }

    LaunchedEffect(playerControlsLocked, lockedOverlayVisible) {
        if (!playerControlsLocked || !lockedOverlayVisible) return@LaunchedEffect
        delay(PlayerLockedOverlayDurationMs)
        lockedOverlayVisible = false
    }

    LaunchedEffect(playbackSnapshot.isPlaying, playbackSnapshot.isLoading, playbackSnapshot.durationMs, errorMessage) {
        pausedOverlayVisible = false
        if (playbackSnapshot.isPlaying || playbackSnapshot.isLoading || playbackSnapshot.durationMs <= 0L || errorMessage != null) {
            return@LaunchedEffect
        }
        delay(5000)
        pausedOverlayVisible = true
    }

    LaunchedEffect(
        playbackSnapshot.positionMs,
        playbackSnapshot.isPlaying,
        playbackSnapshot.isLoading,
        playbackSnapshot.isEnded,
        playbackSnapshot.durationMs,
    ) {
        if (playbackSnapshot.isEnded) {
            flushWatchProgress(TrackingScrobbleAction.STOP)
            previousIsPlaying = false
            pendingSeekScrobbleRestart = false
            return@LaunchedEffect
        }

        if (previousIsPlaying && !playbackSnapshot.isPlaying && !playbackSnapshot.isLoading) {
            pendingSeekScrobbleRestart = false
            flushWatchProgress(TrackingScrobbleAction.PAUSE)
        }

        if (playbackSnapshot.isPlaying && pendingSeekScrobbleRestart) {
            pendingSeekScrobbleRestart = false
            if (hasRequestedScrobbleStartForCurrentItem) {
                emitTrackingSeekScrobbleStart()
            } else {
                emitTrackingScrobbleStart()
            }
        } else if (!previousIsPlaying && playbackSnapshot.isPlaying) {
            emitTrackingScrobbleStart()
        }

        if (!playbackSnapshot.isLoading) {
            previousIsPlaying = playbackSnapshot.isPlaying
        }
        if (playbackSnapshot.isPlaying) {
            persistPlaybackProgressTick()
        }
    }
}

@Composable
private fun PlayerScreenRuntime.BindPlayerMetadataAndSkipEffects() {
    LaunchedEffect(activeVideoId, activeSeasonNumber, activeEpisodeNumber, parentMetaId, parentMetaType) {
        parentalWarnings = emptyList()
        showParentalGuide = false
        parentalGuideHasShown = false
        playbackStartedForParentalGuide = false

        val warnings = resolveParentalWarnings()
        if (warnings.isEmpty()) return@LaunchedEffect
        parentalWarnings = warnings

        if (playbackSnapshot.isPlaying) {
            tryShowParentalGuide()
        }
    }

    LaunchedEffect(playbackSnapshot.isPlaying, parentalWarnings) {
        if (playbackSnapshot.isPlaying) {
            tryShowParentalGuide()
        }
    }

    LaunchedEffect(activeVideoId, activeSeasonNumber, activeEpisodeNumber) {
        skipIntervals = emptyList()
        onlineSkipIntervals = emptyList()
        savedSkipTimes = emptyList()
        activeSkipInterval = null
        skipIntervalDismissed = false
        showNextEpisodeCard = false
        cancelNextEpisodeAutoPlay()
        nextEpisodeHold = NextEpisodeHold.NONE

        val season = activeSeasonNumber
        val episode = activeEpisodeNumber
        val vid = activeVideoId
        if (season == null || episode == null || vid == null) return@LaunchedEffect

        // Read separately, so the saved times show at once while the online services answer or time out.
        launch {
            if (playerSettingsUiState.skipIntroEnabled) savedSkipTimes = SkipTimesList.find(vid, episode)
        }

        launch {
            val intervals = when {
                vid.startsWith("mal:") -> {
                    val malId = vid.removePrefix("mal:").substringBefore(':')
                    SkipIntroRepository.getSkipIntervalsForMal(malId = malId, episode = episode)
                }
                vid.startsWith("kitsu:") -> {
                    val kitsuId = vid.removePrefix("kitsu:").substringBefore(':')
                    SkipIntroRepository.getSkipIntervalsForKitsu(kitsuId = kitsuId, episode = episode)
                }
                vid.startsWith("anilist:") -> {
                    val anilistId = vid.removePrefix("anilist:").substringBefore(':')
                    SkipIntroRepository.getSkipIntervalsForAnilist(
                        anilistId = anilistId,
                        season = season,
                        episode = episode,
                    )
                }
                else -> SkipIntroRepository.getSkipIntervals(
                    imdbId = vid.substringBefore(':').takeIf { it.startsWith("tt") },
                    season = season,
                    episode = episode,
                )
            }
            onlineSkipIntervals = intervals
        }
    }

    val videoSeconds = playbackSnapshot.durationMs / 1_000L
    LaunchedEffect(onlineSkipIntervals, savedSkipTimes, videoSeconds) {
        skipIntervals = if (videoSeconds > 0L) {
            mergeSkipTimes(onlineSkipIntervals, savedSkipTimes, videoSeconds.toDouble())
        } else {
            onlineSkipIntervals
        }
    }

    LaunchedEffect(playbackSnapshot.positionMs, skipIntervals) {
        if (skipIntervals.isEmpty()) {
            activeSkipInterval = null
            return@LaunchedEffect
        }
        val positionSec = playbackSnapshot.positionMs / 1000.0
        val current = skipIntervals.firstOrNull { interval ->
            positionSec >= interval.startTime && positionSec < interval.endTime
        }
        if (current != activeSkipInterval) {
            activeSkipInterval = current
            if (current != null) skipIntervalDismissed = false
        }
    }

    val skipFiller = playerSettingsUiState.skipFillerEpisodes
    val animeIds = playerAnimeEpisodeIds
    val networkStatus by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()
    val allowFillerRequests = !playerSettingsUiState.dataSaverEnabled && !networkStatus.isOfflineLike
    val upcomingFillerCandidates = remember(skipFiller, animeIds, playerMetaVideos, activeSeasonNumber, activeEpisodeNumber) {
        if (!skipFiller || animeIds?.malId == null) emptyList()
        else PlayerNextEpisodeRules.episodesAfter(playerMetaVideos, activeSeasonNumber, activeEpisodeNumber)
            .takeWhile { it.isReleasedBy(CurrentDateProvider.todayIsoDate()) && animeIds.episodeNumber(it) != null }
    }
    val confirmedFillerIds by key(animeIds, upcomingFillerCandidates, allowFillerRequests) {
        produceState<Set<String>?>(null) {
            val confirmed = mutableSetOf<String>()
            if (animeIds != null) {
                val pages = upcomingFillerCandidates.groupBy { fillerPageForEpisode(checkNotNull(animeIds.episodeNumber(it))) }
                for (page in pages.values.take(3)) {
                    val numbers = page.mapNotNull(animeIds::episodeNumber)
                    val filler = AnimeEpisodeAnnotationsRepository.fillerEpisodes(animeIds.malId, numbers, allowFillerRequests)
                    for (video in page) {
                        if (animeIds.episodeNumber(video) !in filler && !video.isFiller) break
                        confirmed.add(video.id)
                    }
                    if (page.any { it.id !in confirmed }) break
                }
            }
            value = confirmed
        }
    }

    LaunchedEffect(
        playerMetaVideos,
        activeSeasonNumber,
        activeEpisodeNumber,
        skipFiller,
        upcomingFillerCandidates.isNotEmpty(),
        confirmedFillerIds,
        watchProgressUiState.entries,
        watchedUiState.watchedKeys,
    ) {
        if (!isSeries || playerMetaVideos.isEmpty() ||
            (upcomingFillerCandidates.isNotEmpty() && confirmedFillerIds == null)
        ) {
            nextEpisodeInfo = null
            return@LaunchedEffect
        }
        val curSeason = activeSeasonNumber ?: return@LaunchedEffect
        val curEpisode = activeEpisodeNumber ?: return@LaunchedEffect
        val nextVideo = PlayerNextEpisodeRules.resolveNextEpisode(
            videos = playerMetaVideos,
            currentSeason = curSeason,
            currentEpisode = curEpisode,
            skipFillerEpisodes = skipFiller,
            confirmedFillerIds = confirmedFillerIds.orEmpty(),
        )
        val nextSeason = nextVideo?.season
        val nextEpisode = nextVideo?.episode
        nextEpisodeInfo = if (nextVideo != null && nextSeason != null && nextEpisode != null) {
            val playbackVideoId = buildPlaybackVideoId(
                parentMetaId = parentMetaId,
                seasonNumber = nextSeason,
                episodeNumber = nextEpisode,
                fallbackVideoId = nextVideo.id,
            )
            val isWatched = watchProgressUiState.progressForVideo(
                videoId = playbackVideoId,
                parentMetaId = parentMetaId,
                seasonNumber = nextSeason,
                episodeNumber = nextEpisode,
            )?.isEffectivelyCompleted == true || WatchingState.isEpisodeWatched(
                watchedKeys = watchedUiState.watchedKeys,
                metaType = parentMetaType,
                metaId = parentMetaId,
                episode = nextVideo,
            )
            val released = nextVideo.isReleasedBy(CurrentDateProvider.todayIsoDate())
            // A downloaded episode can be played whatever its release date says.
            val canPlay = released || DownloadsRepository.findPlayableDownload(
                parentMetaId = parentMetaId,
                seasonNumber = nextSeason,
                episodeNumber = nextEpisode,
                videoId = nextVideo.id,
            ) != null
            NextEpisodeInfo(
                videoId = nextVideo.id,
                season = nextSeason,
                episode = nextEpisode,
                title = nextVideo.title,
                thumbnail = nextVideo.thumbnail,
                overview = nextVideo.overview,
                released = nextVideo.released,
                hasAired = canPlay,
                isWatched = isWatched,
                unairedMessage = if (!canPlay) {
                    "$airsPrefix ${nextVideo.expectedRelease?.let(::formatReleaseDateForDisplay) ?: tbaLabel}"
                } else null,
            )
        } else null
    }

    // Playing to the end lifts a hold set before the end (see NextEpisodePrompt.holdAfterEnded).
    LaunchedEffect(playbackSnapshot.isEnded) {
        if (playbackSnapshot.isEnded) {
            nextEpisodeHold = NextEpisodePrompt.holdAfterEnded(nextEpisodeHold)
        }
    }

    LaunchedEffect(
        playbackSnapshot.positionMs,
        playbackSnapshot.durationMs,
        playbackSnapshot.isEnded,
        nextEpisodeInfo,
        skipIntervals,
        playerSettingsUiState.nextEpisodeThresholdMode,
        playerSettingsUiState.nextEpisodeThresholdPercent,
        playerSettingsUiState.nextEpisodeThresholdMinutesBeforeEnd,
        playerSettingsUiState.streamAutoPlayNextEpisodeEnabled,
        nextEpisodeHold,
        isScrubbingTimeline,
        stillWatchingCountdown != null,
    ) {
        val info = nextEpisodeInfo
        val decision = NextEpisodePrompt.decide(
            NextEpisodePromptInput(
                hasNextEpisode = info != null,
                nextEpisodeAired = info?.hasAired == true,
                autoPlayEnabled = playerSettingsUiState.streamAutoPlayNextEpisodeEnabled,
                atTrigger = info != null && PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
                    positionMs = playbackSnapshot.positionMs,
                    durationMs = playbackSnapshot.durationMs,
                    skipIntervals = skipIntervals,
                    thresholdMode = playerSettingsUiState.nextEpisodeThresholdMode,
                    thresholdPercent = playerSettingsUiState.nextEpisodeThresholdPercent,
                    thresholdMinutesBeforeEnd = playerSettingsUiState.nextEpisodeThresholdMinutesBeforeEnd,
                ),
                isEnded = playbackSnapshot.isEnded,
                isScrubbing = isScrubbingTimeline,
                stillWatchingPromptOpen = stillWatchingCountdown != null,
                hold = nextEpisodeHold,
                cardVisible = showNextEpisodeCard,
                automaticSearchRunning = isAutomaticNextEpisodeSearchRunning,
            ),
        )
        if (decision.cancelAutomaticSearch) cancelNextEpisodeAutoPlay()
        showNextEpisodeCard = decision.cardVisible
        if (decision.startAutoPlay) autoPlayOrAskIfStillWatching()
    }
}

/**
 * Pushes Discord Rich Presence (when connected + enabled) from the playback snapshot. Presence
 * mirrors the player: watching/paused while open, cleared on dispose.
 */
@Composable
private fun PlayerScreenRuntime.BindDiscordRichPresenceEffects() {
    DisposableEffect(Unit) {
        onDispose { DiscordAuth.clearWatching() }
    }

    // Episode identity: re-push (and re-anchor the elapsed timer) only when it changes.
    LaunchedEffect(title, activeSeasonNumber, activeEpisodeNumber, activeEpisodeTitle, poster, background) {
        if (!playbackSnapshot.isEnded && (playbackSnapshot.isPlaying || !playbackSnapshot.isLoading)) {
            pushDiscordPresence()
        }
    }

    LaunchedEffect(
        playbackSnapshot.isPlaying,
        playbackSnapshot.isLoading,
        playbackSnapshot.isEnded,
    ) {
        if (playbackSnapshot.isEnded || playbackSnapshot.isLoading) {
            if (playbackSnapshot.isEnded) DiscordAuth.clearWatching()
            return@LaunchedEffect
        }
        pushDiscordPresence()
    }
}

private fun PlayerScreenRuntime.pushDiscordPresence() {
    DiscordAuth.updateWatching(
        DiscordWatchingActivity(
            contentTitle = title.ifBlank { activeStreamTitle },
            seasonNumber = activeSeasonNumber,
            episodeNumber = activeEpisodeNumber,
            episodeTitle = activeEpisodeTitle,
            imageUrl = firstNonBlankUrl(poster, background, activeEpisodeThumbnail),
            isPlaying = playbackSnapshot.isPlaying,
            positionMs = playbackSnapshot.positionMs,
        ),
    )
}

private fun PlayerScreenRuntime.buildNowPlayingInfo(): PlayerNowPlayingInfo {
    val isEpisode = activeSeasonNumber != null && activeEpisodeNumber != null
    return PlayerNowPlayingInfo(
        title = title.ifBlank { activeStreamTitle },
        subtitle = buildNowPlayingSubtitle(
            isEpisode = isEpisode,
            seasonNumber = activeSeasonNumber,
            episodeNumber = activeEpisodeNumber,
            episodeTitle = activeEpisodeTitle,
        ),
        artworkUrl = firstNonBlankUrl(poster, background),
    )
}

private fun buildNowPlayingSubtitle(
    isEpisode: Boolean,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?,
): String? {
    if (!isEpisode) return null

    val episodeParts = buildList {
        if (seasonNumber != null && episodeNumber != null) {
            add("S${seasonNumber}E${episodeNumber}")
        }
        episodeTitle?.takeIf { it.isNotBlank() }?.let { add(it) }
    }

    return when (episodeParts.size) {
        0 -> null
        1 -> episodeParts.first()
        else -> "${episodeParts[0]} - ${episodeParts[1]}"
    }
}

private fun firstNonBlankUrl(vararg values: String?): String? =
    values.firstOrNull { !it.isNullOrBlank() }?.trim()

internal fun PlayerScreenRuntime.removeFailedStreamFromCache() {
    val currentVideoId = activeVideoId ?: return
    val cacheKey = StreamLinkCacheRepository.contentKey(
        type = contentType ?: parentMetaType,
        videoId = currentVideoId,
        parentMetaId = parentMetaId,
        season = activeSeasonNumber,
        episode = activeEpisodeNumber,
    )
    StreamLinkCacheRepository.remove(cacheKey)
}

internal fun PlayerScreenRuntime.tryRefreshCredentialedSourceAfterError(message: String?): Boolean {
    val failedUrl = activeSourceUrl
    if (!failedUrl.hasLikelyExpiringPlaybackCredentials()) return false
    if (credentialRefreshJob?.isActive == true) return true
    if (credentialRefreshAttemptedSourceUrl == failedUrl) return false
    // Each refresh gives a new link, so the link alone can't tell that this server keeps failing.
    if (!linkRefreshedServers.add(streamServerKey(activeProviderAddonId, activeStreamTitle))) return false

    val currentVideoId = activeVideoId ?: return false
    credentialRefreshAttemptedSourceUrl = failedUrl
    removeFailedStreamFromCache()

    captureSameEpisodeResumePosition()
    val expectedProviderAddonId = activeProviderAddonId
    val expectedProviderName = activeProviderName
    val expectedStreamTitle = activeStreamTitle
    val expectedBingeGroup = currentStreamBingeGroup
    val type = contentType ?: parentMetaType
    val season = activeSeasonNumber
    val episode = activeEpisodeNumber

    errorMessage = null
    controlsVisible = !playerControlsLocked

    credentialRefreshJob = scope.launch {
        PlayerStreamsRepository.loadSources(
            type = type,
            videoId = currentVideoId,
            season = season,
            episode = episode,
            forceRefresh = true,
        )

        var refreshedStream: StreamItem? = null
        var pollCount = 0
        while (pollCount < CREDENTIAL_REFRESH_POLL_COUNT && refreshedStream == null) {
            val state = PlayerStreamsRepository.sourceState.value
            refreshedStream = findCredentialRefreshCandidate(
                streams = state.groups.flatMap { it.streams },
                failedUrl = failedUrl,
                expectedProviderAddonId = expectedProviderAddonId,
                expectedProviderName = expectedProviderName,
                expectedStreamTitle = expectedStreamTitle,
                expectedBingeGroup = expectedBingeGroup,
            )
            if (
                refreshedStream != null ||
                state.emptyStateReason != null ||
                (!state.isAnyLoading && state.groups.isNotEmpty())
            ) {
                break
            }
            delay(CREDENTIAL_REFRESH_POLL_INTERVAL_MS)
            pollCount++
        }

        val stream = refreshedStream
        if (stream == null) {
            handlePlaybackFailure(message, canRefreshLink = false)
            return@launch
        }

        val refreshedUrl = stream.playableDirectUrl
        if (refreshedUrl.isNullOrBlank() || refreshedUrl == failedUrl) {
            handlePlaybackFailure(message, canRefreshLink = false)
            return@launch
        }

        flushWatchProgress()
        stopActiveP2pStream()
        activeSourceUrl = refreshedUrl
        activeSourceAudioUrl = null
        activeSourceHeaders = sanitizePlaybackHeaders(stream.behaviorHints.proxyHeaders?.request)
        activeSourceResponseHeaders = sanitizePlaybackResponseHeaders(stream.behaviorHints.proxyHeaders?.response)
        activeStreamType = stream.streamType
        activeStreamTitle = stream.streamLabel
        activeStreamSubtitle = stream.streamSubtitle
        activeProviderName = stream.addonName
        activeProviderAddonId = stream.addonId
        currentStreamBingeGroup = stream.behaviorHints.bingeGroup
        showSourcesPanel = false
        controlsVisible = true
    }
    return true
}

private fun findCredentialRefreshCandidate(
    streams: List<StreamItem>,
    failedUrl: String,
    expectedProviderAddonId: String?,
    expectedProviderName: String,
    expectedStreamTitle: String,
    expectedBingeGroup: String?,
): StreamItem? =
    streams
        .asSequence()
        .mapNotNull { stream ->
            val refreshedUrl = stream.playableDirectUrl?.takeIf { it.isNotBlank() && it != failedUrl }
                ?: return@mapNotNull null
            val providerMatches = if (!expectedProviderAddonId.isNullOrBlank()) {
                stream.addonId == expectedProviderAddonId
            } else {
                stream.addonName == expectedProviderName
            }
            if (!providerMatches) return@mapNotNull null

            var score = 100
            if (stream.streamLabel == expectedStreamTitle) score += 40
            if (!expectedBingeGroup.isNullOrBlank() && stream.behaviorHints.bingeGroup == expectedBingeGroup) {
                score += 20
            }
            if (refreshedUrl.hasLikelyExpiringPlaybackCredentials()) score += 5
            score to stream
        }
        .maxByOrNull { (score, _) -> score }
        ?.second

private const val CREDENTIAL_REFRESH_POLL_COUNT = 30
private const val CREDENTIAL_REFRESH_POLL_INTERVAL_MS = 500L
