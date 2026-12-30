package com.nuvio.app.features.downloads

import com.nuvio.app.features.debrid.DirectDebridPlayableResult
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.player.PlayerStreamsRepository
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** A new link to the source that a download comes from. */
internal class RenewedLink(
    val sourceUrl: String,
    val sourceHeaders: Map<String, String>,
    val sourceResponseHeaders: Map<String, String>,
    /** Several sources have this name, so only one that matches the saved part is the right one. */
    val onlySameVideo: Boolean,
)

/** What was tried for a download whose link stopped working at [savedBytes]. */
internal class DownloadLinkRenewal(val savedBytes: Long, val untried: List<RenewedLink>, val count: Int)

/** Finds the source of a download again when its link has stopped working, as most links do after a while. */
internal object DownloadLinkRenewer {
    private const val SEARCH_TIMEOUT_MS = 40_000L

    /** Everything that the provider of a download has for the same episode. Replaced in tests. */
    internal var search: suspend (providerId: String, item: DownloadItem) -> List<StreamItem> = { providerId, item ->
        PlayerStreamsRepository.findStreamsOf(
            providerId = providerId,
            type = item.contentType,
            videoId = item.videoId,
            season = item.seasonNumber,
            episode = item.episodeNumber,
        )
    }

    /** New links to the exact source of [item], the most likely one first. Empty when it isn't there any more. */
    suspend fun findLinks(item: DownloadItem): List<RenewedLink> {
        val providerId = item.providerAddonId?.takeIf { it.isNotBlank() } ?: return emptyList()
        val streams = try {
            withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                search(providerId, item)
                    .filter { it.isSameSourceAs(item) }
                    .mapNotNull { it.playable(item) }
                    // The saved part of a playlist and of a plain file can't be continued with the other.
                    .filter { it.playableDirectUrl?.mentionsHlsPlaylist() == item.sourceUrl.mentionsHlsPlaylist() }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            println("DownloadLinkRenewer: ${item.fileName}: $error")
            null
        }
        return streams.orEmpty().toLinks(hasSavedPart = item.downloadedBytes > 0L)
    }

    private suspend fun StreamItem.playable(item: DownloadItem): StreamItem? {
        if (!DirectDebridPlaybackResolver.shouldResolveToPlayableStream(this)) return this
        val resolved = DirectDebridPlaybackResolver.resolveToPlayableStream(this, item.seasonNumber, item.episodeNumber)
        return (resolved as? DirectDebridPlayableResult.Success)?.stream
    }
}

/** The name and the line under it say which server, quality and language it is, so both have to be the same. */
internal fun StreamItem.isSameSourceAs(item: DownloadItem): Boolean =
    streamLabel.withoutExtraSpaces() == item.streamTitle.withoutExtraSpaces() &&
        streamSubtitle.orEmpty().withoutExtraSpaces() == item.streamSubtitle.orEmpty().withoutExtraSpaces()

private fun String.withoutExtraSpaces(): String = trim().replace(Regex("\\s+"), " ")

/**
 * Several sources with the same name can be different videos, for example a sub and a dub. Only the saved
 * part can tell which is the right one, so without one there is no link to go on with.
 */
internal fun List<StreamItem>.toLinks(hasSavedPart: Boolean): List<RenewedLink> {
    val different = filter { !it.playableDirectUrl.isNullOrBlank() }.distinctBy { it.playableDirectUrl }
    if (different.size > 1 && !hasSavedPart) return emptyList()
    return different.map { stream ->
        RenewedLink(
            sourceUrl = checkNotNull(stream.playableDirectUrl).trim(),
            sourceHeaders = sanitizeRequestHeaders(mergeDownloadHeaders(stream.behaviorHints.proxyHeaders?.request)),
            sourceResponseHeaders = sanitizeResponseHeaders(stream.behaviorHints.proxyHeaders?.response),
            onlySameVideo = different.size > 1,
        )
    }
}
