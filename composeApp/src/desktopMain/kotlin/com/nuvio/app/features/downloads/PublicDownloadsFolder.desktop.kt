package com.nuvio.app.features.downloads

import androidx.compose.runtime.Composable
import com.nuvio.app.core.storage.DesktopStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Downloads/Anivio in the user's own folder, where File Explorer and other players find the episodes. */
internal actual object PublicDownloadsFolder {
    val files: PublicDownloadFiles by lazy {
        PublicDownloadFiles(
            privateDirectory = desktopDownloadsDir,
            publicDirectory = File(System.getProperty("user.home").orEmpty(), "Downloads/Anivio"),
        )
    }

    actual fun access(): PublicFolderAccess = PublicFolderAccess.Available

    actual fun contains(localFileUri: String?): Boolean =
        localFileUri?.toLocalFileOrNull()?.let(files::contains) ?: false

    actual suspend fun copy(request: PublicCopyRequest, shouldContinue: () -> Boolean): PublicCopyResult =
        withContext(Dispatchers.IO) { files.copy(request, shouldContinue) }

    actual fun finishMove(fileName: String) = files.finishMove(fileName)

    actual fun discardCopy(fileName: String) = files.discard(fileName)
}

/** Where a download is kept while it runs, inside the app's own folder. */
internal val desktopDownloadsDir: File
    get() = DesktopStorage.rootDir.resolve("downloads").toFile().apply { mkdirs() }

/** A computer never asks for a permission here. */
@Composable
internal actual fun rememberPublicFolderPermissionRequest(onResult: (granted: Boolean) -> Unit): () -> Unit =
    { onResult(true) }
