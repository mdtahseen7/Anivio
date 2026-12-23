package com.nuvio.app.features.downloads

import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamSubtitle
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.IncognitoModeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

object DownloadsRepository {
    private const val MAX_CONCURRENT_DOWNLOADS = 2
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
        ) ?: return null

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
        val currentItems = _uiState.value.items.toMutableList()
        val existing = currentItems.firstOrNull { it.logicalContentKey == logicalKey }
        if (existing != null) {
            replacedExisting = true
            activeHandles.remove(existing.id)?.cancel()
            DownloadBackgroundExecution.cancel(ProfileRepository.activeProfileId, existing.id, DownloadWorkKind.ANIME)
            if (existing.canContinueFrom(sourceUrl)) {
                continuedFileName = existing.fileName
            } else {
                DownloadsPlatformDownloader.removeFile(playableLocalFileUri(existing) ?: existing.localFileUri)
                DownloadsPlatformDownloader.removePartialFile(existing.fileName)
            }
            currentItems.removeAll { it.id == existing.id }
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

        currentItems.add(0, item)
        publish(currentItems)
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
        DownloadsPlatformDownloader.removeFile(playableLocalFileUri(item) ?: item.localFileUri)
        DownloadsPlatformDownloader.removePartialFile(item.fileName)

        publish(_uiState.value.items.filterNot { it.id == downloadId })
        persist()
    }

    internal fun removeWatchedEpisodeAfterPlayback(profileId: Int, sourceUri: String) {
        // Run after Compose finishes disposing the old player surface on the main thread.
        scope.launch(Dispatchers.Main) {
            if (ProfileRepository.activeProfileId != profileId || IncognitoModeRepository.enabled.value) return@launch
            DownloadSettingsRepository.ensureLoaded()
            if (!DownloadSettingsRepository.uiState.value.removeWatchedEpisodes) return@launch
            ensureLoaded()
            if (loadedProfileId != profileId) return@launch
            val items = _uiState.value.items
            val episode = items.findCompletedEpisodeByLocalUri(sourceUri) ?: return@launch
            val videoUri = resolveManagedFile(episode.fileName) ?: return@launch
            if (videoUri != sourceUri) return@launch

            val otherItems = items.filterNot { it.id == episode.id } +
                ProfileRepository.state.value.profiles.asSequence()
                    .filter { it.profileIndex != profileId }
                    .flatMap { DownloadsCodec.decodeItems(DownloadsStorage.loadPayload(it.profileIndex).orEmpty()) }
            val sharedVideo = otherItems.any { it.fileName == episode.fileName || it.localFileUri == videoUri }
            if (!sharedVideo && !DownloadsPlatformDownloader.removeFile(videoUri)) return@launch
            if (!sharedVideo) DownloadsPlatformDownloader.removePartialFile(episode.fileName)

            val sharedSubtitleNames = otherItems.flatMap(DownloadItem::subtitles)
                .mapTo(hashSetOf()) { it.localFileUri.substringAfterLast('/') }
            for (subtitle in episode.subtitles) {
                val name = subtitle.localFileUri.substringAfterLast('/')
                if (name in sharedSubtitleNames) continue
                val uri = resolveManagedFile(name) ?: continue
                if (uri == subtitle.localFileUri) DownloadsPlatformDownloader.removeFile(uri)
            }
            _uiState.update { state -> state.copy(items = state.items.filterNot { it.id == episode.id }) }
            notifyLiveStatusPlatform()
            persist()
        }
    }

    private fun resolveManagedFile(fileName: String): String? {
        if (fileName.isBlank() || fileName == "." || fileName == ".." || '/' in fileName || '\\' in fileName) return null
        return DownloadsPlatformDownloader.resolveLocalFileUri(localFileUri = null, destinationFileName = fileName)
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
                            updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                        )
                    }
                }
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
        val updated = _uiState.value.items.map { item ->
            if (item.id == downloadId) {
                changed = true
                transform(item)
            } else {
                item
            }
        }

        if (changed) {
            publish(updated)
            persist()
        }
    }

    private fun replaceItem(item: DownloadItem) {
        val updated = _uiState.value.items.map { existing ->
            if (existing.id == item.id) item else existing
        }
        publish(updated)
    }

    private fun publish(items: List<DownloadItem>) {
        _uiState.value = DownloadsUiState(
            items = items,
        )
        notifyLiveStatusPlatform()
    }

    private fun notifyLiveStatusPlatform() {
        runCatching {
            DownloadsLiveStatusPlatform.onItemsChanged(_uiState.value.items)
        }
    }

    private fun persist() {
        DownloadsStorage.savePayload(
            DownloadsCodec.encodeItems(_uiState.value.items),
        )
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
