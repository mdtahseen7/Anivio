package com.nuvio.app.core.anilist

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.httpRequestRaw
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Show posters from TVmaze. It is free, needs no key and finds a show by its TheTVDB id.
 *
 * Its season pictures are small and some shows are cut into seasons by year there, so only a show's
 * own posters are read, for a first season. TVmaze asks for a credit with a link (CC BY-SA), which
 * the licences page has, and allows about 20 requests in 10 seconds.
 */
object TvMazeClient {
    private const val BASE_URL = "https://api.tvmaze.com"

    private val log = Logger.withTag("TvMazeClient")
    private val json = Json { ignoreUnknownKeys = true }

    /** Null means TVmaze gave no answer. Empty is a real answer: no such show, or no good poster. */
    suspend fun showPosters(tvdbId: String): List<PosterArt>? {
        if (tvdbId.toIntOrNull() == null) return emptyList()
        return try {
            // Answers with a redirect to the show itself, or 404 for an id it does not know.
            val show = get("/lookup/shows?thetvdb=$tvdbId") ?: return emptyList()
            val id = json.decodeFromString<TvMazeShow>(show).id
            get("/shows/$id/images")?.let(::tvMazePosterArt).orEmpty()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            log.w(error) { "TVmaze poster lookup failed for TheTVDB series $tvdbId" }
            null
        }
    }

    /** The answer's body, or null for a 404. */
    private suspend fun get(path: String): String? {
        val response = httpRequestRaw(
            method = "GET",
            url = "$BASE_URL$path",
            headers = mapOf("Accept" to "application/json", "User-Agent" to "Anivio"),
            body = "",
        )
        if (response.status == 404) return null
        check(response.status in 200..299) { "TVmaze responded ${response.status}" }
        return response.body
    }

    @Serializable
    private data class TvMazeShow(val id: Int)
}

private val tvMazeJson = Json { ignoreUnknownKeys = true }

/** Smaller than TheTVDB's posters is not worth showing across a whole banner. */
private const val MIN_TVMAZE_POSTER_WIDTH = 680

/**
 * TVmaze's chosen poster if it fills the banner, else the sharpest. Some files are over 4000 pixels
 * wide, so of those that fill the banner the smallest comes first. TVmaze does not say whether a title
 * is printed on a poster, and on most there is one.
 */
internal fun tvMazePosterArt(payload: String): List<PosterArt> =
    tvMazeJson.decodeFromString<List<TvMazeImage>>(payload)
        .filter { it.type == "poster" }
        .sortedWith(compareByDescending<TvMazeImage> { it.main }.thenBy { it.resolutions.original?.width ?: 0 })
        .mapNotNull { image ->
            val original = image.resolutions.original ?: return@mapNotNull null
            PosterArt(url = original.url, width = original.width, hasTitle = true)
                .takeIf { it.width >= MIN_TVMAZE_POSTER_WIDTH }
        }
        .bestOfEachKind()

@Serializable
private data class TvMazeImage(
    val type: String? = null,
    val main: Boolean = false,
    val resolutions: TvMazeResolutions = TvMazeResolutions(),
)

@Serializable
private data class TvMazeResolutions(@SerialName("original") val original: TvMazeFile? = null)

@Serializable
private data class TvMazeFile(val url: String, val width: Int = 0)
