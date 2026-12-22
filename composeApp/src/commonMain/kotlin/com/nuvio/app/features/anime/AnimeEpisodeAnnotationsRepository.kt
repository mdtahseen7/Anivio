package com.nuvio.app.features.anime

import com.nuvio.app.core.network.createPlatformHttpEngine
import com.nuvio.app.core.network.retryAfterDelayMillis
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.anilist.AniListCacheStorage
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal object AnimeEpisodeAnnotationsRepository {
    private const val CACHE_KEY = "anime_episode_annotation_cache_v1"
    // Public metadata can be shared by all local profiles.
    private const val PUBLIC_CACHE_SLOT = 0
    private const val HOUR_MS = 3_600_000L
    private const val STALE_AGE_MS = 30 * 24 * HOUR_MS
    private const val MAX_ENTRIES = 192
    private const val REQUEST_TIMEOUT_MS = 3_500L
    private const val RETRY_MS = 5 * 60_000L
    private const val SERVICE_SPACING_MS = 500L

    private val json = Json { ignoreUnknownKeys = true }
    private val client by lazy {
        HttpClient(createPlatformHttpEngine()) {
            install(HttpTimeout) {
                requestTimeoutMillis = REQUEST_TIMEOUT_MS
                connectTimeoutMillis = REQUEST_TIMEOUT_MS
            }
        }
    }
    private val diskMutex = Mutex()
    private var entries: LinkedHashMap<String, CachedAnnotations>? = null
    private val jikan = AnnotationEndpoint("https://api.jikan.moe/v4")
    private val tenrai = AnnotationEndpoint("https://api.tenrai.org/v1")
    private val aniDub = AnnotationEndpoint("https://api.anidub.moe/v1")
    private val fillerMutex = Mutex()
    private val dubMutex = Mutex()

    suspend fun load(ids: AnimeEpisodeIds?, episodeNumbers: List<Int>, allowNetwork: Boolean): AnimeEpisodeAnnotations =
        coroutineScope {
            if (episodeNumbers.isEmpty() || ids == null) return@coroutineScope AnimeEpisodeAnnotations()
            val filler = async { fillerEpisodes(ids.malId, episodeNumbers, allowNetwork) }
            val dub = ids.aniListId?.takeIf { it > 0 }?.let { id ->
                async {
                    dubMutex.withLock {
                        cached("dub:$id", allowNetwork) {
                            aniDub.read("/anime/$id?language=en") { body ->
                                val response = json.decodeFromString<AniDubResponse>(body)
                                check(response.aniListId == id)
                                val count = response.englishDubCount()
                                val hours = if (response.hasFinishedEnglishDub(count)) 7 * 24 else 12
                                FetchedAnnotations(listOfNotNull(count), hours * HOUR_MS)
                            }
                        }?.firstOrNull()
                    }
                }
            }
            AnimeEpisodeAnnotations(filler.await(), dub?.await())
        }

    suspend fun fillerEpisodes(malId: Int?, episodeNumbers: List<Int>, allowNetwork: Boolean): Set<Int> {
        if (malId == null || malId <= 0) return emptySet()
        val result = mutableSetOf<Int>()
        val pages = episodeNumbers.asSequence().filter { it > 0 }.map(::fillerPageForEpisode).distinct()
        for (page in pages) {
            val marks = fillerMutex.withLock {
                cached("filler:$malId:$page", allowNetwork) {
                    val path = "/anime/$malId/episodes?page=$page"
                    val decode: (String) -> FetchedAnnotations = { body ->
                        val result = json.decodeFromString<JikanEpisodePage>(body)
                        val hours = when {
                            result.data.isEmpty() -> 1
                            result.data.size >= JIKAN_EPISODES_PER_PAGE -> 7 * 24
                            else -> 12
                        }
                        FetchedAnnotations(result.fillerEpisodes(), hours * HOUR_MS)
                    }
                    jikan.read(path, decode) ?: tenrai.read(path, decode)
                }
            }
            if (marks != null) result.addAll(marks)
        }
        return result
    }

    private suspend fun cached(
        key: String,
        allowNetwork: Boolean,
        fetch: suspend () -> FetchedAnnotations?,
    ): List<Int>? {
        val now = EpisodeReleaseDatePlatform.nowEpochMs()
        val stored = withContext(Dispatchers.Default) {
            diskMutex.withLock {
                val cache = entries ?: LinkedHashMap(
                    runCatching {
                        AniListCacheStorage.loadPayload(CACHE_KEY, PUBLIC_CACHE_SLOT)?.let {
                            json.decodeFromString<Map<String, CachedAnnotations>>(it)
                        }
                    }.getOrNull().orEmpty(),
                ).also { entries = it }
                cache[key]?.takeIf { now - it.storedAtMs in 0L until STALE_AGE_MS }
            }
        }
        if (!allowNetwork || (stored != null && now - stored.storedAtMs < stored.freshForMs)) return stored?.values
        val fetched = fetch() ?: return stored?.values
        withContext(Dispatchers.Default) {
            diskMutex.withLock {
                val cache = checkNotNull(entries)
                cache.remove(key)
                cache[key] = CachedAnnotations(fetched.values, EpisodeReleaseDatePlatform.nowEpochMs(), fetched.freshForMs)
                while (cache.size > MAX_ENTRIES) cache.remove(cache.keys.first())
                runCatching { AniListCacheStorage.savePayload(CACHE_KEY, json.encodeToString(cache), PUBLIC_CACHE_SLOT) }
            }
        }
        return fetched.values
    }

    /** Calls to each endpoint are serialized by its service lock. */
    private class AnnotationEndpoint(private val baseUrl: String) {
        private var nextRequestAt = 0L
        private var blockedUntil = 0L
        private val failedPaths = linkedMapOf<String, Long>()

        suspend fun read(path: String, decode: (String) -> FetchedAnnotations): FetchedAnnotations? {
            val now = EpisodeReleaseDatePlatform.nowEpochMs()
            if (now < blockedUntil || (failedPaths[path]?.let { now < it } == true)) return null
            delay((nextRequestAt - now).coerceAtLeast(0L))
            nextRequestAt = EpisodeReleaseDatePlatform.nowEpochMs() + SERVICE_SPACING_MS
            val response = try {
                client.get(baseUrl + path) { accept(ContentType.Application.Json) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val finishedAt = EpisodeReleaseDatePlatform.nowEpochMs()
            val status = response?.status?.value
            if (response == null || status == null || status >= 500) {
                blockedUntil = finishedAt + RETRY_MS
                return null
            }
            if (status == 429) {
                val retryAfter = response.headers[HttpHeaders.RetryAfter]
                blockedUntil = finishedAt + retryAfterDelayMillis(retryAfter, finishedAt, RETRY_MS)
                    .coerceIn(1_000L, STALE_AGE_MS)
                return null
            }
            if (status in 200..299) {
                try {
                    val body = response.bodyAsText()
                    if (body.length <= 1_048_576) return decode(body)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Retry later rather than persist a malformed response.
                }
            }
            failedPaths[path] = finishedAt + RETRY_MS
            if (failedPaths.size > MAX_ENTRIES) failedPaths.remove(failedPaths.keys.first())
            return null
        }
    }
}

@Serializable
private data class CachedAnnotations(val values: List<Int>, val storedAtMs: Long, val freshForMs: Long)

private data class FetchedAnnotations(val values: List<Int>, val freshForMs: Long)
