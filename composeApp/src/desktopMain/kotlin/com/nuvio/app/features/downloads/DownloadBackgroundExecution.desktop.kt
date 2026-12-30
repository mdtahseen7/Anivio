package com.nuvio.app.features.downloads

internal actual object DownloadBackgroundExecution {
    actual val isSupported: Boolean = false
    actual fun schedule(profileId: Int, kind: DownloadWorkKind) = Unit
}
