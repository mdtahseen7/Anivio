package com.nuvio.app.features.player.skip

import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.addons.httpRequestRaw
import kotlinx.serialization.json.Json
import kotlinx.coroutines.CancellationException

/** A skip times service that couldn't be reached or had a problem of its own, so it gave no answer. */
internal class SkipServiceUnavailable(message: String) : Exception(message)

/**
 * Whether a response with this [status] and no data is the service's answer, such as a 404 for an episode
 * that nobody has submitted times for. A timeout, too many requests or a server error is not.
 */
internal fun isSkipServiceAnswer(status: Int): Boolean =
    status in 200..299 || (status in 400..499 && status != 408 && status != 425 && status != 429)

/**
 * The services that know skip times, and the one that maps ids between them. A lookup returns null when
 * the service has nothing, and throws when it gave no answer.
 */
internal object SkipIntroApi {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private const val ANISKIP_BASE = "https://api.aniskip.com/v2/"
    private const val ANIMESKIP_BASE = "https://api.anime-skip.com/"
    private const val ARM_BASE = "https://arm.haglund.dev/api/v2/"

    /** TheIntroDB (theintrodb.org). */
    private const val THE_INTRO_DB_BASE = "https://api.theintrodb.org/v4/"

    /** Anime-Skip sends every episode of a show at once. */
    private const val MAX_RESPONSE_BYTES = 8 * 1024 * 1024

    /** Sends a request and returns the service's answer, or throws when it gave none. */
    private suspend fun send(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String = "",
    ): RawHttpResponse {
        val response = httpRequestRaw(
            method = method,
            url = url,
            headers = mapOf("Accept" to "application/json") + headers,
            body = body,
            maxResponseBodyBytes = MAX_RESPONSE_BYTES,
            abortOnCancel = true,
        )
        if (!isSkipServiceAnswer(response.status)) throw SkipServiceUnavailable("HTTP ${response.status}")
        return response
    }

    private inline fun <reified T : Any> decodeOrNull(body: String): T? =
        if (body.isBlank()) null else json.decodeFromString<T?>(body)

    private suspend inline fun <reified T : Any> request(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String = "",
    ): T? {
        val response = send(url, method, headers, body)
        return if (response.status in 200..299) decodeOrNull(response.body) else null
    }

    // --- TheIntroDB (theintrodb.org) v4 ---

    /** What TheIntroDB has for the episode or film that [query] names, such as `anilist_id=21&episode=5`. */
    suspend fun getTheIntroDbMedia(query: String): TheIntroDbReply {
        val response = send(THE_INTRO_DB_BASE + "media?" + query)
        return if (response.status in 200..299) {
            TheIntroDbReply(media = decodeOrNull(response.body))
        } else {
            TheIntroDbReply(errorCode = theIntroDbErrorCode(response.body))
        }
    }

    // --- Legacy IntroDb (introdb.app) — kept for backward compatibility ---

    suspend fun getIntroDbMovieSegments(imdbId: String): IntroDbSegmentsResponse? {
        val baseUrl = IntroDbConfig.URL.trimEnd('/')
        if (baseUrl.isBlank()) return null
        return json.decodeFromString<IntroDbSegmentsResponse>(httpGetText(introDbMovieSegmentsUrl(baseUrl, imdbId)))
    }

    suspend fun getIntroDbSegments(
        imdbId: String,
        season: Int,
        episode: Int,
    ): IntroDbSegmentsResponse? {
        val baseUrl = IntroDbConfig.URL.trimEnd('/')
        if (baseUrl.isBlank()) return null
        val url = "$baseUrl/segments?imdb_id=$imdbId&season=$season&episode=$episode"
        return request(url)
    }

    suspend fun submitIntro(
        apiKey: String,
        request: SubmitIntroRequest,
    ): Boolean {
        val baseUrl = IntroDbConfig.URL.trimEnd('/')
        if (baseUrl.isBlank() || apiKey.isBlank()) return false
        val url = "$baseUrl/submit"
        val body = json.encodeToString(SubmitIntroRequest.serializer(), request)
        val headers = mapOf(
            "Authorization" to "Bearer $apiKey",
            "Content-Type" to "application/json"
        )
        return try {
            val response = httpRequestRaw(
                method = "POST",
                url = url,
                headers = headers,
                body = body
            )
            response.status == 200 || response.status == 201
        } catch (_: Exception) {
            false
        }
    }

    suspend fun verifyIntroDbApiKey(apiKey: String): Boolean {
        val baseUrl = IntroDbConfig.URL.trimEnd('/')
        if (baseUrl.isBlank() || apiKey.isBlank()) return false
        val url = "$baseUrl/submit"
        val headers = mapOf(
            "Authorization" to "Bearer $apiKey",
            "Content-Type" to "application/json"
        )
        return try {
            val response = httpRequestRaw(
                method = "POST",
                url = url,
                headers = headers,
                body = "{}"
            )
            
            // 400 means Auth passed but payload was empty/invalid -> Key is Valid
            if (response.status == 400) return true
            
            // 200/201 would also mean valid (though unexpected with empty body)
            if (response.status == 200 || response.status == 201) return true
            
            // Explicitly handle auth failures
            if (response.status == 401 || response.status == 403) return false
            
            false
        } catch (_: Exception) {
            false
        }
    }

    // --- AniSkip ---

    suspend fun getAniSkipTimes(
        malId: String,
        episode: Int,
    ): AniSkipResponse? {
        val types = "types=op&types=ed&types=recap&types=mixed-op&types=mixed-ed"
        val url = "${ANISKIP_BASE}skip-times/$malId/$episode?$types&episodeLength=0"
        return request(url)
    }

    // --- ARM API (ID resolution) ---

    suspend fun resolveImdbToAll(imdbId: String): List<ArmEntry> {
        val url = "${ARM_BASE}imdb?id=$imdbId&include=myanimelist,anilist,kitsu"
        return request<List<ArmEntry>>(url).orEmpty()
    }

    suspend fun resolveMalToImdb(malId: String): ArmEntry? {
        val url = "${ARM_BASE}ids?source=myanimelist&id=$malId&include=imdb"
        return request(url)
    }

    suspend fun resolveMalToAnilist(malId: String): ArmEntry? {
        val url = "${ARM_BASE}ids?source=myanimelist&id=$malId&include=anilist"
        return request(url)
    }

    suspend fun resolveKitsuToMal(kitsuId: String): ArmEntry? {
        val url = "${ARM_BASE}ids?source=kitsu&id=$kitsuId&include=myanimelist"
        return request(url)
    }

    suspend fun resolveKitsuToAnilist(kitsuId: String): ArmEntry? {
        val url = "${ARM_BASE}ids?source=kitsu&id=$kitsuId&include=anilist"
        return request(url)
    }

    suspend fun resolveKitsuToImdb(kitsuId: String): ArmEntry? {
        val url = "${ARM_BASE}ids?source=kitsu&id=$kitsuId&include=imdb"
        return request(url)
    }

    suspend fun resolveAnilistToMal(anilistId: String): ArmEntry? {
        val url = "${ARM_BASE}ids?source=anilist&id=$anilistId&include=myanimelist"
        return request(url)
    }

    // --- Anime-Skip GraphQL ---

    suspend fun queryAnimeSkip(clientId: String, graphqlQuery: String): AnimeSkipGraphqlResponse? {
        val body = json.encodeToString(
            kotlinx.serialization.json.JsonObject.serializer(),
            kotlinx.serialization.json.buildJsonObject {
                put("query", kotlinx.serialization.json.JsonPrimitive(graphqlQuery))
            }
        )
        val headers = mapOf(
            "X-Client-ID" to clientId,
            "Content-Type" to "application/json",
        )
        return request(ANIMESKIP_BASE + "graphql", method = "POST", headers = headers, body = body)
    }
}

internal fun introDbMovieSegmentsUrl(baseUrl: String, imdbId: String): String =
    "${baseUrl.trimEnd('/')}/segments?imdb_id=$imdbId&is_movie=true"
