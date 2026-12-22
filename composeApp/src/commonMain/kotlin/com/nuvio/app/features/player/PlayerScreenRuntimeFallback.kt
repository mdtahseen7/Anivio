package com.nuvio.app.features.player

import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DirectDebridPlayableResult
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.debrid.toastMessage
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.streams.StreamAutoPlayMode
import com.nuvio.app.features.streams.StreamAutoPlaySelector
import com.nuvio.app.features.streams.StreamAutoPlaySource
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.runCatchingUnlessCancelled
import com.nuvio.app.features.streams.streamServerKey
import com.nuvio.app.isIos
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_error_other_servers_tried
import nuvio.composeapp.generated.resources.player_fallback_switching
import org.jetbrains.compose.resources.getString

private const val SOURCE_SEARCH_TIMEOUT_MS = 10_000L
private const val SOURCE_RESOLVE_TIMEOUT_MS = 8_000L

/** How long a source may take to show anything, and to start once its length is known. */
internal const val SLOW_START_MS = 20_000L
internal const val SLOW_START_OPENED_MS = 40_000L

/** Playing this long counts as working, so that a later failure gets the full number of tries. */
internal const val SOURCE_WORKS_AFTER_MS = 60_000L

/** What a fallback needs from outside the player. */
internal class SourceFallbackServices(
    val findNext: suspend PlayerScreenRuntime.(failed: SourceProfile) -> StreamItem? = { findFallbackSource(it) },
    val switchingText: suspend (server: String) -> String = { getString(Res.string.player_fallback_switching, it) },
    val triedText: suspend (message: String, count: Int) -> String = { message, count ->
        getString(Res.string.player_error_other_servers_tried, message, count)
    },
    val announce: (String) -> Unit = { NuvioToastController.show(it) },
)

internal val PlayerScreenRuntime.activePlaybackEngine: AndroidPlaybackEngine
    get() = playbackEngineOverride
        ?: automaticEngineOverride
        ?: playerSettingsUiState.androidPlaybackEngine.takeIf { it != AndroidPlaybackEngine.Auto }
        ?: resolveAutoPlaybackEngine(
            activeStreamTitle,
            activeStreamSubtitle,
            activeTorrentFilename,
            activeSourceUrl.takeIf { activeTorrentInfoHash == null }?.substringBefore('?'),
        )

private val PlayerScreenRuntime.canSwitchEngineAutomatically: Boolean
    get() = !isIos &&
        // The user chose this engine for the session.
        playbackEngineOverride == null &&
        automaticallySwitchedSource != activeSourceUrl &&
        (playerSettingsUiState.androidPlaybackEngine == AndroidPlaybackEngine.Auto ||
            playerSettingsUiState.autoSwitchPlaybackEngineOnError)

private fun PlayerScreenRuntime.playbackFailureInput(failure: PlaybackFailure, engineFailed: Boolean) =
    PlaybackFailureInput(
        failure = failure,
        // The app's own server being away says nothing about the sources.
        isOffline = NetworkStatusRepository.uiState.value.condition == NetworkCondition.NoInternet,
        isDownload = activeSourceUrl.startsWith("file:", ignoreCase = true),
        canSwitchEngine = engineFailed && canSwitchEngineAutomatically,
        fallbackEnabled = playerSettingsUiState.autoFallbackToNextSource,
        sourceAutoSelected = sourceAutoSelected,
        fallbackCount = sourceFallbackHistory.fallbackCount,
    )

/** Whether a source that doesn't start may be replaced. A torrent can take long for good reasons. */
internal val PlayerScreenRuntime.canGiveUpOnSlowStart: Boolean
    get() = activeTorrentInfoHash == null &&
        nextPlaybackFailureStep(playbackFailureInput(PlaybackFailure.SlowStart, engineFailed = false)) ==
        PlaybackFailureStep.NextSource

/**
 * The one place a playback failure goes through: a fresh link for the same source, then the other
 * engine, then the next source, then the error.
 *
 * @param engineFailed false when the source failed before an engine got it, as a torrent can.
 */
internal fun PlayerScreenRuntime.handlePlaybackFailure(
    message: String?,
    failure: PlaybackFailure = PlaybackFailure.Error,
    engineFailed: Boolean = true,
    canRefreshLink: Boolean = engineFailed,
) {
    if (isFallingBackToNextSource) {
        // A slow source that now fails for good: that is what to show if no other source is found.
        if (message != null) pendingFallbackMessage = message
        return
    }
    if (failure != PlaybackFailure.SlowStart && errorMessage == null) captureSameEpisodeResumePosition()
    if (failure == PlaybackFailure.Error && canRefreshLink && tryRefreshCredentialedSourceAfterError(message)) return

    when (nextPlaybackFailureStep(playbackFailureInput(failure, engineFailed))) {
        PlaybackFailureStep.SwitchEngine -> {
            automaticallySwitchedSource = activeSourceUrl
            switchPlaybackEngine(automatic = true)
            errorMessage = null
        }
        PlaybackFailureStep.NextSource -> {
            removeFailedStreamFromCache()
            fallBackToNextSource(message)
        }
        PlaybackFailureStep.ShowError -> {
            // A lost connection says nothing about the link.
            if (failure != PlaybackFailure.ConnectionLost) removeFailedStreamFromCache()
            showPlaybackError(message)
        }
        PlaybackFailureStep.KeepWaiting -> Unit
    }
}

private fun PlayerScreenRuntime.showPlaybackError(message: String?) {
    initialLoadCompleted = true
    errorMessage = message
    controlsVisible = !playerControlsLocked
}

internal fun PlayerScreenRuntime.activeSourceAsTried() = TriedSource(
    url = activeSourceUrl.takeIf { activeTorrentInfoHash == null },
    identityKey = activeSourceIdentityKey,
    serverKey = streamServerKey(activeProviderAddonId, activeStreamTitle),
    subtitle = activeStreamSubtitle,
)

/** [message] is null while the current source hasn't failed, only taken too long. */
private fun PlayerScreenRuntime.fallBackToNextSource(message: String?) {
    val failedPlayback = activePlaybackKey
    val failedProfile = sourceProfile(
        currentStreamBingeGroup,
        activeStreamTitle,
        activeStreamSubtitle,
        activeTorrentFilename,
    )
    sourceFallbackHistory.add(activeSourceAsTried())
    pendingFallbackMessage = message
    isFallingBackToNextSource = true
    errorMessage = null
    if (message != null) {
        // Shown as loading until the next source takes over; the failed one no longer reports.
        playbackSnapshot = playbackSnapshot.copy(isLoading = true, isPlaying = false)
    }
    sourceFallbackJob?.cancel()
    sourceFallbackJob = scope.launch {
        val services = sourceFallbackServices
        val next = services.findNext(this@fallBackToNextSource, failedProfile)
        val count = sourceFallbackHistory.fallbackCount
        val switchingText = next?.let { services.switchingText(it.shortServerName()) }
        val errorText = pendingFallbackMessage?.let { if (count == 0) it else services.triedText(it, count) }
        // Nothing below suspends, so the failed source can't report in between.
        endSourceFallback()
        if (failedPlayback != activePlaybackKey) return@launch
        if (next != null) {
            sourceFallbackHistory.fallbackCount++
            switchingText?.let(services.announce)
            switchToSource(next, automatic = true)
        } else if (errorText != null) {
            showPlaybackError(errorText)
        }
    }
}

private fun StreamItem.shortServerName(): String =
    name?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }?.take(40) ?: addonName

private fun PlayerScreenRuntime.endSourceFallback() {
    isFallingBackToNextSource = false
    pendingFallbackMessage = null
}

/** Stops a running search, because playback moved on without it. */
internal fun PlayerScreenRuntime.cancelSourceFallback() {
    sourceFallbackJob?.cancel()
    sourceFallbackJob = null
    endSourceFallback()
}

/** A source that only took long has started after all. */
internal fun PlayerScreenRuntime.keepSourceIfItStarted(snapshot: PlayerPlaybackSnapshot) {
    if (isFallingBackToNextSource && pendingFallbackMessage == null && !snapshot.isLoading && snapshot.durationMs > 0L) {
        cancelSourceFallback()
    }
}

private suspend fun PlayerScreenRuntime.findFallbackSource(failed: SourceProfile): StreamItem? {
    val videoId = playbackSession.videoId.takeIf { it.isNotBlank() } ?: return null
    val season = activeSeasonNumber
    val episode = activeEpisodeNumber
    val allowP2p = activeTorrentInfoHash != null
    val streams = runCatchingUnlessCancelled {
        PlayerStreamsRepository.loadSources(
            type = contentType ?: parentMetaType,
            videoId = videoId,
            season = season,
            episode = episode,
        )
        val sources = PlayerStreamsRepository.sourceState
        val state = withTimeoutOrNull(SOURCE_SEARCH_TIMEOUT_MS) { sources.first { !it.isAnyLoading } } ?: sources.value
        state.groups.flatMap { it.streams }
    }.getOrNull().orEmpty()
    return firstPlayableSource(streams, failed, sourceFallbackHistory, season, episode, allowP2p)
}

/** The best untried source of [streams] that has a playable link. Those without one count as tried. */
private suspend fun PlayerScreenRuntime.firstPlayableSource(
    streams: List<StreamItem>,
    failed: SourceProfile,
    history: SourceFallbackHistory,
    season: Int?,
    episode: Int?,
    allowP2p: Boolean,
): StreamItem? {
    val candidates = rankFallbackSources(autoPlayableSources(history.untried(streams)), failed)
    var resolveTries = 0
    for (candidate in candidates) {
        if (candidate.shouldOpenExternally) continue
        if (DirectDebridPlaybackResolver.shouldResolveToPlayableStream(candidate)) {
            if (++resolveTries > MAX_FALLBACK_SOURCES) return null
            val resolved = resolveDebrid(candidate, season, episode)
            history.add(candidate.asTriedSource())
            if (resolved is DirectDebridPlayableResult.Success) return resolved.stream
            continue
        }
        if (candidate.playableDirectUrl != null) return candidate
        if (allowP2p && isP2pStream(candidate) &&
            P2pSettingsRepository.isVisible && P2pSettingsRepository.uiState.value.p2pEnabled
        ) {
            return candidate
        }
    }
    return null
}

private suspend fun resolveDebrid(stream: StreamItem, season: Int?, episode: Int?): DirectDebridPlayableResult? =
    withTimeoutOrNull(SOURCE_RESOLVE_TIMEOUT_MS) {
        runCatchingUnlessCancelled {
            DirectDebridPlaybackResolver.resolveToPlayableStream(stream, season, episode)
        }.getOrNull()
    }

/**
 * What automatic selection may play of [streams], in its order and within the user's rules for it
 * (addons, plugins, regex). The preferred server isn't required here, since it is the one that failed.
 */
private fun PlayerScreenRuntime.autoPlayableSources(streams: List<StreamItem>): List<StreamItem> {
    val settings = playerSettingsUiState
    val debridSettings = DebridSettingsRepository.snapshot()
    val hasRules = settings.streamAutoPlayMode != StreamAutoPlayMode.MANUAL
    return StreamAutoPlaySelector.evaluateAutoPlayStream(
        streams = streams,
        mode = if (hasRules) settings.streamAutoPlayMode else StreamAutoPlayMode.FIRST_STREAM,
        regexPattern = if (hasRules) settings.streamAutoPlayRegex else "",
        source = if (hasRules) settings.streamAutoPlaySource else StreamAutoPlaySource.ALL_SOURCES,
        installedAddonNames = AddonRepository.uiState.value.addons.enabledAddons().map { it.displayTitle }.toSet(),
        selectedAddons = if (hasRules) settings.streamAutoPlaySelectedAddons else emptySet(),
        selectedPlugins = if (hasRules) settings.streamAutoPlaySelectedPlugins else emptySet(),
        debridEnabled = debridSettings.canResolvePlayableLinks,
        activeResolverProviderId = debridSettings.activeResolverProviderId,
        preferredServerKey = null,
    ).readyStreams
}

/**
 * Plays the source picked for the next episode. When its debrid link can't be had, the next matching
 * source of that episode is used instead.
 */
internal fun PlayerScreenRuntime.playSelectedEpisodeStream(
    stream: StreamItem,
    episode: MetaVideo,
    automatic: Boolean,
) {
    if (!DirectDebridPlaybackResolver.shouldResolveToPlayableStream(stream) ||
        !playerSettingsUiState.autoFallbackToNextSource
    ) {
        switchToEpisodeStream(stream, episode, automatic = automatic, autoSelected = true)
        return
    }
    val currentPlayback = activePlaybackKey
    val allowP2p = activeTorrentInfoHash != null
    scope.launch {
        val history = SourceFallbackHistory()
        history.add(stream.asTriedSource())
        val resolved = resolveDebrid(stream, episode.season, episode.episode)
        val playable = (resolved as? DirectDebridPlayableResult.Success)?.stream ?: firstPlayableSource(
            streams = PlayerStreamsRepository.episodeStreamsState.value.groups.flatMap { it.streams },
            failed = stream.profile(),
            history = history,
            season = episode.season,
            episode = episode.episode,
            allowP2p = allowP2p,
        )
        if (currentPlayback != activePlaybackKey) return@launch
        if (playable != null) {
            switchToEpisodeStream(playable, episode, automatic = automatic, autoSelected = true)
            return@launch
        }
        if (resolved == null) {
            // Only slow, and nothing else to play: wait for it after all.
            switchToEpisodeStream(stream, episode, automatic = automatic, autoSelected = true)
            return@launch
        }
        resolved.toastMessage()?.let { NuvioToastController.show(it) }
        if (resolved == DirectDebridPlayableResult.Stale) {
            PlayerStreamsRepository.loadEpisodeStreams(
                type = contentType ?: parentMetaType,
                videoId = episode.id,
                season = episode.season,
                episode = episode.episode,
                forceRefresh = true,
            )
        }
    }
}
