package com.nuvio.app.core.anilist

import com.nuvio.app.features.anilist.AniListCacheStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

private const val PUBLIC_CACHE_KEY = "anilist_public_queries_v1"
private const val MAX_PUBLIC_CACHE_ENTRIES = 48
private const val MAX_PUBLIC_CACHE_CHARS = 768 * 1024
internal const val PUBLIC_QUERY_MAX_AGE_MS = 7 * 24 * 60 * 60_000L

@Serializable
internal data class AniListCachedResponse(val data: JsonObject, val storedAtMs: Long) {
    fun within(nowMs: Long, maxAgeMs: Long): Boolean = nowMs - storedAtMs in 0L..maxAgeMs
}

/** Opt-in disk cache for public queries without private data or user-entered search terms. */
internal object AniListPublicQueryCache {
    private val mutex = Mutex()
    private var loaded: LinkedHashMap<String, AniListCachedResponse>? = null

    suspend fun read(key: String): AniListCachedResponse? = withContext(Dispatchers.Default) {
        mutex.withLock { entries()[key] }
    }

    suspend fun write(key: String, response: AniListCachedResponse) = withContext(Dispatchers.Default) {
        mutex.withLock {
            val entries = entries()
            val json = AniListClient.json
            if (key.length + response.data.toString().length > MAX_PUBLIC_CACHE_CHARS / 2) return@withLock
            entries.entries.removeAll { !it.value.within(response.storedAtMs, PUBLIC_QUERY_MAX_AGE_MS) }
            entries.remove(key)
            entries[key] = response
            while (entries.size > MAX_PUBLIC_CACHE_ENTRIES) entries.remove(entries.keys.first())
            var payload = json.encodeToString(entries.toMap())
            while (payload.length > MAX_PUBLIC_CACHE_CHARS) {
                entries.remove(entries.keys.first())
                payload = json.encodeToString(entries.toMap())
            }
            AniListCacheStorage.savePayload(PUBLIC_CACHE_KEY, payload, profileId = 0)
        }
    }

    private fun entries(): LinkedHashMap<String, AniListCachedResponse> {
        loaded?.let { return it }
        val cached = AniListCacheStorage.loadPayload(PUBLIC_CACHE_KEY, profileId = 0)?.let { payload ->
            runCatching { AniListClient.json.decodeFromString<Map<String, AniListCachedResponse>>(payload) }.getOrNull()
        }
        return LinkedHashMap(cached.orEmpty()).also { loaded = it }
    }
}
