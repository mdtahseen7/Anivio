package com.nuvio.app.features.downloads

import kotlinx.serialization.Transient
import com.nuvio.app.features.player.skip.SkipInterval
import kotlinx.serialization.Serializable
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.downloads_enqueue_missing_url
import nuvio.composeapp.generated.resources.downloads_enqueue_replaced
import nuvio.composeapp.generated.resources.downloads_enqueue_started
import nuvio.composeapp.generated.resources.downloads_enqueue_unsupported_format
import org.jetbrains.compose.resources.getString

@Serializable
enum class DownloadStatus {
    Queued,
    Downloading,
    Paused,
    Completed,
    Failed,
}

/** A subtitle track downloaded alongside a video and stored locally for offline playback. */
@Serializable
data class DownloadedSubtitle(
    val localFileUri: String,
    val language: String,
    val name: String? = null,
    /** Where the stream itself offered this subtitle, so that it can be downloaded again. */
    val sourceUrl: String? = null,
    val sourceHeaders: Map<String, String> = emptyMap(),
)

/** The skip times the online services gave for a downloaded episode, so its skip buttons work offline. */
@Serializable
data class DownloadedSkipTimes(
    val intervals: List<SkipInterval> = emptyList(),
    val checkedAtEpochMs: Long,
    /** False when a service gave no answer, so that there may be more to find. */
    val isComplete: Boolean = false,
)

@Serializable
data class DownloadItem(
    val id: String,
    val contentType: String,
    val parentMetaId: String,
    val parentMetaType: String,
    val videoId: String,
    val title: String,
    val logo: String? = null,
    val poster: String? = null,
    val background: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val episodeThumbnail: String? = null,
    val streamTitle: String,
    val streamSubtitle: String? = null,
    val subtitles: List<DownloadedSubtitle> = emptyList(),
    /** Null until they were looked up. Only episodes have them. */
    val skipTimes: DownloadedSkipTimes? = null,
    val providerName: String,
    val providerAddonId: String? = null,
    val sourceUrl: String,
    val sourceHeaders: Map<String, String> = emptyMap(),
    val sourceResponseHeaders: Map<String, String> = emptyMap(),
    val localFileUri: String? = null,
    val fileName: String,
    /** Set when the download finishes while the public folder is on, or when the user moves it there. */
    val saveToPublicFolder: Boolean = false,
    val status: DownloadStatus,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long? = null,
    /** How fast it is coming in right now; never saved. */
    @Transient val bytesPerSecond: Long = 0,
    val errorMessage: String? = null,
    /** Failed because of the connection, so the next chance in the background starts it again. */
    val retryAutomatically: Boolean = false,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
) {
    val isEpisode: Boolean
        get() = seasonNumber != null && episodeNumber != null

    val isPlayable: Boolean
        get() = status == DownloadStatus.Completed && !localFileUri.isNullOrBlank()

    val displaySubtitle: String
        get() = episodeTitle.orEmpty()

    val progressFraction: Float
        get() {
            val total = totalBytes?.takeIf { it > 0L } ?: return 0f
            return (downloadedBytes.toDouble() / total.toDouble())
                .toFloat()
                .coerceIn(0f, 1f)
        }

    val logicalContentKey: String
        get() = if (isEpisode) {
            "${parentMetaId.trim()}|${seasonNumber ?: -1}|${episodeNumber ?: -1}"
        } else {
            "${parentMetaId.trim()}|movie"
        }
}

data class DownloadsUiState(
    val items: List<DownloadItem> = emptyList(),
    /** Finished downloads whose file was moved or deleted outside the app. */
    val missingIds: Set<String> = emptySet(),
) {
    val activeItems: List<DownloadItem>
        get() = items.filter { it.status != DownloadStatus.Completed }

    val completedItems: List<DownloadItem>
        get() = items.filter { it.status == DownloadStatus.Completed }

    /** The finished downloads that can still be played. */
    val availableItems: List<DownloadItem>
        get() = completedItems.filterNot(::isMissing)

    fun isMissing(item: DownloadItem): Boolean = item.status == DownloadStatus.Completed && item.id in missingIds
}

/** What is happening with the downloads that belong in the public folder but aren't there yet. */
data class PublicMovesUiState(
    val movingCount: Int = 0,
    val problem: PublicMoveProblem? = null,
)

enum class PublicMoveProblem { StorageFull, Failed }

data class DownloadsStorageSummary(
    val queuedCount: Int,
    val activeCount: Int,
    val pausedCount: Int,
    val completedCount: Int,
    val failedCount: Int,
    val bytes: Long,
)

internal fun DownloadsUiState.storageSummary(): DownloadsStorageSummary = DownloadsStorageSummary(
    queuedCount = items.count { it.status == DownloadStatus.Queued },
    activeCount = items.count { it.status == DownloadStatus.Downloading },
    pausedCount = items.count { it.status == DownloadStatus.Paused },
    completedCount = availableItems.size,
    failedCount = items.count { it.status == DownloadStatus.Failed },
    bytes = items.filterNot(::isMissing).sumOf { item ->
        // An unfinished download only takes up what it has saved; its total is often an estimate.
        val size = if (item.status == DownloadStatus.Completed) item.totalBytes else null
        (size ?: item.downloadedBytes).coerceAtLeast(0L)
    },
)

enum class DownloadEnqueueResult {
    Started,
    Replaced,
    MissingUrl,
    UnsupportedFormat;

    fun toastMessage(): String = runBlocking {
        when (this@DownloadEnqueueResult) {
            Started -> getString(Res.string.downloads_enqueue_started)
            Replaced -> getString(Res.string.downloads_enqueue_replaced)
            MissingUrl -> getString(Res.string.downloads_enqueue_missing_url)
            UnsupportedFormat -> getString(Res.string.downloads_enqueue_unsupported_format)
        }
    }
}

internal fun List<DownloadItem>.sortedForSeriesDownloads(): List<DownloadItem> =
    sortedWith(downloadSeriesEpisodeComparator)

internal fun List<DownloadItem>.findCompletedEpisodeByLocalUri(sourceUri: String): DownloadItem? =
    firstOrNull { it.isEpisode && it.isPlayable && it.localFileUri == sourceUri }

internal val downloadSeriesEpisodeComparator: Comparator<DownloadItem> =
    compareBy<DownloadItem> { it.seasonNumber ?: Int.MAX_VALUE }
        .thenBy { it.episodeNumber ?: Int.MAX_VALUE }
        .thenBy { it.episodeTitle?.trim().orEmpty().lowercase() }
        .thenBy { it.title.trim().lowercase() }
        .thenBy { it.id }
