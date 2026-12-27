package com.nuvio.app.features.profile

/**
 * Fully-computed profile stats, ready to render. Produced by [ProfileStatsEngine] from local watch
 * history (and optionally enriched with AniList statistics). Everything here is derived — never the
 * source of truth — so it can be recomputed cheaply whenever watch history changes.
 */
data class ProfileStats(
    val streak: ProfileStreak,
    val totals: ProfileTotals,
    val heatmap: List<HeatmapDay>,
    val hourHistogram: List<Int>,      // size 24, episodes marked in each local hour
    val weekdayHistogram: List<Int>,   // size 7, Monday-first
    val recentDays: List<HeatmapDay> = heatmap,
) {
    companion object {
        val EMPTY = ProfileStats(
            streak = ProfileStreak(),
            totals = ProfileTotals(),
            heatmap = emptyList(),
            hourHistogram = List(24) { 0 },
            weekdayHistogram = List(7) { 0 },
        )
    }
}

data class ProfileStreak(
    val currentDays: Int = 0,
    val longestDays: Int = 0,
    /** True when the current streak survived a missed day via the grace/"freeze" rule. */
    val freezeActive: Boolean = false,
    /** Local epoch-day of the most recent watch, or null when there's no history. */
    val lastActiveEpochDay: Long? = null,
    /** True when the user has already watched something today. */
    val watchedToday: Boolean = false,
)

data class ProfileTotals(
    val episodesWatched: Int = 0,
    val seriesTouched: Int = 0,
    val seriesCompleted: Int = 0,
    val moviesWatched: Int = 0,
    val minutesWatched: Long = 0,
    val activeDays: Int = 0,
    val completionRate: Float = 0f,
    val longestSeriesEpisodes: Int = 0,
    val longestSeriesName: String? = null,
    /** Average episodes per active day. */
    val episodesPerActiveDay: Float = 0f,
    val firstWatchEpochMs: Long? = null,
)

/** One cell of the activity heatmap. */
data class HeatmapDay(
    val epochDay: Long,
    val count: Int,
    /** 0 = no activity, 1..4 intensity buckets for coloring. */
    val intensity: Int,
)
