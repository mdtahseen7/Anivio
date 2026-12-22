package com.nuvio.app.features.player.skip

import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.isReleasedBy
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlin.math.ceil

object PlayerNextEpisodeRules {

    fun resolveNextEpisode(
        videos: List<MetaVideo>,
        currentSeason: Int?,
        currentEpisode: Int?,
        skipFillerEpisodes: Boolean = false,
        confirmedFillerIds: Set<String> = emptySet(),
    ): MetaVideo? = episodesAfter(videos, currentSeason, currentEpisode).firstOrNull { episode ->
        !skipFillerEpisodes || !(episode.isFiller || episode.id in confirmedFillerIds) ||
            !episode.isReleasedBy(CurrentDateProvider.todayIsoDate())
    }

    internal fun episodesAfter(
        videos: List<MetaVideo>,
        currentSeason: Int?,
        currentEpisode: Int?,
    ): List<MetaVideo> {
        if (currentSeason == null || currentEpisode == null) return emptyList()
        val sortedEpisodes = videos
            .filter { it.season != null && it.episode != null }
            .sortedWith(
                compareBy<MetaVideo> { it.season ?: Int.MAX_VALUE }
                    .thenBy { it.episode ?: Int.MAX_VALUE }
            )

        val currentIndex = sortedEpisodes.indexOfFirst {
            it.season == currentSeason && it.episode == currentEpisode
        }
        if (currentIndex < 0) return emptyList()
        return sortedEpisodes.subList(currentIndex + 1, sortedEpisodes.size)
    }

    /**
     * Whether the next-episode card may show at [positionMs]. It is the same as
     * `positionMs >= nextEpisodeTriggerPositionMs(...)`, and false when the trigger is "only at the end",
     * because the player's ended event shows the card then.
     */
    fun shouldShowNextEpisodeCard(
        positionMs: Long,
        durationMs: Long,
        skipIntervals: List<SkipInterval>,
        thresholdMode: NextEpisodeThresholdMode,
        thresholdPercent: Float,
        thresholdMinutesBeforeEnd: Float,
    ): Boolean {
        val triggerMs = nextEpisodeTriggerPositionMs(
            durationMs = durationMs,
            skipIntervals = skipIntervals,
            thresholdMode = thresholdMode,
            thresholdPercent = thresholdPercent,
            thresholdMinutesBeforeEnd = thresholdMinutesBeforeEnd,
        ) ?: return false
        return positionMs >= triggerMs
    }

    /**
     * The playback position from which the next-episode card may show, or null when it should only show
     * once the episode has actually ended.
     *
     * - No usable duration: null (the ended event still shows the card).
     * - No outro marker: the user's threshold from settings.
     * - An outro that runs to the end of the file (within [POST_CREDITS_GAP_MS]): the start of the
     *   earliest outro, so the card can offer to skip the credits.
     * - A marked post-credits scene after the outro: the end of that scene, and never before the user's
     *   threshold.
     * - Unmarked content after the outro (a post-credits scene or preview longer than
     *   [POST_CREDITS_GAP_MS]): the user's threshold, but only once the outro is over. If the threshold
     *   falls inside the outro, the card waits for the end of the episode instead, so it never covers
     *   that scene.
     *
     * Outro markers that start at or after the end of the file, or whose start is not a real number, are
     * ignored. Ends past the file, or not real numbers (an open-ended marker), count as the end of the file.
     */
    fun nextEpisodeTriggerPositionMs(
        durationMs: Long,
        skipIntervals: List<SkipInterval>,
        thresholdMode: NextEpisodeThresholdMode,
        thresholdPercent: Float,
        thresholdMinutesBeforeEnd: Float,
    ): Long? {
        if (durationMs <= 0L) return null
        val userTriggerMs = userThresholdPositionMs(
            durationMs = durationMs,
            thresholdMode = thresholdMode,
            thresholdPercent = thresholdPercent,
            thresholdMinutesBeforeEnd = thresholdMinutesBeforeEnd,
        )

        val outros = skipIntervals
            .filter { it.type.trim().lowercase() in OUTRO_SEGMENT_TYPES }
            .mapNotNull { it.toClampedMs(durationMs) }
        if (outros.isEmpty()) return userTriggerMs

        val latestOutroEndMs = outros.maxOf { it.endMs }
        val earliestOutroStartMs = outros.minOf { it.startMs }

        val markedScene = skipIntervals
            .filter { it.type.trim().lowercase() in POST_CREDITS_SEGMENT_TYPES }
            .mapNotNull { it.toClampedMs(durationMs) }
            .filter { it.startMs >= latestOutroEndMs - POST_CREDITS_GAP_MS }
            .minByOrNull { it.startMs }
        if (markedScene != null) {
            return maxOf(markedScene.endMs, userTriggerMs).takeIf { it < durationMs }
        }

        val contentAfterOutroMs = durationMs - latestOutroEndMs
        if (contentAfterOutroMs <= POST_CREDITS_GAP_MS) {
            return earliestOutroStartMs
        }
        return userTriggerMs.takeIf { it >= latestOutroEndMs }
    }

    private class SegmentMs(val startMs: Long, val endMs: Long)

    private fun SkipInterval.toClampedMs(durationMs: Long): SegmentMs? {
        if (!startTime.isFinite() || startTime < 0.0) return null
        val startMs = (startTime * 1_000.0).toLong()
        if (startMs >= durationMs) return null
        val endMs = if (endTime.isFinite()) {
            (endTime * 1_000.0).toLong().coerceAtMost(durationMs)
        } else {
            durationMs
        }
        if (endMs <= startMs) return null
        return SegmentMs(startMs, endMs)
    }

    private fun userThresholdPositionMs(
        durationMs: Long,
        thresholdMode: NextEpisodeThresholdMode,
        thresholdPercent: Float,
        thresholdMinutesBeforeEnd: Float,
    ): Long = when (thresholdMode) {
        NextEpisodeThresholdMode.PERCENTAGE -> {
            val clampedPercent = thresholdPercent.coerceIn(97f, 100f)
            ceil(durationMs * (clampedPercent / 100.0)).toLong()
        }
        NextEpisodeThresholdMode.MINUTES_BEFORE_END -> {
            val clampedMinutes = thresholdMinutesBeforeEnd.coerceIn(0f, 3.5f)
            (durationMs - (clampedMinutes * 60_000f).toLong()).coerceAtLeast(0L)
        }
    }

    fun hasEpisodeAired(raw: String?): Boolean {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return true
        val dateStr = when {
            value.length >= 10 -> value.substring(0, 10)
            else -> return true
        }
        // Parse YYYY-MM-DD
        val parts = dateStr.split("-")
        if (parts.size != 3) return true
        val year = parts[0].toIntOrNull() ?: return true
        val month = parts[1].toIntOrNull() ?: return true
        val day = parts[2].toIntOrNull() ?: return true

        val today = currentDateComponents()
        return compareDate(year, month, day, today.year, today.month, today.day) <= 0
    }

    private fun compareDate(
        y1: Int, m1: Int, d1: Int,
        y2: Int, m2: Int, d2: Int,
    ): Int {
        if (y1 != y2) return y1.compareTo(y2)
        if (m1 != m2) return m1.compareTo(m2)
        return d1.compareTo(d2)
    }

    val OUTRO_SEGMENT_TYPES = setOf("outro", "ed", "mixed-ed")

    /** Marked scenes after the credits (epilogue or "C-part"). The card waits until they end. */
    val POST_CREDITS_SEGMENT_TYPES = setOf("post-credits", "postcredits", "epilogue")

    /** Content after the outro longer than this counts as a scene worth watching, not leftover credits. */
    const val POST_CREDITS_GAP_MS = 5_000L
}

internal expect fun currentDateComponents(): DateComponents

data class DateComponents(val year: Int, val month: Int, val day: Int)
