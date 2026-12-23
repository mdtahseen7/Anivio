package com.nuvio.app.features.downloads

import androidx.compose.runtime.Composable

internal enum class PublicFolderAccess {
    /** The platform has no folder that other apps can read. */
    Unsupported,
    NeedsPermission,
    Available,
}

internal data class PublicCopyRequest(
    /** The video's name in the app's own storage. It identifies the download. */
    val fileName: String,
    val videoUri: String,
    val subtitles: List<DownloadedSubtitle>,
    /** The show's or movie's title, used as the name of its folder. */
    val folderName: String,
    /** What the video is called, without its extension. */
    val displayName: String,
)

internal sealed interface PublicCopyResult {
    /** Every file is in the public folder. The originals are still there until [PublicDownloadsFolder.finishMove]. */
    data class Copied(
        val videoUri: String,
        /** Where each copied subtitle is now, by its old address. */
        val subtitleUris: Map<String, String>,
    ) : PublicCopyResult

    data object StorageFull : PublicCopyResult

    data object Failed : PublicCopyResult

    /** The download was deleted while it was being copied. */
    data object Stopped : PublicCopyResult
}

/**
 * The folder where other apps find finished downloads.
 *
 * A download gets there in three steps, so that closing the app at any point neither loses it nor
 * leaves it there twice: [copy] it, save its new address, then [finishMove] to delete the originals.
 * Copying a download again after an interruption uses the same names, and keeps what was finished.
 */
internal expect object PublicDownloadsFolder {
    fun access(): PublicFolderAccess

    fun contains(localFileUri: String?): Boolean

    /** Copies a finished download. When it can't, nothing of it stays in the public folder. */
    suspend fun copy(request: PublicCopyRequest, shouldContinue: () -> Boolean): PublicCopyResult

    /** Deletes the originals of a copied download. Does nothing when there are none left. */
    fun finishMove(fileName: String)

    /** Removes the public copy of a download whose new address was never saved. */
    fun discardCopy(fileName: String)
}

/** Returns a function that asks for the permission to save in the public folder. */
@Composable
internal expect fun rememberPublicFolderPermissionRequest(onResult: (granted: Boolean) -> Unit): () -> Unit

private const val MAX_NAME_BYTES = 150

/**
 * A title as a file or folder name. Letters of every language stay; what a file system or a web
 * address gives a meaning to goes.
 */
internal fun String.toPublicFileName(maxBytes: Int = MAX_NAME_BYTES): String {
    val cleaned = replace(": ", " - ").map { char ->
        when {
            char == ':' || char == '/' || char == '\\' || char == '|' -> '-'
            char.isISOControl() || char in "*?\"<>#%" -> ' '
            else -> char
        }
    }.joinToString("").replace(Regex("\\s+"), " ").trim(' ', '.')

    var bytes = 0
    var end = 0
    while (end < cleaned.length) {
        val length = if (cleaned[end].isHighSurrogate() && end + 1 < cleaned.length) 2 else 1
        bytes += cleaned.substring(end, end + length).encodeToByteArray().size
        if (bytes > maxBytes) break
        end += length
    }
    return cleaned.substring(0, end).trim(' ', '.')
}

/** "Show - S01E02 - Episode title", or the title of a movie. */
internal fun DownloadItem.publicDisplayName(): String {
    val name = title.toPublicFileName(maxBytes = 80).ifBlank { "Anivio" }
    val season = seasonNumber ?: return name
    val episode = episodeNumber ?: return name
    val code = "S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}"
    return listOfNotNull(name, code, episodeTitle?.takeIf { it.isNotBlank() && it != title })
        .joinToString(" - ")
        .toPublicFileName()
}

internal fun DownloadItem.publicFolderName(): String = title.toPublicFileName(maxBytes = 80).ifBlank { "Anivio" }
