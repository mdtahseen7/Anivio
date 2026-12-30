package com.nuvio.app.features.downloads

internal enum class DownloadWorkKind { ANIME, MANGA }

/** Keeps downloads going while the app is closed. Non-Android targets may be a no-op. */
internal expect object DownloadBackgroundExecution {
    val isSupported: Boolean

    /** Has the queue of [profileId] worked through as soon as there is a connection, in place of an earlier plan. */
    fun schedule(profileId: Int, kind: DownloadWorkKind)
}
