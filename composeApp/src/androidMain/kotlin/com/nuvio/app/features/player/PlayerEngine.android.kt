package com.nuvio.app.features.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Uri
import android.util.Log
import android.util.TypedValue
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.util.AttributeSet
import androidx.compose.runtime.collectAsState
import com.nuvio.app.features.player.enhancement.AndroidEnhancementController
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ExoTimeoutException
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.CaptionStyleCompat
import com.nuvio.app.R
import com.nuvio.app.features.streams.normalizeStreamType
import `is`.xyz.mpv.BaseMPVView
import `is`.xyz.mpv.MPV
import `is`.xyz.mpv.MPVNode
import `is`.xyz.mpv.Utils
import kotlinx.coroutines.delay
import com.nuvio.tv.libass.media.AssHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.Executors
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "NuvioPlayer"
private const val PLAYER_DIAGNOSTIC_TAG = "NuvioPlayerDiag"

/** Data saver's frame-size cap, shared by the track selector and the quality picker so they can't drift. */
private val DataSaverVideoCap = VideoSizeCap(maxWidth = 1280, maxHeight = 720)

private class PlaybackDiagnostics {
    var prepareStartedAtMs: Long = 0L
    var attempt: Int = 0
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
actual fun PlatformPlayerSurface(
    sourceUrl: String,
    sourceAudioUrl: String?,
    sourceHeaders: Map<String, String>,
    sourceResponseHeaders: Map<String, String>,
    externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
    streamType: String?,
    useYoutubeChunkedPlayback: Boolean,
    playbackEngine: AndroidPlaybackEngine?,
    modifier: Modifier,
    playWhenReady: Boolean,
    initialPositionMs: Long?,
    initialProgressFraction: Float?,
    initialPositionRequestKey: String?,
    resizeMode: PlayerResizeMode,
    useNativeController: Boolean,
    onInitialPositionHandled: (key: String, handled: Boolean) -> Unit,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
    onConnectionLost: ((String) -> Unit)?,
    onError: (String?) -> Unit,
) {
    val playerContext = LocalContext.current
    val playerSettings = remember {
        PlayerSettingsRepository.ensureLoaded()
        AndroidEnhancementController.recoverInterruptedSession(playerContext)
        PlayerSettingsRepository.uiState.value
    }
    val playerSourceKey = listOf(
        sourceUrl,
        sourceAudioUrl.orEmpty(),
        sanitizePlaybackHeaders(sourceHeaders),
        sanitizePlaybackResponseHeaders(sourceResponseHeaders),
        normalizeStreamType(streamType).orEmpty(),
        useYoutubeChunkedPlayback,
        initialPositionRequestKey.orEmpty(),
    )
    var activeEngine by remember(playerSourceKey, playerSettings.androidPlaybackEngine, playbackEngine) {
        mutableStateOf((playbackEngine ?: playerSettings.androidPlaybackEngine).initialAndroidEngine())
    }
    // Where ExoPlayer got to, so that libmpv carries on from there instead of from the start.
    val lastPositionMs = remember(playerSourceKey) { longArrayOf(0L) }

    when (activeEngine) {
        ResolvedAndroidPlaybackEngine.ExoPlayer -> ExoPlayerSurface(
            sourceUrl = sourceUrl,
            sourceAudioUrl = sourceAudioUrl,
            sourceHeaders = sourceHeaders,
            sourceResponseHeaders = sourceResponseHeaders,
            externalSubtitles = externalSubtitles,
            streamType = streamType,
            useYoutubeChunkedPlayback = useYoutubeChunkedPlayback,
            modifier = modifier,
            playWhenReady = playWhenReady,
            initialPositionMs = initialPositionMs,
            initialProgressFraction = initialProgressFraction,
            initialPositionRequestKey = initialPositionRequestKey,
            resizeMode = resizeMode,
            useNativeController = useNativeController,
            onInitialPositionHandled = onInitialPositionHandled,
            onControllerReady = onControllerReady,
            onSnapshot = { snapshot ->
                if (snapshot.positionMs > 0L) lastPositionMs[0] = snapshot.positionMs
                onSnapshot(snapshot)
            },
            onConnectionLost = onConnectionLost,
            onError = { message ->
                // The player screen passes an engine and handles failures itself.
                if (message != null && playbackEngine == null &&
                    playerSettings.androidPlaybackEngine == AndroidPlaybackEngine.Auto
                ) {
                    Log.w(TAG, "ExoPlayer failed; falling back to libmpv: $message")
                    activeEngine = ResolvedAndroidPlaybackEngine.Libmpv
                    onError(null)
                } else {
                    onError(message)
                }
            },
        )
        ResolvedAndroidPlaybackEngine.Libmpv -> {
            val startPositionMs = remember(playerSourceKey) {
                lastPositionMs[0].takeIf { it > 0L } ?: initialPositionMs?.takeIf { it > 0L } ?: 0L
            }
            val startFraction = initialProgressFraction.resumeStartFraction(startPositionMs)
            LaunchedEffect(initialPositionRequestKey) {
                initialPositionRequestKey?.let { key ->
                    onInitialPositionHandled(key, startPositionMs > 0L || startFraction != null)
                }
            }
            LibmpvPlayerSurface(
                sourceUrl = sourceUrl,
                sourceAudioUrl = sourceAudioUrl,
                sourceHeaders = sourceHeaders,
                externalSubtitles = externalSubtitles,
                modifier = modifier,
                playWhenReady = playWhenReady,
                resizeMode = resizeMode,
                videoOutput = playerSettings.androidLibmpvVideoOutput,
                hardwareDecodingEnabled = playerSettings.androidLibmpvHardwareDecodingEnabled,
                yuv420pEnabled = playerSettings.androidLibmpvYuv420pEnabled,
                startPositionMs = startPositionMs,
                startFraction = startFraction,
                onControllerReady = onControllerReady,
                onSnapshot = onSnapshot,
                onError = onError,
            )
        }
    }
}

private enum class ResolvedAndroidPlaybackEngine {
    ExoPlayer,
    Libmpv,
}

private fun AndroidPlaybackEngine.initialAndroidEngine(): ResolvedAndroidPlaybackEngine =
    when (this) {
        AndroidPlaybackEngine.Auto,
        AndroidPlaybackEngine.ExoPlayer -> ResolvedAndroidPlaybackEngine.ExoPlayer
        AndroidPlaybackEngine.Libmpv -> ResolvedAndroidPlaybackEngine.Libmpv
    }

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun ExoPlayerSurface(
    sourceUrl: String,
    sourceAudioUrl: String?,
    sourceHeaders: Map<String, String>,
    sourceResponseHeaders: Map<String, String>,
    externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
    streamType: String?,
    useYoutubeChunkedPlayback: Boolean,
    modifier: Modifier,
    playWhenReady: Boolean,
    initialPositionMs: Long?,
    initialProgressFraction: Float?,
    initialPositionRequestKey: String?,
    resizeMode: PlayerResizeMode,
    useNativeController: Boolean,
    onInitialPositionHandled: (key: String, handled: Boolean) -> Unit,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
    onConnectionLost: ((String) -> Unit)?,
    onError: (String?) -> Unit,
) {
    val context = LocalContext.current
    var chapters by remember(sourceUrl) { mutableStateOf(emptyList<PlayerChapter>()) }
    LaunchedEffect(sourceUrl, sourceHeaders) {
        if (PlayerSettingsRepository.uiState.value.exoChaptersEnabled) {
            chapters = MatroskaChapterLoader.load(sourceUrl, sanitizePlaybackHeaders(sourceHeaders))
        }
    }
    val latestOnSnapshot = rememberUpdatedState<(PlayerPlaybackSnapshot) -> Unit> { snapshot -> onSnapshot(snapshot.copy(chapters = chapters)) }
    val latestOnError = rememberUpdatedState(onError)
    val latestOnConnectionLost = rememberUpdatedState(onConnectionLost)
    val latestOnInitialPositionHandled = rememberUpdatedState(onInitialPositionHandled)
    val latestPlayWhenReady = rememberUpdatedState(playWhenReady)
    val coroutineScope = rememberCoroutineScope()

    val playerSettings = remember {
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.uiState.value
    }

    val sanitizedSourceHeaders = remember(sourceHeaders) {
        sanitizePlaybackHeaders(sourceHeaders)
    }
    val sanitizedSourceResponseHeaders = remember(sourceResponseHeaders) {
        sanitizePlaybackResponseHeaders(sourceResponseHeaders)
    }
    val normalizedStreamType = remember(streamType) {
        normalizeStreamType(streamType)
    }
    val playerSourceKey = listOf(
        sourceUrl,
        sourceAudioUrl.orEmpty(),
        sanitizedSourceHeaders,
        sanitizedSourceResponseHeaders,
        normalizedStreamType.orEmpty(),
        useYoutubeChunkedPlayback,
        initialPositionRequestKey.orEmpty(),
    )
    val playbackDiagnostics = remember(playerSourceKey) { PlaybackDiagnostics() }
    val enhancementReloadState = remember(playerSourceKey) { mutableListOf<Pair<androidx.media3.common.PlaybackParameters, Float>>() }
    var subtitleDelayMs by remember(playerSourceKey) { mutableStateOf(0) }
    var selectedExternalSubtitleMimeType by remember(playerSourceKey) { mutableStateOf<String?>(null) }
    val latestSubtitleDelayMs = rememberUpdatedState(subtitleDelayMs)
    val latestExternalSubtitleMimeType = rememberUpdatedState(selectedExternalSubtitleMimeType)
    var activeExternalSubtitleUrl by remember(playerSourceKey) { mutableStateOf<String?>(null) }
    val builtInRtlSession = remember(playerSourceKey) { PlayerSubtitleRtlFix.newSession() }
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    var libassOverlayRef by remember { mutableStateOf<LibassOverlay?>(null) }
    var videoAspectRatio by remember(playerSourceKey) { mutableStateOf(0f) }
    val latestVideoAspectRatio = rememberUpdatedState(videoAspectRatio)
    var currentSubtitleStyle by remember { mutableStateOf(SubtitleStyleState.DEFAULT) }
    val isInPip = rememberIsInPictureInPicture()
    val pipSubtitleScale by rememberUpdatedState(if (isInPip) 0.4f else 1.0f)
    val cueMetrics = { playerViewRef?.subtitleView.cueMetrics(currentSubtitleStyle, pipSubtitleScale) }
    val liveCueLayout = remember(playerSourceKey) { LiveCueLayout() }
    var decoderPriorityOverride by remember(playerSourceKey) { mutableStateOf<Int?>(null) }
    var fallbackStartPositionMs by remember(playerSourceKey) { mutableStateOf<Long?>(null) }
    val effectiveDecoderPriority = decoderPriorityOverride ?: playerSettings.decoderPriority
    val enhancementSettings by PlayerSettingsRepository.uiState.collectAsState()
    val fractionResume = remember(playerSourceKey) {
        FractionResumeHold(initialProgressFraction.resumeStartFraction(initialPositionMs ?: 0L))
    }
    var enhancementPipelineRequested by remember(playerSourceKey) { mutableStateOf(enhancementSettings.videoEnhancement != VideoEnhancement.Off) }
    var enhancementPipelineBlocked by remember(playerSourceKey) { mutableStateOf(false) }
    val useEnhancementPipeline = enhancementPipelineRequested && !enhancementPipelineBlocked
    // libass draws ASS/SSA exactly as authored, so overriding those styles hands them to the text path.
    val libassWanted = playerSettings.useLibass && !enhancementSettings.assSubtitleStyle.overrideEmbeddedStyles
    var useLibass by remember(playerSourceKey) { mutableStateOf(libassWanted) }
    val enhancementController = remember(playerSourceKey, effectiveDecoderPriority, useEnhancementPipeline, useLibass) {
        AndroidEnhancementController(context, useEnhancementPipeline)
    }

    val initialMediaItem = remember(playerSourceKey, externalSubtitles) {
        Log.d(TAG, "externalSubtitles: count=${externalSubtitles.size} " +
            externalSubtitles.joinToString { "[url=${it.url} lang=${it.language} name=${it.name}]" })
        val subtitleConfigs = externalSubtitles.mapNotNull { subtitle ->
            val mimeType = resolveSubtitleMimeType(subtitle.url, subtitle.headers)
            Log.d(TAG, "externalSubtitles: building config url=${subtitle.url} mime=$mimeType")
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitle.url))
                .setId(attachedSubtitleTrackId(subtitle.url))
                .setMimeType(mimeType)
                .setLanguage(subtitle.language)
                .setLabel(subtitle.name ?: subtitle.language)
                .setRoleFlags(C.ROLE_FLAG_SUBTITLE)
                .build()
        }
        playbackMediaItemFromUrl(
            url = sourceUrl,
            responseHeaders = sanitizedSourceResponseHeaders,
            streamType = normalizedStreamType,
        ).buildUpon()
            .setMediaId(sourceUrl)
            .apply {
                if (subtitleConfigs.isNotEmpty()) {
                    setSubtitleConfigurations(subtitleConfigs)
                }
            }
            .build()
    }

    var resolvedMediaItem by remember(playerSourceKey) { mutableStateOf(initialMediaItem) }
    var probeAttempted by remember(playerSourceKey) { mutableStateOf(false) }

    val extractorsFactory = remember {
        DefaultExtractorsFactory()
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS)
            .setTsExtractorTimestampSearchBytes(1500 * TsExtractor.TS_PACKET_SIZE)
    }
    val dataSourceFactory = remember(
        context,
        sourceUrl,
        sanitizedSourceHeaders,
        sanitizedSourceResponseHeaders,
        useYoutubeChunkedPlayback,
        externalSubtitles,
    ) {
        val upstream = PlatformPlaybackDataSourceFactory.create(
            context = context,
            defaultRequestHeaders = sanitizedSourceHeaders,
            defaultResponseHeaders = sanitizedSourceResponseHeaders,
            useYoutubeChunkedPlayback = useYoutubeChunkedPlayback,
            useLongReadTimeout = isLoopbackPlaybackSource(sourceUrl),
            externalSubtitles = externalSubtitles,
        )
        // A torrent response that closes early would be cached as if it were the whole file.
        val media = if (useYoutubeChunkedPlayback || isLoopbackPlaybackSource(sourceUrl)) {
            upstream
        } else {
            val cached = VodCache.wrap(
                context = context,
                upstream = upstream,
                url = sourceUrl,
                enabled = playerSettings.vodCacheEnabled,
                sizeMode = playerSettings.vodCacheSizeMode,
                sizeMb = playerSettings.vodCacheSizeMb,
            )
            // Checked per request: probing can find out later that a stream is adaptive, and its
            // playlists must always come from the network.
            DataSource.Factory {
                (if (resolvedMediaItem.isAdaptiveStream()) upstream else cached).createDataSource()
            }
        }
        HlsParameterSetInitDataSource.Factory(media)
    }

    fun ExoPlayer.setPlaybackMediaItem(videoMediaItem: MediaItem, startPositionMs: Long? = null) {
        if (!sourceAudioUrl.isNullOrBlank()) {
            val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
            val videoSource = mediaSourceFactory.createMediaSource(videoMediaItem)
            val audioSource = mediaSourceFactory.createMediaSource(playbackMediaItemFromUrl(sourceAudioUrl))
            val mergedSource = AudioDelayMediaSource(MergingMediaSource(videoSource, audioSource)) { PlayerSettingsRepository.uiState.value.audioDelayMs.toLong() * 1000 }
            if (startPositionMs != null) {
                setMediaSource(mergedSource, startPositionMs.coerceAtLeast(0L))
            } else {
                setMediaSource(mergedSource)
            }
        } else if (startPositionMs != null) {
            setMediaItem(videoMediaItem, startPositionMs.coerceAtLeast(0L))
        } else {
            setMediaItem(videoMediaItem)
        }
    }

    val exoPlayer = remember(
        sourceUrl,
        sourceAudioUrl,
        sanitizedSourceHeaders,
        sanitizedSourceResponseHeaders,
        normalizedStreamType,
        useYoutubeChunkedPlayback,
        effectiveDecoderPriority,
        useEnhancementPipeline,
        useLibass,
        initialPositionRequestKey,
    ) {
        val renderersFactory = SubtitleOffsetRenderersFactory(
            context = context,
            subtitleDelayUsProvider = { latestSubtitleDelayMs.value.toLong() * 1_000L },
            layoutCues = { cues ->
                liveCueLayout.layout(
                    if (latestExternalSubtitleMimeType.value == MimeTypes.TEXT_VTT) {
                        cues.normalizeExternalVttPositions()
                    } else cues,
                    cueMetrics(),
                )
            },
            shouldStripSdhProvider = { currentSubtitleStyle.stripSdh },
            shouldOverrideEmbeddedStylesProvider = { currentSubtitleStyle.overrideEmbeddedStyles },
            videoBoundsFractionProvider = {
                playerViewRef?.videoBoundsFraction(latestVideoAspectRatio.value)
            },
            rtlSession = builtInRtlSession,
        )
            .setExtensionRendererMode(effectiveDecoderPriority)
            .setEnableDecoderFallback(true)
            .setMapDV7ToHevc(playerSettings.mapDV7ToHevc)

        val trackSelector = DefaultTrackSelector(context).apply {
            var parameters = buildUponParameters()
                .setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true)
            if (playerSettings.tunnelingEnabled && !useEnhancementPipeline) {
                parameters = parameters.setTunnelingEnabled(true)
            }
            if (playerSettings.dataSaverEnabled) {
                parameters = parameters.setMaxVideoSize(DataSaverVideoCap.maxWidth, DataSaverVideoCap.maxHeight)
            }
            val captioningManager = context.getSystemService(Context.CAPTIONING_SERVICE)
                as? android.view.accessibility.CaptioningManager
            if (captioningManager != null) {
                if (!runCatching { captioningManager.isEnabled }.getOrDefault(false)) {
                    parameters = parameters.setIgnoredTextSelectionFlags(
                        parameters.build().ignoredTextSelectionFlags or C.SELECTION_FLAG_DEFAULT
                    )
                }
                runCatching { captioningManager.locale?.isO3Language }.getOrNull()?.let { language ->
                    parameters = parameters.setPreferredTextLanguage(language)
                }
            }
            if (playerSettings.subtitleStyle.useForcedSubtitles) {
                parameters = parameters.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            } else {
                parameters = parameters.setIgnoredTextSelectionFlags(
                    parameters.build().ignoredTextSelectionFlags or C.SELECTION_FLAG_FORCED
                )
            }
            setParameters(parameters)
        }

        val loadControl = NuvioExoPlayerPerformanceHelper.buildLoadControl(
            context = context,
            bufferSettings = PlaybackBufferSettings(
                enabled = playerSettings.bufferEngineEnabled,
                minBufferMs = playerSettings.minBufferMs,
                maxBufferMs = playerSettings.maxBufferMs,
                bufferForPlaybackMs = playerSettings.bufferForPlaybackMs,
                bufferForPlaybackAfterRebufferMs = playerSettings.bufferForPlaybackAfterRebufferMs,
                backBufferDurationMs = playerSettings.backBufferDurationMs,
                targetBufferSizeMb = playerSettings.targetBufferSizeMb,
            ),
            dataSaver = playerSettings.dataSaverEnabled,
        )

        val player = if (useLibass) {
            AssHandler.setRenderScale(libassRenderScaleFraction(playerSettings.libassRenderScale))
            ExoPlayer.Builder(context)
                .setTrackSelector(trackSelector)
                .setLoadControl(loadControl)
                .buildWithAssSupportCompat(
                    context = context,
                    dataSourceFactory = dataSourceFactory,
                    extractorsFactory = extractorsFactory,
                    renderersFactory = renderersFactory,
                    videoEffectsActive = useEnhancementPipeline,
                )
        } else {
            val mediaSourceFactory = DefaultMediaSourceFactory(
                dataSourceFactory,
                MatroskaClusterSeekExtractorsFactory(extractorsFactory),
            )

            ExoPlayer.Builder(context)
                .setRenderersFactory(renderersFactory)
                .setTrackSelector(trackSelector)
                .setLoadControl(loadControl)
                .setMediaSourceFactory(AudioDelayMediaSourceFactory(mediaSourceFactory) { PlayerSettingsRepository.uiState.value.audioDelayMs.toLong() * 1000 })
                .build()
        }

        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true,
        )
        enhancementReloadState.firstOrNull()?.let { (parameters, volume) ->
            player.playbackParameters = parameters
            player.volume = volume
        }
        enhancementReloadState.clear()
        enhancementController.attach(player)
        player.applySubtitleTrackPreferences(
            preferredLanguage = playerSettings.preferredSubtitleLanguage,
            useForcedSubtitles = playerSettings.subtitleStyle.useForcedSubtitles,
            autoSelectionApplied = false,
            hasActiveSubtitle = false,
            useCustomSubtitles = false,
        )
        player
    }

    val nowPlayingController = remember(context, exoPlayer) {
        AndroidPlayerNowPlayingController(
            context = context,
            controls = AndroidPlayerNowPlayingController.PlaybackControls(
                play = {
                    if (context.canStartVideoPlayback()) exoPlayer.play()
                },
                pause = exoPlayer::pause,
                seekTo = { positionMs -> exoPlayer.seekTo(positionMs.coerceAtLeast(0L)) },
                seekBy = { offsetMs ->
                    exoPlayer.seekTo((exoPlayer.currentPosition + offsetMs).coerceAtLeast(0L))
                },
            ),
        )
    }

    val recovery = remember(exoPlayer) {
        if (Uri.parse(sourceUrl).scheme in listOf("http", "https") && !isLoopbackPlaybackSource(sourceUrl)) {
            StreamRecovery(fallbackStartPositionMs ?: initialPositionMs ?: 0L)
        } else null
    }

    fun dispatchExoPlayerSnapshot() {
        val raw = exoPlayer.snapshot().withFractionResumeHold(fractionResume)
        val snapshot = if (exoPlayer.isCurrentMediaItemLive) raw else recovery?.snapshot(raw) ?: raw
        latestOnSnapshot.value(snapshot)
        nowPlayingController.syncPlayback(snapshot)
    }

    fun releaseFractionResumeHold() {
        if (!fractionResume.isHolding) return
        fractionResume.fraction = null
        exoPlayer.playWhenReady = latestPlayWhenReady.value && context.canStartVideoPlayback()
        dispatchExoPlayerSnapshot()
    }

    DisposableEffect(nowPlayingController) {
        onDispose { nowPlayingController.release() }
    }

    LaunchedEffect(exoPlayer, resolvedMediaItem, initialPositionRequestKey) {
        val mediaItem = resolvedMediaItem ?: return@LaunchedEffect
        val requestedStartPositionMs = fallbackStartPositionMs
            ?: initialPositionMs?.takeIf { it > 0L }
        playbackDiagnostics.attempt += 1
        playbackDiagnostics.prepareStartedAtMs = SystemClock.elapsedRealtime()
        Log.i(
            PLAYER_DIAGNOSTIC_TAG,
            "prepare begin attempt=${playbackDiagnostics.attempt} " +
                "source=${diagnosticPlaybackSource(sourceUrl)} audioSource=${!sourceAudioUrl.isNullOrBlank()} " +
                "mime=${mediaItem.localConfiguration?.mimeType ?: "auto"} " +
                "startPositionMs=${requestedStartPositionMs ?: 0L}",
        )
        recovery?.onSourceReload()
        exoPlayer.setPlaybackMediaItem(mediaItem, requestedStartPositionMs)
        if (fallbackStartPositionMs == null) {
            initialPositionRequestKey?.let { key ->
                latestOnInitialPositionHandled.value(
                    key,
                    requestedStartPositionMs != null || fractionResume.isHolding,
                )
            }
        }
        if (fractionResume.isHolding) exoPlayer.playWhenReady = false
        exoPlayer.prepare()
    }

    val pendingSubtitleTrackIndex = remember { mutableListOf<Int>() }
    val pendingAudioTrackSelection = remember { mutableListOf<TrackSelectionSnapshot>() }
    var subtitleSelectionJob by remember { mutableStateOf<Job?>(null) }

    val sidecarController = remember(exoPlayer, coroutineScope) {
        SidecarSubtitleController(
            scope = coroutineScope,
            getPlayer = { exoPlayer },
            getSubtitleDelayMs = { latestSubtitleDelayMs.value },
            cueMetrics = cueMetrics,
            styleAssCue = { cue ->
                cue.withSubtitlePreferences(currentSubtitleStyle.overrideEmbeddedStyles, currentSubtitleStyle.stripSdh)
            },
            onAssTrackChanged = {
                // While the player is being rebuilt, the view may already show its successor.
                if (playerViewRef?.player === exoPlayer) libassOverlayRef?.sync(exoPlayer)
            },
        )
    }

    // A subtitle file lays itself out again on its own, cues read during playback only change with the track.
    val latestRelayoutLiveCues = rememberUpdatedState {
        if (!sidecarController.isSidecarActive()) {
            liveCueLayout.relayout(cueMetrics())?.let { playerViewRef?.subtitleView?.setCues(it) }
        }
    }

    fun syncPlayerViewKeepScreenOn() {
        playerViewRef?.keepScreenOn = exoPlayer.shouldKeepPlayerScreenOn()
    }

    fun preserveAudioSelectionForReload(reason: String) {
        pendingAudioTrackSelection.clear()
        val selection = exoPlayer.captureSelectedTrack(C.TRACK_TYPE_AUDIO) ?: return
        pendingAudioTrackSelection.add(selection)
        Log.d(TAG, "$reason: preserving audio track index=${selection.index} id=${selection.id}")
    }

    fun preserveSubtitleSelectionForReload() {
        pendingSubtitleTrackIndex.clear()
        pendingSubtitleTrackIndex.add(exoPlayer.captureSelectedTrack(C.TRACK_TYPE_TEXT)?.index ?: -1)
    }

    fun preservePlaybackForReload(reason: String) {
        preserveAudioSelectionForReload(reason)
        preserveSubtitleSelectionForReload()
        enhancementReloadState.clear()
        enhancementReloadState += exoPlayer.playbackParameters to exoPlayer.volume
    }

    LaunchedEffect(exoPlayer, enhancementSettings.videoEnhancement, enhancementSettings.enhancementResolution) {
        if (enhancementSettings.videoEnhancement != VideoEnhancement.Off && !useEnhancementPipeline) {
            // Establish the processing path before prepare; preserve playback on the one-time rebuild.
            preservePlaybackForReload("video enhancement")
            fallbackStartPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            enhancementPipelineBlocked = false
            enhancementPipelineRequested = true
        } else {
            enhancementController.select(enhancementSettings.videoEnhancement, enhancementSettings.enhancementResolution)
        }
    }

    LaunchedEffect(exoPlayer, libassWanted) {
        if (libassWanted != useLibass) {
            preservePlaybackForReload("ASS style override")
            fallbackStartPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            useLibass = libassWanted
        }
    }

    // Audio delay moves the video's timestamps, so libass needs both to stay in step with the picture.
    LaunchedEffect(exoPlayer, subtitleDelayMs, enhancementSettings.audioDelayMs) {
        val assHandler = exoPlayer.getAssHandlerCompat() ?: return@LaunchedEffect
        assHandler.subtitleDelayUs = subtitleDelayMs * 1_000L
        assHandler.audioDelayUs = enhancementSettings.audioDelayMs * 1_000L
        libassOverlayRef?.redraw()
    }

    DisposableEffect(exoPlayer) {
        PlayerPictureInPictureManager.registerPausePlaybackCallback {
            exoPlayer.pause()
        }
        PlayerPictureInPictureManager.registerTogglePlaybackCallback {
            if (exoPlayer.isPlaying) {
                exoPlayer.pause()
            } else if (context.canStartVideoPlayback()) {
                if (exoPlayer.playbackState == androidx.media3.common.Player.STATE_ENDED) {
                    exoPlayer.seekTo(0L)
                }
                exoPlayer.play()
            }
        }

        fun reportPlayerError(error: PlaybackException) {
            if (
                playerSettings.decoderPriority == DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON &&
                effectiveDecoderPriority != DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER &&
                error.isDecoderFailure()
            ) {
                Log.w(
                    TAG,
                    "Decoder failure (${error.errorCodeName}); retrying with app decoders",
                    error,
                )
                fallbackStartPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                decoderPriorityOverride = DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                latestOnError.value(null)
                return
            }
            latestOnError.value(error.localizedMessage ?: runBlocking { getString(Res.string.player_unable_to_play_stream) })
        }

        var probeJob: Job? = null
        var selectedTextTrack: String? = null
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                sidecarController.restoreAssTrack()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) recovery?.onSeek(newPosition.positionMs)
                libassOverlayRef?.redraw()
            }

            override fun onPlayerError(error: PlaybackException) {
                // Reported by a player that is slow to close. Its successor may already be playing.
                if ((error.cause as? ExoTimeoutException)?.timeoutOperation == ExoTimeoutException.TIMEOUT_OPERATION_RELEASE) return
                if (enhancementController.isEffectFailure(error)) {
                    preservePlaybackForReload("video enhancement")
                    fallbackStartPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    enhancementController.fail(EnhancementStatus.Failed)
                    enhancementPipelineBlocked = true
                    latestOnError.value(null)
                    return
                }
                syncPlayerViewKeepScreenOn()
                Log.e(
                    PLAYER_DIAGNOSTIC_TAG,
                    "error attempt=${playbackDiagnostics.attempt} " +
                        "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)} " +
                        "code=${error.errorCodeName} cause=${error.cause?.javaClass?.simpleName ?: "none"} " +
                        "positionMs=${exoPlayer.currentPosition.coerceAtLeast(0L)} " +
                        "bufferedMs=${exoPlayer.bufferedPosition.coerceAtLeast(0L)} " +
                        "durationMs=${exoPlayer.duration.coerceAtLeast(0L)} " +
                        "message=${diagnosticPlayerMessage(error.message)} " +
                        "causeChain=${diagnosticThrowableChain(error)}",
                    error,
                )

                if (recovery != null && recovery.canResume && !exoPlayer.isCurrentMediaItemLive &&
                    isRecoverableNetworkError(error.errorCode, error.cause)
                ) {
                    recovery.onNetworkError(SystemClock.elapsedRealtime())
                    return
                }
                recovery?.stop()
                val isSourceError = error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                        error.cause?.toString()?.contains("UnrecognizedInputFormatException") == true

                if (isSourceError && !probeAttempted) {
                    probeAttempted = true
                    probeJob = coroutineScope.launch {
                        val probedMime = withContext(Dispatchers.IO) {
                            probeMimeType(sourceUrl, sanitizedSourceHeaders)
                        }
                        val currentItem = exoPlayer.currentMediaItem
                        if (probedMime != null && currentItem != null &&
                            probedMime != currentItem.localConfiguration?.mimeType
                        ) {
                            fallbackStartPositionMs = recovery?.positionMs ?: exoPlayer.currentPosition.coerceAtLeast(0L)
                            resolvedMediaItem = currentItem.buildUpon().setMimeType(probedMime).build()
                            latestOnError.value(null)
                            return@launch
                        }
                        reportPlayerError(error)
                    }
                    return
                }

                reportPlayerError(error)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val stateName = when (playbackState) {
                    Player.STATE_IDLE -> "IDLE"
                    Player.STATE_BUFFERING -> "BUFFERING"
                    Player.STATE_READY -> "READY"
                    Player.STATE_ENDED -> "ENDED"
                    else -> "UNKNOWN($playbackState)"
                }
                Log.d(TAG, "onPlaybackStateChanged: $stateName")
                Log.i(
                    PLAYER_DIAGNOSTIC_TAG,
                    "state=$stateName attempt=${playbackDiagnostics.attempt} " +
                        "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)} " +
                        "positionMs=${exoPlayer.currentPosition.coerceAtLeast(0L)} " +
                        "bufferedMs=${exoPlayer.bufferedPosition.coerceAtLeast(0L)} " +
                        "durationMs=${exoPlayer.duration.coerceAtLeast(0L)} " +
                        "playWhenReady=${exoPlayer.playWhenReady} " +
                        "terminalError=${exoPlayer.playerError?.errorCodeName ?: "none"}",
                )
                if (playbackState == Player.STATE_READY && fractionResume.isHolding) {
                    // After the seek, wait for its frame; a stream with no video has none to wait for.
                    val awaitsVideoFrame = fractionResume.seekIssued &&
                        exoPlayer.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
                    if (!awaitsVideoFrame) releaseFractionResumeHold()
                }
                if (playbackState == Player.STATE_READY) {
                    fallbackStartPositionMs = null
                    latestOnError.value(null)
                    exoPlayer.logCurrentTracks("STATE_READY")
                }
                syncPlayerViewKeepScreenOn()
                dispatchExoPlayerSnapshot()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                Log.i(
                    PLAYER_DIAGNOSTIC_TAG,
                    "isPlaying=$isPlaying attempt=${playbackDiagnostics.attempt} " +
                        "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)} " +
                        "positionMs=${exoPlayer.currentPosition.coerceAtLeast(0L)}",
                )
                syncPlayerViewKeepScreenOn()
                dispatchExoPlayerSnapshot()
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                val fraction = fractionResume.fraction ?: return
                val durationMs = exoPlayer.duration
                if (fractionResume.seekIssued || durationMs <= 0L) return
                if (exoPlayer.isCurrentMediaItemSeekable) {
                    fractionResume.seekIssued = true
                    exoPlayer.seekTo((durationMs.toDouble() * fraction.toDouble()).toLong())
                } else {
                    releaseFractionResumeHold()
                }
            }

            override fun onRenderedFirstFrame() {
                if (fractionResume.seekIssued) releaseFractionResumeHold()
                Log.i(
                    PLAYER_DIAGNOSTIC_TAG,
                    "firstFrame attempt=${playbackDiagnostics.attempt} " +
                        "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)} " +
                        "positionMs=${exoPlayer.currentPosition.coerceAtLeast(0L)}",
                )
            }

            override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
                dispatchExoPlayerSnapshot()
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                dispatchExoPlayerSnapshot()
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoAspectRatio = videoSize.width.toFloat() / videoSize.height.toFloat()
                }
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                Log.d(TAG, "onTracksChanged: ${tracks.groups.size} groups total")
                exoPlayer.logCurrentTracks("onTracksChanged")
                val textTrack = tracks.selectedTextTrackKey()
                if (textTrack != selectedTextTrack) {
                    selectedTextTrack = textTrack
                    builtInRtlSession.reset()
                }
                libassOverlayRef?.sync(exoPlayer)
                pendingAudioTrackSelection.firstOrNull()?.let { selection ->
                    if (tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO }) {
                        pendingAudioTrackSelection.clear()
                        val restored = exoPlayer.restoreTrackSelection(selection)
                        Log.d(TAG, "onTracksChanged: restored pending audio selection=$restored")
                    }
                }
                if (pendingSubtitleTrackIndex.isNotEmpty() && tracks.groups.isNotEmpty()) {
                    val idx = pendingSubtitleTrackIndex.removeAt(0)
                    Log.d(TAG, "onTracksChanged: applying pending subtitle selection index=$idx")
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, idx < 0)
                        .build()
                    if (idx >= 0) {
                        exoPlayer.selectTrackByIndex(C.TRACK_TYPE_TEXT, idx)
                    }
                }
                dispatchExoPlayerSnapshot()
            }

        }
        exoPlayer.addListener(listener)
        onDispose {
            PlayerPictureInPictureManager.registerPausePlaybackCallback(null)
            PlayerPictureInPictureManager.registerTogglePlaybackCallback(null)
            probeJob?.cancel()
            exoPlayer.removeListener(listener)
            playerViewRef?.keepScreenOn = false
            subtitleSelectionJob?.cancel()
            sidecarController.stopSidecarAddonSubtitle(clearView = true)
        }
    }

    ObserveVideoPlaybackInterruptions(context.findActivity(), exoPlayer::pause)
    DisposableEffect(exoPlayer) {
        onDispose {
            // Both use libass, which goes away with the player.
            sidecarController.stopSidecarAddonSubtitle(clearView = true)
            libassOverlayRef?.release(exoPlayer)
            try {
                exoPlayer.releaseWithAssSupportCompat()
            } catch (error: Exception) {
                Log.w(TAG, "Player cleanup failed", error)
                enhancementController.fail(EnhancementStatus.Failed)
            } finally {
                enhancementController.close()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { VodCache.evictCachedSession() }
    }

    LaunchedEffect(exoPlayer, playWhenReady) {
        exoPlayer.playWhenReady = latestPlayWhenReady.value && context.canStartVideoPlayback() &&
            !fractionResume.isHolding
        syncPlayerViewKeepScreenOn()
        dispatchExoPlayerSnapshot()
    }

    LaunchedEffect(exoPlayer) {
        val controller =
            object : PlayerEngineController {
                override val playbackEngine = AndroidPlaybackEngine.ExoPlayer
                override fun play() {
                    if (context.canStartVideoPlayback()) exoPlayer.play()
                }

                override fun pause() {
                    exoPlayer.pause()
                }

                override fun seekTo(positionMs: Long) {
                    exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
                }

                override fun seekBy(offsetMs: Long) {
                    exoPlayer.seekTo((exoPlayer.currentPosition + offsetMs).coerceAtLeast(0L))
                }

                override fun retry() {
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = context.canStartVideoPlayback()
                }

                override fun setPlaybackSpeed(speed: Float) {
                    exoPlayer.setPlaybackSpeed(speed)
                }

                override fun updateNowPlayingMetadata(info: PlayerNowPlayingInfo) {
                    nowPlayingController.updateMetadata(info)
                }

                 override fun clearNowPlayingInfo() {
                     nowPlayingController.clear()
                 }

                 override suspend fun getMediaInfo(): PlayerMediaInfo {
                     val video = exoPlayer.videoFormat
                     val audio = exoPlayer.audioFormat
                     return PlayerMediaInfo(
                         videoCodec = CustomDefaultTrackNameProvider.formatNameFromMime(video?.sampleMimeType),
                         videoWidth = video?.width?.takeIf { it > 0 },
                         videoHeight = video?.height?.takeIf { it > 0 },
                         videoFrameRate = video?.frameRate?.takeIf { it > 0f },
                         videoBitrate = video?.bitrate?.takeIf { it > 0 },
                         audioCodec = CustomDefaultTrackNameProvider.formatNameFromMime(audio?.sampleMimeType),
                         audioChannels = audio?.channelCount?.takeIf { it > 0 },
                         audioSampleRate = audio?.sampleRate?.takeIf { it > 0 },
                         hdr = video?.hdrFormats().orEmpty(),
                         bitDepth = video?.colorInfo?.lumaBitdepth?.takeIf { it > 0 },
                     )
                 }

                override fun getAudioTracks(): List<AudioTrack> =
                    exoPlayer.extractAudioTracks(context)

                override fun getSubtitleTracks(): List<SubtitleTrack> {
                    val tracks = exoPlayer.extractSubtitleTracks(context)
                    Log.d(TAG, "getSubtitleTracks: found ${tracks.size} tracks")
                    tracks.forEach { t ->
                        Log.d(TAG, "  track idx=${t.index} id=${t.id} label='${t.label}' lang=${t.language} selected=${t.isSelected}")
                    }
                    return tracks
                }

                override fun selectAudioTrack(index: Int) {
                    exoPlayer.selectTrackByIndex(C.TRACK_TYPE_AUDIO, index)
                }

                override fun getVideoQualities(): List<VideoQuality> =
                    exoPlayer.extractVideoQualities(
                        cap = DataSaverVideoCap.takeIf { playerSettings.dataSaverEnabled },
                    )

                override fun selectVideoQuality(id: String?) {
                    exoPlayer.applyVideoQualityOverride(id)
                }

                override fun selectSubtitleTrack(index: Int) {
                    Log.d(TAG, "selectSubtitleTrack: index=$index")
                    activeExternalSubtitleUrl = null
                    sidecarController.stopSidecarAddonSubtitle(clearView = true)
                    if (index < 0) {
                        Log.d(TAG, "selectSubtitleTrack: disabling text tracks")
                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            .build()
                        return
                    }
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .build()
                    exoPlayer.selectTrackByIndex(C.TRACK_TYPE_TEXT, index)
                    Log.d(TAG, "selectSubtitleTrack: after selection, textDisabled=${exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)}")
                    exoPlayer.logCurrentTracks("after selectSubtitleTrack")
                }

                override fun setSubtitleUri(url: String) {
                    Log.d(TAG, "setSubtitleUri: url=$url")
                    activeExternalSubtitleUrl = url
                    subtitleSelectionJob?.cancel()
                    if (sidecarController.canAttachAddonSubtitleViaSidecar(url)) {
                        Log.d(TAG, "setSubtitleUri: using buffer-preserving sidecar for url=$url")
                        val headers = externalSubtitles.firstOrNull { it.url == url }?.headers.orEmpty()
                        val attached = sidecarController.startSidecarAddonSubtitle(
                            url = url,
                            headers = headers,
                        )
                        if (attached) {
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                            return
                        }
                    }
                    subtitleSelectionJob = coroutineScope.launch {
                        val currentPosition = exoPlayer.currentPosition
                        val wasPlaying = exoPlayer.isPlaying
                        val currentMediaItem = exoPlayer.currentMediaItem ?: run {
                            Log.e(TAG, "setSubtitleUri: currentMediaItem is null, aborting")
                            return@launch
                        }
                        preserveAudioSelectionForReload("setSubtitleUri")
                        val resolvedMime = withContext(Dispatchers.IO) {
                            resolveSubtitleMimeType(url)
                        }
                        selectedExternalSubtitleMimeType = resolvedMime
                        Log.d(TAG, "setSubtitleUri: currentPosition=$currentPosition, wasPlaying=$wasPlaying")
                        val subtitleConfig = MediaItem.SubtitleConfiguration.Builder(Uri.parse(url))
                            .setId(attachedSubtitleTrackId(url))
                            .setMimeType(resolvedMime)
                            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                            .setRoleFlags(C.ROLE_FLAG_SUBTITLE)
                            .build()
                        Log.d(
                            TAG,
                            "setSubtitleUri: subtitleConfig built, uri=${subtitleConfig.uri}, mime=${subtitleConfig.mimeType}, selectionFlags=${subtitleConfig.selectionFlags}"
                        )
                        val newMediaItem = currentMediaItem.buildUpon()
                            .setSubtitleConfigurations(listOf(subtitleConfig))
                            .build()
                        Log.d(TAG, "setSubtitleUri: newMediaItem subtitleConfigs count=${newMediaItem.localConfiguration?.subtitleConfigurations?.size}")
                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                            .setPreferredTextRoleFlags(C.ROLE_FLAG_SUBTITLE)
                            .build()
                        Log.d(TAG, "setSubtitleUri: track params set before prepare, textDisabled=${exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)}")
                        exoPlayer.setPlaybackMediaItem(newMediaItem, currentPosition)
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = wasPlaying
                        Log.d(TAG, "setSubtitleUri: prepare() called, waiting for STATE_READY")
                    }
                }

                override fun clearExternalSubtitle() {
                    Log.d(TAG, "clearExternalSubtitle called")
                    activeExternalSubtitleUrl = null
                    subtitleSelectionJob?.cancel()
                    sidecarController.stopSidecarAddonSubtitle(clearView = true)
                    selectedExternalSubtitleMimeType = null
                    val currentPosition = exoPlayer.currentPosition
                    val wasPlaying = exoPlayer.isPlaying
                    val currentMediaItem = exoPlayer.currentMediaItem ?: return
                    if (currentMediaItem.localConfiguration?.subtitleConfigurations?.isNotEmpty() == true) {
                        preserveAudioSelectionForReload("clearExternalSubtitle")
                        val newMediaItem = currentMediaItem.buildUpon()
                            .setSubtitleConfigurations(emptyList())
                            .build()
                        exoPlayer.setPlaybackMediaItem(newMediaItem, currentPosition)
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = wasPlaying
                    } else {
                        selectSubtitleTrack(-1)
                    }
                    Log.d(TAG, "clearExternalSubtitle: done, position=$currentPosition")
                }

                override fun clearExternalSubtitleAndSelect(trackIndex: Int) {
                    Log.d(TAG, "clearExternalSubtitleAndSelect: trackIndex=$trackIndex")
                    activeExternalSubtitleUrl = null
                    subtitleSelectionJob?.cancel()
                    sidecarController.stopSidecarAddonSubtitle(clearView = true)
                    selectedExternalSubtitleMimeType = null
                    val currentPosition = exoPlayer.currentPosition
                    val wasPlaying = exoPlayer.isPlaying
                    val currentMediaItem = exoPlayer.currentMediaItem ?: return
                    if (currentMediaItem.localConfiguration?.subtitleConfigurations?.isNotEmpty() == true) {
                        pendingSubtitleTrackIndex.clear()
                        pendingSubtitleTrackIndex.add(trackIndex)
                        preserveAudioSelectionForReload("clearExternalSubtitleAndSelect")
                        val newMediaItem = currentMediaItem.buildUpon()
                            .setSubtitleConfigurations(emptyList())
                            .build()
                        exoPlayer.setPlaybackMediaItem(newMediaItem, currentPosition)
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = wasPlaying
                    } else {
                        pendingSubtitleTrackIndex.clear()
                        selectSubtitleTrack(trackIndex)
                    }
                    Log.d(TAG, "clearExternalSubtitleAndSelect: done, pending=$trackIndex position=$currentPosition")
                }

                override val rendersAssNatively: Boolean get() = playerSettings.useLibass

                override fun applySubtitleStyle(style: SubtitleStyleState) {
                    currentSubtitleStyle = style
                    playerViewRef?.applySubtitleStyle(style, pipSubtitleScale)
                }

                override fun applySubtitlePreferences(
                    preferredLanguage: String,
                    secondaryPreferredLanguage: String?,
                    useForcedSubtitles: Boolean,
                    autoSelectionApplied: Boolean,
                    hasActiveSubtitle: Boolean,
                    useCustomSubtitles: Boolean,
                ) {
                    exoPlayer.applySubtitleTrackPreferences(
                        preferredLanguage = preferredLanguage,
                        useForcedSubtitles = useForcedSubtitles,
                        autoSelectionApplied = autoSelectionApplied,
                        hasActiveSubtitle = hasActiveSubtitle,
                        useCustomSubtitles = useCustomSubtitles,
                    )
                }

                override fun setSubtitleDelayMs(delayMs: Int) {
                    subtitleDelayMs = delayMs.coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS)
                }
            }
        onControllerReady(controller)
        // A rebuilt player starts without the subtitle file its predecessor was showing.
        activeExternalSubtitleUrl?.let(controller::setSubtitleUri)
    }

    LaunchedEffect(exoPlayer) {
        if (recovery == null) return@LaunchedEffect
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        while (isActive) {
            delay(1_000L)
            if (exoPlayer.isCurrentMediaItemLive) continue
            val action = recovery.poll(
                now = SystemClock.elapsedRealtime(),
                buffering = exoPlayer.playbackState == Player.STATE_BUFFERING,
                bufferedMs = exoPlayer.bufferedPosition,
                connected = { connectivity == null || connectivity.activeNetwork != null },
            )
            when (action) {
                StreamRecovery.Action.Wait -> Unit
                StreamRecovery.Action.Retry -> {
                    val resumeMs = recovery.positionMs
                    // Stop a stalled loader before preparing the same item. Keep playWhenReady,
                    // including any pause from a phone call, screen lock or user action.
                    exoPlayer.stop()
                    exoPlayer.seekTo(resumeMs)
                    exoPlayer.prepare()
                }
                StreamRecovery.Action.GiveUp -> {
                    exoPlayer.stop()
                    dispatchExoPlayerSnapshot()
                    val message = getString(Res.string.player_connection_lost)
                    val notify = latestOnConnectionLost.value ?: latestOnError.value
                    notify(message)
                    return@LaunchedEffect
                }
            }
        }
    }

    LaunchedEffect(exoPlayer) {
        while (isActive) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && exoPlayer.playWhenReady && context.isInCallAudioMode()) {
                exoPlayer.pause()
            }
            dispatchExoPlayerSnapshot()
            delay(250L)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            PlayerView(viewContext).apply {
                useController = useNativeController
                layoutParams = android.view.ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                player = exoPlayer
                keepScreenOn = exoPlayer.shouldKeepPlayerScreenOn()
                this.resizeMode = resizeMode.toExoResizeMode()
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                playerViewRef = this
                sidecarController.bindSubtitleView(this.subtitleView)
                subtitleView?.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                    view.post { latestRelayoutLiveCues.value() }
                }
                libassOverlayRef = LibassOverlay(this).also { it.sync(exoPlayer) }
                applySubtitleStyle(currentSubtitleStyle, pipSubtitleScale)
            }
        },
        update = { playerView ->
            playerView.player = exoPlayer
            playerView.useController = useNativeController
            playerView.resizeMode = resizeMode.toExoResizeMode()
            playerViewRef = playerView
            sidecarController.bindSubtitleView(playerView.subtitleView)
            syncPlayerViewKeepScreenOn()
            libassOverlayRef?.sync(exoPlayer)
            playerView.applySubtitleStyle(currentSubtitleStyle, pipSubtitleScale)
            latestRelayoutLiveCues.value()
        },
    )
}

@Composable
private fun LibmpvPlayerSurface(
    sourceUrl: String,
    sourceAudioUrl: String?,
    sourceHeaders: Map<String, String>,
    externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
    modifier: Modifier,
    playWhenReady: Boolean,
    resizeMode: PlayerResizeMode,
    videoOutput: AndroidLibmpvVideoOutput,
    hardwareDecodingEnabled: Boolean,
    yuv420pEnabled: Boolean,
    startPositionMs: Long,
    startFraction: Float?,
    onControllerReady: (PlayerEngineController) -> Unit,
    onSnapshot: (PlayerPlaybackSnapshot) -> Unit,
    onError: (String?) -> Unit,
) {
    val context = LocalContext.current
    val isLocalFileSource = sourceUrl.startsWith("file:", ignoreCase = true)
    val latestOnSnapshot = rememberUpdatedState(onSnapshot)
    val latestOnError = rememberUpdatedState(onError)
    val latestPlayWhenReady = rememberUpdatedState(playWhenReady)
    val coroutineScope = rememberCoroutineScope()
    val playbackDiagnostics = remember { PlaybackDiagnostics() }
    val sanitizedSourceHeaders = remember(sourceHeaders) {
        sanitizePlaybackHeaders(sourceHeaders)
    }
    var playerViewRef by remember { mutableStateOf<NuvioLibmpvView?>(null) }
    val nowPlayingController = remember(context, playerViewRef) {
        playerViewRef?.let { view ->
            AndroidPlayerNowPlayingController(
                context = context,
                controls = AndroidPlayerNowPlayingController.PlaybackControls(
                    play = { if (context.canStartVideoPlayback()) view.setPaused(false) },
                    pause = { view.setPaused(true) },
                    seekTo = { positionMs -> view.seekToMs(positionMs) },
                    seekBy = { offsetMs -> view.seekByMs(offsetMs) },
                ),
            )
        }
    }

    DisposableEffect(nowPlayingController) {
        onDispose { nowPlayingController?.release() }
    }

    ObserveVideoPlaybackInterruptions(context.findActivity()) {
        playerViewRef?.setPaused(true)
    }

    val errorLog = remember(playerViewRef) { MpvErrorLog() }
    /** Stops [view] and shows the error, once per load. */
    fun reportMpvError(view: NuvioLibmpvView, httpStatus: Int?) {
        if (!view.markErrorReported()) return
        coroutineScope.launch(Dispatchers.Main.immediate) {
            val text = getString(Res.string.player_unable_to_play_stream)
            latestOnError.value(if (httpStatus != null) "$text (HTTP $httpStatus)" else text)
            view.setPaused(true)
            view.keepScreenOn = false
        }
    }

    DisposableEffect(playerViewRef, nowPlayingController) {
        val view = playerViewRef ?: return@DisposableEffect onDispose {}
        fun dispatchSnapshot(updateKeepScreenOn: Boolean = false) {
            coroutineScope.launch(Dispatchers.Main.immediate) {
                val snapshot = view.snapshot()
                latestOnSnapshot.value(snapshot)
                nowPlayingController?.syncPlayback(snapshot)
                if (updateKeepScreenOn) {
                    view.keepScreenOn = snapshot.isPlaying || snapshot.isLoading
                }
            }
        }
        val observer = object : MPV.EventObserver {
            override fun eventProperty(property: String) = Unit
            override fun eventProperty(property: String, value: Long) {
                if (property == "cache-buffering-state") {
                    dispatchSnapshot(updateKeepScreenOn = true)
                }
            }
            override fun eventProperty(property: String, value: Boolean) {
                if (property == "eof-reached" && value) {
                    Log.w(
                        PLAYER_DIAGNOSTIC_TAG,
                        "mpv_property=eof-reached value=true attempt=${playbackDiagnostics.attempt} " +
                            "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)}",
                    )
                    coroutineScope.launch {
                        view.snapshot()
                        if (view.stoppedEarly) reportMpvError(view, httpStatus = null)
                    }
                }
                if (property == "eof-reached" || property == "pause" || property == "paused-for-cache" || property == "seeking") {
                    dispatchSnapshot(updateKeepScreenOn = true)
                }
            }
            override fun eventProperty(property: String, value: String) = Unit
            override fun eventProperty(property: String, value: Double) {
                if (property == "duration" || property == "time-pos" || property == "speed") {
                    dispatchSnapshot()
                }
            }
            override fun eventProperty(property: String, value: MPVNode) {
                if (property == "track-list") {
                    view.refreshTracks(context)
                    dispatchSnapshot()
                }
            }
            override fun event(eventId: Int, data: MPVNode) {
                when (eventId) {
                    MPV.mpvEvent.MPV_EVENT_START_FILE -> {
                        errorLog.clear()
                        Log.i(
                            PLAYER_DIAGNOSTIC_TAG,
                            "mpv_event=START_FILE attempt=${playbackDiagnostics.attempt} " +
                                "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)}",
                        )
                        coroutineScope.launch(Dispatchers.Main.immediate) {
                            latestOnError.value(null)
                            val snapshot = PlayerPlaybackSnapshot()
                            latestOnSnapshot.value(snapshot)
                            nowPlayingController?.syncPlayback(snapshot)
                        }
                    }
                    MPV.mpvEvent.MPV_EVENT_FILE_LOADED,
                    MPV.mpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                        if (eventId == MPV.mpvEvent.MPV_EVENT_FILE_LOADED) view.onFileLoaded()
                        coroutineScope.launch(Dispatchers.Main.immediate) {
                            latestOnError.value(null)
                            val snapshot = view.snapshot()
                            Log.i(
                                PLAYER_DIAGNOSTIC_TAG,
                                "mpv_event=${if (eventId == MPV.mpvEvent.MPV_EVENT_FILE_LOADED) "FILE_LOADED" else "PLAYBACK_RESTART"} " +
                                    "attempt=${playbackDiagnostics.attempt} " +
                                    "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)} " +
                                    "positionMs=${snapshot.positionMs} bufferedMs=${snapshot.bufferedPositionMs} " +
                                    "durationMs=${snapshot.durationMs}",
                            )
                            latestOnSnapshot.value(snapshot)
                            nowPlayingController?.syncPlayback(snapshot)
                        }
                    }
                    MPV.mpvEvent.MPV_EVENT_END_FILE -> {
                        val failed = data.nodeString("reason") == "error"
                        val failedLoad = view.currentLoadId()
                        val httpStatus = errorLog.httpStatus()
                        coroutineScope.launch(Dispatchers.Main.immediate) {
                            if (failed) {
                                if (failedLoad != view.currentLoadId()) return@launch
                                val retrying = view.retryWithOtherUserAgent(
                                    httpStatus = httpStatus,
                                    playWhenReady = latestPlayWhenReady.value && context.canStartVideoPlayback(),
                                )
                                if (retrying) return@launch
                                reportMpvError(view, httpStatus)
                            }
                            val snapshot = view.snapshot()
                            Log.w(
                                PLAYER_DIAGNOSTIC_TAG,
                                "mpv_event=END_FILE attempt=${playbackDiagnostics.attempt} " +
                                    "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)} " +
                                    "positionMs=${snapshot.positionMs} bufferedMs=${snapshot.bufferedPositionMs} " +
                                    "durationMs=${snapshot.durationMs} eof=${snapshot.isEnded} " +
                                    "data=${diagnosticPlayerMessage(data.toJson())}",
                            )
                            latestOnSnapshot.value(snapshot)
                            nowPlayingController?.syncPlayback(snapshot)
                            view.keepScreenOn = snapshot.isPlaying || snapshot.isLoading
                        }
                    }
                }
            }
        }
        val logObserver = object : MPV.LogObserver {
            override fun logMessage(prefix: String, level: Int, text: String) {
                errorLog.onLog(text)
                Log.w(
                    PLAYER_DIAGNOSTIC_TAG,
                    "mpv_log level=$level prefix=${diagnosticPlayerMessage(prefix)} " +
                        "message=${diagnosticPlayerMessage(text)}",
                )
            }
        }
        view.mpv.addObserver(observer)
        view.mpv.addLogObserver(logObserver)
        onDispose {
            view.mpv.removeObserver(observer)
            view.mpv.removeLogObserver(logObserver)
        }
    }

    DisposableEffect(playerViewRef) {
        val view = playerViewRef ?: return@DisposableEffect onDispose {}
        PlayerPictureInPictureManager.registerPausePlaybackCallback {
            view.setPaused(true)
        }
        PlayerPictureInPictureManager.registerTogglePlaybackCallback {
            coroutineScope.launch {
                val snapshot = view.snapshot()
                if (snapshot.isPlaying) {
                    view.setPaused(true)
                } else if (context.canStartVideoPlayback()) {
                    if (snapshot.isEnded) {
                        view.seekToMs(0L)
                    }
                    view.setPaused(false)
                }
            }
        }
        onDispose {
            PlayerPictureInPictureManager.registerPausePlaybackCallback(null)
            PlayerPictureInPictureManager.registerTogglePlaybackCallback(null)
            view.keepScreenOn = false
        }
    }

    LaunchedEffect(playerViewRef, sourceUrl, sourceAudioUrl, sanitizedSourceHeaders, externalSubtitles) {
        val view = playerViewRef ?: return@LaunchedEffect
        playbackDiagnostics.attempt += 1
        playbackDiagnostics.prepareStartedAtMs = SystemClock.elapsedRealtime()
        Log.i(
            PLAYER_DIAGNOSTIC_TAG,
            "mpv_prepare_begin attempt=${playbackDiagnostics.attempt} " +
                "source=${diagnosticPlaybackSource(sourceUrl)} audioSource=${!sourceAudioUrl.isNullOrBlank()}",
        )
        val snapshot = PlayerPlaybackSnapshot()
        latestOnSnapshot.value(snapshot)
        nowPlayingController?.syncPlayback(snapshot)
        view.loadSource(
            sourceUrl = sourceUrl,
            sourceAudioUrl = sourceAudioUrl,
            requestHeaders = sanitizedSourceHeaders,
            externalSubtitles = externalSubtitles,
            playWhenReady = latestPlayWhenReady.value && context.canStartVideoPlayback(),
            startPositionMs = startPositionMs,
            startFraction = startFraction,
        )
    }

    LaunchedEffect(playerViewRef, playWhenReady) {
        val view = playerViewRef ?: return@LaunchedEffect
        view.setPaused(!latestPlayWhenReady.value || !context.canStartVideoPlayback())
        val snapshot = view.snapshot()
        view.keepScreenOn = snapshot.isPlaying || snapshot.isLoading
        latestOnSnapshot.value(snapshot)
        nowPlayingController?.syncPlayback(snapshot)
    }

    LaunchedEffect(playerViewRef, resizeMode) {
        playerViewRef?.applyResizeMode(resizeMode)
    }

    LaunchedEffect(playerViewRef, sourceUrl, sourceAudioUrl, sanitizedSourceHeaders, externalSubtitles) {
        val view = playerViewRef ?: return@LaunchedEffect
        onControllerReady(view.controller(context, nowPlayingController))
    }

    LaunchedEffect(playerViewRef) {
        val view = playerViewRef ?: return@LaunchedEffect
        while (isActive) {
            val snapshot = view.snapshot()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
                (snapshot.isPlaying || snapshot.isLoading) && context.isInCallAudioMode()
            ) view.setPaused(true)
            latestOnSnapshot.value(snapshot)
            nowPlayingController?.syncPlayback(snapshot)
            view.keepScreenOn = snapshot.isPlaying || snapshot.isLoading
            delay(250L)
        }
    }

    LaunchedEffect(playerViewRef, sourceUrl) {
        val view = playerViewRef ?: return@LaunchedEffect
        // libmpv itself never gives up on a server that accepts the request and then sends nothing.
        // A torrent (loopback) is slow for good reasons, and files don't stall.
        if (!sourceUrl.startsWith("http", ignoreCase = true) || isLoopbackPlaybackSource(sourceUrl)) return@LaunchedEffect
        var loadId = view.currentLoadId()
        var counters = MpvStartupWatchdog.Counters()
        var lastCacheSec = 0.0
        while (isActive) {
            delay(MpvStartupWatchdog.POLL_INTERVAL_MS)
            if (view.currentLoadId() != loadId) {
                loadId = view.currentLoadId()
                counters = MpvStartupWatchdog.Counters()
                lastCacheSec = 0.0
            }
            val waiting = !view.isFileLoaded && !view.isErrorReported() &&
                latestPlayWhenReady.value && context.canStartVideoPlayback()
            val state = if (waiting) view.startupState() else null
            val cacheSec = state?.cacheSec ?: 0.0
            val step = MpvStartupWatchdog.step(
                waiting = state != null,
                idle = state?.idle == true,
                cacheProgressing = MpvStartupWatchdog.cacheIsProgressing(lastCacheSec, cacheSec),
                counters = counters,
            )
            lastCacheSec = maxOf(lastCacheSec, cacheSec)
            counters = step.counters
            if (step.gaveUp && view.currentLoadId() == loadId) {
                Log.e(
                    PLAYER_DIAGNOSTIC_TAG,
                    "mpv_startup_timeout attempt=${playbackDiagnostics.attempt} " +
                        "elapsedMs=${diagnosticElapsedSince(playbackDiagnostics.prepareStartedAtMs)}",
                )
                view.stopLoading()
                reportMpvError(view, errorLog.httpStatus())
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            NuvioLibmpvView(
                context = viewContext,
                videoOutput = if (isLocalFileSource) AndroidLibmpvVideoOutput.Gpu else videoOutput,
                hardwareDecodingEnabled = if (isLocalFileSource) false else hardwareDecodingEnabled,
                yuv420pEnabled = yuv420pEnabled,
            ).apply {
                layoutParams = android.view.ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                keepScreenOn = false
                runCatching {
                    Utils.copyAssets(viewContext)
                    initialize(viewContext.filesDir.path, viewContext.cacheDir.path)
                }.onFailure { error ->
                    Log.e(TAG, "Failed to initialize libmpv", error)
                    latestOnError.value(error.localizedMessage ?: "libmpv unavailable")
                }
                playerViewRef = this
            }
        },
        update = { view ->
            playerViewRef = view
            view.applyResizeMode(resizeMode)
        },
        onRelease = { view ->
            if (playerViewRef === view) playerViewRef = null
            view.releaseMpv()
        },
    )
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

private fun Context.canStartVideoPlayback(): Boolean {
    val activity = findActivity()
    if (activity?.isFinishing == true || activity?.isDestroyed == true) return false
    val visible = (activity as? LifecycleOwner)?.lifecycle?.currentState
        ?.isAtLeast(Lifecycle.State.STARTED) != false
    return (visible || activity?.isInPictureInPictureMode == true) && canPlayVideo()
}

private class NuvioLibmpvView(
    context: Context,
    private val videoOutput: AndroidLibmpvVideoOutput,
    private val hardwareDecodingEnabled: Boolean,
    private val yuv420pEnabled: Boolean,
    attrs: AttributeSet? = null,
) : BaseMPVView(context, attrs) {
    private val mpvDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "NuvioLibmpv").apply { isDaemon = true }
    }.asCoroutineDispatcher()
    private val mpvScope = CoroutineScope(SupervisorJob() + mpvDispatcher)
    private val released = AtomicBoolean(false)
    private var currentSourceUrl: String? = null
    private var currentSourceAudioUrl: String? = null
    private var originalRequestHeaders: Map<String, String> = emptyMap()
    private var currentRequestHeaders: Map<String, String> = emptyMap()
    private var userAgentRetried = false
    private var startPositionMs = 0L
    private var startFraction: Float? = null
    /** Counts loads, so that a late event or timeout of an earlier one can be told apart. */
    private val loadId = AtomicInteger(0)
    private val errorReportedLoadId = AtomicInteger(-1)
    /** mpv has opened the current file and read its tracks. */
    @Volatile
    var isFileLoaded = false
        private set
    /** The stream broke off well before its end, which mpv reports as the end of the file. */
    @Volatile
    var stoppedEarly = false
        private set
    /** Kept because mpv forgets the position as soon as a file fails. */
    private var lastPositionMs = 0L
    private var currentExternalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle> = emptyList()
    @Volatile
    private var latestSnapshot = PlayerPlaybackSnapshot()
    @Volatile
    private var latestAudioTracks: List<LibmpvTrack> = emptyList()
    @Volatile
    private var latestSubtitleTracks: List<LibmpvTrack> = emptyList()

    override fun initOptions() {
        setVo(videoOutput.mpvValue)
        mpv.setOptionString("profile", "fast")
        mpv.setOptionString("hwdec", if (hardwareDecodingEnabled) "auto" else "no")
        if (yuv420pEnabled) {
            mpv.setOptionString("vf", "format=yuv420p")
        }
        mpv.setOptionString("msg-level", "all=warn")
        mpv.setOptionString("user-agent", PlayerPlaybackNetworking.DEFAULT_USER_AGENT)
        mpv.setOptionString("tls-verify", "yes")
        mpv.setOptionString("tls-ca-file", "${context.filesDir.path}/cacert.pem")
        mpv.setOptionString("demuxer-max-bytes", "${libmpvCacheBytes()}").logIfMpvError("demuxer-max-bytes")
        mpv.setOptionString("demuxer-max-back-bytes", "${libmpvCacheBytes()}").logIfMpvError("demuxer-max-back-bytes")
        mpv.setOptionString("vd-lavc-film-grain", "cpu")
        mpv.setPropertyBoolean("keep-open", true)
        mpv.setPropertyBoolean("input-default-bindings", true)
        mpv.setPropertyBoolean("audio-fallback-to-null", true)
    }

    override fun postInitOptions() = Unit

    override fun observeProperties() {
        // BaseMPVView sets "once", with which libmpv shuts down after a file that fails to open and
        // no later load, retry included, does anything.
        mpv.setOptionString("idle", "yes").logIfMpvError("idle")
        val props = mapOf(
            "pause" to MPV.mpvFormat.MPV_FORMAT_FLAG,
            "paused-for-cache" to MPV.mpvFormat.MPV_FORMAT_FLAG,
            "core-idle" to MPV.mpvFormat.MPV_FORMAT_FLAG,
            "eof-reached" to MPV.mpvFormat.MPV_FORMAT_FLAG,
            "seeking" to MPV.mpvFormat.MPV_FORMAT_FLAG,
            "cache-buffering-state" to MPV.mpvFormat.MPV_FORMAT_INT64,
            "duration" to MPV.mpvFormat.MPV_FORMAT_DOUBLE,
            "time-pos" to MPV.mpvFormat.MPV_FORMAT_DOUBLE,
            "demuxer-cache-time" to MPV.mpvFormat.MPV_FORMAT_DOUBLE,
            "speed" to MPV.mpvFormat.MPV_FORMAT_DOUBLE,
            "track-list" to MPV.mpvFormat.MPV_FORMAT_NODE,
        )
        props.forEach { (name, format) -> mpv.observeProperty(name, format) }
    }

    suspend fun loadSource(
        sourceUrl: String,
        sourceAudioUrl: String?,
        requestHeaders: Map<String, String>,
        externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
        playWhenReady: Boolean,
        startPositionMs: Long,
        startFraction: Float?,
    ) = withContext(mpvDispatcher) {
        if (!released.get()) {
            val sameSource =
                currentSourceUrl == sourceUrl &&
                    currentSourceAudioUrl == sourceAudioUrl &&
                    originalRequestHeaders == requestHeaders &&
                    currentExternalSubtitles == externalSubtitles
            currentSourceUrl = sourceUrl
            currentSourceAudioUrl = sourceAudioUrl
            originalRequestHeaders = requestHeaders
            currentExternalSubtitles = externalSubtitles
            if (!sameSource) {
                this@NuvioLibmpvView.startPositionMs = startPositionMs
                this@NuvioLibmpvView.startFraction = startFraction
                resetUserAgentNow()
                loadCurrentSourceNow(playWhenReady = playWhenReady)
            } else {
                applyRequestHeadersNow(currentRequestHeaders)
                setPausedNow(!playWhenReady)
            }
        }
    }

    private fun resetUserAgentNow() {
        val url = currentSourceUrl ?: return
        currentRequestHeaders = PlayerPlaybackNetworking.resolvePlaybackHeadersForUrl(url, originalRequestHeaders)
        userAgentRetried = false
    }

    /**
     * Loads the source again with the other User-Agent when the host turned this one away, as
     * [PlayerPlaybackNetworking.UserAgentFallbackInterceptor] does for ExoPlayer. False when there
     * is nothing left to try.
     */
    suspend fun retryWithOtherUserAgent(httpStatus: Int?, playWhenReady: Boolean): Boolean {
        if (released.get()) return false
        return withContext(mpvDispatcher) {
            val url = currentSourceUrl
            if (released.get() || url == null) return@withContext false
            when {
                !userAgentRetried && currentRequestHeaders != originalRequestHeaders &&
                    httpStatus in PlayerPlaybackNetworking.UA_REJECTION_CODES -> {
                    PlayerPlaybackNetworking.forgetFallbackUserAgentHost(url)
                    currentRequestHeaders = originalRequestHeaders
                }
                PlayerPlaybackNetworking.shouldRetryWithFallbackUserAgent(
                    httpStatus = httpStatus,
                    headers = currentRequestHeaders,
                    alreadyRetried = userAgentRetried,
                ) -> currentRequestHeaders = PlayerPlaybackNetworking.withFallbackUserAgent(currentRequestHeaders)
                else -> return@withContext false
            }
            userAgentRetried = true
            Log.w(PLAYER_DIAGNOSTIC_TAG, "mpv_user_agent_retry httpStatus=$httpStatus")
            loadCurrentSourceNow(playWhenReady = playWhenReady, resumePositionMs = lastPositionMs)
            true
        }
    }

    private fun loadCurrentSourceNow(playWhenReady: Boolean, resumePositionMs: Long = 0L) {
        val sourceUrl = currentSourceUrl ?: return
        loadId.incrementAndGet()
        isFileLoaded = false
        stoppedEarly = false
        lastPositionMs = 0L
        applyRequestHeadersNow(currentRequestHeaders)
        setPausedNow(!playWhenReady)
        val startOption = mpvStartOption(
            positionMs = resumePositionMs.takeIf { it > 0L } ?: startPositionMs,
            fraction = startFraction,
        )
        if (startOption != null) {
            mpv.command("loadfile", sourceUrl.toMpvSource(), "replace", "-1", startOption)
        } else {
            mpv.command("loadfile", sourceUrl.toMpvSource(), "replace")
        }
        currentSourceAudioUrl?.takeIf { it.isNotBlank() }?.let { sourceAudioUrl ->
            mpv.command("audio-add", sourceAudioUrl.toMpvSource(), "auto")
        }
        currentExternalSubtitles.forEachIndexed { index, subtitle ->
            val flag = if (index == 0) "auto" else "cached"
            mpv.command("sub-add", subtitle.url.toMpvSource(), flag)
        }
        setPausedNow(!playWhenReady)
    }

    fun currentLoadId(): Int = loadId.get()

    /** True the first time it is called for the current load. */
    fun markErrorReported(): Boolean = loadId.get().let { errorReportedLoadId.getAndSet(it) != it }

    fun isErrorReported(): Boolean = errorReportedLoadId.get() == loadId.get()

    fun onFileLoaded() {
        isFileLoaded = true
        executeMpv {
            val url = currentSourceUrl ?: return@executeMpv
            if (userAgentRetried && currentRequestHeaders != originalRequestHeaders) {
                PlayerPlaybackNetworking.rememberFallbackUserAgentHost(url)
            }
        }
    }

    class StartupState(val idle: Boolean, val cacheSec: Double)

    suspend fun startupState(): StartupState? {
        if (released.get()) return null
        return withContext(mpvDispatcher) {
            if (released.get()) return@withContext null
            runCatching {
                if (mpv.getPropertyDouble("time-pos") != null) isFileLoaded = true
                StartupState(
                    idle = mpv.getPropertyBoolean("idle-active") == true,
                    cacheSec = mpv.getPropertyDouble("demuxer-cache-duration") ?: 0.0,
                )
            }.getOrNull()
        }
    }

    fun stopLoading() {
        executeMpv { mpv.command("stop") }
    }

    private fun String.toMpvSource(): String =
        if (!startsWith("file:", ignoreCase = true)) {
            this
        } else {
            runCatching { File(URI(this)).absolutePath }.getOrDefault(this)
        }

    fun setPaused(paused: Boolean) {
        executeMpv { setPausedNow(paused) }
    }

    fun seekToMs(positionMs: Long) {
        executeMpv {
            mpv.command("seek", (positionMs.coerceAtLeast(0L) / 1000.0).toString(), "absolute")
        }
    }

    suspend fun snapshot(): PlayerPlaybackSnapshot {
        if (released.get()) return latestSnapshot
        return withContext(mpvDispatcher) {
            if (released.get()) {
                latestSnapshot
            } else {
                runCatching { readSnapshotNow() }
                    .onSuccess { latestSnapshot = it }
                    .getOrDefault(latestSnapshot)
            }
        }
    }

    private fun readSnapshotNow(): PlayerPlaybackSnapshot {
        val paused = mpv.getPropertyBoolean("pause") ?: true
        val pausedForCache = mpv.getPropertyBoolean("paused-for-cache") ?: false
        val idle = mpv.getPropertyBoolean("core-idle") ?: false
        val reachedEof = mpv.getPropertyBoolean("eof-reached") ?: false
        val seeking = mpv.getPropertyBoolean("seeking") ?: false
        val cacheBufferingState = mpv.getPropertyInt("cache-buffering-state")
        val durationMs = mpv.getPropertyDouble("duration").toMillis()
        val positionMs = mpv.getPropertyDouble("time-pos")
            ?.let { timePos ->
                mpvPlaybackPositionSec(
                    timePosSec = timePos,
                    audioPtsSec = mpv.getPropertyDouble("audio-pts"),
                    seeking = seeking,
                    audioDelaySec = mpv.getPropertyDouble("audio-delay") ?: 0.0,
                ).toMillis()
            }
            ?.also { lastPositionMs = it }
            ?: lastPositionMs
        stoppedEarly = reachedEof && isEarlyMpvEnd(currentSourceUrl, positionMs, durationMs)
        val ended = reachedEof && !stoppedEarly
        val cachePositionMs = mpv.getPropertyDouble("demuxer-cache-time").toMillis()
        val isCacheBuffering = cacheBufferingState != null && cacheBufferingState in 0 until 100
        val isLoading = pausedForCache ||
            (!paused && !ended && (seeking || isCacheBuffering || (idle && durationMs <= 0L)))
        val videoWidth = mpv.getPropertyInt("video-out-params/dw")
            ?: mpv.getPropertyInt("video-params/dw")
            ?: 0
        val videoHeight = mpv.getPropertyInt("video-out-params/dh")
            ?: mpv.getPropertyInt("video-params/dh")
            ?: 0
        return PlayerPlaybackSnapshot(
            isLoading = isLoading,
            isPlaying = !paused && !isLoading && !idle && !ended,
            isEnded = ended,
            durationMs = durationMs,
            positionMs = positionMs,
            bufferedPositionMs = maxOf(positionMs, cachePositionMs),
            playbackSpeed = (mpv.getPropertyDouble("speed") ?: 1.0).toFloat(),
            videoWidth = videoWidth,
            videoHeight = videoHeight,
        )
    }

    fun applyResizeMode(resizeMode: PlayerResizeMode) {
        executeMpv {
            when (resizeMode) {
                PlayerResizeMode.Fit -> {
                    mpv.setPropertyDouble("panscan", 0.0)
                    mpv.setPropertyString("video-aspect-override", "no")
                }
                PlayerResizeMode.Fill -> {
                    mpv.setPropertyDouble("panscan", 1.0)
                    mpv.setPropertyString("video-aspect-override", "no")
                }
                PlayerResizeMode.Zoom -> {
                    mpv.setPropertyDouble("panscan", 0.5)
                    mpv.setPropertyString("video-aspect-override", "no")
                }
            }
        }
    }

    fun seekByMs(offsetMs: Long) {
        executeMpv {
            mpv.command("seek", (offsetMs / 1000.0).toString(), "relative")
        }
    }

    suspend fun mediaInfo(): PlayerMediaInfo {
        if (released.get()) return PlayerMediaInfo()
        return withContext(mpvDispatcher) {
            if (released.get()) {
                PlayerMediaInfo()
            } else {
                runCatching { mpvMediaInfo(mpv::getPropertyString) }.getOrDefault(PlayerMediaInfo())
            }
        }
    }

    fun controller(
        context: Context,
        nowPlayingController: AndroidPlayerNowPlayingController?,
    ): PlayerEngineController =
        object : PlayerEngineController {
            override fun configureAudio(settings: PlayerSettingsUiState) {
                executeMpv {
                    mpv.setPropertyDouble("audio-delay", settings.audioDelayMs.coerceIn(-2000, 2000) / 1000.0)
                    mpv.setPropertyDouble("volume", 100.0 * Math.pow(10.0, settings.audioAmplificationDb.coerceIn(0f, 20f) / 20.0))
                    mpv.setPropertyString("audio-channels", if (!settings.audioDownmix) "auto" else settings.audioChannels.let { if (it == "auto") "stereo" else it })
                    mpv.setPropertyBoolean("audio-normalize-downmix", !settings.audioMaintainVolume)
                    mpv.setPropertyDouble("audio-mix-center-level", settings.audioCenterMixLevel.coerceIn(0f, 1.5f).toDouble())
                }
            }
            override val playbackEngine = AndroidPlaybackEngine.Libmpv
            override val rendersAssNatively: Boolean get() = true
            override fun play() {
                if (context.canStartVideoPlayback()) setPaused(false)
            }

            override fun pause() = setPaused(true)

            override fun seekTo(positionMs: Long) = this@NuvioLibmpvView.seekToMs(positionMs)

            override fun seekBy(offsetMs: Long) = this@NuvioLibmpvView.seekByMs(offsetMs)

             override fun retry() {
                 val canPlay = context.canStartVideoPlayback()
                 executeMpv {
                     val resumePositionMs = lastPositionMs
                     resetUserAgentNow()
                     loadCurrentSourceNow(playWhenReady = canPlay, resumePositionMs = resumePositionMs)
                 }
             }

             override suspend fun getMediaInfo(): PlayerMediaInfo = mediaInfo()

            override fun setPlaybackSpeed(speed: Float) {
                executeMpv {
                    mpv.setPropertyDouble("speed", speed.coerceIn(0.25f, 4f).toDouble())
                }
            }

            override fun updateNowPlayingMetadata(info: PlayerNowPlayingInfo) {
                nowPlayingController?.updateMetadata(info)
            }

            override fun clearNowPlayingInfo() {
                nowPlayingController?.clear()
            }

            override fun setMuted(muted: Boolean) {
                executeMpv { mpv.setPropertyBoolean("mute", muted) }
            }

            override fun getAudioTracks(): List<AudioTrack> =
                latestAudioTracks.mapIndexed { index, track ->
                    AudioTrack(
                        index = index,
                        id = track.id.toString(),
                        label = track.label,
                        language = track.language,
                        isSelected = track.isSelected,
                    )
                }

            override fun getSubtitleTracks(): List<SubtitleTrack> =
                latestSubtitleTracks.mapIndexed { index, track ->
                    SubtitleTrack(
                        index = index,
                        id = track.id.toString(),
                        label = track.label,
                        language = track.language,
                        isSelected = track.isSelected,
                        isForced = track.isForced,
                        formatBadge = track.formatBadge,
                    )
                }

            override fun selectAudioTrack(index: Int) {
                if (index < 0) {
                    executeMpv { mpv.setPropertyString("aid", "no") }
                } else {
                    latestAudioTracks.getOrNull(index)?.let { track ->
                        executeMpv { mpv.setPropertyInt("aid", track.id) }
                    }
                }
            }

            override fun selectSubtitleTrack(index: Int) {
                if (index < 0) {
                    executeMpv { mpv.setPropertyString("sid", "no") }
                } else {
                    latestSubtitleTracks.getOrNull(index)?.let { track ->
                        executeMpv { mpv.setPropertyInt("sid", track.id) }
                    }
                }
            }

            override fun setSubtitleUri(url: String) {
                executeMpv { mpv.command("sub-add", url.toMpvSource(), "select") }
            }

            override fun clearExternalSubtitle() {
                executeMpv { mpv.setPropertyString("sid", "no") }
            }

            override fun clearExternalSubtitleAndSelect(trackIndex: Int) {
                selectSubtitleTrack(trackIndex)
            }

            override fun applySubtitlePreferences(
                preferredLanguage: String,
                secondaryPreferredLanguage: String?,
                useForcedSubtitles: Boolean,
                autoSelectionApplied: Boolean,
                hasActiveSubtitle: Boolean,
                useCustomSubtitles: Boolean,
            ) {
                if (hasActiveSubtitle || useCustomSubtitles) {
                    return
                }
                val languages = listOfNotNull(
                    preferredLanguage.takeIf { language ->
                        language.isNotBlank() &&
                            !language.equals(SubtitleLanguageOption.NONE, ignoreCase = true) &&
                            !language.equals(SubtitleLanguageOption.FORCED, ignoreCase = true)
                    },
                    secondaryPreferredLanguage?.takeIf { language ->
                        language.isNotBlank() &&
                            !language.equals(SubtitleLanguageOption.NONE, ignoreCase = true) &&
                            !language.equals(SubtitleLanguageOption.FORCED, ignoreCase = true)
                    },
                )
                if (languages.isEmpty()) {
                    mpv.setPropertyString("sid", "no")
                    return
                }
                runCatching {
                    mpv.setPropertyString("slang", languages.joinToString(","))
                }
            }

            override fun applySubtitleStyle(style: SubtitleStyleState) {
                executeMpv {
                    mpv.setPropertyString("sub-ass-override", if (style.overrideEmbeddedStyles) "force" else "no")
                    mpv.setPropertyString("sub-color", style.textColor.toMpvColor())
                    mpv.setPropertyString("sub-back-color", style.backgroundColor.toMpvColor())
                    mpv.setPropertyString("sub-outline-color", style.outlineColor.toMpvColor())
                    mpv.setPropertyString("sub-border-color", style.outlineColor.toMpvColor())
                    mpv.setPropertyString("sub-border-style", style.toMpvSubtitleBorderStyle())
                    mpv.setPropertyString("sub-bold", if (style.bold) "yes" else "no")
                    mpv.setPropertyString("sub-font", style.fontFamily.toMpvFontName())
                    mpv.setPropertyInt("sub-font-size", style.toMpvSubtitleFontSize())
                    mpv.setPropertyInt("sub-outline-size", style.toMpvSubtitleOutlineSize())
                    mpv.setPropertyInt("sub-border-size", style.toMpvSubtitleOutlineSize())
                    mpv.setPropertyInt("sub-pos", (100 - style.bottomOffset / 10).coerceIn(0, 100))
                    mpv.setPropertyBoolean("sub-filter-sdh", style.stripSdh)
                    mpv.setPropertyBoolean("sub-filter-sdh-harder", style.stripSdh)
                }
            }

            override fun setSubtitleDelayMs(delayMs: Int) {
                executeMpv {
                    mpv.setPropertyDouble(
                        "sub-delay",
                        delayMs.coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS) / 1000.0,
                    )
                }
            }
        }

    fun refreshTracks(context: Context) {
        executeMpv {
            latestAudioTracks = extractLibmpvTracks(context, type = "audio")
            latestSubtitleTracks = extractLibmpvTracks(context, type = "sub")
        }
    }

    fun releaseMpv() {
        if (!released.compareAndSet(false, true)) return
        holder.removeCallback(this)
        mpvScope.launch {
            runCatching { mpv.destroy() }
            mpvDispatcher.close()
        }
    }

    private fun setPausedNow(paused: Boolean) {
        runCatching { mpv.setPropertyBoolean("pause", paused) }
    }

    private fun executeMpv(block: () -> Unit) {
        if (released.get()) return
        mpvScope.launch {
            if (released.get()) return@launch
            runCatching(block).onFailure { error ->
                Log.w(TAG, "libmpv operation failed", error)
            }
        }
    }

    private fun applyRequestHeadersNow(headers: Map<String, String>) {
        // Always set: it stays from the last file otherwise.
        mpv.setPropertyString("user-agent", PlayerPlaybackNetworking.effectiveUserAgent(headers))
        val serialized = mpvHeaderFields(headers)
        mpv.setPropertyString("http-header-fields", serialized)
    }

    private fun extractLibmpvTracks(context: Context, type: String): List<LibmpvTrack> {
        val nodes = mpv.getPropertyNode("track-list")?.asArray()?.toList().orEmpty()
        return nodes
            .filter { node -> node.nodeString("type") == type }
            // Thumbnail sprite tracks (seek-preview WebVTT whose cues are
            // "sprite_0.webp#xywh=..." references) are not subtitles:
            // listing one lets it get selected and renders sprite URLs
            // as subtitle text.
            .filterNot { node -> type == "sub" && node.isThumbnailTrack() }
            .mapIndexedNotNull { index, node ->
                val id = node.nodeInt("id") ?: return@mapIndexedNotNull null
                val rawLabel = node.nodeString("title")
                    ?.takeUnless { it.contains("://") || it.startsWith("&") || it.startsWith("?") }
                    ?: node.nodeString("external-filename")
                        ?.substringAfterLast('/')
                        ?.substringBefore('?')
                        ?.substringBefore('#')
                        ?.takeUnless { it.isBlank() || it.startsWith("&") }
                    ?: node.nodeString("codec")
                val language = node.nodeString("lang") ?: normalizeLanguageCode(rawLabel)
                val label = rawLabel?.takeIf { it.isNotBlank() }
                    ?: runBlocking { getString(Res.string.compose_player_track_number, index + 1) }
                LibmpvTrack(
                    id = id,
                    label = label,
                    language = language,
                    isSelected = node.nodeBoolean("selected") ?: false,
                    formatBadge = subtitleFormatBadgeForCodec(node.nodeString("codec")),
                    isForced = inferForcedSubtitleTrack(
                        label = label,
                        language = language,
                        trackId = id.toString(),
                        hasForcedSelectionFlag = node.nodeBoolean("forced") ?: false,
                    ),
                )
            }
    }
}

private fun Format.hdrFormats(): List<String> = buildList {
    if (sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) add("DV")
    when (colorInfo?.colorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> add("HDR10")
        C.COLOR_TRANSFER_HLG -> add("HLG")
    }
}

private data class LibmpvTrack(
    val formatBadge: SubtitleFormatBadge? = null,
    val id: Int,
    val label: String,
    val language: String?,
    val isSelected: Boolean,
    val isForced: Boolean,
)

private fun libmpvCacheBytes(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) 64 * 1024 * 1024 else 32 * 1024 * 1024

private fun Int.logIfMpvError(option: String) {
    if (this < 0) Log.w(TAG, "libmpv option failed: $option status=$this")
}

private fun Double?.toMillis(): Long =
    this?.takeIf { it.isFinite() && it > 0.0 }?.let { (it * 1000.0).toLong() } ?: 0L

private fun MPVNode.isThumbnailTrack(): Boolean {
    val title = nodeString("title")?.lowercase().orEmpty()
    val filename = nodeString("external-filename")?.lowercase().orEmpty()
    if ("thumbnail" in title || "sprite" in title ||
        "thumbnail" in filename || "sprite" in filename
    ) return true
    val imageFile = filename.substringAfterLast('/').substringBefore('?').substringBefore('#')
    return imageFile.endsWith(".webp") || imageFile.endsWith(".jpg") ||
        imageFile.endsWith(".jpeg") || imageFile.endsWith(".png")
}

private fun MPVNode.nodeString(key: String): String? =
    runCatching { this[key]?.asString() }.getOrNull()?.takeIf { it.isNotBlank() }

private fun MPVNode.nodeInt(key: String): Int? =
    runCatching { this[key]?.asInt()?.toInt() }.getOrNull()

private fun MPVNode.nodeBoolean(key: String): Boolean? =
    runCatching { this[key]?.asBoolean() }.getOrNull()

private fun androidx.compose.ui.graphics.Color.toMpvColor(): String {
    val argb = toArgb()
    val alpha = (argb ushr 24) and 0xff
    val red = (argb shr 16) and 0xff
    val green = (argb shr 8) and 0xff
    val blue = argb and 0xff
    return "#%02X%02X%02X%02X".format(alpha, red, green, blue)
}

private fun androidx.compose.ui.graphics.Color.alphaByte(): Int =
    (toArgb() ushr 24) and 0xff

private fun SubtitleStyleState.toMpvSubtitleFontSize(): Int =
    (fontSizeSp * MPV_SUBTITLE_FONT_SIZE_SCALE).toInt().coerceIn(
        MPV_SUBTITLE_FONT_SIZE_MIN,
        MPV_SUBTITLE_FONT_SIZE_MAX,
    )

private fun SubtitleStyleState.toMpvSubtitleOutlineSize(): Int =
    if (!outlineEnabled) 0 else (outlineWidth * MPV_SUBTITLE_OUTLINE_SIZE_SCALE).toInt().coerceAtLeast(1)

private fun SubtitleStyleState.toMpvSubtitleBorderStyle(): String =
    if (outlineEnabled) {
        "outline-and-shadow"
    } else if (backgroundColor.alphaByte() > 0) {
        "opaque-box"
    } else {
        "outline-and-shadow"
    }

private fun SubtitleFontFamily.toMpvFontName(): String = when (this) {
    SubtitleFontFamily.Default,
    SubtitleFontFamily.Sans -> "sans-serif"
    SubtitleFontFamily.Serif -> "serif"
    SubtitleFontFamily.Monospace -> "monospace"
}

internal fun SubtitleFontFamily.toTypeface(bold: Boolean): Typeface {
    val base = when (this) {
        SubtitleFontFamily.Default -> Typeface.DEFAULT
        SubtitleFontFamily.Sans -> Typeface.create("sans-serif", Typeface.NORMAL)
        SubtitleFontFamily.Serif -> Typeface.SERIF
        SubtitleFontFamily.Monospace -> Typeface.MONOSPACE
    }
    return Typeface.create(base, if (bold) Typeface.BOLD else Typeface.NORMAL)
}

private const val MPV_SUBTITLE_FONT_SIZE_SCALE = 55.0 / 18.0
private const val MPV_SUBTITLE_FONT_SIZE_MIN = 36
private const val MPV_SUBTITLE_FONT_SIZE_MAX = 122
private const val MPV_SUBTITLE_OUTLINE_SIZE_SCALE = 1.5

private fun ExoPlayer.snapshot(): PlayerPlaybackSnapshot {
    val (videoWidth, videoHeight) = videoDimensions()
    return PlayerPlaybackSnapshot(
        isLoading = playbackState == Player.STATE_IDLE || playbackState == Player.STATE_BUFFERING,
        isPlaying = isPlaying,
        isEnded = playbackState == Player.STATE_ENDED,
        durationMs = duration.coerceAtLeast(0L),
        positionMs = currentPosition.coerceAtLeast(0L),
        bufferedPositionMs = bufferedPosition.coerceAtLeast(0L),
        playbackSpeed = playbackParameters.speed,
        videoWidth = videoWidth,
        videoHeight = videoHeight,
    )
}

private fun ExoPlayer.videoDimensions(): Pair<Int, Int> {
    val format = videoFormat ?: return videoSize.width to videoSize.height
    val hasCrop = format.decodedWidth != Format.NO_VALUE &&
        format.decodedHeight != Format.NO_VALUE &&
        (format.decodedWidth > format.width || format.decodedHeight > format.height)
    val baseWidth = if (hasCrop) format.width else (format.width.takeIf { it > 0 } ?: videoSize.width)
    val baseHeight = if (hasCrop) format.height else (format.height.takeIf { it > 0 } ?: videoSize.height)
    val ratio = format.pixelWidthHeightRatio
    return if (ratio != 1f) (baseWidth * ratio).roundToInt() to baseHeight else baseWidth to baseHeight
}

private fun ExoPlayer.shouldKeepPlayerScreenOn(): Boolean =
    playerError == null &&
        playWhenReady &&
        playbackState in setOf(Player.STATE_BUFFERING, Player.STATE_READY)

private data class TrackSelectionSnapshot(
    val trackType: Int,
    val index: Int,
    val id: String?,
    val language: String?,
    val label: String?,
    val sampleMimeType: String?,
    val codecs: String?,
    val channelCount: Int,
    val roleFlags: Int,
)

private fun ExoPlayer.captureSelectedTrack(trackType: Int): TrackSelectionSnapshot? {
    var idx = 0
    for (group in currentTracks.groups) {
        if (group.type != trackType) continue
        if (group.isSelected) {
            val format = group.mediaTrackGroup.getFormat(0)
            return TrackSelectionSnapshot(
                trackType = trackType,
                index = idx,
                id = format.id,
                language = format.language,
                label = format.label,
                sampleMimeType = format.sampleMimeType,
                codecs = format.codecs,
                channelCount = format.channelCount,
                roleFlags = format.roleFlags,
            )
        }
        idx++
    }
    return null
}

private fun ExoPlayer.restoreTrackSelection(selection: TrackSelectionSnapshot): Boolean {
    selection.id?.takeIf { it.isNotBlank() }?.let { id ->
        val restored = selectTrackByPredicate(selection.trackType, "id=$id") { _, format ->
            format.id == id
        }
        if (restored) {
            return true
        }
    }

    selection.label?.takeIf { it.isNotBlank() }?.let { label ->
        val restored = selectTrackByPredicate(selection.trackType, "label=$label") { _, format ->
            format.label.equals(label, ignoreCase = true) &&
                (selection.language.isNullOrBlank() ||
                    format.language.equals(selection.language, ignoreCase = true))
        }
        if (restored) {
            return true
        }
    }

    val technicalMatchIndexes = mutableListOf<Int>()
    var idx = 0
    for (group in currentTracks.groups) {
        if (group.type != selection.trackType) continue
        val format = group.mediaTrackGroup.getFormat(0)
        if (
            !selection.language.isNullOrBlank() &&
            format.language.equals(selection.language, ignoreCase = true) &&
            format.sampleMimeType == selection.sampleMimeType &&
            format.codecs == selection.codecs &&
            format.channelCount == selection.channelCount &&
            format.roleFlags == selection.roleFlags
        ) {
            technicalMatchIndexes.add(idx)
        }
        idx++
    }
    if (technicalMatchIndexes.size == 1) {
        return selectTrackByIndex(selection.trackType, technicalMatchIndexes.first())
    }

    return selectTrackByIndex(selection.trackType, selection.index)
}

private fun PlaybackException.isDecoderFailure(): Boolean =
    errorCode in setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
    )

private fun MediaItem.isAdaptiveStream(): Boolean =
    when (localConfiguration?.mimeType) {
        MimeTypes.APPLICATION_M3U8, MimeTypes.APPLICATION_MPD, MimeTypes.APPLICATION_SS -> true
        else -> false
    }

private fun PlayerResizeMode.toExoResizeMode(): Int =
    when (this) {
        PlayerResizeMode.Fit -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        PlayerResizeMode.Fill -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        PlayerResizeMode.Zoom -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    }

private fun PlayerView.applySubtitleStyle(style: SubtitleStyleState, pipScale: Float = 1.0f) {
    subtitleView?.apply {
        setApplyEmbeddedStyles(false)
        setApplyEmbeddedFontSizes(false)
        setBottomPaddingFraction(style.bottomPaddingFraction())
        setStyle(
            CaptionStyleCompat(
                style.textColor.toArgb(),
                style.backgroundColor.toArgb(),
                android.graphics.Color.TRANSPARENT,
                if (style.outlineEnabled) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE,
                style.outlineColor.toArgb(),
                style.fontFamily.toTypeface(style.bold),
            )
        )
        setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSizeSp.toFloat() * pipScale)
    }
}

private fun ExoPlayer.extractAudioTracks(context: Context): List<AudioTrack> {
    val tracks = mutableListOf<AudioTrack>()
    val trackNameProvider = CustomDefaultTrackNameProvider(context.resources)
    var idx = 0
    for (group in currentTracks.groups) {
        if (group.type != C.TRACK_TYPE_AUDIO) continue
        val format = group.mediaTrackGroup.getFormat(0)
        val label = trackNameProvider.getTrackName(format).takeIf { it.isNotBlank() }
            ?: runBlocking { getString(Res.string.compose_player_track_number, idx + 1) }
        tracks.add(
            AudioTrack(
                index = idx,
                id = format.id ?: idx.toString(),
                label = label,
                language = format.language,
                isSelected = group.isSelected,
            )
        )
        idx++
    }
    return tracks
}

/**
 * Video qualities of the current stream. Ids are "group:track" positions in [ExoPlayer.getCurrentTracks];
 * a quality counts as pinned only while our single-track override for it is in effect.
 */
private fun ExoPlayer.extractVideoQualities(cap: VideoSizeCap?): List<VideoQuality> {
    val overrides = trackSelectionParameters.overrides
    val variants = mutableListOf<VideoVariant>()
    currentTracks.groups.forEachIndexed { groupIndex, group ->
        if (group.type != C.TRACK_TYPE_VIDEO) return@forEachIndexed
        val pinnedTracks = overrides[group.mediaTrackGroup]?.trackIndices.orEmpty()
        for (trackIndex in 0 until group.length) {
            // Renditions this device can't decode would only fail if pinned.
            if (!group.isTrackSupported(trackIndex)) continue
            val format = group.getTrackFormat(trackIndex)
            variants += VideoVariant(
                id = "$groupIndex:$trackIndex",
                width = format.width.coerceAtLeast(0),
                height = format.height.coerceAtLeast(0),
                bitrate = format.bitrate.takeIf { it > 0 },
                isSelected = pinnedTracks.size == 1 && pinnedTracks[0] == trackIndex,
            )
        }
    }
    return buildVideoQualityOptions(variants, cap)
}

/**
 * Pins one video rendition, or clears the video override (Auto) when [id] is null so adaptive
 * selection, and Data saver's size cap with it, takes over again. A stale id is ignored rather
 * than silently treated as Auto. HLS discards the old buffer on such a switch, so it shows at once.
 */
private fun ExoPlayer.applyVideoQualityOverride(id: String?) {
    if (id == null) {
        Log.d(TAG, "selectVideoQuality: auto")
        trackSelectionParameters = trackSelectionParameters
            .buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .build()
        return
    }
    val groupIndex = id.substringBefore(':').toIntOrNull()
    val trackIndex = id.substringAfter(':', "").toIntOrNull()
    val group = groupIndex?.let { currentTracks.groups.getOrNull(it) }
        ?.takeIf { it.type == C.TRACK_TYPE_VIDEO }
    if (group == null || trackIndex == null || trackIndex !in 0 until group.length) {
        Log.w(TAG, "selectVideoQuality: no video track for id=$id")
        return
    }
    Log.d(TAG, "selectVideoQuality: id=$id height=${group.getTrackFormat(trackIndex).height}")
    trackSelectionParameters = trackSelectionParameters
        .buildUpon()
        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(trackIndex)))
        .build()
}

private fun ExoPlayer.applySubtitleTrackPreferences(
    preferredLanguage: String,
    useForcedSubtitles: Boolean,
    autoSelectionApplied: Boolean,
    hasActiveSubtitle: Boolean,
    useCustomSubtitles: Boolean,
) {
    if (hasActiveSubtitle || useCustomSubtitles) {
        return
    }

    val builder = trackSelectionParameters.buildUpon()
    val resolvedPreferred = exoPreferredTextLanguage(preferredLanguage)

    if (resolvedPreferred == null) {
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        builder.setPreferredTextLanguage(null)
    } else {
        val userDisabledSubtitles = autoSelectionApplied && !hasActiveSubtitle
        val shouldSuppressExoAutoSelect = useForcedSubtitles && !autoSelectionApplied
        if (!userDisabledSubtitles && !shouldSuppressExoAutoSelect) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        }
        if (!shouldSuppressExoAutoSelect) {
            builder.setPreferredTextLanguage(resolvedPreferred)
        }
    }

    val currentFlags = trackSelectionParameters.ignoredTextSelectionFlags
    val newFlags = if (!useForcedSubtitles) {
        currentFlags or C.SELECTION_FLAG_FORCED
    } else {
        currentFlags and C.SELECTION_FLAG_FORCED.inv()
    }
    builder.setIgnoredTextSelectionFlags(newFlags)
    trackSelectionParameters = builder.build()
}

private fun exoPreferredTextLanguage(preferredLanguage: String): String? {
    val normalized = normalizeLanguageCode(preferredLanguage) ?: return null
    return when (normalized) {
        SubtitleLanguageOption.NONE,
        SubtitleLanguageOption.FORCED,
        -> null
        SubtitleLanguageOption.DEVICE ->
            DeviceLanguagePreferences.preferredLanguageCodes().firstOrNull()
        else -> normalized
    }
}

private fun ExoPlayer.extractSubtitleTracks(context: Context): List<SubtitleTrack> {
    val tracks = mutableListOf<SubtitleTrack>()
    val trackNameProvider = CustomDefaultTrackNameProvider(context.resources)
    var idx = 0
    for (group in currentTracks.groups) {
        if (group.type != C.TRACK_TYPE_TEXT) continue
        val format = group.mediaTrackGroup.getFormat(0)
        Log.d(TAG, "extractSubtitleTracks: text group id=${format.id} lang=${format.language} " +
            "label=${format.label} mime=${format.sampleMimeType} supported=${group.isTrackSupported(0)}")
        val hasForcedSelectionFlag = (format.selectionFlags and C.SELECTION_FLAG_FORCED) != 0
        tracks.add(
            SubtitleTrack(
                index = idx,
                id = format.id ?: idx.toString(),
                label = trackNameProvider.getTrackName(format),
                language = format.language,
                isSelected = group.isSelected,
                // Subtitles parsed while extracting keep their own type in codecs.
                formatBadge = when (format.codecs.takeIf { format.sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES } ?: format.sampleMimeType) {
                    MimeTypes.TEXT_SSA -> SubtitleFormatBadge.ASS
                    MimeTypes.APPLICATION_PGS -> SubtitleFormatBadge.PGS
                    MimeTypes.APPLICATION_VOBSUB -> SubtitleFormatBadge.VOBSUB
                    MimeTypes.APPLICATION_DVBSUBS -> SubtitleFormatBadge.DVB
                    else -> subtitleFormatBadgeForCodec(format.codecs)
                },
                isForced = inferForcedSubtitleTrack(
                    label = format.label,
                    language = format.language,
                    trackId = format.id,
                    hasForcedSelectionFlag = hasForcedSelectionFlag,
                ),
            )
        )
        idx++
    }
    return tracks
}

private fun ExoPlayer.selectTrackByIndex(trackType: Int, targetIndex: Int): Boolean {
    return selectTrackByPredicate(trackType, "index=$targetIndex") { idx, _ ->
        idx == targetIndex
    }
}

private fun ExoPlayer.selectTrackByPredicate(
    trackType: Int,
    targetDescription: String,
    predicate: (index: Int, format: Format) -> Boolean,
): Boolean {
    val typeName = if (trackType == C.TRACK_TYPE_AUDIO) "AUDIO" else "TEXT"
    Log.d(TAG, "selectTrack: type=$typeName target=$targetDescription")
    var idx = 0
    for (group in currentTracks.groups) {
        if (group.type != trackType) continue
        val format = group.mediaTrackGroup.getFormat(0)
        if (!predicate(idx, format)) {
            idx++
            continue
        }
        Log.d(TAG, "selectTrack: found group at idx=$idx, format.id=${format.id}, lang=${format.language}, label=${format.label}")
        trackSelectionParameters = trackSelectionParameters
            .buildUpon()
            .setOverrideForType(
                TrackSelectionOverride(group.mediaTrackGroup, listOf(0))
            )
            .build()
        Log.d(TAG, "selectTrack: override applied")
        return true
    }
    Log.w(TAG, "selectTrack: no group found for type=$typeName target=$targetDescription (total groups scanned=$idx)")
    return false
}

private fun ExoPlayer.logCurrentTracks(context: String) {
    Log.d(TAG, "--- logCurrentTracks ($context) ---")
    Log.d(TAG, "  textDisabled=${trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)}")
    for (group in currentTracks.groups) {
        val typeName = when (group.type) {
            C.TRACK_TYPE_AUDIO -> "AUDIO"
            C.TRACK_TYPE_TEXT -> "TEXT"
            C.TRACK_TYPE_VIDEO -> "VIDEO"
            else -> "OTHER(${group.type})"
        }
        if (group.type != C.TRACK_TYPE_TEXT && group.type != C.TRACK_TYPE_AUDIO) continue
        val format = group.mediaTrackGroup.getFormat(0)
        Log.d(TAG, "  group type=$typeName id=${format.id} lang=${format.language} label=${format.label} selected=${group.isSelected} supported=${group.isSupported}")
    }
    Log.d(TAG, "--- end logCurrentTracks ---")
}

@androidx.annotation.OptIn(UnstableApi::class)
private fun PlayerView.videoBoundsFraction(aspectRatio: Float): RectF? {
    val subtitleView = this.subtitleView ?: return null
    val viewWidth = subtitleView.width.toFloat()
    val viewHeight = subtitleView.height.toFloat()
    if (viewWidth <= 0f || viewHeight <= 0f) return null

    if (aspectRatio > 0f) {
        val parentRatio = viewWidth / viewHeight
        return if (parentRatio > aspectRatio) {
            val fitW = viewHeight * aspectRatio
            val leftPx = (viewWidth - fitW) / 2f
            RectF(leftPx / viewWidth, 0f, (leftPx + fitW) / viewWidth, 1f)
        } else {
            val fitH = viewWidth / aspectRatio
            val topPx = (viewHeight - fitH) / 2f
            RectF(0f, topPx / viewHeight, 1f, (topPx + fitH) / viewHeight)
        }
    }

    val contentFrame = getTag(androidx.media3.ui.R.id.exo_content_frame) as? AspectRatioFrameLayout
        ?: findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
            ?.also { setTag(androidx.media3.ui.R.id.exo_content_frame, it) }
        ?: return null
    val frameWidth = contentFrame.width.toFloat()
    val frameHeight = contentFrame.height.toFloat()
    if (frameWidth <= 0f || frameHeight <= 0f) return null
    if (frameWidth > viewWidth || frameHeight > viewHeight) return null
    val left = contentFrame.x / viewWidth
    val top = contentFrame.y / viewHeight
    return RectF(
        left,
        top,
        left + frameWidth / viewWidth,
        top + frameHeight / viewHeight,
    )
}

@androidx.annotation.OptIn(UnstableApi::class)
private class SubtitleOffsetRenderersFactory(
    context: Context,
    private val subtitleDelayUsProvider: () -> Long,
    private val layoutCues: (List<Cue>) -> List<Cue>,
    private val shouldStripSdhProvider: () -> Boolean,
    private val shouldOverrideEmbeddedStylesProvider: () -> Boolean = { false },
    private val videoBoundsFractionProvider: () -> RectF?,
    private val rtlSession: PlayerSubtitleRtlFix.Session,
) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink =
        androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(
                arrayOf(PlaybackAudioProcessor(), NightModeAudioProcessor { PlayerSettingsRepository.uiState.value.nightMode }),
            )
            .build()
    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: android.os.Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>,
    ) {
        val normalizingOutput = CueNormalizingTextOutput(
            delegate = output,
            layoutCues = layoutCues,
            shouldStripSdhProvider = shouldStripSdhProvider,
            shouldOverrideEmbeddedStylesProvider = shouldOverrideEmbeddedStylesProvider,
            videoBoundsFractionProvider = videoBoundsFractionProvider,
            rtlSession = rtlSession,
        )
        val startIndex = out.size
        super.buildTextRenderers(context, normalizingOutput, outputLooper, extensionRendererMode, out)
        for (index in startIndex until out.size) {
            out[index] = SubtitleOffsetRenderer(
                baseRenderer = out[index],
                subtitleDelayUsProvider = subtitleDelayUsProvider,
            )
        }
    }
}

private class CueNormalizingTextOutput(
    private val delegate: TextOutput,
    private val layoutCues: (List<Cue>) -> List<Cue>,
    private val shouldStripSdhProvider: () -> Boolean,
    private val shouldOverrideEmbeddedStylesProvider: () -> Boolean = { false },
    private val videoBoundsFractionProvider: () -> RectF?,
    private val rtlSession: PlayerSubtitleRtlFix.Session,
) : TextOutput {
    override fun onCues(cueGroup: CueGroup) {
        val processed = cueGroup.cues.mapNotNull(::processCue)
        delegate.onCues(CueGroup(layoutCues(processed), cueGroup.presentationTimeUs))
    }

    @Deprecated("Uses the deprecated Media3 callback for text outputs.")
    override fun onCues(cues: List<Cue>) {
        delegate.onCues(layoutCues(cues.mapNotNull(::processCue)))
    }

    private fun processCue(cue: Cue): Cue? {
        var processed = cue.withSubtitlePreferences(shouldOverrideEmbeddedStylesProvider(), shouldStripSdhProvider())
            ?.let(rtlSession::fixCue)
            ?: return null
        if (processed.bitmap != null) {
            val bounds = videoBoundsFractionProvider()
            if (bounds != null && bounds.width() > 0f && bounds.height() > 0f) {
                val isIdentity = bounds.left == 0f && bounds.top == 0f
                    && bounds.width() == 1f && bounds.height() == 1f
                if (!isIdentity) {
                    processed = remapBitmapCueToVideoBounds(processed, bounds)
                }
            }
        }
        return processed
    }

    private fun remapBitmapCueToVideoBounds(cue: Cue, bounds: RectF): Cue {
        val builder = cue.buildUpon()
        if (cue.position != Cue.DIMEN_UNSET) {
            builder.setPosition(bounds.left + cue.position * bounds.width())
        }
        if (cue.size != Cue.DIMEN_UNSET) {
            builder.setSize(cue.size * bounds.width())
        }
        if (cue.lineType == Cue.LINE_TYPE_FRACTION && cue.line != Cue.DIMEN_UNSET) {
            builder.setLine(bounds.top + cue.line * bounds.height(), Cue.LINE_TYPE_FRACTION)
        }
        if (cue.bitmapHeight != Cue.DIMEN_UNSET) {
            builder.setBitmapHeight(cue.bitmapHeight * bounds.height())
        }
        return builder.build()
    }
}

/** The cue with the "override embedded styles" and "strip SDH" settings applied, or null if nothing is left of it. */
private fun Cue.withSubtitlePreferences(overrideEmbeddedStyles: Boolean, stripSdh: Boolean): Cue? {
    var processed = this
    if (overrideEmbeddedStyles && text != null && verticalType == Cue.TYPE_UNSET) {
        val text = text.toString()
        val stripped = stripEmbeddedAssStyles(text)
        if (stripped != text) {
            processed = processed.buildUpon().setText(stripped).build()
        }
        // Force bottom-center, ignore embedded \pos/\an and VTT line/position
        processed = processed.buildUpon()
            .setPosition(0.5f)
            .setPositionAnchor(Cue.ANCHOR_TYPE_MIDDLE)
            .setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET)
            .setLineAnchor(Cue.TYPE_UNSET)
            .setTextAlignment(null)
            .build()
    }
    if (stripSdh) {
        val text = processed.text?.toString() ?: return processed
        val filtered = SubtitleSdhFilter.filter(text) ?: return null
        if (filtered != text) {
            processed = processed.buildUpon().setText(filtered).build()
        }
    }
    return processed
}

private fun stripEmbeddedAssStyles(text: String): String {
    // Remove ASS override blocks {\an8\pos(0,0)...} and VTT/HTML tags when forcing custom style
    var stripped = text.replace(Regex("\\{[^}]*\\}"), "")
    // Strip any remaining HTML tags if present (e.g., <i>, <b>, <font>)
    stripped = stripped.replace(Regex("<[^>]+>"), "")
    return stripped.trim()
}

/** Identifies the selected text track, or null when subtitles are off. */
private fun androidx.media3.common.Tracks.selectedTextTrackKey(): String? {
    groups.filter { it.type == C.TRACK_TYPE_TEXT }.forEachIndexed { groupIndex, group ->
        for (index in 0 until group.length) {
            if (group.isTrackSelected(index)) return "$groupIndex:$index:${group.getTrackFormat(index).id}"
        }
    }
    return null
}

@androidx.annotation.OptIn(UnstableApi::class)
private class SubtitleOffsetRenderer(
    baseRenderer: Renderer,
    private val subtitleDelayUsProvider: () -> Long,
) : ForwardingRenderer(baseRenderer) {
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        val adjustedPositionUs = (positionUs - subtitleDelayUsProvider()).coerceAtLeast(0L)
        super.render(adjustedPositionUs, elapsedRealtimeUs)
    }
}

private fun resolveSubtitleMimeType(url: String, headers: Map<String, String>? = null): String {
    probeSubtitleHeaders(url, headers)?.let { (contentType, contentDisposition) ->
        mapSubtitleMime(contentType)?.let { return it }
        filenameFromContentDisposition(contentDisposition)?.let(::guessSubtitleMime)?.let { return it }
    }
    return guessSubtitleMime(url)
}

private fun probeSubtitleHeaders(url: String, headers: Map<String, String>? = null): Pair<String?, String?>? {
    val methods = listOf("HEAD", "GET")
    methods.forEach { method ->
        runCatching {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 5_000
                readTimeout = 5_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "*/*")
                headers?.forEach { (key, value) ->
                    setRequestProperty(key, value)
                }
            }
            try {
                connection.responseCode
                connection.contentType to connection.getHeaderField("Content-Disposition")
            } finally {
                connection.disconnect()
            }
        }.getOrNull()?.let { return it }
    }
    return null
}

private fun mapSubtitleMime(contentType: String?): String? {
    val normalized = contentType
        ?.substringBefore(';')
        ?.trim()
        ?.lowercase()
        ?: return null

    return when (normalized) {
        "application/x-subrip",
        "application/srt",
        "text/srt",
        "text/plain" -> MimeTypes.APPLICATION_SUBRIP
        "text/vtt",
        "application/vtt" -> MimeTypes.TEXT_VTT
        "text/x-ssa",
        "text/ssa",
        "text/ass",
        "application/x-ssa" -> MimeTypes.TEXT_SSA
        "application/ttml+xml",
        "text/xml",
        "application/xml" -> MimeTypes.APPLICATION_TTML
        else -> null
    }
}

private fun filenameFromContentDisposition(contentDisposition: String?): String? =
    contentDisposition
        ?.substringAfter("filename=", missingDelimiterValue = "")
        ?.trim()
        ?.trim('"')
        ?.takeIf { it.isNotEmpty() }

private fun guessSubtitleMime(url: String): String {
    val lower = url.lowercase()
    return when {
        lower.contains(".srt") -> MimeTypes.APPLICATION_SUBRIP
        lower.contains(".vtt") || lower.contains(".webvtt") -> MimeTypes.TEXT_VTT
        lower.contains(".ass") || lower.contains(".ssa") -> MimeTypes.TEXT_SSA
        lower.contains(".ttml") || lower.contains(".dfxp") || lower.contains(".xml") -> MimeTypes.APPLICATION_TTML
        else -> MimeTypes.TEXT_VTT
    }
}

private fun diagnosticElapsedSince(startedAtMs: Long): Long =
    if (startedAtMs <= 0L) -1L else (SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(0L)

private fun diagnosticPlaybackSource(value: String): String = runCatching {
    val uri = Uri.parse(value)
    val host = uri.host.orEmpty()
    val isLoopback = host == "127.0.0.1" || host == "localhost" || host == "::1"
    "scheme=${uri.scheme ?: "none"},host=${host.ifBlank { "none" }},port=${uri.port},loopback=$isLoopback"
}.getOrDefault("unparseable")

private fun isLoopbackPlaybackSource(value: String): Boolean = runCatching {
    when (Uri.parse(value).host.orEmpty().lowercase()) {
        "127.0.0.1", "localhost", "::1" -> true
        else -> false
    }
}.getOrDefault(false)

private fun diagnosticPlayerMessage(value: String?): String =
    value?.replace('\n', ' ')?.replace('\r', ' ')?.take(160) ?: "none"

private fun diagnosticThrowableChain(value: Throwable): String =
    generateSequence(value) { it.cause }
        .take(6)
        .joinToString(" -> ") { error ->
            "${error.javaClass.simpleName}:${diagnosticPlayerMessage(error.message)}"
        }
        .let(::diagnosticPlayerMessage)

internal class SubtitleRequestHeaderDataSourceFactory(
    private val upstreamFactory: DataSource.Factory,
    private val externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
) : DataSource.Factory {
    override fun createDataSource(): DataSource =
        SubtitleRequestHeaderDataSource(
            upstream = upstreamFactory.createDataSource(),
            externalSubtitles = externalSubtitles,
        )
}

internal class SubtitleRequestHeaderDataSource(
    private val upstream: DataSource,
    private val externalSubtitles: List<com.nuvio.app.features.streams.StreamSubtitle>,
) : DataSource {
    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val url = dataSpec.uri.toString()
        val subtitle = externalSubtitles.find { it.url == url }
        val headers = subtitle?.headers
        
        return if (headers.isNullOrEmpty()) {
            upstream.open(dataSpec)
        } else {
            val mergedHeaders = dataSpec.httpRequestHeaders.toMutableMap()
            headers.forEach { (key, value) ->
                mergedHeaders[key] = value
            }
            upstream.open(dataSpec.buildUpon().setHttpRequestHeaders(mergedHeaders).build())
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        upstream.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        upstream.close()
    }
}
