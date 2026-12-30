package com.nuvio.app.features.player

import com.nuvio.app.core.i18n.localizedNoSubtitleLinesFound
import com.nuvio.app.core.i18n.localizedSubtitleLinesLoadError
import com.nuvio.app.core.anilist.AniZipClient
import com.nuvio.app.core.anilist.AniZipResponse
import com.nuvio.app.core.anilist.anilistId
import com.nuvio.app.core.anilist.imdbId
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.anilist.parseAniListMediaId
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal fun PlayerScreenRuntime.fetchAddonSubtitlesForActiveItem(manual: Boolean = false) {
    // A downloaded episode brings its own subtitles; other ones are only fetched when asked for.
    if (!manual && activeSourceUrl.startsWith("file:") && externalSubtitles.isNotEmpty()) {
        SubtitleRepository.clear()
        return
    }
    val session = playbackSession
    val type = activeAddonSubtitleType.ifBlank { parentMetaType }
    val aniListId = parseAniListMediaId(session.parentMetaId)
    val fallback: (suspend () -> String?)? = if (manual && aniListId != null) {
        {
            withTimeoutOrNull(5_000L) { AniZipClient.mappings(aniListId) }
                ?.subtitleImdbVideoId(aniListId, type, session.episodeNumber)
        }
    } else null
    SubtitleRepository.fetchAddonSubtitles(type, session.videoId, fallback)
}

private val subtitleImdbId = Regex("tt[0-9]+")

internal fun AniZipResponse.subtitleImdbVideoId(aniListId: Int, type: String, episode: Int?): String? {
    if (anilistId()?.toIntOrNull() != aniListId) return null
    val imdb = imdbId()?.takeIf(subtitleImdbId::matches) ?: return null
    if (type.equals("movie", ignoreCase = true)) return imdb
    val mapped = episode?.let { episodes[it.toString()] } ?: return null
    val season = mapped.seasonNumber?.takeIf { it >= 0 } ?: return null
    val number = mapped.episodeNumber?.takeIf { it > 0 } ?: return null
    return "$imdb:$season:$number"
}

internal fun PlayerScreenRuntime.setSubtitleDelay(delayMs: Int) {
    val clamped = delayMs.coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS)
    subtitleDelayMs = clamped
    PlayerTrackPreferenceStorage.saveSubtitleDelayMs(playbackSession.videoId, clamped)
    playerController?.setSubtitleDelayMs(clamped)
}

internal fun PlayerScreenRuntime.loadSubtitleAutoSyncCues(force: Boolean = false) {
    val subtitle = selectedAddonSubtitle ?: return
    if (!force && subtitleAutoSyncState.cues.isNotEmpty()) return
    subtitleAutoSyncState = subtitleAutoSyncState.copy(isLoading = true, errorMessage = null)
    scope.launch {
        val result = runCatching {
            val body = httpGetTextWithHeaders(
                url = subtitle.url,
                headers = sanitizePlaybackHeaders(activeSourceHeaders),
            )
            fixSubtitleSyncCuesForDisplay(PlayerSubtitleCueParser.parse(body, subtitle.url))
        }
        result.fold(
            onSuccess = { cues ->
                subtitleAutoSyncState = subtitleAutoSyncState.copy(
                    cues = cues,
                    isLoading = false,
                    errorMessage = if (cues.isEmpty()) localizedNoSubtitleLinesFound() else null,
                )
            },
            onFailure = { error ->
                subtitleAutoSyncState = subtitleAutoSyncState.copy(
                    isLoading = false,
                    errorMessage = error.message ?: localizedSubtitleLinesLoadError(),
                )
            },
        )
    }
}

internal fun PlayerScreenRuntime.captureSubtitleAutoSyncTime() {
    subtitleAutoSyncState = subtitleAutoSyncState.copy(
        capturedPositionMs = playbackSnapshot.positionMs.coerceAtLeast(0L),
        errorMessage = null,
    )
    loadSubtitleAutoSyncCues()
}

internal fun PlayerScreenRuntime.applySubtitleAutoSyncCue(cue: SubtitleSyncCue) {
    val capturedPositionMs = subtitleAutoSyncState.capturedPositionMs ?: return
    val newDelayMs = (capturedPositionMs - cue.startTimeMs - SUBTITLE_AUTO_SYNC_REACTION_COMPENSATION_MS)
        .toInt()
        .coerceIn(SUBTITLE_DELAY_MIN_MS, SUBTITLE_DELAY_MAX_MS)
    setSubtitleDelay(newDelayMs)
}
