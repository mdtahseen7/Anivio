package com.nuvio.app.features.anime

import com.nuvio.app.core.anilist.AniZipResponse
import com.nuvio.app.core.anilist.FanartArtwork
import com.nuvio.app.core.anilist.FanartClient
import com.nuvio.app.core.anilist.TvdbClient
import com.nuvio.app.core.anilist.TvdbSearch
import com.nuvio.app.core.anilist.logoUrl
import com.nuvio.app.core.anilist.tmdbId
import com.nuvio.app.core.anilist.tvdbId
import com.nuvio.app.features.tmdb.TmdbArtwork
import com.nuvio.app.features.tmdb.TmdbArtworkSource
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.update
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What one source said about a title's logo. A [failed] source gave no answer at all (offline,
 * throttled, down), which is not the same as answering that it has none.
 */
internal data class LogoAnswer(val url: String?, val failed: Boolean = false)

/** The chosen logo. [complete] is false when a source that could have had one did not answer. */
internal data class AnimeLogo(val url: String?, val complete: Boolean)

/**
 * The one order in which a title logo is chosen, used by the home page, the info page and the
 * fallback metadata providers alike, so a logo one page finds is a logo the others find too.
 *
 * Sources are asked one at a time and the first logo ends the search, so a caller that has nothing
 * loaded yet pays only for the sources ahead of the hit. A show's logo suits every season of it, so
 * unlike posters and backdrops there is no later-season rule here.
 *
 * @param parentShow the logo of the series a film belongs to. It names the series rather than the
 * film, so it comes last.
 */
internal suspend fun chooseAnimeLogo(
    tvdb: suspend () -> LogoAnswer,
    fanart: suspend () -> LogoAnswer,
    aniZip: String?,
    tmdb: suspend () -> LogoAnswer,
    anivio: String?,
    parentShow: suspend () -> LogoAnswer = { LogoAnswer(null) },
): AnimeLogo {
    var complete = true
    val steps = listOf(tvdb, fanart, { LogoAnswer(aniZip) }, tmdb, { LogoAnswer(anivio) }, parentShow)
    for (step in steps) {
        val answer = step()
        if (!answer.url.isNullOrBlank()) return AnimeLogo(answer.url, complete)
        if (answer.failed) complete = false
    }
    return AnimeLogo(null, complete)
}

/**
 * Where TheTVDB keeps a title.
 *
 * TheTVDB numbers films and series separately, so an id is only safe together with [isMovie].
 * [parentSeriesId] is the series a film was filed under: ani.zip's and Fribb's TheTVDB ids are always
 * series ids, also on a film.
 */
internal data class TvdbTitle(
    val id: String? = null,
    val isMovie: Boolean = false,
    val parentSeriesId: String? = null,
    val failed: Boolean = false,
)

/** Finds a title on TheTVDB: by its mapped id, or by exact title when it has none (films always). */
internal suspend fun resolveTvdbTitle(
    mappedSeriesId: String?,
    title: String,
    year: Int?,
    isMovie: Boolean,
    searchSeries: suspend (String, Int?) -> TvdbSearch = TvdbClient::searchSeriesId,
    searchMovie: suspend (String, Int?) -> TvdbSearch = TvdbClient::searchMovieId,
): TvdbTitle {
    if (!isMovie && mappedSeriesId != null) return TvdbTitle(id = mappedSeriesId)
    val asMovie = if (isMovie) searchMovie(title, year) else TvdbSearch.NoMatch
    if (asMovie is TvdbSearch.Match) {
        return TvdbTitle(id = asMovie.id, isMovie = true, parentSeriesId = mappedSeriesId)
    }
    // Some anime films are listed as series of their own.
    val asSeries = searchSeries(title, year)
    return TvdbTitle(
        id = (asSeries as? TvdbSearch.Match)?.id,
        parentSeriesId = mappedSeriesId,
        failed = asMovie == TvdbSearch.Failed || asSeries == TvdbSearch.Failed,
    )
}

/** Changes whenever a setting that decides which artwork may be shown does. */
internal fun artworkSettingsKey(): String {
    TrackingSettingsRepository.ensureLoaded()
    val tmdb = TmdbSettingsRepository.snapshot()
    val anivio = TrackingSettingsRepository.uiState.value.anivioAssetsEnabled
    return "$anivio|${tmdb.enabled && tmdb.hasApiKey}|${tmdb.useArtwork}|${tmdb.language}"
}

/**
 * The logos found so far, by AniList id, shared by every page.
 *
 * Without it each page would search again, and a source that happened to be unreachable the second
 * time would leave the info page without the logo the home page is showing.
 */
internal object AnimeTitleLogos {
    /** The info page waits for its logo, so one slow source must not hold the whole page back. */
    private const val LOOKUP_TIMEOUT_MS = 5_000L
    private const val MAX_ENTRIES = 500

    private data class State(
        val settingsKey: String? = null,
        val logos: Map<Int, String> = emptyMap(),
        /** Titles whose last search found nothing but could not ask every source. */
        val unanswered: Set<Int> = emptySet(),
    )

    private val state = atomic(State())

    /** The state for the current settings: turning a source off must also drop what it supplied. */
    private fun current(settingsKey: String): State {
        state.update { if (it.settingsKey == settingsKey) it else State(settingsKey) }
        return state.value
    }

    fun known(aniListId: Int?, settingsKey: String = artworkSettingsKey()): String? =
        aniListId?.let { current(settingsKey).logos[it] }

    fun remember(aniListId: Int?, logo: String?, settingsKey: String = artworkSettingsKey()) {
        if (aniListId == null || logo.isNullOrBlank()) return
        current(settingsKey)
        state.update { old ->
            val logos = old.logos + (aniListId to logo)
            old.copy(
                logos = if (logos.size <= MAX_ENTRIES) logos else {
                    logos.entries.drop(logos.size - MAX_ENTRIES).associate { it.key to it.value }
                },
                unanswered = old.unanswered - aniListId,
            )
        }
    }

    /**
     * Whether searching again for a title shown without a logo could turn one up: another page has
     * found one since, or a source did not answer last time.
     */
    fun worthAnotherLook(aniListId: Int?, settingsKey: String = artworkSettingsKey()): Boolean {
        val state = current(settingsKey)
        return aniListId != null && (aniListId in state.logos || aniListId in state.unanswered)
    }

    /**
     * The logo for one title: the one already known, or the result of a search.
     *
     * @param askTmdb false when the caller gets TMDB's logo another way.
     */
    suspend fun find(
        aniListId: Int?,
        title: String,
        year: Int?,
        isMovie: Boolean,
        aniZip: AniZipResponse?,
        anivioLogo: String?,
        askTmdb: Boolean = true,
    ): String? {
        known(aniListId)?.let { return it }
        val result = withTimeoutOrNull(LOOKUP_TIMEOUT_MS) {
            search(title, year, isMovie, aniZip, anivioLogo, askTmdb)
        } ?: AnimeLogo(aniZip?.logoUrl() ?: anivioLogo, complete = false)
        if (result.url != null) {
            remember(aniListId, result.url)
        } else if (aniListId != null) {
            state.update {
                it.copy(unanswered = if (result.complete) it.unanswered - aniListId else it.unanswered + aniListId)
            }
        }
        return result.url
    }

    private suspend fun search(
        title: String,
        year: Int?,
        isMovie: Boolean,
        aniZip: AniZipResponse?,
        anivioLogo: String?,
        askTmdb: Boolean,
    ): AnimeLogo {
        val tvdbTitle = resolveTvdbTitle(aniZip?.tvdbId(), title, year, isMovie)
        val tmdbId = aniZip?.tmdbId()
        return chooseAnimeLogo(
            tvdb = {
                val artwork = tvdbTitle.id?.let { id ->
                    if (tvdbTitle.isMovie) TvdbClient.movieArtwork(id) else TvdbClient.seriesArtwork(id)
                }
                LogoAnswer(artwork?.clearLogoUrl, failed = tvdbTitle.failed || (tvdbTitle.id != null && artwork == null))
            },
            fanart = { fanartArtwork(tvdbTitle, tmdbId, isMovie).let { LogoAnswer(it.artwork?.logoUrl, it.failed) } },
            aniZip = aniZip?.logoUrl(),
            tmdb = {
                if (tmdbId == null || !askTmdb) {
                    LogoAnswer(null)
                } else {
                    tmdbLogo(TmdbArtworkSource.logoArtwork(tmdbId, if (isMovie) "movie" else "series", tmdbLogoLanguage()))
                }
            },
            anivio = anivioLogo,
            parentShow = {
                tvdbTitle.parentSeriesId?.let { id ->
                    TvdbClient.seriesArtwork(id).let { LogoAnswer(it?.clearLogoUrl, failed = it == null) }
                } ?: LogoAnswer(null)
            },
        )
    }
}

/** fanart.tv's answer for a title: films by TMDB id, series by TheTVDB id. */
internal class FanartAnswer(val artwork: FanartArtwork?, val failed: Boolean)

internal suspend fun fanartArtwork(tvdbTitle: TvdbTitle, tmdbId: String?, isMovie: Boolean): FanartAnswer {
    val seriesId = tvdbTitle.id.takeUnless { tvdbTitle.isMovie }
    val artwork = when {
        isMovie && tmdbId != null -> FanartClient.movieArtwork(tmdbId)
        !isMovie && seriesId != null -> FanartClient.tvArtwork(seriesId)
        // No id to ask with. Not an answer if that is because the title search failed.
        else -> return FanartAnswer(null, failed = !isMovie && tvdbTitle.failed)
    }
    return FanartAnswer(artwork, failed = artwork == null)
}

/** TMDB's logo, unless TMDB artwork ("Logo and backdrop images from TMDB") is switched off. */
internal fun tmdbLogo(artwork: TmdbArtwork?): LogoAnswer = when {
    !TmdbSettingsRepository.snapshot().useArtwork -> LogoAnswer(null)
    artwork == null -> LogoAnswer(null, failed = true)
    else -> LogoAnswer(artwork.logoUrl)
}

internal fun tmdbLogoLanguage(): String = TmdbSettingsRepository.snapshot().language
