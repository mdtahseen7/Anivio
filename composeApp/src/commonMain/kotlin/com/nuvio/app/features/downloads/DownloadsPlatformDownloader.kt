package com.nuvio.app.features.downloads

internal data class DownloadPlatformRequest(
    val sourceUrl: String,
    val sourceHeaders: Map<String, String>,
    val destinationFileName: String,
)

internal interface DownloadsTaskHandle {
    fun cancel()
}

internal expect object DownloadsPlatformDownloader {
    fun start(
        request: DownloadPlatformRequest,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
        onFailure: (message: String, canRetryAutomatically: Boolean) -> Unit,
    ): DownloadsTaskHandle

    fun removeFile(localFileUri: String?): Boolean

    /** Deletes everything an unfinished download left behind, also when its last run is still ending. */
    fun removePartialFile(destinationFileName: String): Boolean

    /** Write raw bytes (e.g. a downloaded subtitle) into the downloads directory; returns its file URI. */
    fun saveAuxiliaryFile(destinationFileName: String, bytes: ByteArray): String?

    fun resolveLocalFileUri(localFileUri: String?, destinationFileName: String): String?

    fun openDownloadsDirectory(): Boolean
}
