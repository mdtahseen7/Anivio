package com.nuvio.app.features.plugins.runtime

import android.os.Process
import com.dokar.quickjs.QuickJs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors

// One notch above THREAD_PRIORITY_BACKGROUND: below the UI, but outside the background group that
// Android starves of CPU, because someone is usually watching the source list fill up.
private const val PLUGIN_THREAD_PRIORITY =
    Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE

/** Plugins get their own threads, so heavy scripts can't hold up the rest of the app's coroutines. */
internal val pluginDispatcher: CoroutineDispatcher =
    Executors.newFixedThreadPool(MAX_CONCURRENT_PLUGINS) { work ->
        Thread({
            runCatching { Process.setThreadPriority(PLUGIN_THREAD_PRIORITY) }
            work.run()
        }, "plugin-worker").apply { isDaemon = true }
    }.asCoroutineDispatcher()

/** Stops a script that never yields, such as an endless loop, which cancelling alone can't reach. */
internal fun QuickJs.configurePluginRuntime() {
    try {
        evaluationTimeoutMillis = PLUGIN_TIMEOUT_MS
    } catch (_: NoSuchMethodError) {
        // Only the bundled Android build has this watchdog. Host tests run on the stock engine.
    }
}
