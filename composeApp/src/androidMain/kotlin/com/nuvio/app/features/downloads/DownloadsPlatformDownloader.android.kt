package com.nuvio.app.features.downloads

import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import com.nuvio.app.core.network.NetworkErrorInterceptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

private val downloadHttpClient = OkHttpClient.Builder()
    .connectTimeout(30, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .writeTimeout(60, TimeUnit.SECONDS)
    // Transparently retry when a pooled connection drops mid-download instead of failing the task.
    .retryOnConnectionFailure(true)
    .followRedirects(true)
    .followSslRedirects(true)
    .addInterceptor(NetworkErrorInterceptor())
    .build()

internal actual object DownloadsPlatformDownloader {
    private var appContext: Context? = null
    private val runs = DownloadRuns()

    fun initialize(context: Context) {
        appContext = context.applicationContext
        PublicDownloadsFolder.initialize(context)
    }

    actual fun start(
        request: DownloadPlatformRequest,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
        onFailure: (message: String, canRetryAutomatically: Boolean) -> Unit,
    ): DownloadsTaskHandle {
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.IO)
        val call = AtomicReference<Call?>()

        fun execute(request: Request): Response =
            downloadHttpClient.newCall(request).also(call::set).execute()

        runs.launch(scope, request.destinationFileName) {
            val context = appContext
            if (context == null) {
                onFailure(runBlocking { getString(Res.string.downloads_error_not_initialized) }, true)
                return@launch
            }

            val downloadsDir = File(context.filesDir, "downloads").apply { mkdirs() }
            val destination = File(downloadsDir, request.destinationFileName)
            val tempFile = File(downloadsDir, "${request.destinationFileName}.part")
            val effectiveHeaders = request.sourceHeaders.withDefaultDownloadHeaders()

            try {
                // HLS playlists are downloaded by segment and joined into a playable file.
                if (request.sourceUrl.isHlsPlaylistUrl()) {
                    val files = AndroidHlsDownloadFiles(downloadsDir, request.destinationFileName)
                    DownloadsHlsPipeline.run(
                        playlistUrl = request.sourceUrl,
                        headers = effectiveHeaders,
                        files = files,
                        onProgress = onProgress,
                    )
                    // Paused right here: the record stays, so resuming finds the finished file.
                    ensureActive()
                    onSuccess(destination.toURI().toString(), destination.length())
                    ensureActive()
                    files.deleteRecord()
                    return@launch
                }

                var resumeFromBytes = tempFile.takeIf { it.exists() }?.length()?.coerceAtLeast(0L) ?: 0L

                fun buildRequest(rangeStart: Long?): Request {
                    val requestBuilder = Request.Builder().url(request.sourceUrl)
                    effectiveHeaders.forEach { (key, value) ->
                        requestBuilder.header(key, value)
                    }
                    if (rangeStart != null && rangeStart > 0L) {
                        requestBuilder.header("Range", "bytes=$rangeStart-")
                    }
                    return requestBuilder.get().build()
                }

                var attemptedRangeRequest = resumeFromBytes > 0L
                var httpRequest = buildRequest(if (attemptedRangeRequest) resumeFromBytes else null)
                var response = execute(httpRequest)

                if (attemptedRangeRequest && response.code == 416) {
                    response.close()
                    tempFile.delete()
                    resumeFromBytes = 0L
                    attemptedRangeRequest = false
                    httpRequest = buildRequest(null)
                    response = execute(httpRequest)
                }

                if (attemptedRangeRequest && response.code == 403) {
                    // Some CDNs reject Range requests outright; retry the full body without it.
                    response.close()
                    tempFile.delete()
                    resumeFromBytes = 0L
                    attemptedRangeRequest = false
                    httpRequest = buildRequest(null)
                    response = execute(httpRequest)
                }

                response.use { response ->
                    if (!response.isSuccessful) {
                        error(
                            runBlocking {
                                getString(Res.string.downloads_error_http_failed, response.code)
                            },
                        )
                    }

                    val isPartialResume = attemptedRangeRequest && response.code == 206 && resumeFromBytes > 0L
                    val appendToTemp = isPartialResume
                    val startingBytes = if (appendToTemp) resumeFromBytes else 0L

                    if (!appendToTemp && tempFile.exists()) {
                        tempFile.delete()
                    }

                    val body = response.body ?: error(
                        runBlocking { getString(Res.string.downloads_error_empty_body) },
                    )
                    val totalBytes = resolveTotalBytes(
                        startingBytes = startingBytes,
                        isPartialResume = isPartialResume,
                        contentRangeHeader = response.header("Content-Range"),
                        contentLength = body.contentLength().takeIf { it > 0L },
                    )
                    var downloadedBytes = startingBytes
                    onProgress(downloadedBytes, totalBytes)

                    body.byteStream().use { input ->
                        FileOutputStream(tempFile, appendToTemp).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                downloadedBytes += read.toLong()
                                onProgress(downloadedBytes, totalBytes)
                            }
                            output.flush()
                        }
                    }

                    if (destination.exists()) {
                        destination.delete()
                    }
                    if (!tempFile.renameTo(destination)) {
                        tempFile.copyTo(destination, overwrite = true)
                        tempFile.delete()
                    }

                    val finalSize = destination.length()
                    onSuccess(destination.toURI().toString(), totalBytes ?: finalSize)
                }
            } catch (error: CancellationException) {
                // Paused/cancelled: leave the .part file in place and report nothing (the repository
                // keeps the item Paused). Never fall through to onFailure/onSuccess.
                throw error
            } catch (error: Throwable) {
                // Pausing cancels the request, which surfaces here as a network error.
                ensureActive()
                onFailure(error.downloadFailureMessage(), error.canRetryDownloadAutomatically)
            }
        }

        return AndroidDownloadsTaskHandle(job, call)
    }

    actual fun removeFile(localFileUri: String?): Boolean {
        if (localFileUri.isNullOrBlank()) return false
        val file = localFileUri.toLocalFileOrNull() ?: return false
        return runCatching { PublicDownloadsFolder.files?.delete(file) }.getOrNull() ?: false
    }

    actual fun removePartialFile(destinationFileName: String): Boolean {
        val context = appContext ?: return false
        val files = AndroidHlsDownloadFiles(File(context.filesDir, "downloads"), destinationFileName)
        PublicDownloadsFolder.files?.deleteEverything(destinationFileName)
        // A run that was just cancelled can still finish a write, so clean up again when it has ended.
        runs.onCurrentRunEnd(destinationFileName) {
            files.discard()
            files.finished.delete()
        }
        return files.discard()
    }

    actual fun saveAuxiliaryFile(destinationFileName: String, bytes: ByteArray): String? {
        val context = appContext ?: return null
        val downloadsDir = File(context.filesDir, "downloads").apply { mkdirs() }
        val file = File(downloadsDir, destinationFileName)
        return runCatching {
            file.writeBytes(bytes)
            file.toURI().toString()
        }.getOrNull()
    }

    actual fun resolveLocalFileUri(localFileUri: String?, destinationFileName: String): String? {
        localFileUri
            ?.toLocalFileOrNull()
            // A file in the public folder can be there and still belong to another app.
            ?.takeIf { it.exists() && it.canRead() }
            ?.let { return it.toURI().toString() }

        val context = appContext ?: return null
        val fileName = destinationFileName.trim().takeIf { it.isNotBlank() }
            ?: localFileUri
                ?.toLocalFileOrNull()
                ?.name
                ?.takeIf { it.isNotBlank() }
            ?: return null
        val downloadsDir = File(context.filesDir, "downloads")
        val localFile = File(downloadsDir, fileName)
        return localFile.takeIf { it.exists() }?.toURI()?.toString()
    }

    actual fun openDownloadsDirectory(): Boolean {
        val context = appContext ?: return false
        if (context.openPublicDownloadsFolder()) return true
        val downloadsDir = File(context.filesDir, "downloads").apply { mkdirs() }
        val uri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                downloadsDir,
            )
        }.getOrNull() ?: return false

        val intents = listOf(
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "resource/folder")
            },
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "vnd.android.document/directory")
            },
            Intent(Intent.ACTION_VIEW).apply {
                data = uri
            },
        )

        return intents.any { intent ->
            intent.addCategory(Intent.CATEGORY_DEFAULT)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.addFlags(Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)

            runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
    }
}

private class AndroidDownloadsTaskHandle(
    private val job: Job,
    private val call: AtomicReference<Call?>,
) : DownloadsTaskHandle {
    override fun cancel() {
        job.cancel()
        call.get()?.cancel()
    }
}

/** Opens Download/Anivio in the phone's file app, when something is saved there. */
private fun Context.openPublicDownloadsFolder(): Boolean {
    val folder = PublicDownloadsFolder.files?.publicDirectory?.takeIf(File::isDirectory) ?: return false
    @Suppress("DEPRECATION")
    val storage = Environment.getExternalStorageDirectory()
    val uri = DocumentsContract.buildDocumentUri(
        "com.android.externalstorage.documents",
        "primary:${folder.relativeTo(storage).path}",
    )
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { startActivity(intent) }.isSuccess
}

private fun resolveTotalBytes(
    startingBytes: Long,
    isPartialResume: Boolean,
    contentRangeHeader: String?,
    contentLength: Long?,
): Long? {
    parseContentRangeTotal(contentRangeHeader)?.let { return it }
    val normalizedLength = contentLength?.takeIf { it > 0L } ?: return null
    return if (isPartialResume && startingBytes > 0L) {
        startingBytes + normalizedLength
    } else {
        normalizedLength
    }
}

private fun parseContentRangeTotal(headerValue: String?): Long? {
    val value = headerValue?.trim().orEmpty()
    if (value.isBlank()) return null
    val slashIndex = value.lastIndexOf('/')
    if (slashIndex == -1 || slashIndex == value.lastIndex) return null
    val totalPart = value.substring(slashIndex + 1).trim()
    if (totalPart == "*") return null
    return totalPart.toLongOrNull()?.takeIf { it > 0L }
}

actual suspend fun httpDownloadText(
    url: String,
    headers: Map<String, String>,
    maxBytes: Long,
): String {
    val bytes = httpDownloadBytes(url, headers)
    if (bytes.size > maxBytes) {
        error("Downloaded playlist exceeds the size limit")
    }
    return bytes.decodeToString()
}

actual suspend fun httpDownloadBytes(
    url: String,
    headers: Map<String, String>,
): ByteArray = download(url, headers) { response -> response.body.bytes() }

internal actual suspend fun httpDownloadRange(
    url: String,
    headers: Map<String, String>,
    range: HlsByteRange,
): ByteArray {
    val last = range.offset + range.length - 1
    return download(url, headers + ("Range" to "bytes=${range.offset}-$last")) { response ->
        val source = response.body.source()
        // A server that ignores the range sends the whole file from the start.
        if (response.code != 206) source.skip(range.offset)
        if (source.request(range.length)) source.readByteArray(range.length) else source.readByteArray()
    }
}

private suspend fun download(
    url: String,
    headers: Map<String, String>,
    read: (Response) -> ByteArray,
): ByteArray {
    val requestBuilder = Request.Builder().url(url)
    headers.forEach { (key, value) ->
        requestBuilder.header(key, value)
    }
    val call = downloadHttpClient.newCall(requestBuilder.get().build())

    return withContext(Dispatchers.IO) {
        // The request blocks its thread, so cancelling the coroutine has to cancel the call as well.
        val cancelCall = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw DownloadHttpException(response.code)
                read(response)
            }
        } finally {
            cancelCall.cancel()
        }
    }
}
