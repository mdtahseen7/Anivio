package com.nuvio.app.features.discord

import com.nuvio.app.features.details.MetaVideo
import kotlin.math.abs

/** What is known about the moment, for picking the line on the Discord profile. */
data class DiscordLineFacts(
    /** Hour of the day where the person is, 0 to 23. */
    val hour: Int,
    val episodeNumber: Int? = null,
    val isMovie: Boolean = false,
    val isFirstEpisode: Boolean = false,
    val isLastEpisode: Boolean = false,
    val cameOutToday: Boolean = false,
    /** Marked as watched before this playback started. */
    val seenBefore: Boolean = false,
    /** This episode counted with the ones finished right before it. */
    val episodesInARow: Int = 1,
    /** People in the watch party for this episode, 0 without one. */
    val partySize: Int = 0,
    /** Free seats a friend can take from the profile's button, 0 without the button. */
    val openSeats: Int = 0,
)

/**
 * The small line under the episode, or null when there is nothing worth saying.
 *
 * Every line is a plain fact about right now. Add one only if it can be checked here.
 */
fun discordStatusLine(facts: DiscordLineFacts): String? = with(facts) {
    val isBinge = episodesInARow >= 3
    when {
        openSeats > 0 -> "watch party, $openSeats ${if (openSeats == 1) "seat" else "seats"} left"
        partySize > 1 -> "watch party, $partySize of us"
        isLastEpisode -> "last episode"
        cameOutToday -> "came out today"
        hour in 1..4 && isBinge -> "$hour am, ${ordinal(episodesInARow)} episode in a row"
        hour in 1..4 -> "still up at $hour am"
        episodesInARow >= 6 -> "${ordinal(episodesInARow)} in a row, don't ask"
        isBinge -> "${ordinal(episodesInARow)} episode in a row"
        seenBefore -> "seen this one before"
        (episodeNumber ?: 0) >= 500 -> "yeah, episode $episodeNumber"
        isFirstEpisode -> "just started this"
        isMovie && hour >= 18 -> "movie night"
        else -> null
    }
}

private fun ordinal(number: Int): String = number.toString() + when {
    number % 100 in 11..13 -> "th"
    number % 10 == 1 -> "st"
    number % 10 == 2 -> "nd"
    number % 10 == 3 -> "rd"
    else -> "th"
}

/** True only when the show is over and nothing in [videos] comes after this episode. */
internal fun isLastEpisode(status: String?, videos: List<MetaVideo>, season: Int?, episode: Int?): Boolean {
    if (episode == null || status?.trim()?.lowercase() !in endedStatuses) return false
    val regular = videos.filter { it.episode != null && it.season != 0 }
    val order = compareBy<MetaVideo>({ it.season ?: 1 }, { it.episode })
    val last = regular.maxWithOrNull(order) ?: return false
    return regular.size > 1 && (last.season ?: 1) == (season ?: 1) && last.episode == episode
}

private val endedStatuses = setOf("finished", "ended", "canceled", "cancelled")

/** Counts episodes finished one after the other. A long break starts the count again. */
internal class EpisodeRun {
    private val finished = mutableSetOf<String>()
    private var lastPlayedAtMs = 0L

    /** Call while [episodeKey] plays. Answers which episode of the run it is, starting at 1. */
    fun playing(episodeKey: String, isFinished: Boolean, nowMs: Long): Int {
        if (nowMs - lastPlayedAtMs > LONGEST_BREAK_MS) finished.clear()
        lastPlayedAtMs = nowMs
        val place = finished.count { it != episodeKey } + 1
        if (isFinished) finished += episodeKey
        return place
    }

    private companion object {
        const val LONGEST_BREAK_MS = 45 * 60 * 1_000L
    }
}

/** When the episode started and ends, as if it ran without a stop. Discord draws its bar from this. */
data class DiscordTimes(val startEpochMs: Long, val endEpochMs: Long?)

/** Without a length there is no bar, only the time watched so far. */
internal fun discordTimes(nowMs: Long, positionMs: Long, durationMs: Long, speed: Float): DiscordTimes? {
    if (durationMs <= 0L && positionMs <= 0L) return null
    // A watch party plays a touch faster or slower to stay in sync, which is not a new speed.
    val rate = if (speed <= 0f || abs(speed - 1f) < 0.1f) 1f else speed
    val position = positionMs.coerceAtLeast(0L)
    return DiscordTimes(
        startEpochMs = nowMs - (position / rate).toLong(),
        endEpochMs = if (durationMs > position) nowMs + ((durationMs - position) / rate).toLong() else null,
    )
}

/** The part of the profile that changes while an episode plays. */
data class DiscordMoment(
    val line: String? = null,
    /** Null while paused, so that no bar keeps running. */
    val times: DiscordTimes? = null,
    val inviteUrl: String? = null,
) {
    /** Whether Discord already shows this. A bar that is a moment off is not worth another request. */
    fun looksLike(other: DiscordMoment): Boolean =
        line == other.line && inviteUrl == other.inviteUrl &&
            isNear(times?.startEpochMs, other.times?.startEpochMs) &&
            isNear(times?.endEpochMs, other.times?.endEpochMs)

    private fun isNear(one: Long?, two: Long?): Boolean =
        if (one == null || two == null) one == two else abs(one - two) < 3_000L
}
