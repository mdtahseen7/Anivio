package com.nuvio.app.features.downloads

import com.nuvio.app.features.streams.runCatchingUnlessCancelled
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.download_failed
import nuvio.composeapp.generated.resources.downloads_error_connection_lost
import nuvio.composeapp.generated.resources.downloads_error_link_expired
import nuvio.composeapp.generated.resources.downloads_error_not_video
import nuvio.composeapp.generated.resources.downloads_error_separate_audio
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

    /** The sound is a stream of its own, in a format that can't be joined to the video. */
    class SeparateAudio(cause: Throwable) : DownloadFailure(cause.message, cause)

    /** The link works, but leads to a web page or another text. */
    class NotVideo : DownloadFailure("The server sent something that isn't a video")

    /** A renewed link leads to another video than the part that is already saved. */
    class OtherVideo : DownloadFailure("The link leads to another video")
}

/** What has to happen before a failed download can go on. */
internal enum class DownloadFailureReason {
    /** Only a lost connection can fix itself. */
    Connection,

    /** Another link to the same video. */
    Link,

    /** Something that only the user can do, such as freeing up storage. */
    User,
}

internal val Throwable.downloadFailureReason: DownloadFailureReason
    get() = when (this) {
        !is DownloadFailure, is DownloadFailure.ConnectionLost -> DownloadFailureReason.Connection
        is DownloadFailure.LinkExpired, is DownloadFailure.OtherVideo, is DownloadFailure.NotVideo -> DownloadFailureReason.Link
        else -> DownloadFailureReason.User
    }

/** True for an answer that asking for longer won't change. Timeouts and overload are not refusals. */
internal val Int.isRefusedDownloadStatus: Boolean
    get() = this in 400..499 && this !in setOf(408, 425, 429)

/** A text that can't be loaded must never keep a download from being marked as failed. */
internal suspend fun Throwable.downloadFailureMessage(): String =
    runCatchingUnlessCancelled { localizedDownloadFailure() }.getOrElse { message.orEmpty() }

private suspend fun Throwable.localizedDownloadFailure(): String = when (this) {
    is DownloadFailure.ConnectionLost -> getString(Res.string.downloads_error_connection_lost)
    is DownloadFailure.LinkExpired -> {
        val message = getString(Res.string.downloads_error_link_expired)
        val status = (cause as? DownloadHttpException)?.statusCode
        if (status == null) message else "$message (HTTP $status)"
    }
    is DownloadFailure.OtherVideo -> getString(Res.string.downloads_error_link_expired)
    is DownloadFailure.NotVideo -> getString(Res.string.downloads_error_not_video)
    is DownloadFailure.SeparateAudio -> getString(Res.string.downloads_error_separate_audio)
    is DownloadFailure.StorageFull -> getString(Res.string.downloads_error_storage_full)
    else -> message?.takeIf { it.isNotBlank() } ?: getString(Res.string.download_failed)
}
