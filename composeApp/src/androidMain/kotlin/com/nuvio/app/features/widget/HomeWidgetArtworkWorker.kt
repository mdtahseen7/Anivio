package com.nuvio.app.features.widget

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nuvio.app.core.network.NetworkErrorInterceptor
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Downloads the few pictures the widget is about to show, once each. */
class HomeWidgetArtworkWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val store = HomeWidgetArtworkStore(applicationContext)
        var saved = false
        var unreachable = false
        for (url in inputData.getStringArray(KEY_URLS).orEmpty()) {
            // A redraw replaces this work with a newer list, which waits here for the picture under
            // way instead of asking for it again.
            downloads.withLock {
                if (isStopped || store.has(url)) return@withLock
                when (fetch(url, store)) {
                    Outcome.Saved -> saved = true
                    Outcome.NotAPicture -> store.markFailed(url)
                    Outcome.Unreachable -> if (runAttemptCount >= MAX_RETRIES) store.markFailed(url) else unreachable = true
                }
            }
        }
        if (saved) HomeWidgetUpdater.redraw(applicationContext)
        if (unreachable) Result.retry() else Result.success()
    }

    private enum class Outcome { Saved, NotAPicture, Unreachable }

    private fun fetch(url: String, store: HomeWidgetArtworkStore): Outcome = try {
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            when {
                response.code >= 500 || response.code == 429 -> Outcome.Unreachable
                !response.isSuccessful -> Outcome.NotAPicture
                else -> {
                    val source = response.body.source()
                    // Anything bigger than this is not artwork.
                    if (source.request(MAX_BYTES + 1)) {
                        Outcome.NotAPicture
                    } else if (store.save(url, source.readByteArray())) {
                        Outcome.Saved
                    } else {
                        Outcome.NotAPicture
                    }
                }
            }
        }
    } catch (_: IOException) {
        Outcome.Unreachable
    } catch (_: IllegalArgumentException) {
        Outcome.NotAPicture
    }

    companion object {
        private const val WORK_NAME = "home_widget_artwork"
        private const val KEY_URLS = "urls"
        private const val MAX_RETRIES = 3
        private const val MAX_BYTES = 12L * 1024 * 1024

        private val downloads = Mutex()
        private val client by lazy {
            OkHttpClient.Builder()
                .callTimeout(30, TimeUnit.SECONDS)
                .addInterceptor(NetworkErrorInterceptor())
                .build()
        }

        internal fun enqueue(context: Context, urls: Set<String>) {
            val request = OneTimeWorkRequestBuilder<HomeWidgetArtworkWorker>()
                .setInputData(workDataOf(KEY_URLS to urls.toTypedArray()))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        internal fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
