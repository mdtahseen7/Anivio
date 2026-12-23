package com.nuvio.app.features.downloads

import androidx.compose.runtime.Composable

/** iOS keeps downloads in the app, so every call here is a no-op. */
internal actual object PublicDownloadsFolder {
    actual fun access(): PublicFolderAccess = PublicFolderAccess.Unsupported

    actual fun contains(localFileUri: String?): Boolean = false

    actual suspend fun copy(request: PublicCopyRequest, shouldContinue: () -> Boolean): PublicCopyResult =
        PublicCopyResult.Failed

    actual fun finishMove(fileName: String) = Unit

    actual fun discardCopy(fileName: String) = Unit
}

@Composable
internal actual fun rememberPublicFolderPermissionRequest(onResult: (granted: Boolean) -> Unit): () -> Unit = {}
