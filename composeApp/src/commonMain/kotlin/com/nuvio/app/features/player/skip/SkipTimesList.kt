package com.nuvio.app.features.player.skip

import co.touchlab.kermit.Logger
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * One time from Anivio's skip times list, in seconds. It was submitted for a video of [videoLength].
 *
 * [isFix] marks a time written by hand in the repository's `data/skip-times/overrides.json`, which beats
 * every other source. A fix with a [videoLength] of 0 fits any video, and one with an [end] of 0 says
 * that the episode has no such segment.
 */
data class SavedSkipTime(
    val type: String,
    val start: Double,
    val end: Double,
    val videoLength: Double,
    val isFix: Boolean = false,
)

/**
 * Anivio's own skip times, kept on the device so the skip buttons work without a connection.
 *
 * The list is the `skip-times` branch of Anivio's repository, rebuilt by the Skip times sync workflow
 * from AniSkip's public dataset plus Anivio's fixes. It is downloaded at most once a day. It has one
 * line of JSON per anime, so a lookup finds its line and parses only that.
 */
object SkipTimesList {
    private const val SOURCE_URL =
        "https://raw.githubusercontent.com/mdtahseen7/Anivio/skip-times/skip-times.jsonl"
    private const val REFRESH_AFTER_MS = 24L * 60 * 60 * 1000
    private const val RETRY_AFTER_FAILURE_MS = 30L * 60 * 1000

    /** How long the first-ever lookup waits for the list; the download carries on after that. */
    private const val FIRST_DOWNLOAD_WAIT_MS = 4_000L

    private val log = Logger.withTag("SkipTimesList")

    /** Downloads outlive the screen that started them, so the next episode finds the list ready. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private var fetchedAtMs: Long? = null
    private var lastFailureAtMs = 0L
    private var download: Deferred<Unit>? = null

    /** The saved times for [episode] of [videoId] (`anilist:21:1:5`, `mal:` or `kitsu:`), or none. */
    suspend fun find(videoId: String, episode: Int): List<SavedSkipTime> = try {
        withContext(Dispatchers.Default) {
            if (skipTimesKey(videoId) == null) return@withContext emptyList()
            val running = refreshIfStale()
            val saved = SkipTimesStorage.load() ?: run {
                withTimeoutOrNull(FIRST_DOWNLOAD_WAIT_MS) { running?.await() }
                SkipTimesStorage.load()
            }
            saved?.let { findSavedSkipTimes(it, videoId, episode) }.orEmpty()
        }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        log.w(error) { "Skip times lookup failed" }
        emptyList()
    }

    /** Starts a download when the saved list is missing or a day old, and returns the one running. */
    suspend fun refreshIfStale(): Deferred<Unit>? = mutex.withLock {
        download?.takeIf { it.isActive }?.let { return it }
        val now = nowMs()
        val savedAt = fetchedAtMs ?: withContext(Dispatchers.Default) {
            runCatching { SkipTimesStorage.load()?.substringBefore('\n')?.toLongOrNull() }.getOrNull() ?: 0L
        }.also { fetchedAtMs = it }
        // A saved time in the future means the clock was changed; don't wait for it to come round.
        if (now - savedAt in 0..REFRESH_AFTER_MS) return null
        if (now - lastFailureAtMs in 0..RETRY_AFTER_FAILURE_MS) return null
        scope.async { fetch() }.also { download = it }
    }

    private suspend fun fetch() {
        val fetched = try {
            val payload = httpGetTextWithHeaders(
                url = SOURCE_URL,
                headers = mapOf("User-Agent" to "Anivio", "Accept" to "text/plain"),
            )
            if (isSkipTimesList(payload)) {
                val now = nowMs()
                SkipTimesStorage.save("$now\n$payload")
                now
            } else {
                log.w { "The skip times list looks wrong; keeping the saved one" }
                null
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            log.w(error) { "Skip times list download failed" }
            null
        }
        mutex.withLock {
            if (fetched != null) fetchedAtMs = fetched else lastFailureAtMs = nowMs()
        }
    }

    private fun nowMs(): Long = EpisodeReleaseDatePlatform.nowEpochMs()
}

private const val MIN_LIST_CHARS = 200_000

/** Whether [payload] is a whole list this version can read, not an error page or a cut-off download. */
internal fun isSkipTimesList(payload: String, minChars: Int = MIN_LIST_CHARS): Boolean =
    payload.length >= minChars &&
        payload.startsWith("{\"format\":\"anivio-skip-times\",\"version\":1,") &&
        payload.endsWith("}\n")

/** How a line of the list names [videoId]'s anime, or null when the list isn't keyed by that kind of id. */
private fun skipTimesKey(videoId: String): String? {
    val (source, id) = videoId.split(':').takeIf { it.size >= 2 } ?: return null
    if (source !in setOf("mal", "anilist", "kitsu") || id.toIntOrNull() == null) return null
    return "\"$source\":$id,"
}

/** The times for [episode] of [videoId] in the text of the list. */
internal fun findSavedSkipTimes(list: String, videoId: String, episode: Int): List<SavedSkipTime> {
    val at = list.indexOf(skipTimesKey(videoId) ?: return emptyList())
    if (at < 0) return emptyList()
    val lineStart = list.lastIndexOf('\n', at) + 1
    val lineEnd = list.indexOf('\n', at).let { if (it < 0) list.length else it }
    val episodes = Json.parseToJsonElement(list.substring(lineStart, lineEnd)).jsonObject["episodes"]
    return episodes?.jsonObject?.get(episode.toString())?.jsonArray.orEmpty().mapNotNull { entry ->
        val values = (entry as? JsonArray)?.takeIf { it.size >= 4 } ?: return@mapNotNull null
        fun seconds(index: Int): Double? = values[index].jsonPrimitive.doubleOrNull
        SavedSkipTime(
            type = values[0].jsonPrimitive.content,
            start = seconds(1) ?: return@mapNotNull null,
            end = seconds(2) ?: return@mapNotNull null,
            videoLength = seconds(3) ?: return@mapNotNull null,
            isFix = values.size > 4 && seconds(4) == 1.0,
        )
    }
}

/** Videos whose lengths differ by no more than this are the same cut. */
private const val SAME_LENGTH_SEC = 2.0

/** Up to here a longer video usually has a logo in front, so everything in it starts later. */
private const val LOGO_IN_FRONT_SEC = 14.0

/** Above [LOGO_IN_FRONT_SEC] the extra is usually a break halfway. Past this, it is another cut. */
private const val MAX_LENGTH_DIFFERENCE_SEC = 22.0
private const val MIN_SEGMENT_SEC = 5.0

/**
 * This time moved to fit a video of [videoSeconds], or null when it can't be trusted for it.
 *
 * The limits come from comparing submissions for the same episode in AniSkip's data (December 2026):
 * endings keep their distance from the end of the video, while openings move with a small difference in
 * length and stay put with a larger one.
 */
internal fun SavedSkipTime.fittedTo(videoSeconds: Double): SavedSkipTime? {
    if (videoLength <= 0.0) return this
    val difference = videoSeconds - videoLength
    val shift = when {
        abs(difference) <= SAME_LENGTH_SEC -> 0.0
        abs(difference) > MAX_LENGTH_DIFFERENCE_SEC -> return null
        segmentCategory(type) == "ending" || abs(difference) < LOGO_IN_FRONT_SEC -> difference
        else -> 0.0
    }
    val fitted = copy(
        start = (start + shift).coerceAtLeast(0.0),
        end = (end + shift).coerceAtMost(videoSeconds),
        videoLength = videoSeconds,
    )
    return fitted.takeIf { it.end - it.start >= MIN_SEGMENT_SEC }
}

/**
 * The segments to use for a video of [videoSeconds] (null when it isn't known yet, or never will be):
 * for each of opening, ending and recap, Anivio's own fix first, then what the online services said
 * ([online]), then the saved time from the video closest in length.
 */
internal fun mergeSkipTimes(
    online: List<SkipInterval>,
    saved: List<SavedSkipTime>,
    videoSeconds: Double?,
): List<SkipInterval> {
    if (saved.isEmpty()) return online
    val (fixes, submitted) = saved.partition { it.isFix }
    val noSegment = fixes.filter { it.end <= 0.0 }.mapNotNull { segmentCategory(it.type) }.toSet()

    fun List<SavedSkipTime>.bestPerCategory(): Map<String, SkipInterval> =
        groupBy { segmentCategory(it.type) }.mapNotNull { (category, times) ->
            if (category == null) return@mapNotNull null
            val best = if (videoSeconds == null) {
                times.first()
            } else {
                times.minBy { if (it.videoLength <= 0.0) 0.0 else abs(it.videoLength - videoSeconds) }
                    .fittedTo(videoSeconds)
            } ?: return@mapNotNull null
            category to SkipInterval(best.start, best.end, best.type, provider = "anivio")
        }.toMap()

    val fixed = fixes.filter { it.end > 0.0 }.bestPerCategory()
    val onlineKept = online.filter { interval ->
        val category = segmentCategory(interval.type)
        category !in fixed && category !in noSegment
    }
    val covered = fixed.keys + noSegment + onlineKept.mapNotNull { segmentCategory(it.type) }
    return fixed.values + onlineKept + submitted.bestPerCategory().filterKeys { it !in covered }.values
}
