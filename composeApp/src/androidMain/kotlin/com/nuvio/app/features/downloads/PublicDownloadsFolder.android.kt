package com.nuvio.app.features.downloads

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Download/Anivio. Android 11 and newer let an app keep its own files there without a permission.
 * Up to Android 10 it takes the storage permission.
 */
internal actual object PublicDownloadsFolder {
    private const val FOLDER_NAME = "Anivio"

    private var appContext: Context? = null

    var files: PublicDownloadFiles? = null
        private set

    fun initialize(context: Context) {
        if (files != null) return
        val application = context.applicationContext
        appContext = application
        @Suppress("DEPRECATION")
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        files = PublicDownloadFiles(
            privateDirectory = File(application.filesDir, "downloads"),
            publicDirectory = File(downloads, FOLDER_NAME),
            onFilesChanged = { changed ->
                // Tells the phone's media list, which gallery and player apps read.
                MediaScannerConnection.scanFile(application, changed.map(File::getPath).toTypedArray(), null, null)
            },
        )
    }

    actual fun access(): PublicFolderAccess {
        val context = appContext ?: return PublicFolderAccess.Unsupported
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.Q) return PublicFolderAccess.Available
        val granted = storagePermissions.all { permission ->
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }
        return if (granted) PublicFolderAccess.Available else PublicFolderAccess.NeedsPermission
    }

    actual fun contains(localFileUri: String?): Boolean =
        localFileUri?.toLocalFileOrNull()?.let { files?.contains(it) } ?: false

    actual suspend fun copy(request: PublicCopyRequest, shouldContinue: () -> Boolean): PublicCopyResult =
        withContext(Dispatchers.IO) { files?.copy(request, shouldContinue) ?: PublicCopyResult.Failed }

    actual fun finishMove(fileName: String) {
        files?.finishMove(fileName)
    }

    actual fun discardCopy(fileName: String) {
        files?.discard(fileName)
    }
}

// One question for the user. Android 9 lets an app write only when it holds both.
private val storagePermissions = arrayOf(
    Manifest.permission.READ_EXTERNAL_STORAGE,
    Manifest.permission.WRITE_EXTERNAL_STORAGE,
)

@Composable
internal actual fun rememberPublicFolderPermissionRequest(onResult: (granted: Boolean) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        onResult(storagePermissions.all { results[it] == true })
    }
    return remember(launcher) { { launcher.launch(storagePermissions) } }
}
