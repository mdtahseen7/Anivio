package com.nuvio.app.features.downloads

import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamSubtitle
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.IncognitoModeRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
    private const val MAX_CONCURRENT_DOWNLOADS = 2
    private const val PLAYBACK_CHECK_MS = 2_000L
    private val _uiState = MutableStateFlow(DownloadsUiState())
    val uiState: StateFlow<DownloadsUiState> = _uiState.asStateFlow()

    // Long-lived scope so subtitle download + enqueue survive the UI leaving composition. A
    // composable's rememberCoroutineScope is cancelled on navigation, which previously killed
    // subtitle saving mid-flight ("rememberCoroutineScope left the composition").
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val activeHandles = mutableMapOf<String, DownloadsTaskHandle>()

    // Failed downloads that need the user first, such as a new link or free storage.
    private val waitingForUser = MutableStateFlow<Set<String>>(emptySet())
    private var loadedProfileId: Int? = null
    private var nextDownloadOrdinal = 0L

    // Saves come from several threads. One at a time, so that an older list never replaces a newer one.
    private val persistLock = SynchronizedObject()

    private val _publicMoves = MutableStateFlow(PublicMovesUiState())
    val publicMoves: StateFlow<PublicMovesUiState> = _publicMoves.asStateFlow()
    private val publicMovesLock = Mutex()
    private val restartingIds = MutableStateFlow<Set<String>>(emptySet())
    private val playback = DownloadPlaybackUse()

    fun ensureLoaded() {
        if (loadedProfileId != null) return
        loadFromDisk()
    }

    fun onProfileChanged() {
        activeHandles.values.forEach(DownloadsTaskHandle::cancel)
        activeHandles.clear()
        loadFromDisk()
    }

    fun clearLocalState() {
        activeHandles.values.forEach(DownloadsTaskHandle::cancel)
        activeHandles.clear()
        loadedProfileId = null
        _uiState.value = DownloadsUiState()
        notifyLiveStatusPlatform()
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
            activeHandles.remove(existing.id)?.cancel()
            DownloadBackgroundExecution.cancel(ProfileRepository.activeProfileId, existing.id, DownloadWorkKind.ANIME)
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
        pumpQueue()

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

        activeHandles.remove(downloadId)?.cancel()
        DownloadBackgroundExecution.cancel(ProfileRepository.activeProfileId, downloadId, DownloadWorkKind.ANIME)
        mutateItem(downloadId) { current ->
            current.copy(
                status = DownloadStatus.Paused,
                updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                errorMessage = null,
            )
        }
    }

    fun pauseActiveDownloads() {
        ensureLoaded()
        _uiState.value.items
            .filter { it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued }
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

        waitingForUser.update { it - downloadId }
        // A failed download can still have a scheduled retry that is waiting for its next turn, and
        // scheduling again would keep that one. Drop it, so this retry starts right away.
        DownloadBackgroundExecution.cancel(ProfileRepository.activeProfileId, downloadId, DownloadWorkKind.ANIME)

        val reset = item.copy(
            status = DownloadStatus.Queued,
            errorMessage = null,
            localFileUri = null,
            updatedAtEpochMs = DownloadsClock.nowEpochMs(),
        )

        replaceItem(reset)
        persist()
        pumpQueue()
    }

    fun retryDownload(downloadId: String) {
        resumeDownload(downloadId)
    }

    /** Looks for finished downloads that were moved or deleted outside the app. */
    fun refreshMissingFiles() {
        ensureLoaded()
        scope.launch {
            val missingIds = _uiState.value.completedItems
                .filterNot { it.hasPlayableLocalFile() }
                .mapTo(hashSetOf()) { it.id }
            _uiState.update { it.copy(missingIds = missingIds) }
        }
    }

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
                pumpQueue()
            } finally {
                restartingIds.update { it - downloadId }
            }
        }
    }

    private suspend fun restoreSubtitles(item: DownloadItem): List<DownloadedSubtitle> {
        val left = item.subtitles.filter { it.isSaved() }
        if (left.size == item.subtitles.size) return left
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

    internal fun runDownloadForWorker(downloadId: String): Boolean {
        ensureLoaded()
        val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return false
        if (item.status == DownloadStatus.Completed) return true
        if (item.status != DownloadStatus.Downloading) {
            replaceItem(item.copy(status = DownloadStatus.Downloading, errorMessage = null))
            persist()
        }
        val active = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return false
        if (activeHandles[downloadId] == null) startDownload(active)
        return true
    }

    /**
     * The status of a download whose worker is still waiting for it to end. Opening a profile loads the
     * list again and puts running downloads back in the queue. Their worker stays, so scheduling them does
     * nothing, and only that worker can start them again.
     */
    internal fun keepRunningForWorker(downloadId: String): DownloadStatus? {
        if (statusForWorker(downloadId) == DownloadStatus.Queued) runDownloadForWorker(downloadId)
        return statusForWorker(downloadId)
    }

    private fun statusForWorker(downloadId: String): DownloadStatus? {
        ensureLoaded()
        return _uiState.value.items.firstOrNull { it.id == downloadId }?.status
    }

    /** False when a failed download can't succeed until the user does something about it. */
    internal fun canRetryAutomatically(downloadId: String): Boolean = downloadId !in waitingForUser.value

    fun cancelDownload(downloadId: String) {
        ensureLoaded()
        val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return

        activeHandles.remove(downloadId)?.cancel()
        DownloadBackgroundExecution.cancel(ProfileRepository.activeProfileId, downloadId, DownloadWorkKind.ANIME)
        // Gone from the list first, so that nothing saves the files again while they are being deleted.
        updateItems { items -> items.filterNot { it.id == downloadId } }
        persist()
        deleteFiles(item)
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
                val statusNormalized = if (item.status == DownloadStatus.Downloading) {
                    item.copy(
                        status = DownloadStatus.Queued,
                        errorMessage = null,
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
        pumpQueue()
    }

    private fun pumpQueue() {
        if (loadedProfileId == null) return
        if (DownloadBackgroundExecution.isSupported) {
            _uiState.value.items
                .filter { it.status == DownloadStatus.Queued }
                .forEach { queued ->
                    DownloadBackgroundExecution.schedule(
                        profileId = ProfileRepository.activeProfileId,
                        downloadId = queued.id,
                        kind = DownloadWorkKind.ANIME,
                    )
                }
            return
        }
        val availableSlots = (MAX_CONCURRENT_DOWNLOADS - activeHandles.size).coerceAtLeast(0)
        if (availableSlots == 0) return

        _uiState.value.items
            .filter { it.status == DownloadStatus.Queued }
            .sortedWith(compareBy<DownloadItem> { it.createdAtEpochMs }.thenBy { it.id })
            .take(availableSlots)
            .forEach { queued ->
                mutateItem(queued.id) { current ->
                    current.copy(
                        status = DownloadStatus.Downloading,
                        updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                        errorMessage = null,
                    )
                }
                val active = _uiState.value.items.firstOrNull { it.id == queued.id } ?: return@forEach
                startDownload(active)
            }
    }

    private fun startDownload(item: DownloadItem) {
        val request = DownloadPlatformRequest(
            sourceUrl = item.sourceUrl,
            sourceHeaders = item.sourceHeaders,
            destinationFileName = item.fileName,
        )

        val handle = DownloadsPlatformDownloader.start(
            request = request,
            onProgress = { downloadedBytes, totalBytes ->
                mutateItem(item.id) { current ->
                    if (current.status != DownloadStatus.Downloading) {
                        current
                    } else {
                        current.copy(
                            downloadedBytes = downloadedBytes.coerceAtLeast(0L),
                            totalBytes = totalBytes?.takeIf { it > 0L },
                            updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                            errorMessage = null,
                        )
                    }
                }
            },
            onSuccess = { localFileUri, totalBytes ->
                activeHandles.remove(item.id)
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
                moveFinishedDownloads()
                pumpQueue()
            },
            onFailure = { message, canRetryAutomatically ->
                activeHandles.remove(item.id)
                waitingForUser.update { if (canRetryAutomatically) it - item.id else it + item.id }
                mutateItem(item.id) { current ->
                    if (current.status != DownloadStatus.Downloading) {
                        current
                    } else {
                        current.copy(
                            status = DownloadStatus.Failed,
                            errorMessage = message.ifBlank { runBlocking { getString(Res.string.download_failed) } },
                            updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                        )
                    }
                }
                pumpQueue()
            },
        )

        activeHandles[item.id] = handle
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
            sourceUrl.isHlsPlaylistUrl() &&
            newSourceUrl.isHlsPlaylistUrl()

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

private fun sanitizeRequestHeaders(headers: Map<String, String>?): Map<String, String> =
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

private fun sanitizeResponseHeaders(headers: Map<String, String>?): Map<String, String> =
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

    val extension = sourceUrl.fileExtensionFromUrl()
    val effectiveExtension = if (extension == "m3u8") "mp4" else extension
    return buildString {
        append(baseTitle.sanitizeFileName().ifBlank { "download" }.take(92))
        append('_')
        append(nowEpochMs.toString(36))
        append('.')
        append(effectiveExtension)
    }
}

private fun String.sanitizeFileName(): String =
    trim().replace(Regex("[^A-Za-z0-9._ -]"), "_")

private fun String.fileExtensionFromUrl(): String {
    val withoutQuery = substringBefore('?').substringBefore('#')
    val suffix = withoutQuery.substringAfterLast('.', missingDelimiterValue = "")
        .lowercase()
        .trim()

    return if (suffix.length in 2..5 && suffix.all { it.isLetterOrDigit() }) {
        suffix
    } else {
        "mp4"
    }
}

private fun String.isSupportedDownloadUrl(): Boolean {
    val normalized = trim().lowercase()
    if (normalized.startsWith("magnet:")) return false
    if (normalized.endsWith(".mpd") || normalized.contains(".mpd?")) return false
    if (normalized.endsWith(".torrent") || normalized.contains(".torrent?")) return false
    return normalized.startsWith("http://") || normalized.startsWith("https://")
}
