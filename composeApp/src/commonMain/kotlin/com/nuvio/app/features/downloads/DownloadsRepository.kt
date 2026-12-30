package com.nuvio.app.features.downloads

import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.features.player.skip.SkipInterval
import com.nuvio.app.features.player.skip.SkipIntroRepository
import com.nuvio.app.features.player.skip.SkipLookup
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamSubtitle
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.IncognitoModeRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

object DownloadsRepository {
    private const val MAX_CONCURRENT_DOWNLOADS = 3
    private const val PLAYBACK_CHECK_MS = 2_000L

    /** Enough for links that only last minutes, and an end to a source that never works for long. */
    private const val MAX_LINK_RENEWALS = 40
    private val _uiState = MutableStateFlow(DownloadsUiState())
    val uiState: StateFlow<DownloadsUiState> = _uiState.asStateFlow()

    private val _hasUnseenCompleted = MutableStateFlow(false)
    /** A download finished since the Downloads page was last open. */
    val hasUnseenCompleted: StateFlow<Boolean> = _hasUnseenCompleted.asStateFlow()

    fun markCompletedSeen() {
        _hasUnseenCompleted.value = false
    }

    // Long-lived scope so subtitle download + enqueue survive the UI leaving composition. A
    // composable's rememberCoroutineScope is cancelled on navigation, which previously killed
    // subtitle saving mid-flight ("rememberCoroutineScope left the composition").
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Downloads start and end on several threads, so the queue and its handles are only touched under this lock.
    private val queueLock = SynchronizedObject()
    private val activeHandles = mutableMapOf<String, DownloadsTaskHandle>()
    private val linkRenewals = mutableMapOf<String, DownloadLinkRenewal>()
    private val queue = DownloadQueue(
        kind = DownloadWorkKind.ANIME,
        hasQueued = { _uiState.value.items.any { it.status == DownloadStatus.Queued } },
        hasUnfinished = {
            _uiState.value.items.any { it.status == DownloadStatus.Queued || it.status == DownloadStatus.Downloading }
        },
        startNext = ::startNextDownloads,
    )
    private val skipTimesFinder = DownloadSkipTimesFinder(
        scope = scope,
        items = { _uiState.value.items },
        lookUp = { SkipIntroRepository.lookUp(it.videoId, it.seasonNumber ?: 1, it.episodeNumber ?: 1) },
        save = { item, lookup -> saveSkipTimes(lookup) { it.id == item.id } },
    )
    private var loadedProfileId: Int? = null
    private var nextDownloadOrdinal = 0L

    // Saves come from several threads. One at a time, so that an older list never replaces a newer one.
    private val persistLock = SynchronizedObject()

    private val _publicMoves = MutableStateFlow(PublicMovesUiState())
    val publicMoves: StateFlow<PublicMovesUiState> = _publicMoves.asStateFlow()
    private val publicMovesLock = Mutex()
    private val restartingIds = MutableStateFlow<Set<String>>(emptySet())
    private val playback = DownloadPlaybackUse()

    init {
        scope.launch {
            NetworkStatusRepository.uiState.collect { if (it.isOnline) findMissingSkipTimes() }
        }
    }

    fun ensureLoaded() {
        if (loadedProfileId != null) return
        loadFromDisk()
    }

    fun onProfileChanged() {
        stopAll()
        loadFromDisk()
    }

    fun clearLocalState() {
        stopAll()
        loadedProfileId = null
        _uiState.value = DownloadsUiState()
        _hasUnseenCompleted.value = false
        notifyLiveStatusPlatform()
    }

    private fun stopAll() = synchronized(queueLock) {
        activeHandles.values.forEach(DownloadsTaskHandle::cancel)
        activeHandles.clear()
        linkRenewals.clear()
    }

    private fun stop(downloadId: String) = synchronized(queueLock) {
        activeHandles.remove(downloadId)?.cancel()
        linkRenewals.remove(downloadId)
        Unit
    }

    /** For a download that ended by itself. */
    private fun freeSlot(downloadId: String) = synchronized(queueLock) {
        activeHandles.remove(downloadId)
        linkRenewals.remove(downloadId)
        Unit
    }

    fun findPlayableDownloadByVideoId(videoId: String?): DownloadItem? {
        ensureLoaded()
        val normalizedVideoId = videoId?.trim().orEmpty()
        if (normalizedVideoId.isBlank()) return null
        return _uiState.value.items.firstOrNull { item ->
            item.videoId == normalizedVideoId && item.hasPlayableLocalFile()
        }
    }

    fun findPlayableDownload(
        parentMetaId: String,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        videoId: String? = null,
    ): DownloadItem? {
        ensureLoaded()
        val items = _uiState.value.items
        val normalizedParentMetaId = parentMetaId.trim()

        findPlayableDownloadByVideoId(videoId)?.let { return it }

        return if (seasonNumber != null && episodeNumber != null) {
            items.firstOrNull { item ->
                item.parentMetaId == normalizedParentMetaId &&
                    item.seasonNumber == seasonNumber &&
                    item.episodeNumber == episodeNumber &&
                    item.hasPlayableLocalFile()
            }
        } else {
            items.firstOrNull { item ->
                item.parentMetaId == normalizedParentMetaId &&
                    item.seasonNumber == null &&
                    item.episodeNumber == null &&
                    item.hasPlayableLocalFile()
            }
        }
    }

    fun playableLocalFileUri(item: DownloadItem): String? {
        ensureLoaded()
        if (item.status != DownloadStatus.Completed) return null
        val resolvedUri = DownloadsPlatformDownloader.resolveLocalFileUri(
            localFileUri = item.localFileUri,
            destinationFileName = item.fileName,
        )
        if (resolvedUri == null) {
            refreshMissingFiles()
            return null
        }
        playback.handedOut(resolvedUri)

        if (resolvedUri != item.localFileUri) {
            mutateItem(item.id) { current ->
                if (current.fileName == item.fileName) {
                    current.copy(
                        localFileUri = resolvedUri,
                        updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                    )
                } else {
                    current
                }
            }
        }

        return resolvedUri
    }

    /** Looks up the skip times of downloaded episodes that don't have them yet, in the background. */
    fun findMissingSkipTimes() = skipTimesFinder.request()

    /** The skip times saved with the download of [episode] of [videoId], or none. */
    fun savedSkipTimes(videoId: String, episode: Int): List<SkipInterval> {
        ensureLoaded()
        return _uiState.value.items
            .firstOrNull { it.isDownloadOf(videoId, episode) && it.skipTimes != null }
            ?.skipTimes?.intervals.orEmpty()
    }

    /** Keeps what the services said about an episode that is being played, if it is downloaded. */
    fun updateSkipTimes(videoId: String, episode: Int, lookup: SkipLookup) {
        ensureLoaded()
        if (lookup.isUnreachable || _uiState.value.items.none { it.isDownloadOf(videoId, episode) }) return
        scope.launch { saveSkipTimes(lookup) { it.isDownloadOf(videoId, episode) } }
    }

    private fun saveSkipTimes(lookup: SkipLookup, isTarget: (DownloadItem) -> Boolean) {
        val now = DownloadsClock.nowEpochMs()
        updateItems { items ->
            items.map { item ->
                if (!isTarget(item)) return@map item
                item.copy(
                    skipTimes = DownloadedSkipTimes(
                        intervals = lookup.updating(item.skipTimes?.intervals.orEmpty()),
                        checkedAtEpochMs = now,
                        isComplete = lookup.isComplete,
                    ),
                )
            }
        }
        persist()
    }

    private fun DownloadItem.isDownloadOf(videoId: String, episode: Int): Boolean =
        isEpisode && this.videoId == videoId && episodeNumber == episode

    /**
     * Fire-and-forget download entry point. Saves the stream's subtitle tracks (stream-carried,
     * HLS-embedded and addon-provided) and enqueues the download on a long-lived scope so neither
     * step is cancelled when the calling screen leaves composition. [onResult] is invoked with the
     * enqueue outcome (e.g. to show a toast); callers that need the subtitles themselves should keep
     * using [enqueueFromStream] directly.
     */
    fun enqueueFromStreamWithSubtitles(
        contentType: String,
        videoId: String,
        parentMetaId: String,
        parentMetaType: String,
        title: String,
        logo: String?,
        poster: String?,
        background: String?,
        seasonNumber: Int?,
        episodeNumber: Int?,
        episodeTitle: String?,
        episodeThumbnail: String?,
        stream: StreamItem,
        streamCarriedSubtitles: List<StreamSubtitle>,
        subtitleBaseFileName: String,
        onResult: (DownloadEnqueueResult) -> Unit = {},
    ) {
        scope.launch {
            val subtitles = saveStreamSubtitles(
                subtitles = streamCarriedSubtitles,
                baseFileName = subtitleBaseFileName,
                type = contentType,
                videoId = videoId,
                hlsPlaylistUrl = stream.playableDirectUrl,
                hlsHeaders = stream.behaviorHints.proxyHeaders?.request.orEmpty(),
            )
            val result = enqueueFromStream(
                contentType = contentType,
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
                subtitles = subtitles,
            )
            onResult(result)
        }
    }

    fun enqueueFromStream(
        contentType: String,
        videoId: String,
        parentMetaId: String,
        parentMetaType: String,
        title: String,
        logo: String?,
        poster: String?,
        background: String?,
        seasonNumber: Int?,
        episodeNumber: Int?,
        episodeTitle: String?,
        episodeThumbnail: String?,
        stream: StreamItem,
        subtitles: List<DownloadedSubtitle> = emptyList(),
    ): DownloadEnqueueResult {
        ensureLoaded()

        val sourceUrl = stream.playableDirectUrl
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return DownloadEnqueueResult.MissingUrl

        if (!sourceUrl.isSupportedDownloadUrl()) {
            return DownloadEnqueueResult.UnsupportedFormat
        }

        val now = DownloadsClock.nowEpochMs()
        val logicalKey = buildLogicalKey(
            parentMetaId = parentMetaId,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
        )

        var replacedExisting = false
        var continuedFileName: String? = null
        val existing = _uiState.value.items.firstOrNull { it.logicalContentKey == logicalKey }
        if (existing != null) {
            replacedExisting = true
            stop(existing.id)
            if (existing.canContinueFrom(sourceUrl)) {
                continuedFileName = existing.fileName
            }
            updateItems { items -> items.filterNot { it.id == existing.id } }
            if (continuedFileName == null) {
                deleteFiles(existing, newSubtitles = subtitles)
            } else {
                deleteSubtitles(existing, stillUsed = subtitles + itemsExcept(existing.id).flatMap(DownloadItem::subtitles))
            }
        }

        val downloadId = nextDownloadId(now)
        val fileName = continuedFileName ?: buildFileName(
            title = title,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            episodeTitle = episodeTitle,
            fallbackTitle = stream.streamLabel,
            sourceUrl = sourceUrl,
            nowEpochMs = now,
        )
        val effectiveHeaders = mergeDownloadHeaders(stream.behaviorHints.proxyHeaders?.request)

        val item = DownloadItem(
            id = downloadId,
            contentType = contentType,
            parentMetaId = parentMetaId,
            parentMetaType = parentMetaType,
            videoId = videoId,
            title = title,
            logo = logo,
            poster = poster,
            background = background,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            episodeTitle = episodeTitle,
            episodeThumbnail = episodeThumbnail,
            streamTitle = stream.streamLabel,
            streamSubtitle = stream.streamSubtitle,
            subtitles = subtitles,
            skipTimes = existing?.takeIf { it.videoId == videoId }?.skipTimes,
            providerName = stream.addonName,
            providerAddonId = stream.addonId,
            sourceUrl = sourceUrl,
            sourceHeaders = sanitizeRequestHeaders(effectiveHeaders),
            sourceResponseHeaders = sanitizeResponseHeaders(stream.behaviorHints.proxyHeaders?.response),
            localFileUri = null,
            fileName = fileName,
            status = DownloadStatus.Queued,
            downloadedBytes = 0L,
            totalBytes = null,
            errorMessage = null,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )

        updateItems { items -> listOf(item) + items }
        persist()
        queue.advance()
        findMissingSkipTimes()

        return if (replacedExisting) {
            DownloadEnqueueResult.Replaced
        } else {
            DownloadEnqueueResult.Started
        }
    }

    fun pauseDownload(downloadId: String) {
        ensureLoaded()
        val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return
        if (item.status != DownloadStatus.Downloading && item.status != DownloadStatus.Queued) return

        mutateItem(downloadId) { current ->
            current.copy(
                status = DownloadStatus.Paused,
                updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                errorMessage = null,
            )
        }
        stop(downloadId)
        queue.advance()
    }

    fun pauseActiveDownloads() {
        ensureLoaded()
        _uiState.value.items
            .filter { it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued }
            // The waiting ones first, or each would start as soon as the one before it is paused.
            .sortedBy { it.status == DownloadStatus.Downloading }
            .map { it.id }
            .forEach(::pauseDownload)
    }

    fun resumePausedDownloads() {
        ensureLoaded()
        _uiState.value.items
            .filter { it.status == DownloadStatus.Paused }
            .map { it.id }
            .forEach(::resumeDownload)
    }

    internal fun retryIfFailed(downloadId: String) {
        ensureLoaded()
        if (_uiState.value.items.any { it.id == downloadId && it.status == DownloadStatus.Failed }) retryDownload(downloadId)
    }

    fun retryFailedDownloads() {
        ensureLoaded()
        _uiState.value.items
            .filter { it.status == DownloadStatus.Failed }
            .map { it.id }
            .forEach(::retryDownload)
    }

    fun resumeDownload(downloadId: String) {
        ensureLoaded()
        val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return
        if (item.status != DownloadStatus.Paused && item.status != DownloadStatus.Failed) return

        val reset = item.copy(
            status = DownloadStatus.Queued,
            errorMessage = null,
            retryAutomatically = false,
            localFileUri = null,
            updatedAtEpochMs = DownloadsClock.nowEpochMs(),
        )

        replaceItem(reset)
        persist()
        queue.advance()
    }

    fun retryDownload(downloadId: String) {
        resumeDownload(downloadId)
    }

    /** Looks for finished downloads that were moved or deleted outside the app. */
    fun refreshMissingFiles() {
        ensureLoaded()
        scope.launch {
            _uiState.value.completedItems.forEach(::deleteFileWithoutVideo)
            val missingIds = _uiState.value.completedItems
                .filterNot { it.hasPlayableLocalFile() }
                .mapTo(hashSetOf()) { it.id }
            _uiState.update { it.copy(missingIds = missingIds) }
        }
    }

    /**
     * Downloads used to end as finished when the server sent a playlist or a web page under a link that
     * didn't show it. Without that file, the episode is offered for download again.
     */
    private fun deleteFileWithoutVideo(item: DownloadItem) {
        if (!item.isSmallEnoughForText) return
        val fileUri = DownloadsPlatformDownloader.resolveLocalFileUri(item.localFileUri, item.fileName) ?: return
        val start = DownloadsPlatformDownloader.readStart(fileUri, DOWNLOAD_START_LENGTH) ?: return
        if (downloadContentOf(start) != DownloadContent.Video) DownloadsPlatformDownloader.removeFile(fileUri)
    }

    private val DownloadItem.isSmallEnoughForText: Boolean
        get() = (totalBytes ?: downloadedBytes) <= MAX_TEXT_DOWNLOAD_BYTES

    /** Downloads an episode again whose file is gone, with the subtitles that went with it. */
    fun downloadMissingAgain(downloadId: String, onStarted: () -> Unit) {
        ensureLoaded()
        val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return
        if (item.status != DownloadStatus.Completed || item.hasPlayableLocalFile()) {
            refreshMissingFiles()
            return
        }
        if (downloadId in restartingIds.value) return
        restartingIds.update { it + downloadId }
        scope.launch {
            try {
                val subtitles = restoreSubtitles(item)
                updateItems { items ->
                    items.map { current ->
                        if (current.id != downloadId) return@map current
                        current.copy(
                            status = DownloadStatus.Queued,
                            localFileUri = null,
                            subtitles = subtitles,
                            downloadedBytes = 0L,
                            totalBytes = null,
                            errorMessage = null,
                            updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                        )
                    }
                }
                persist()
                onStarted()
                queue.advance()
            } finally {
                restartingIds.update { it - downloadId }
            }
        }
    }

    private suspend fun restoreSubtitles(item: DownloadItem): List<DownloadedSubtitle> {
        val left = item.subtitles.filter { it.isSaved() }
        // Without a video, those that are part of the stream weren't saved either.
        if (left.size == item.subtitles.size && !item.isSmallEnoughForText) return left
        val restored = saveStreamSubtitles(
            subtitles = item.subtitles.mapNotNull { subtitle ->
                val url = subtitle.sourceUrl ?: return@mapNotNull null
                StreamSubtitle(
                    url = url,
                    language = subtitle.language,
                    name = subtitle.name,
                    headers = subtitle.sourceHeaders.takeIf { it.isNotEmpty() },
                )
            },
            baseFileName = item.id,
            type = item.contentType,
            videoId = item.videoId,
            hlsPlaylistUrl = item.sourceUrl,
            hlsHeaders = item.sourceHeaders,
        )
        if (restored.isEmpty()) return left
        left.forEach { DownloadsPlatformDownloader.removeFile(it.localFileUri) }
        return restored
    }

    private fun DownloadedSubtitle.isSaved(): Boolean =
        DownloadsPlatformDownloader.resolveLocalFileUri(localFileUri, destinationFileName = "") != null

    /** Downloads everything that waits, a few at a time, for as long as the caller lets it. */
    internal suspend fun workThroughQueue(): DownloadQueueResult {
        ensureLoaded()
        val profileId = loadedProfileId
        updateItems { items ->
            items.map { item ->
                if (item.status != DownloadStatus.Failed || !item.isInterrupted) return@map item
                item.copy(status = DownloadStatus.Queued, errorMessage = null, retryAutomatically = false)
            }
        }
        persist()
        queue.work(isCurrent = { loadedProfileId == profileId })
        if (loadedProfileId != profileId) return DownloadQueueResult.Done
        // Saving to the public folder is part of the work: without a worker the app may be closed.
        moveFinishedDownloads().join()
        val canGoOnLater = _uiState.value.items.any { it.status == DownloadStatus.Failed && it.retryAutomatically }
        return if (canGoOnLater) DownloadQueueResult.TryAgainLater else DownloadQueueResult.Done
    }

    /** True when the app is open with another profile, whose downloads must not be mixed with those of [profileId]. */
    internal fun belongsToAnotherProfile(profileId: Int): Boolean =
        loadedProfileId.let { it != null && it != profileId }

    fun cancelDownload(downloadId: String) {
        ensureLoaded()
        val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return

        // Gone from the list first, so that nothing saves the files again while they are being deleted.
        updateItems { items -> items.filterNot { it.id == downloadId } }
        persist()
        stop(downloadId)
        deleteFiles(item)
        queue.advance()
    }

    private fun deleteFiles(item: DownloadItem, newSubtitles: List<DownloadedSubtitle> = emptyList()) {
        val videoUri = DownloadsPlatformDownloader.resolveLocalFileUri(item.localFileUri, item.fileName)
        DownloadsPlatformDownloader.removeFile(videoUri ?: item.localFileUri)
        DownloadsPlatformDownloader.removePartialFile(item.fileName)
        deleteSubtitles(item, stillUsed = newSubtitles + itemsExcept(item.id).flatMap(DownloadItem::subtitles))
    }

    private fun deleteSubtitles(item: DownloadItem, stillUsed: List<DownloadedSubtitle>) {
        // By name, because the folder's address can change between two starts on iOS.
        val usedNames = stillUsed.mapTo(hashSetOf()) { it.localFileUri.substringAfterLast('/') }
        item.subtitles
            .filterNot { it.localFileUri.substringAfterLast('/') in usedNames }
            .forEach { DownloadsPlatformDownloader.removeFile(it.localFileUri) }
    }

    /** All downloads but one, those of the other profiles included. */
    private fun itemsExcept(downloadId: String): List<DownloadItem> =
        _uiState.value.items.filterNot { it.id == downloadId } +
            ProfileRepository.state.value.profiles
                .filter { it.profileIndex != loadedProfileId }
                .flatMap { DownloadsCodec.decodeItems(DownloadsStorage.loadPayload(it.profileIndex).orEmpty()) }

    /** Tells which file the player has open, so that moving a download doesn't stop its playback. */
    internal fun onPlaybackStarted(fileUri: String) = playback.started(fileUri)

    internal fun onPlaybackEnded(fileUri: String) = playback.ended(fileUri)

    /** Moves the finished downloads from before the public folder, or those that didn't fit earlier. */
    fun moveAllToPublicFolder() {
        ensureLoaded()
        updateItems { items ->
            items.map { if (it.status == DownloadStatus.Completed) it.copy(saveToPublicFolder = true) else it }
        }
        persist()
        moveFinishedDownloads()
    }

    /** Moves every finished download that belongs in the public folder and isn't there yet. */
    internal fun moveFinishedDownloads(): Job = scope.launch {
        if (PublicDownloadsFolder.access() == PublicFolderAccess.Unsupported) return@launch
        publicMovesLock.withLock {
            // The app was closed after such a move was saved, and before it was cleaned up.
            val moved = _uiState.value.completedItems.filter { PublicDownloadsFolder.contains(it.localFileUri) }
            if (moved.isNotEmpty() && persistNow()) moved.forEach(::finishMove)

            DownloadSettingsRepository.refreshPublicFolderAccess()
            if (!DownloadSettingsRepository.uiState.value.saveToPublicFolder) {
                waitingForPublicFolder().forEach { PublicDownloadsFolder.discardCopy(it.fileName) }
                _publicMoves.value = PublicMovesUiState()
                return@withLock
            }

            val triedIds = mutableSetOf<String>()
            var problem: PublicMoveProblem? = null
            while (true) {
                val waiting = waitingForPublicFolder().filterNot { it.id in triedIds }
                val item = waiting.firstOrNull() ?: break
                triedIds += item.id
                _publicMoves.value = PublicMovesUiState(movingCount = waiting.size)
                problem = moveToPublicFolder(item) ?: problem
            }
            _publicMoves.value = PublicMovesUiState(problem = problem)
        }
    }

    private fun waitingForPublicFolder(): List<DownloadItem> = _uiState.value.availableItems.filter { item ->
        item.saveToPublicFolder && !PublicDownloadsFolder.contains(item.localFileUri) && item.hasPlayableLocalFile()
    }

    private suspend fun moveToPublicFolder(item: DownloadItem): PublicMoveProblem? {
        val videoUri = DownloadsPlatformDownloader.resolveLocalFileUri(item.localFileUri, item.fileName) ?: return null
        val result = PublicDownloadsFolder.copy(
            request = PublicCopyRequest(
                fileName = item.fileName,
                videoUri = videoUri,
                subtitles = item.subtitles,
                folderName = item.publicFolderName(),
                displayName = item.publicDisplayName(),
            ),
            shouldContinue = { _uiState.value.items.any { it.id == item.id && it.status == DownloadStatus.Completed } },
        )
        return when (result) {
            is PublicCopyResult.Copied -> {
                when (saveMove(item, result)) {
                    SavedMove.Yes -> {
                        playback.moved(from = videoUri, to = result.videoUri)
                        finishMove(item)
                    }
                    // Deleted, or another profile took over, while the last bytes were copied.
                    SavedMove.ItemIsGone -> PublicDownloadsFolder.discardCopy(item.fileName)
                    // Both copies stay for now. The next start completes the move.
                    SavedMove.NotOnDisk -> Unit
                }
                null
            }
            PublicCopyResult.StorageFull -> PublicMoveProblem.StorageFull
            PublicCopyResult.Failed -> PublicMoveProblem.Failed
            PublicCopyResult.Stopped -> null
        }
    }

    private enum class SavedMove { Yes, ItemIsGone, NotOnDisk }

    private fun saveMove(item: DownloadItem, copied: PublicCopyResult.Copied): SavedMove {
        var found = false
        updateItems { items ->
            found = false
            items.map { current ->
                if (current.id != item.id || current.status != DownloadStatus.Completed) return@map current
                found = true
                current.copy(
                    localFileUri = copied.videoUri,
                    subtitles = current.subtitles.map { subtitle ->
                        subtitle.copy(localFileUri = copied.subtitleUris[subtitle.localFileUri] ?: subtitle.localFileUri)
                    },
                    updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                )
            }
        }
        if (!found) return SavedMove.ItemIsGone
        return if (persistNow()) SavedMove.Yes else SavedMove.NotOnDisk
    }

    /** Deletes the originals, but not under a player that is still reading them. */
    private fun finishMove(item: DownloadItem) {
        val originalUri = DownloadsPlatformDownloader.resolveLocalFileUri(localFileUri = null, item.fileName)
        if (originalUri == null || !playback.isInUse(originalUri)) {
            PublicDownloadsFolder.finishMove(item.fileName)
            return
        }
        scope.launch {
            while (playback.isInUse(originalUri)) delay(PLAYBACK_CHECK_MS)
            PublicDownloadsFolder.finishMove(item.fileName)
        }
    }

    internal fun removeWatchedEpisodeAfterPlayback(profileId: Int, sourceUri: String) {
        // Run after Compose finishes disposing the old player surface on the main thread.
        scope.launch(Dispatchers.Main) {
            if (ProfileRepository.activeProfileId != profileId || IncognitoModeRepository.enabled.value) return@launch
            DownloadSettingsRepository.ensureLoaded()
            if (!DownloadSettingsRepository.uiState.value.removeWatchedEpisodes) return@launch
            ensureLoaded()
            if (loadedProfileId != profileId) return@launch
            val videoUri = playback.currentUri(sourceUri)
            val episode = _uiState.value.items.findCompletedEpisodeByLocalUri(videoUri) ?: return@launch
            if (DownloadsPlatformDownloader.resolveLocalFileUri(videoUri, episode.fileName) != videoUri) return@launch

            val otherItems = itemsExcept(episode.id)
            val sharedVideo = otherItems.any { it.fileName == episode.fileName || it.localFileUri == videoUri }
            if (!sharedVideo && !DownloadsPlatformDownloader.removeFile(videoUri)) return@launch
            if (!sharedVideo) DownloadsPlatformDownloader.removePartialFile(episode.fileName)
            deleteSubtitles(episode, stillUsed = otherItems.flatMap(DownloadItem::subtitles))
            updateItems { items -> items.filterNot { it.id == episode.id } }
            persist()
        }
    }

    private fun loadFromDisk() {
        val profileId = ProfileRepository.activeProfileId
        loadedProfileId = profileId
        val payload = DownloadsStorage.loadPayload(profileId).orEmpty().trim()
        if (payload.isEmpty()) {
            _uiState.value = DownloadsUiState()
            notifyLiveStatusPlatform()
            return
        }

        var shouldPersistNormalized = false
        val normalized = DownloadsCodec.decodeItems(payload)
            .map { item ->
                val statusNormalized = if (item.isInterrupted) {
                    item.copy(
                        status = DownloadStatus.Queued,
                        errorMessage = null,
                        retryAutomatically = false,
                    )
                } else {
                    item
                }

                val localUriNormalized = normalizeCompletedLocalFileUri(statusNormalized)
                if (localUriNormalized != item) {
                    shouldPersistNormalized = true
                }
                localUriNormalized
            }

        _uiState.value = DownloadsUiState(normalized)
        notifyLiveStatusPlatform()
        if (shouldPersistNormalized) {
            persist()
        }
        refreshMissingFiles()
        moveFinishedDownloads()
        queue.advance()
        findMissingSkipTimes()
    }

    private fun startNextDownloads() = synchronized(queueLock) {
        if (loadedProfileId == null) return@synchronized
        _uiState.value.items
            .filter { it.status == DownloadStatus.Queued }
            .sortedWith(compareBy<DownloadItem> { it.createdAtEpochMs }.thenBy { it.id })
            .take((MAX_CONCURRENT_DOWNLOADS - activeHandles.size).coerceAtLeast(0))
            .forEach { queued ->
                mutateItem(queued.id) { current ->
                    current.copy(
                        status = DownloadStatus.Downloading,
                        updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                        errorMessage = null,
                    )
                }
                startDownload(queued)
            }
    }

    /** With [link], the download goes on from there instead of its own link, and keeps it once it works. */
    private fun startDownload(item: DownloadItem, link: RenewedLink? = null) {
        val request = DownloadPlatformRequest(
            sourceUrl = link?.sourceUrl ?: item.sourceUrl,
            sourceHeaders = link?.sourceHeaders ?: item.sourceHeaders,
            destinationFileName = item.fileName,
            renewed = link?.let { RenewedDownload(it.onlySameVideo, item.totalBytes) },
        )

        val speed = DownloadSpeedSampler()
        val handle = DownloadsPlatformDownloader.start(
            request = request,
            onProgress = { downloadedBytes, totalBytes ->
                mutateItem(item.id) { current ->
                    if (current.status != DownloadStatus.Downloading) {
                        current
                    } else {
                        val now = DownloadsClock.nowEpochMs()
                        current.copy(
                            bytesPerSecond = speed.sample(downloadedBytes, now),
                            sourceUrl = request.sourceUrl,
                            sourceHeaders = request.sourceHeaders,
                            sourceResponseHeaders = link?.sourceResponseHeaders ?: current.sourceResponseHeaders,
                            downloadedBytes = downloadedBytes.coerceAtLeast(0L),
                            totalBytes = totalBytes?.takeIf { it > 0L },
                            updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                            errorMessage = null,
                        )
                    }
                }
            },
            onSuccess = { localFileUri, totalBytes ->
                DownloadSettingsRepository.refreshPublicFolderAccess()
                val saveToPublicFolder = DownloadSettingsRepository.uiState.value.saveToPublicFolder
                mutateItem(item.id) { current ->
                    // A late success callback must never resurrect a paused/cancelled download as
                    // Completed — pausing an HLS download used to finalize the partial file this way.
                    if (current.status != DownloadStatus.Downloading) {
                        current
                    } else {
                        current.copy(
                            status = DownloadStatus.Completed,
                            localFileUri = localFileUri,
                            downloadedBytes = if (totalBytes != null && totalBytes > 0L) {
                                totalBytes
                            } else {
                                current.downloadedBytes
                            },
                            totalBytes = totalBytes?.takeIf { it > 0L } ?: current.totalBytes,
                            errorMessage = null,
                            saveToPublicFolder = saveToPublicFolder,
                            updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                        )
                    }
                }
                _uiState.update { it.copy(missingIds = it.missingIds - item.id) }
                _hasUnseenCompleted.value = true
                freeSlot(item.id)
                moveFinishedDownloads()
                queue.advance()
            },
            onFailure = { message, reason ->
                if (reason != DownloadFailureReason.Link || !renewLink(item.id, message)) {
                    fail(item.id, message, retryAutomatically = reason == DownloadFailureReason.Connection)
                }
            },
        )

        synchronized(queueLock) { activeHandles[item.id] = handle }
    }

    private fun fail(downloadId: String, message: String, retryAutomatically: Boolean) {
        mutateItem(downloadId) { current ->
            if (current.status != DownloadStatus.Downloading) {
                current
            } else {
                current.copy(
                    status = DownloadStatus.Failed,
                    errorMessage = message.ifBlank { runBlocking { getString(Res.string.download_failed) } },
                    retryAutomatically = retryAutomatically,
                    updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                )
            }
        }
        freeSlot(downloadId)
        queue.advance()
    }

    /**
     * Asks the provider for a new link to the same source and goes on with that. Returns false when that
     * was tried since the last progress and didn't help. The download keeps its place in the meantime.
     */
    private fun renewLink(downloadId: String, message: String): Boolean = synchronized(queueLock) {
        val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return@synchronized false
        // Paused or deleted while its last request failed.
        if (item.status != DownloadStatus.Downloading || downloadId !in activeHandles) return@synchronized true
        val renewals = linkRenewals[downloadId]?.count ?: 0
        if (renewals >= MAX_LINK_RENEWALS) return@synchronized false
        val earlier = linkRenewals[downloadId]?.takeIf { it.savedBytes == item.downloadedBytes }

        val job = scope.launch(start = CoroutineStart.LAZY) {
            val links = earlier?.untried ?: DownloadLinkRenewer.findLinks(item)
            val link = links.firstOrNull()
            synchronized(queueLock) {
                ensureActive()
                if (link != null) {
                    linkRenewals[downloadId] = DownloadLinkRenewal(item.downloadedBytes, links.drop(1), renewals + 1)
                    startDownload(item, link)
                }
            }
            if (link == null) fail(downloadId, message, retryAutomatically = false)
        }
        activeHandles[downloadId] = object : DownloadsTaskHandle {
            override fun cancel() = job.cancel()
        }
        job.start()
        true
    }

    private fun mutateItem(downloadId: String, transform: (DownloadItem) -> DownloadItem) {
        var changed = false
        updateItems { items ->
            changed = false
            items.map { item ->
                if (item.id == downloadId) {
                    changed = true
                    transform(item)
                } else {
                    item
                }
            }
        }
        if (changed) persist()
    }

    private fun replaceItem(item: DownloadItem) =
        updateItems { items -> items.map { existing -> if (existing.id == item.id) item else existing } }

    /** Downloads report from several threads, so every change starts from the newest list. */
    private fun updateItems(transform: (List<DownloadItem>) -> List<DownloadItem>) {
        _uiState.update { it.copy(items = transform(it.items)) }
        notifyLiveStatusPlatform()
    }

    private fun notifyLiveStatusPlatform() {
        runCatching {
            DownloadsLiveStatusPlatform.onItemsChanged(_uiState.value.items)
        }
    }

    private fun persist() = synchronized(persistLock) {
        DownloadsStorage.savePayload(
            DownloadsCodec.encodeItems(_uiState.value.items),
        )
    }

    /** False when the list isn't on disk, or belongs to a profile that is no longer the active one. */
    private fun persistNow(): Boolean = synchronized(persistLock) {
        loadedProfileId == ProfileRepository.activeProfileId &&
            DownloadsStorage.savePayloadNow(DownloadsCodec.encodeItems(_uiState.value.items))
    }

    private fun nextDownloadId(nowEpochMs: Long): String {
        nextDownloadOrdinal += 1L
        return buildString {
            append(nowEpochMs.toString(36))
            append('_')
            append(nextDownloadOrdinal.toString(36))
        }
    }

    private fun normalizeCompletedLocalFileUri(item: DownloadItem): DownloadItem {
        if (item.status != DownloadStatus.Completed) return item
        val resolvedUri = DownloadsPlatformDownloader.resolveLocalFileUri(
            localFileUri = item.localFileUri,
            destinationFileName = item.fileName,
        ) ?: return item
        return if (resolvedUri != item.localFileUri) {
            item.copy(localFileUri = resolvedUri)
        } else {
            item
        }
    }

    /**
     * An unfinished HLS download of the same video keeps its file when it is added again from another
     * link. The downloader checks whether the new link gives the same video, and starts over if not.
     */
    private fun DownloadItem.canContinueFrom(newSourceUrl: String): Boolean =
        status != DownloadStatus.Completed &&
            sourceUrl.mentionsHlsPlaylist() &&
            newSourceUrl.mentionsHlsPlaylist()

    /** Stopped by the connection or by the app being closed, and not by the user. */
    private val DownloadItem.isInterrupted: Boolean
        get() = status == DownloadStatus.Downloading || (status == DownloadStatus.Failed && retryAutomatically)

    private fun DownloadItem.hasPlayableLocalFile(): Boolean =
        status == DownloadStatus.Completed &&
            DownloadsPlatformDownloader.resolveLocalFileUri(
                localFileUri = localFileUri,
                destinationFileName = fileName,
            ) != null
}

@Serializable
private data class StoredDownloadsPayload(
    val items: List<DownloadItem> = emptyList(),
)

private object DownloadsCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun decodeItems(payload: String): List<DownloadItem> =
        runCatching {
            json.decodeFromString<StoredDownloadsPayload>(payload).items
        }.getOrDefault(emptyList())

    fun encodeItems(items: Collection<DownloadItem>): String =
        json.encodeToString(
            StoredDownloadsPayload(
                items = items.toList(),
            ),
        )
}

internal fun sanitizeRequestHeaders(headers: Map<String, String>?): Map<String, String> =
    headers
        .orEmpty()
        .mapNotNull { (key, value) ->
            val normalizedKey = key.trim()
            val normalizedValue = value.trim()
            if (
                normalizedKey.isBlank() ||
                normalizedValue.isBlank() ||
                normalizedKey.equals("Accept-Encoding", ignoreCase = true) ||
                normalizedKey.equals("Range", ignoreCase = true)
            ) {
                null
            } else {
                normalizedKey to normalizedValue
            }
        }
        .toMap()

internal fun sanitizeResponseHeaders(headers: Map<String, String>?): Map<String, String> =
    headers
        .orEmpty()
        .mapNotNull { (key, value) ->
            val normalizedKey = key.trim()
            val normalizedValue = value.trim()
            if (normalizedKey.isBlank() || normalizedValue.isBlank()) {
                null
            } else {
                normalizedKey to normalizedValue
            }
        }
        .toMap()

private fun buildLogicalKey(
    parentMetaId: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
): String = if (seasonNumber != null && episodeNumber != null) {
    "${parentMetaId.trim()}|$seasonNumber|$episodeNumber"
} else {
    "${parentMetaId.trim()}|movie"
}

private fun buildFileName(
    title: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?,
    fallbackTitle: String,
    sourceUrl: String,
    nowEpochMs: Long,
): String {
    val baseTitle = if (seasonNumber != null && episodeNumber != null) {
        buildString {
            append(title)
            append(" S")
            append(seasonNumber.toString().padStart(2, '0'))
            append('E')
            append(episodeNumber.toString().padStart(2, '0'))
            if (!episodeTitle.isNullOrBlank()) {
                append(' ')
                append(episodeTitle)
            }
        }
    } else {
        title.ifBlank { fallbackTitle }
    }

    val extension = sourceUrl.videoFileExtension() ?: "mp4"
    return buildString {
        append(baseTitle.sanitizeFileName().ifBlank { "download" }.take(92))
        append('_')
        append(nowEpochMs.toString(36))
        append('.')
        append(extension)
    }
}

private fun String.sanitizeFileName(): String =
    trim().replace(Regex("[^A-Za-z0-9._ -]"), "_")

private fun String.isSupportedDownloadUrl(): Boolean {
    val normalized = trim().lowercase()
    if (normalized.startsWith("magnet:")) return false
    if (normalized.endsWith(".mpd") || normalized.contains(".mpd?")) return false
    if (normalized.endsWith(".torrent") || normalized.contains(".torrent?")) return false
    return normalized.startsWith("http://") || normalized.startsWith("https://")
}
