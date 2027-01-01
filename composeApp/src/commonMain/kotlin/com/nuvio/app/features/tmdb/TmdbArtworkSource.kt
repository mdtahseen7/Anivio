package com.nuvio.app.features.tmdb

import co.touchlab.kermit.Logger
import com.nuvio.app.core.anilist.PosterArt
import com.nuvio.app.core.anilist.bestOfEachKind
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.player.PlayerSettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A wide backdrop, a tall poster, and a transparent title logo, as far as TMDB could supply them. */
data class TmdbArtwork(
    val backdropUrl: String? = null,
    val posterUrl: String? = null,
    val logoUrl: String? = null,
)

/**
 * Focused wrapper over TMDB's `/images` endpoint, for callers that want artwork without the full
 * [TmdbMetadataService] enrichment pass — the home hero being the case in point.
 *
 * Backdrops are picked textless-first (`iso_639_1` absent), because the hero draws the title over
 * them; logos are picked English-first.
 */
object TmdbArtworkSource {
    private const val BACKDROP_SIZE = "w1280"
    private const val POSTER_SIZE = "w780"
    private const val LOGO_SIZE = "w500"

    private val log = Logger.withTag("TmdbArtworkSource")
    private val json = Json { ignoreUnknownKeys = true }

    /** Wide images for an already resolved movie or TV series. */
    internal suspend fun backdropUrls(tmdbId: String, isMovie: Boolean): List<String> {
        val settings = TmdbSettingsRepository.snapshot()
        if (!settings.enabled || !settings.hasApiKey || tmdbId.toIntOrNull() == null) return emptyList()
        val type = if (isMovie) "movie" else "tv"
        val url = buildTmdbUrl("$type/$tmdbId/images", settings.apiKey.trim())
        return try {
            json.decodeFromString<TmdbArtworkImagesResponse>(httpGetText(url)).backdrops
                .sortedWith(
                    compareBy<TmdbArtworkImage> { !it.language.isNullOrBlank() }
                        .thenByDescending { it.voteAverage ?: 0.0 }
                        .thenByDescending { it.width ?: 0 },
                )
                .mapNotNull { imageUrl(it.filePath, BACKDROP_SIZE) }
                .distinct()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            log.w { "TMDB backdrop lookup failed for $type/$tmdbId" }
            emptyList()
        }
    }

    /**
     * Null means TMDB gave no answer, which callers must not remember as "no artwork". An empty
     * [TmdbArtwork] is a real answer, also when TMDB is switched off or has no key.
     */
    suspend fun artwork(
        tmdbId: String,
        mediaType: String,
        language: String = "en",
    ): TmdbArtwork? {
        val settings = TmdbSettingsRepository.snapshot()
        if (!settings.enabled || !settings.hasApiKey) return TmdbArtwork()

        val endpointType = TmdbService.normalizeMediaType(mediaType).takeIf { it == "movie" } ?: "tv"
        val url = buildTmdbUrl(
            endpoint = "$endpointType/$tmdbId/images",
            apiKey = settings.apiKey.trim(),
            // "null" keeps textless artwork in the response — TMDB drops it otherwise.
            query = mapOf("include_image_language" to "${language.substringBefore('-')},$language,en,null"),
        )

        return runCatching {
            val response = json.decodeFromString<TmdbArtworkImagesResponse>(httpGetText(url))
            TmdbArtwork(
                backdropUrl = response.backdrops.bestBackdrop()?.let { imageUrl(it.filePath, BACKDROP_SIZE) },
                // Textless first here too — the hero draws its own logo and metadata over the art.
                posterUrl = response.posters.bestBackdrop()?.let { imageUrl(it.filePath, POSTER_SIZE) },
                logoUrl = response.logos.bestLogo(language.substringBefore('-'))?.let { imageUrl(it.filePath, LOGO_SIZE) },
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w(error) { "TMDB images lookup failed for $endpointType/$tmdbId" }
        }.getOrNull()
    }

    /** Whether TMDB is asked with the user's own key rather than with Anivio's. */
    internal fun hasUserKey(): Boolean = TmdbSettingsRepository.snapshot().let { it.enabled && it.hasApiKey }

    /**
     * [artwork] for callers that are after the logo. Without a key of the user's own it is asked with
     * Anivio's, and holds the logo only. Null means TMDB gave no answer.
     */
    internal suspend fun logoArtwork(tmdbId: String, mediaType: String, language: String): TmdbArtwork? {
        if (hasUserKey()) return artwork(tmdbId, mediaType, language)
        val key = TmdbConfig.API_KEY.trim()
        if (key.isBlank() || tmdbId.toIntOrNull() == null) return TmdbArtwork()
        val type = TmdbService.normalizeMediaType(mediaType).takeIf { it == "movie" } ?: "tv"
        val payload = imagesPayload("$type/$tmdbId", key, "${language.substringBefore('-')},en,null") ?: return null
        val logos = runCatching { json.decodeFromString<TmdbArtworkImagesResponse>(payload).logos }.getOrNull()
            ?: return null
        return TmdbArtwork(logoUrl = logos.bestLogo(language.substringBefore('-'))?.let { imageUrl(it.filePath, LOGO_SIZE) })
    }

    /**
     * Poster for one season of a show.
     *
     * TMDB's show-level poster is the first season's, so a later-season entry needs this instead —
     * `/tv/{id}/season/{n}` carries that season's own key art at full resolution.
     */
    suspend fun seasonPosterUrl(tmdbId: String, seasonNumber: Int, language: String = "en"): String? {
        val settings = TmdbSettingsRepository.snapshot()
        if (!settings.enabled || !settings.hasApiKey || seasonNumber < 0) return null

        val url = buildTmdbUrl(
            endpoint = "tv/$tmdbId/season/$seasonNumber",
            apiKey = settings.apiKey.trim(),
            query = mapOf("language" to language),
        )
        return runCatching {
            json.decodeFromString<TmdbSeasonResponse>(httpGetText(url))
                .posterPath
                ?.let { imageUrl(it, POSTER_SIZE) }
        }.onFailure { error ->
            log.w(error) { "TMDB season lookup failed for tv/$tmdbId season $seasonNumber" }
        }.getOrNull()
    }

    /**
     * Posters for the home banner: a show's or film's, or one [season]'s. They and the logo
     * ([logoArtwork]) also work with Anivio's own TMDB key; everything else TMDB offers stays behind
     * the user's.
     *
     * Null means TMDB gave no answer. Empty is a real answer, also when there is no key at all.
     */
    suspend fun posters(tmdbId: String, isMovie: Boolean, season: Int? = null): List<PosterArt>? {
        val settings = TmdbSettingsRepository.snapshot()
        val usesOwnKey = settings.enabled && settings.hasApiKey
        // The user has switched "Logo and backdrop images from TMDB" off.
        if (usesOwnKey && !settings.useArtwork) return emptyList()
        val key = (if (usesOwnKey) settings.apiKey else TmdbConfig.API_KEY).trim()
        if (key.isBlank() || tmdbId.toIntOrNull() == null) return emptyList()

        val path = when {
            isMovie -> "movie/$tmdbId"
            season != null -> "tv/$tmdbId/season/$season"
            else -> "tv/$tmdbId"
        }
        val payload = imagesPayload(path, key, "en,null") ?: return null
        return runCatching { tmdbPosterArt(payload) }.getOrNull()
    }

    /** The `/images` answer for [path], an empty one when TMDB has no such title, null when it gave none. */
    private suspend fun imagesPayload(path: String, key: String, languages: String): String? = try {
        val response = httpRequestRaw(
            method = "GET",
            url = buildTmdbUrl("$path/images", key, mapOf("include_image_language" to languages)),
            headers = mapOf("Accept" to "application/json"),
            body = "",
        )
        when (response.status) {
            in 200..299 -> response.body
            404 -> "{}"
            else -> {
                log.w { "TMDB images for $path responded ${response.status}" }
                null
            }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        // The error can quote the address, and with it the key.
        log.w { "TMDB images lookup failed for $path" }
        null
    }

    /** Textless first, then widest, then best rated — the hero overlays its own title text. */
    private fun List<TmdbArtworkImage>.bestBackdrop(): TmdbArtworkImage? {
        if (isEmpty()) return null
        val textless = filter { it.language.isNullOrBlank() }
        return (textless.ifEmpty { this })
            .sortedWith(
                compareByDescending<TmdbArtworkImage> { it.voteAverage ?: 0.0 }
                    .thenByDescending { it.width ?: 0 },
            )
            .firstOrNull()
    }

    private fun List<TmdbArtworkImage>.bestLogo(language: String): TmdbArtworkImage? {
        if (isEmpty()) return null
        val ranked = sortedWith(
            compareByDescending<TmdbArtworkImage> { it.voteAverage ?: 0.0 }
                .thenByDescending { it.width ?: 0 },
        )
        return ranked.firstOrNull { it.language == language }
            ?: ranked.firstOrNull { it.language == "en" }
            ?: ranked.firstOrNull()
    }

    private fun imageUrl(path: String?, size: String): String? {
        val clean = path?.takeIf { it.isNotBlank() } ?: return null
        return tmdbImageUrl(clean, size)
    }
}

private val tmdbPosterJson = Json { ignoreUnknownKeys = true }

/** TMDB keeps the uploaded file, usually 2000x3000; its next size down is only 780 across. */
internal fun tmdbPosterArt(payload: String): List<PosterArt> =
    tmdbPosterJson.decodeFromString<TmdbArtworkImagesResponse>(payload).posters
        .sortedByDescending { it.voteAverage ?: 0.0 }
        .mapNotNull { image ->
            PosterArt(
                url = tmdbImageUrl(image.filePath?.takeIf { it.isNotBlank() } ?: return@mapNotNull null, "original"),
                width = image.width ?: 0,
                hasTitle = !image.language.isNullOrBlank(),
            )
        }
        .bestOfEachKind()

/**
 * The address of a TMDB image at [size].
 *
 * Some logos are stored as SVG, which Android cannot draw here, so they fell back to plain text.
 * TMDB serves every sized SVG as a PNG when asked for one by extension.
 */
internal fun tmdbImageUrl(path: String, size: String): String =
    "https://image.tmdb.org/t/p/${dataSaverTmdbImageSize(size)}${drawableTmdbPath(path)}"

internal fun drawableTmdbPath(path: String): String =
    if (path.endsWith(".svg", ignoreCase = true)) path.dropLast(4) + ".png" else path

internal fun dataSaverTmdbImageSize(size: String): String {
    PlayerSettingsRepository.ensureLoaded()
    if (!PlayerSettingsRepository.uiState.value.dataSaverEnabled) return size
    return when (size) {
        "original", "w1280" -> "w780"
        "w780", "w500" -> "w342"
        else -> size
    }
}

@Serializable
private data class TmdbSeasonResponse(
    @SerialName("poster_path") val posterPath: String? = null,
)

@Serializable
private data class TmdbArtworkImagesResponse(
    val backdrops: List<TmdbArtworkImage> = emptyList(),
    val posters: List<TmdbArtworkImage> = emptyList(),
    val logos: List<TmdbArtworkImage> = emptyList(),
)

@Serializable
private data class TmdbArtworkImage(
    @SerialName("file_path") val filePath: String? = null,
    @SerialName("iso_639_1") val language: String? = null,
    @SerialName("vote_average") val voteAverage: Double? = null,
    val width: Int? = null,
)
