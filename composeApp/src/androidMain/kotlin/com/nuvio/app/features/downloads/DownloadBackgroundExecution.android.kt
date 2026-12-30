package com.nuvio.app.features.downloads

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

internal actual object DownloadBackgroundExecution {
    private var appContext: Context? = null

    actual val isSupported: Boolean = true

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    actual fun schedule(profileId: Int, kind: DownloadWorkKind) {
        val context = appContext ?: return
        val request = OneTimeWorkRequestBuilder<AnivioDownloadWorker>()
            .setInputData(
                Data.Builder()
                    .putInt(AnivioDownloadWorker.PROFILE_ID, profileId)
                    .putString(AnivioDownloadWorker.KIND, kind.name)
                    .build(),
            )
            .setConstraints(
                // Android would stop work that asks for a connection at every short drop, and while the app
                // is closed it couldn't become a foreground service again. The downloads wait those out.
                Constraints.Builder()
                    .setRequiredNetworkType(if (context.isOnline()) NetworkType.NOT_REQUIRED else NetworkType.CONNECTED)
                    .build(),
            )
            .setBackoffCriteria(
                androidx.work.BackoffPolicy.EXPONENTIAL,
                30,
                TimeUnit.SECONDS,
            )
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "anivio-downloads:$profileId:${kind.name.lowercase()}",
            // An earlier plan may still be waiting for its next try, and this one has to start right away.
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }
}

internal fun Context.isOnline(): Boolean {
    val connections = getSystemService(ConnectivityManager::class.java) ?: return true
    return connections.getNetworkCapabilities(connections.activeNetwork)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}
