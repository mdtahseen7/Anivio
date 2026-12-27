package com.nuvio.app.features.downloads

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.nuvio.app.features.addons.AddonHttpClientProvider
import com.nuvio.app.features.addons.AddonStorage
import com.nuvio.app.features.cloudflare.CfClearanceStorage
import com.nuvio.app.features.debrid.DebridSettingsStorage
import com.nuvio.app.features.player.PlayerSettingsStorage
import com.nuvio.app.features.plugins.PluginStorage
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileStorage
import com.nuvio.app.features.settings.ThemeSettingsStorage
import com.nuvio.app.features.streams.StreamBadgeSettingsStorage
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Works through the download queue of one profile. It does so as a foreground service, which Android lets
 * run on when the app is closed. Without one, Android stops it after ten minutes and starts it again later.
 */
internal class AnivioDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    private val kind: DownloadWorkKind?
        get() = DownloadWorkKind.entries.firstOrNull { it.name == inputData.getString(KIND) }

    override suspend fun doWork(): Result {
        val profileId = inputData.getInt(PROFILE_ID, 1)
        val kind = kind ?: return Result.failure()

        initializeStorage()
        // The app may be open with another profile. The downloads of this one go on when it is opened again.
        if (isForAnotherProfile(kind, profileId)) return Result.success()
        if (!ProfileRepository.state.value.isLoaded) ProfileRepository.loadCachedProfiles()
        if (ProfileRepository.activeProfileId != profileId) return Result.success()

        inputData.getString(DOWNLOAD_ID)?.let { downloadId ->
            continueInQueue(kind, downloadId)
            return Result.success()
        }

        runInForeground(kind)
        val result = coroutineScope {
            val notification = launch {
                counts(kind).distinctUntilChanged().collect { counts ->
                    DownloadsLiveStatusPlatform.updateQueueNotification(applicationContext, kind, counts)
                }
            }
            when (kind) {
                DownloadWorkKind.ANIME -> DownloadsRepository.workThroughQueue()
                DownloadWorkKind.MANGA -> MangaDownloadsRepository.workThroughQueue()
            }.also { notification.cancel() }
        }
        return when {
            result == DownloadQueueResult.Done -> Result.success()
            // There is a connection, so it was the server. Each try waits longer than the one before.
            applicationContext.isOnline() -> Result.retry()
            else -> {
                // Takes the place of this work, and starts as soon as there is a connection.
                DownloadBackgroundExecution.schedule(profileId, kind)
                Result.success()
            }
        }
    }

    /** Asking a provider for a new link takes everything that its search needs. */
    private fun initializeStorage() {
        ProfileStorage.initialize(applicationContext)
        ThemeSettingsStorage.initialize(applicationContext)
        DownloadsStorage.initialize(applicationContext)
        DownloadSettingsStorage.initialize(applicationContext)
        DownloadsPlatformDownloader.initialize(applicationContext)
        DownloadsLiveStatusPlatform.initialize(applicationContext)
        DownloadBackgroundExecution.initialize(applicationContext)
        PluginStorage.initialize(applicationContext)
        AddonHttpClientProvider.initialize(applicationContext)
        AddonStorage.initialize(applicationContext)
        CfClearanceStorage.initialize(applicationContext)
        PlayerSettingsStorage.initialize(applicationContext)
        DebridSettingsStorage.initialize(applicationContext)
        StreamBadgeSettingsStorage.initialize(applicationContext)
    }

    private fun isForAnotherProfile(kind: DownloadWorkKind, profileId: Int): Boolean = when (kind) {
        DownloadWorkKind.ANIME -> DownloadsRepository.belongsToAnotherProfile(profileId)
        DownloadWorkKind.MANGA -> MangaDownloadsRepository.belongsToAnotherProfile(profileId)
    }

    /** Older versions planned one piece of work for each download, and an update can find those still waiting. */
    private fun continueInQueue(kind: DownloadWorkKind, downloadId: String) = when (kind) {
        DownloadWorkKind.ANIME -> DownloadsRepository.retryIfFailed(downloadId)
        DownloadWorkKind.MANGA -> MangaDownloadsRepository.retryIfFailed(downloadId)
    }

    private fun counts(kind: DownloadWorkKind): Flow<DownloadCounts> = when (kind) {
        DownloadWorkKind.ANIME -> DownloadsRepository.uiState.map { state -> DownloadCounts.of(state.items.map { it.status }) }
        DownloadWorkKind.MANGA -> MangaDownloadsRepository.uiState.map { state -> DownloadCounts.of(state.items.map { it.status }) }
    }

    private suspend fun runInForeground(kind: DownloadWorkKind) {
        val id = DownloadsLiveStatusPlatform.queueNotificationId(kind)
        val notification = DownloadsLiveStatusPlatform.queueNotification(applicationContext, kind, DownloadCounts())
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id, notification)
        }
        try {
            setForeground(info)
        } catch (error: IllegalStateException) {
            // Android refuses this when the app was closed too long ago. The work goes on without it.
            println("AnivioDownloadWorker: no foreground service: $error")
        }
    }

    companion object {
        const val PROFILE_ID = "profile_id"
        const val DOWNLOAD_ID = "download_id"
        const val KIND = "kind"
    }
}

internal data class DownloadCounts(val downloading: Int = 0, val waiting: Int = 0) {
    companion object {
        fun of(statuses: List<DownloadStatus>) = DownloadCounts(
            downloading = statuses.count { it == DownloadStatus.Downloading },
            waiting = statuses.count { it == DownloadStatus.Queued },
        )
    }
}
