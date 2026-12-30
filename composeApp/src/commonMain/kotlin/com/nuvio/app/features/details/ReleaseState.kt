package com.nuvio.app.features.details

import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.core.time.parseIsoCalendarDate

/** Whether an episode, or a whole title, can be watched yet. */
enum class ReleaseState {
    /** It has come out, or nothing we know says otherwise. */
    OUT,

    /**
     * It is shown as not out and nothing starts it by itself, but opening it is still allowed: the time
     * is close enough that a time zone or an early upload could make it real, or two sources disagree.
     */
    MAYBE_OUT,

    /** It has not come out, so it must not offer play links. */
    NOT_OUT,
}

/**
 * Why something counts as not out when its own date cannot say so.
 *
 * A missing date normally means "out", because finished shows often lack dates. A hold is set when the
 * show's record proves that reading wrong: the show has not started, or an earlier episode is still to air.
 */
data class ReleaseHold(
    /** From this moment it might be out. Null when no date is known. */
    val notBeforeEpochMs: Long? = null,
    /** What can be shown to the user: a date, `yyyy-MM`, or only a year. */
    val expected: String? = null,
    /** When the record behind this was read from its source. */
    val checkedAtEpochMs: Long,
)

/** Broadcast times are exact, but a service can put an episode up shortly before the broadcast. */
internal const val EXACT_TIME_MARGIN_MS = 3L * 60 * 60 * 1000

/** A plain date begins up to 14 hours before midnight UTC, depending on the time zone. */
internal const val DATE_ONLY_MARGIN_MS = 14L * 60 * 60 * 1000

/** After this, a "not out, no date" record is too old to hide something on its word alone. */
internal const val UNDATED_HOLD_TRUST_MS = 7L * 24 * 60 * 60 * 1000

/** The moment from which something with this release date might be out, or null if it has no date. */
internal fun mayBeOutFromEpochMs(raw: String?): Long? {
    val releaseEpochMs = parseEpisodeReleaseEpochMs(raw) ?: return null
    val isDateOnly = parseIsoCalendarDate(raw) != null
    return releaseEpochMs - if (isDateOnly) DATE_ONLY_MARGIN_MS else EXACT_TIME_MARGIN_MS
}

internal fun MetaVideo.releaseState(
    nowEpochMs: Long = EpisodeReleaseDatePlatform.nowEpochMs(),
): ReleaseState {
    // An add-on's own flag. It says nothing about air dates, so it never blocks opening the episode.
    if (!available) return ReleaseState.MAYBE_OUT

    // An exact broadcast instant beats any date parsing. It is the difference between "airs later
    // today" and "already out", which a date-only value cannot express.
    val releasedAt = airingAtEpochMs ?: parseEpisodeReleaseEpochMs(released)
    if (releasedAt != null && releasedAt <= nowEpochMs) return ReleaseState.OUT

    val dateOpensAt = airingAtEpochMs?.minus(EXACT_TIME_MARGIN_MS) ?: mayBeOutFromEpochMs(released)
    val hold = releaseHold
    return when {
        dateOpensAt == null && hold == null -> ReleaseState.OUT
        dateOpensAt != null && nowEpochMs >= dateOpensAt -> ReleaseState.MAYBE_OUT
        hold == null -> ReleaseState.NOT_OUT
        else -> hold.state(nowEpochMs, hasOtherDate = dateOpensAt != null)
    }
}

/** The title as a whole: a film, or a show whose episodes are not listed yet. */
internal fun MetaDetails.releaseState(
    nowEpochMs: Long = EpisodeReleaseDatePlatform.nowEpochMs(),
): ReleaseState = releaseHold?.state(nowEpochMs, hasOtherDate = false) ?: ReleaseState.OUT

private fun ReleaseHold.state(nowEpochMs: Long, hasOtherDate: Boolean): ReleaseState {
    val mayBeOut = if (notBeforeEpochMs != null) {
        nowEpochMs >= notBeforeEpochMs
    } else {
        !hasOtherDate && nowEpochMs - checkedAtEpochMs > UNDATED_HOLD_TRUST_MS
    }
    return if (mayBeOut) ReleaseState.MAYBE_OUT else ReleaseState.NOT_OUT
}

/** Something that must not offer play links, with whatever is known about when it comes out. */
data class NotOutYet(val expected: String?)

/**
 * What stands in the way of searching for links to this episode or title, or null when it may be opened.
 *
 * [season] and [episode] are null for a film. An episode the list does not contain is left alone: it may
 * be real and the list incomplete, unless the show itself has not started.
 */
internal fun MetaDetails.notOutYet(
    videoId: String?,
    season: Int?,
    episode: Int?,
    nowEpochMs: Long = EpisodeReleaseDatePlatform.nowEpochMs(),
): NotOutYet? {
    val video = videos.firstOrNull { it.season == season && it.episode == episode && episode != null }
        ?: videos.firstOrNull { it.id == videoId }
    return when {
        video != null -> video.takeIf { it.releaseState(nowEpochMs) == ReleaseState.NOT_OUT }
            ?.let { NotOutYet(it.expectedRelease) }
        releaseState(nowEpochMs) == ReleaseState.NOT_OUT -> NotOutYet(releaseHold?.expected)
        else -> null
    }
}

/** The date to show for an episode that is not out, if one is known. */
internal val MetaVideo.expectedRelease: String?
    get() = released?.takeIf { it.isNotBlank() } ?: releaseHold?.expected

/**
 * [MetaVideo.available] for the rules that only compare dates (Continue Watching, Up Next, watched
 * state). They read a missing date as "out", so an episode held without a date has to say it is not.
 */
internal val MetaVideo.isAvailableByDate: Boolean
    get() = available && (releaseHold == null || !released.isNullOrBlank())

/**
 * True when what is held back rests on a record that events may have overtaken, so the title should be
 * loaded again instead of served from memory.
 */
internal fun MetaDetails.hasOutdatedReleaseHold(
    nowEpochMs: Long = EpisodeReleaseDatePlatform.nowEpochMs(),
): Boolean = (sequenceOf(releaseHold) + videos.asSequence().map { it.releaseHold })
    .filterNotNull()
    .any { hold ->
        nowEpochMs - hold.checkedAtEpochMs > RELEASE_RECORD_FRESH_MS ||
            hold.notBeforeEpochMs?.let { it in (hold.checkedAtEpochMs + 1)..nowEpochMs } == true
    }

private const val RELEASE_RECORD_FRESH_MS = 24L * 60 * 60 * 1000
