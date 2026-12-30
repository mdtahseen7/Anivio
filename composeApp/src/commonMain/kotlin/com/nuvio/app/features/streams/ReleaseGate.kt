package com.nuvio.app.features.streams

import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.NotOutYet
import com.nuvio.app.features.details.notOutYet
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.release_not_out_yet
import nuvio.composeapp.generated.resources.release_not_out_yet_expected
import org.jetbrains.compose.resources.getString

/**
 * Keeps episodes and titles that have not come out from being searched for links. A provider asked for
 * an announced season can answer with links to an earlier one, so an empty result cannot be relied on.
 */
internal object ReleaseGate {
    /**
     * What stands in the way of opening this, or null. Uses only what is already in memory, so it can
     * run on a tap; a title that has not been loaded yet passes, and is checked again once it is.
     */
    fun notOutYet(
        metaType: String,
        metaId: String,
        videoId: String?,
        season: Int?,
        episode: Int?,
    ): NotOutYet? {
        val blocked = MetaDetailsRepository.peek(metaType, metaId)
            ?.notOutYet(videoId = videoId, season = season, episode = episode)
            ?: return null
        return blocked.takeUnless { isAlreadyStarted(metaId, videoId, season, episode) }
    }

    /** Something the user has downloaded or begun to watch stays playable, whatever the dates say. */
    fun isAlreadyStarted(metaId: String, videoId: String?, season: Int?, episode: Int?): Boolean =
        WatchProgressRepository.progressForVideo(
            videoId = videoId ?: metaId,
            parentMetaId = metaId,
            seasonNumber = season,
            episodeNumber = episode,
        ) != null || DownloadsRepository.findPlayableDownload(
            parentMetaId = metaId,
            seasonNumber = season,
            episodeNumber = episode,
            videoId = videoId,
        ) != null
}

internal suspend fun NotOutYet.message(): String =
    expected?.let { getString(Res.string.release_not_out_yet_expected, formatReleaseDateForDisplay(it)) }
        ?: getString(Res.string.release_not_out_yet)
