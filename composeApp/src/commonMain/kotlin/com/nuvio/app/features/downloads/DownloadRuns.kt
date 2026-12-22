package com.nuvio.app.features.downloads

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/**
 * Keeps two runs from ever writing the same download at once. A cancelled run can still be finishing
 * a write when the user resumes or deletes the download, so the next step waits for it to end.
 */
internal class DownloadRuns {
    private val lock = SynchronizedObject()

    // Every run that hasn't ended yet, cancelled ones included.
    private val running = mutableMapOf<String, List<Job>>()

    /** Runs [block] once every earlier run for [fileName] has ended. */
    fun launch(scope: CoroutineScope, fileName: String, block: suspend CoroutineScope.() -> Unit): Job {
        var earlier = emptyList<Job>()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            earlier.joinAll()
            block()
        }
        synchronized(lock) {
            earlier = running[fileName].orEmpty()
            running[fileName] = earlier + job
        }
        job.invokeOnCompletion {
            synchronized(lock) {
                val left = running[fileName].orEmpty() - job
                if (left.isEmpty()) running.remove(fileName) else running[fileName] = left
            }
        }
        job.start()
        return job
    }

    /** Calls [action] when the current runs for [fileName] have ended, unless a newer one has started by then. */
    fun onCurrentRunEnd(fileName: String, action: () -> Unit) {
        val current = synchronized(lock) { running[fileName].orEmpty() }
        current.forEach { job ->
            job.invokeOnCompletion {
                val allEnded = synchronized(lock) { fileName !in running }
                if (allEnded) action()
            }
        }
    }
}
