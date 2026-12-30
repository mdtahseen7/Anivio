package com.nuvio.app.features.profile

import com.nuvio.app.core.anilist.AniListUserStatistics
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watched.isEpisode

/**
 * A watch event reduced to just what the stats engine needs. Decoupling from [WatchedItem] keeps
 * [ProfileStatsEngine] a pure function that's trivial to unit test.
 */
data class WatchEvent(
    val epochMs: Long,
    val isEpisode: Boolean,
    val isMovie: Boolean,
    val seriesId: String,
    val seriesName: String,
    val runtimeMinutes: Int?,
    /** Stable watched-item identity. Used to ignore duplicated history rows from sync providers. */
    val eventId: String = "",
)

/**
 * AniList-sourced enrichment the local history can't provide (accurate watch time, completed-series
 * count). All optional — the engine degrades gracefully to local-only.
 */
data class ProfileAniListInput(
    val minutesWatched: Long? = null,
    val episodesWatched: Int? = null,
    val completedSeries: Int? = null,
) {
    companion object {
        fun from(stats: AniListUserStatistics?): ProfileAniListInput {
            val anime = stats?.anime ?: return ProfileAniListInput()
            val completed = anime.statuses
                .firstOrNull { it.status.equals("COMPLETED", ignoreCase = true) }
                ?.count ?: 0
            return ProfileAniListInput(
                minutesWatched = anime.minutesWatched.takeIf { it > 0 },
                episodesWatched = anime.episodesWatched.takeIf { it > 0 },
                completedSeries = completed.takeIf { it > 0 },
            )
        }
    }
}

/**
 * The pure stats engine. Given raw watch events (and optional AniList enrichment and "now"), it
 * computes streaks, totals, heatmap and histograms. No platform/date dependencies beyond
 * [ProfileStatsCalendar]; everything else is deterministic.
 */
object ProfileStatsEngine {

    const val HEATMAP_DAYS = 112 // 16 weeks

    /** Fallback runtime (minutes) for a watched episode when no real runtime is known. */
    private const val DEFAULT_EPISODE_MINUTES = 24

    /** Fallback runtime (minutes) for a watched movie when no real runtime is known. */
    private const val DEFAULT_MOVIE_MINUTES = 110

    fun eventsFrom(items: List<WatchedItem>): List<WatchEvent> =
        items.map { item ->
            val movie = item.type.equals("movie", ignoreCase = true) ||
                item.type.equals("film", ignoreCase = true)
            WatchEvent(
                epochMs = item.markedAtEpochMs,
                isEpisode = item.isEpisode,
                isMovie = movie,
                seriesId = item.id,
                seriesName = item.name,
                runtimeMinutes = null,
                eventId = "${item.type}:${item.id}:${item.season ?: "-"}:${item.episode ?: "-"}",
            )
        }

    fun compute(
        events: List<WatchEvent>,
        aniList: ProfileAniListInput = ProfileAniListInput(),
        nowEpochMs: Long,
        /** Completion keys from the active history source, independent of AniList enrichment. */
        completedSeriesKeys: Set<String> = emptySet(),
    ): ProfileStats {
        if (events.isEmpty() && aniList.minutesWatched == null && completedSeriesKeys.isEmpty()) {
            return ProfileStats.EMPTY
        }

        val decorated = events
            .filter { it.epochMs > 0 }
            .distinctBy(::eventIdentity)
            .map { it to ProfileStatsCalendar.fieldsOf(it.epochMs) }
            .sortedBy { it.first.epochMs }

        val todayEpochDay = ProfileStatsCalendar.todayEpochDay(nowEpochMs)

        // ---- Day aggregation ----
        val perDayCount = sortedMapCounts(decorated.map { it.second.epochDay })
        val activeDays = perDayCount.size

        // ---- Streak ----
        val streak = computeStreak(perDayCount.keys.toList(), todayEpochDay)

        // ---- Heatmap (last HEATMAP_DAYS) ----
        val heatmap = buildHeatmap(perDayCount, todayEpochDay)

        // ---- Histograms ----
        val hourHistogram = IntArray(24)
        val weekdayHistogram = IntArray(7)
        decorated.forEach { (event, f) ->
            if (!event.isEpisode && !event.isMovie) return@forEach
            hourHistogram[f.hour]++
            weekdayHistogram[f.weekday]++
        }

        // ---- Totals ----
        val episodeEvents = decorated.filter { it.first.isEpisode }
        val movieEvents = decorated.filter { it.first.isMovie }
        val localEpisodes = episodeEvents.size
        val localMovies = movieEvents.size

        val episodesWatched = aniList.episodesWatched?.coerceAtLeast(localEpisodes) ?: localEpisodes
        val seriesGroups = episodeEvents.groupBy { it.first.seriesId }
        val seriesTouched = seriesGroups.size
        val longestSeries = seriesGroups.maxByOrNull { it.value.size }
        val longestSeriesEpisodes = longestSeries?.value?.size ?: 0
        val seriesCompleted = maxOf(aniList.completedSeries ?: 0, completedSeriesKeys.size)

        val localMinutes = decorated.sumOf { (event, _) ->
            if (!event.isEpisode && !event.isMovie) return@sumOf 0L
            val fallback = if (event.isMovie) {
                DEFAULT_MOVIE_MINUTES
            } else {
                DEFAULT_EPISODE_MINUTES
            }
            (event.runtimeMinutes ?: fallback).coerceAtLeast(0).toLong()
        }
        val minutesWatched = aniList.minutesWatched ?: localMinutes

        val completionRate = if (seriesTouched > 0) {
            (seriesCompleted.toFloat() / seriesTouched.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

        val totals = ProfileTotals(
            episodesWatched = episodesWatched,
            seriesTouched = seriesTouched,
            seriesCompleted = seriesCompleted,
            moviesWatched = localMovies,
            minutesWatched = minutesWatched,
            activeDays = activeDays,
            completionRate = completionRate,
            longestSeriesEpisodes = longestSeriesEpisodes,
            longestSeriesName = longestSeries?.value?.firstOrNull()?.first?.seriesName,
            episodesPerActiveDay = if (activeDays > 0) localEpisodes.toFloat() / activeDays else 0f,
            firstWatchEpochMs = decorated.firstOrNull()?.first?.epochMs,
        )

        return ProfileStats(
            streak = streak,
            totals = totals,
            heatmap = heatmap,
            hourHistogram = hourHistogram.toList(),
            weekdayHistogram = weekdayHistogram.toList(),
        )
    }

    /**
     * Walk distinct local activity days newest→oldest. A streak is strictly consecutive calendar
     * days and can end today or yesterday, so midnight and duplicate history entries cannot
     * inflate it.
     */
    private fun computeStreak(activeDaysAsc: List<Long>, todayEpochDay: Long): ProfileStreak {
        if (activeDaysAsc.isEmpty()) return ProfileStreak()
        val days = activeDaysAsc.toSortedSet().toList()
        val lastActive = days.last()
        val watchedToday = lastActive == todayEpochDay

        // Longest strict run across all history.
        var longest = 1
        var run = 1
        for (i in 1 until days.size) {
            val gap = days[i] - days[i - 1]
            run = if (gap == 1L) run + 1 else 1
            if (run > longest) longest = run
        }

        // Current streak: only valid if the last active day is today or yesterday.
        val daysSinceLast = todayEpochDay - lastActive
        val current: Int
        if (daysSinceLast > 1L) {
            current = 0
        } else {
            var c = 1
            for (i in days.size - 1 downTo 1) {
                val gap = days[i] - days[i - 1]
                if (gap == 1L) c++ else break
            }
            current = c
        }

        return ProfileStreak(
            currentDays = current,
            longestDays = maxOf(longest, current),
            freezeActive = false,
            lastActiveEpochDay = lastActive,
            watchedToday = watchedToday,
        )
    }

    private fun buildHeatmap(
        perDayCount: Map<Long, Int>,
        todayEpochDay: Long,
    ): List<HeatmapDay> {
        val start = todayEpochDay - (HEATMAP_DAYS - 1)
        val max = perDayCount.values.maxOrNull() ?: 0
        return (start..todayEpochDay).map { day ->
            val count = perDayCount[day] ?: 0
            HeatmapDay(epochDay = day, count = count, intensity = intensityBucket(count, max))
        }
    }

    private fun intensityBucket(count: Int, max: Int): Int {
        if (count <= 0) return 0
        if (max <= 1) return if (count > 0) 4 else 0
        val ratio = count.toFloat() / max.toFloat()
        return when {
            ratio <= 0.25f -> 1
            ratio <= 0.5f -> 2
            ratio <= 0.75f -> 3
            else -> 4
        }
    }

    private fun sortedMapCounts(days: List<Long>): Map<Long, Int> {
        val map = HashMap<Long, Int>()
        days.forEach { map[it] = (map[it] ?: 0) + 1 }
        return map.toSortedMap()
    }

    private fun eventIdentity(event: WatchEvent): String = event.eventId.ifBlank {
        "${event.seriesId}:${event.isEpisode}:${event.isMovie}:${event.epochMs}"
    }
}
