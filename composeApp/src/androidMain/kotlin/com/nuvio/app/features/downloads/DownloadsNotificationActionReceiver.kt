package com.nuvio.app.features.downloads

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.profiles.ProfileStorage
import com.nuvio.app.features.settings.ThemeSettingsStorage

class DownloadsNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val downloadId = intent.getStringExtra(extraDownloadId)?.trim().orEmpty()
        if (downloadId.isBlank()) return

        val scheduler = DownloadsPlatformDownloader.scheduler(context)
        DownloadsLiveStatusPlatform.initialize(context.applicationContext)
        val fileName = intent.getStringExtra(AndroidDownloadScheduler.FILE_NAME)
        val transfer = fileName?.let(scheduler.store::get)?.takeIf { it.item.id == downloadId }
        if (transfer != null) {
            when (action) {
                actionPause -> scheduler.pause(transfer.item.fileName)
                actionResume -> if (transfer.item.status == DownloadStatus.Paused || transfer.item.status == DownloadStatus.Failed) {
                    scheduler.enqueue(transfer.item)
                    DownloadsRepository.reattachBackgroundDownload(downloadId)
                }
            }
            return
        }

        DownloadsStorage.initialize(context.applicationContext)
        DownloadSettingsStorage.initialize(context.applicationContext)
        DownloadsPlatformDownloader.initialize(context.applicationContext)
        DownloadsLiveStatusPlatform.initialize(context.applicationContext)
        DownloadBackgroundExecution.initialize(context.applicationContext)
        // A tap can also start the app in the background, where no profile is loaded yet.
        ProfileStorage.initialize(context.applicationContext)
        ThemeSettingsStorage.initialize(context.applicationContext)
        if (!ProfileRepository.state.value.isLoaded) ProfileRepository.loadCachedProfiles()
        DownloadsRepository.ensureLoaded()

        when (action) {
            actionPause -> DownloadsRepository.pauseDownload(downloadId)
            actionResume -> DownloadsRepository.resumeDownload(downloadId)
        }
    }

    companion object {
        const val actionPause = "com.nuvio.app.downloads.action.PAUSE"
        const val actionResume = "com.nuvio.app.downloads.action.RESUME"
        const val extraDownloadId = "download_id"
    }
}
