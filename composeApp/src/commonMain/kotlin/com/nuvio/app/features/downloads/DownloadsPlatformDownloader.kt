package com.nuvio.app.features.downloads

internal data class DownloadPlatformRequest(
    val sourceUrl: String,
    val sourceHeaders: Map<String, String>,
    val destinationFileName: String,
    /** Set when [sourceUrl] replaces a link that stopped working. */
    val renewed: RenewedDownload? = null,
)

/** What is known about a video whose download goes on with another link. */
internal data class RenewedDownload(
    /** Fail rather than start over when the new link leads to another video than the saved part. */
    val onlySameVideo: Boolean,
    val totalBytes: Long?,
)

internal interface DownloadsTaskHandle {
    fun cancel()
}

internal expect object DownloadsPlatformDownloader {
    fun start(
        request: DownloadPlatformRequest,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
        onFailure: (message: String, reason: DownloadFailureReason) -> Unit,
    ): DownloadsTaskHandle

    fun removeFile(localFileUri: String?): Boolean

    /** Deletes everything an unfinished download left behind, also when its last run is still ending. */
    fun removePartialFile(destinationFileName: String): Boolean

    /** Write raw bytes (e.g. a downloaded subtitle) into the downloads directory; returns its file URI. */
    fun saveAuxiliaryFile(destinationFileName: String, bytes: ByteArray): String?

    fun resolveLocalFileUri(localFileUri: String?, destinationFileName: String): String?

    /** The first [length] bytes of a saved file, or all of a shorter one. Null when it can't be read. */
    fun readStart(localFileUri: String, length: Int): ByteArray?

    /** Shows the folder that other apps can read in the phone's file app. */
    fun openDownloadsDirectory(): OpenFolderResult
}

internal enum class OpenFolderResult {
    Opened,

    /** There is no such folder yet, because every download is still inside the app. */
    NothingSaved,

    Failed,
}
