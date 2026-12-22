package com.nuvio.app.features.downloads

import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.download_failed
import nuvio.composeapp.generated.resources.downloads_error_connection_lost
import nuvio.composeapp.generated.resources.downloads_error_link_expired
import nuvio.composeapp.generated.resources.downloads_error_storage_full
import org.jetbrains.compose.resources.getString

/** The server answered a download request with an error status. */
internal class DownloadHttpException(val statusCode: Int) :
    Exception("HTTP $statusCode while downloading")

/** The device ran out of space while saving a download. */
internal class DownloadStorageFullException(cause: Throwable? = null) :
    Exception("Not enough storage", cause)

/** Why an HLS download stopped. What was already saved stays on disk in every case. */
internal sealed class DownloadFailure(message: String?, cause: Throwable? = null) : Exception(message, cause) {
    /** The connection or the server stayed away longer than the download waits. */
    class ConnectionLost(cause: Throwable) : DownloadFailure(cause.message, cause)

    /** The server refuses the link, or answers with something that isn't the video. */
    class LinkExpired(cause: Throwable) : DownloadFailure(cause.message, cause)

    class StorageFull(cause: Throwable) : DownloadFailure(cause.message, cause)

    class Unsupported(message: String) : DownloadFailure(message)
}

/** Only a lost connection can fix itself. Everything else needs the user before a retry can work. */
internal val Throwable.canRetryDownloadAutomatically: Boolean
    get() = this !is DownloadFailure || this is DownloadFailure.ConnectionLost

internal suspend fun Throwable.downloadFailureMessage(): String = when (this) {
    is DownloadFailure.ConnectionLost -> getString(Res.string.downloads_error_connection_lost)
    is DownloadFailure.LinkExpired -> {
        val message = getString(Res.string.downloads_error_link_expired)
        val status = (cause as? DownloadHttpException)?.statusCode
        if (status == null) message else "$message (HTTP $status)"
    }
    is DownloadFailure.StorageFull -> getString(Res.string.downloads_error_storage_full)
    else -> message?.takeIf { it.isNotBlank() } ?: getString(Res.string.download_failed)
}
