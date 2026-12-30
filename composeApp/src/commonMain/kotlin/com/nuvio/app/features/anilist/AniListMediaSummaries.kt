package com.nuvio.app.features.anilist

import com.nuvio.app.core.anilist.ANILIST_MEDIA_SUMMARY_FIELDS
import com.nuvio.app.core.anilist.AniListBackgroundWork
import com.nuvio.app.core.anilist.AniListClient
import com.nuvio.app.core.anilist.AniListMediaDetail
import com.nuvio.app.core.anilist.AniListMediaSummaryDiskCache
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.player.ANILIST_CONTENT_WARNING_TAGS
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** AniList returns at most this many titles per request. */
internal const val ANILIST_SUMMARY_BATCH_SIZE = 50

/**
 * Reads short records for many titles with one request per [ANILIST_SUMMARY_BATCH_SIZE] of them.
 *
 * Whoever asks while a request is waiting or on its way joins the next one, so callers that ask one
 * title at a time share requests too. A read goes on when its caller leaves the screen: the request has
 * been paid for, and the same titles are usually asked for again a moment later.
 */
internal class AniListMediaBatchLoader(
    private val scope: CoroutineScope,
    private val nowMs: () -> Long,
    private val fetchAndStore: suspend (ids: List<Int>) -> Unit,
) {
    private val batchMutex = Mutex()
    private val lock = SynchronizedObject()
    private val wanted = LinkedHashSet<Int>()
    private val answeredAt = LinkedHashMap<Int, Long>()

    /** Returns once every one of [ids] has been read after this call began, or throws what stopped it. */
    suspend fun load(ids: Collection<Int>) {
        if (ids.isEmpty()) return
        val askedAt = nowMs()
        synchronized(lock) { wanted += ids }
        scope.async {
            while (true) {
                val isDone = batchMutex.withLock {
                    val batch = nextBatch(ids, askedAt) ?: return@withLock true
                    fetchAndStore(batch)
                    val now = nowMs()
                    synchronized(lock) {
                        batch.forEach { id ->
                            answeredAt.remove(id)
                            answeredAt[id] = now
                        }
                        while (answeredAt.size > MAX_ANSWERS) answeredAt.remove(answeredAt.keys.first())
                    }
                    false
                }
                if (isDone) break
            }
        }.await()
    }

    private fun nextBatch(ids: Collection<Int>, askedAt: Long): List<Int>? = synchronized(lock) {
        val missing = ids.filterNot { id -> (answeredAt[id] ?: -1L) >= askedAt }
        wanted.removeAll(ids.toSet() - missing.toSet())
        if (missing.isEmpty()) return@synchronized null
        (missing + wanted).distinct().take(ANILIST_SUMMARY_BATCH_SIZE).also { wanted.removeAll(it.toSet()) }
    }

    private companion object {
        const val MAX_ANSWERS = 1_000
    }
}

/** Fills [AniListMediaSummaryDiskCache]. */
internal object AniListMediaSummaries {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Separate, so a title the user is waiting for is never held back by a background batch.
    private val forUser = AniListMediaBatchLoader(scope, ::nowMs, ::fetchAndStore)
    private val inBackground =
        AniListMediaBatchLoader(CoroutineScope(scope.coroutineContext + AniListBackgroundWork), ::nowMs, ::fetchAndStore)

    suspend fun load(ids: Collection<Int>) {
        val loader = if (currentCoroutineContext()[AniListBackgroundWork] != null) inBackground else forUser
        loader.load(ids)
    }

    private suspend fun fetchAndStore(ids: List<Int>) {
        val data = AniListClient.query(
            query = SUMMARY_QUERY,
            variables = buildJsonObject { put("ids", JsonArray(ids.sorted().map { JsonPrimitive(it) })) },
            // The caller has already looked at the saved copies and wants newer ones.
            forceRefresh = true,
        )
        AniListMediaSummaryDiskCache.putAll(decodeMediaSummaries(data), nowMs())
    }

    private fun nowMs(): Long = EpisodeReleaseDatePlatform.nowEpochMs()

    private val SUMMARY_QUERY = """
        query Summaries(${'$'}ids: [Int]) {
            Page(page: 1, perPage: $ANILIST_SUMMARY_BATCH_SIZE) {
                media(id_in: ${'$'}ids) { $ANILIST_MEDIA_SUMMARY_FIELDS }
            }
        }
    """.trimIndent()
}

internal fun decodeMediaSummaries(data: JsonObject): List<AniListMediaDetail> {
    val media = (data["Page"] as? JsonObject)?.get("media") ?: error("AniList did not return the titles")
    return AniListClient.json.decodeFromJsonElement(ListSerializer(AniListMediaDetail.serializer()), media)
        // Titles carry dozens of tags, and only the content warnings are ever read from here.
        .map { detail -> detail.copy(tags = detail.tags?.filter { it.name.lowercase() in ANILIST_CONTENT_WARNING_TAGS }) }
}
