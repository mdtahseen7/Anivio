package com.nuvio.app.features.downloads

import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Starts waiting downloads as others end. Where a background worker keeps downloads going while the app
 * is closed, they only run while it does, so that they never depend on the app staying open.
 */
internal class DownloadQueue(
    private val kind: DownloadWorkKind,
    private val hasQueued: () -> Boolean,
    private val hasUnfinished: () -> Boolean,
    private val startNext: () -> Unit,
) {
    private val worker = MutableStateFlow<Any?>(null)

    /** Call this after every change that can let a download start. */
    fun advance() {
        if (!DownloadBackgroundExecution.isSupported || worker.value != null) {
            startNext()
        } else if (hasQueued()) {
            DownloadBackgroundExecution.schedule(ProfileRepository.activeProfileId, kind)
        }
    }

    /** Returns when every download has ended, or when [isCurrent] says that the list is another one now. */
    suspend fun work(isCurrent: () -> Boolean) {
        val self = Any()
        worker.value = self
        try {
            while (isCurrent()) {
                startNext()
                if (!hasUnfinished()) {
                    // Off duty first: what is added from here on asks for a worker of its own.
                    worker.compareAndSet(self, null)
                    if (!hasUnfinished()) return
                    worker.value = self
                }
                delay(CHECK_MS)
            }
            // Another profile was opened. What it has started by now needs a worker for that profile.
            worker.compareAndSet(self, null)
            if (hasUnfinished()) DownloadBackgroundExecution.schedule(ProfileRepository.activeProfileId, kind)
        } finally {
            worker.compareAndSet(self, null)
        }
    }

    private companion object {
        const val CHECK_MS = 750L
    }
}

/** How the work on a queue ended. */
internal enum class DownloadQueueResult {
    Done,

    /** Something is left that only needs a better connection. */
    TryAgainLater,
}
