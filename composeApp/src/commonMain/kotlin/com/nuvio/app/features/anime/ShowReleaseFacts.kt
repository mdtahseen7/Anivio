package com.nuvio.app.features.anime

import com.nuvio.app.core.anilist.AniListFuzzyDate
import com.nuvio.app.core.anilist.AniListMediaDetail
import com.nuvio.app.core.anilist.airingScheduleByEpisode
import com.nuvio.app.core.anivio.AnivioMedia
import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.core.time.parseIsoCalendarDate
import com.nuvio.app.features.details.DATE_ONLY_MARGIN_MS
import com.nuvio.app.features.details.EXACT_TIME_MARGIN_MS
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.ReleaseHold
import com.nuvio.app.features.details.mayBeOutFromEpochMs
import kotlin.time.Instant

enum class ShowReleasePhase {
    NOT_YET_RELEASED,
    RELEASING,
    FINISHED,

    /** On hiatus, cancelled, or a status we do not know: only dates and the schedule count. */
    OTHER,
    ;

    companion object {
        /** Reads AniList's and Anivio's names (`NOT_YET_RELEASED`) and MAL's (`not_yet_aired`). */
        fun of(status: String?): ShowReleasePhase =
            when (status?.trim()?.lowercase()?.replace(' ', '_')) {
                "not_yet_released", "not_yet_aired" -> NOT_YET_RELEASED
                "releasing", "currently_airing" -> RELEASING
                "finished", "finished_airing" -> FINISHED
                else -> OTHER
            }
    }
}

/** What a data source says about how far a show has come out. */
data class ShowReleaseFacts(
    val phase: ShowReleasePhase,
    /** Episodes in this entry, when the source knows. */
    val episodeCount: Int? = null,
    /** `yyyy-MM-dd`, or `yyyy-MM` or `yyyy` when that is all that has been announced. */
    val startDate: String? = null,
    /** Upcoming broadcasts by episode number, in epoch millis. */
    val airingAtByEpisode: Map<Int, Long> = emptyMap(),
    /** When these facts were read from the source, which is earlier than now for a cached record. */
    val checkedAtEpochMs: Long,
) {
    internal val firstUpcoming: Map.Entry<Int, Long>? get() = airingAtByEpisode.minByOrNull { it.key }
}

fun AniListMediaDetail.releaseFacts(checkedAtEpochMs: Long): ShowReleaseFacts = ShowReleaseFacts(
    phase = ShowReleasePhase.of(status),
    episodeCount = episodes?.takeIf { it > 0 },
    startDate = startDate?.toRoughIsoDate(),
    airingAtByEpisode = nextAiring(nextAiringEpisode?.episode, nextAiringEpisode?.airingAt) + airingScheduleByEpisode(),
    checkedAtEpochMs = checkedAtEpochMs,
)

fun AnivioMedia.releaseFacts(checkedAtEpochMs: Long): ShowReleaseFacts = ShowReleaseFacts(
    phase = ShowReleasePhase.of(status),
    episodeCount = episodes?.takeIf { it > 0 },
    startDate = roughIsoDate(startDate?.year, startDate?.month, startDate?.day),
    airingAtByEpisode = nextAiring(nextAiringEpisode?.episode, nextAiringEpisode?.airingAt),
    checkedAtEpochMs = checkedAtEpochMs,
)

/**
 * Fills what MAL does not publish (the next broadcast) from a second source. A show counts as not
 * started only when the second source does not contradict that.
 */
fun ShowReleaseFacts.supplementedBy(other: ShowReleaseFacts?): ShowReleaseFacts {
    if (other == null) return this
    val contradicted = phase == ShowReleasePhase.NOT_YET_RELEASED &&
        (other.phase == ShowReleasePhase.RELEASING || other.phase == ShowReleasePhase.FINISHED)
    return copy(
        phase = if (contradicted) other.phase else phase,
        episodeCount = episodeCount ?: other.episodeCount,
        startDate = listOfNotNull(startDate, other.startDate).maxByOrNull { it.length },
        airingAtByEpisode = airingAtByEpisode.ifEmpty { other.airingAtByEpisode },
    )
}

/** The hold for the title as a whole, which is what a film or a show with no episode list has. */
fun ShowReleaseFacts.titleHold(): ReleaseHold? {
    if (phase != ShowReleasePhase.NOT_YET_RELEASED) return null
    val firstAiring = firstUpcoming?.value
    return ReleaseHold(
        notBeforeEpochMs = firstAiring?.minus(EXACT_TIME_MARGIN_MS) ?: mayBeOutFromEpochMs(fullStartDate),
        expected = firstAiring?.toIsoInstant() ?: startDate,
        checkedAtEpochMs = checkedAtEpochMs,
    )
}

/**
 * Applies what the show's record says to its episodes, so that a missing or wrong episode date does not
 * decide on its own. The cases, in order:
 *
 * 1. An episode with a known broadcast time is out from that time.
 * 2. A finished show's episodes are out, whatever their dates say.
 * 3. A show that has not started has no episode out. Each one waits for its own date or for the start.
 * 4. Episodes before the next one to air are out. Later ones are not, with or without a date.
 * 5. Without a schedule, an undated episode that follows one still to air is not out either.
 * 6. Anything else keeps its own date, and stays playable if it has none.
 */
internal fun List<MetaVideo>.withReleaseFacts(
    facts: ShowReleaseFacts?,
    nowEpochMs: Long,
): List<MetaVideo> {
    if (facts == null || isEmpty()) return this
    // For rule 5: the latest date still to come among the episodes seen so far. It says nothing about
    // an episode that a later, already aired one comes after.
    var pendingUntil: Long? = null
    val lastAired = maxOfOrNull { video ->
        val aired = parseEpisodeReleaseEpochMs(video.released)?.let { it <= nowEpochMs } == true
        if (aired) video.episode ?: 0 else 0
    } ?: 0
    return sortedBy { it.episode ?: 0 }.map { video ->
        val number = video.episode ?: return@map video
        val result = video.withReleaseFacts(number, facts, pendingUntil.takeIf { number > lastAired }, nowEpochMs)
        val airsAt = result.airingAtEpochMs ?: parseEpisodeReleaseEpochMs(result.released)
        if (airsAt != null && airsAt > nowEpochMs) {
            pendingUntil = maxOf(pendingUntil ?: airsAt, airsAt)
        }
        result
    }
}

private fun MetaVideo.withReleaseFacts(
    number: Int,
    facts: ShowReleaseFacts,
    pendingUntil: Long?,
    nowEpochMs: Long,
): MetaVideo {
    val ownDate = parseEpisodeReleaseEpochMs(released)

    facts.airingAtByEpisode[number]?.let { airingAt ->
        // Dates are stored next to the broadcast, not merged, in one case: another source put the
        // episode at least two days earlier. It may have come out early somewhere, or the broadcast
        // was postponed, so the episode can be opened from that date but is still shown as upcoming.
        val earlierDate = released?.takeIf {
            facts.phase != ShowReleasePhase.NOT_YET_RELEASED &&
                ownDate != null && ownDate <= airingAt - SOURCES_DISAGREE_MS
        }
        return copy(
            released = airingAt.toIsoInstant(),
            airingAtEpochMs = airingAt,
            releaseHold = earlierDate?.let {
                facts.hold(notBeforeEpochMs = mayBeOutFromEpochMs(it))
            },
        )
    }

    // The list can be longer than the entry when another source counts the next cour as well, so a
    // finished show only vouches for its own episodes.
    val isOwnEpisode = facts.episodeCount == null || number <= facts.episodeCount
    if (facts.phase == ShowReleasePhase.FINISHED && isOwnEpisode) return withoutFutureDate(ownDate, nowEpochMs)

    if (facts.phase == ShowReleasePhase.NOT_YET_RELEASED) {
        val start = parseEpisodeReleaseEpochMs(facts.fullStartDate)
        // A date before the show starts belongs to another season that was matched by mistake.
        val ownDateFits = ownDate != null && ownDate > nowEpochMs && (start == null || ownDate >= start - DAY_MS)
        return when {
            ownDateFits -> this
            number == 1 && start != null -> copy(released = facts.fullStartDate)
            else -> copy(
                released = null,
                releaseHold = facts.hold(
                    notBeforeEpochMs = facts.firstUpcoming?.value ?: mayBeOutFromEpochMs(facts.fullStartDate),
                    expected = facts.startDate?.takeIf { number == 1 },
                ),
            )
        }
    }

    facts.firstUpcoming?.let { (nextNumber, nextAt) ->
        return when {
            number < nextNumber -> withoutFutureDate(ownDate, nowEpochMs)
            ownDate != null && ownDate > nextAt -> this
            // Its date says it is out although an earlier episode is not: leave it possible to open.
            else -> copy(
                released = null,
                releaseHold = facts.hold(notBeforeEpochMs = mayBeOutFromEpochMs(released) ?: nextAt),
            )
        }
    }

    if (ownDate == null && pendingUntil != null) {
        return copy(releaseHold = facts.hold(notBeforeEpochMs = pendingUntil))
    }
    return this
}

private fun MetaVideo.withoutFutureDate(ownDate: Long?, nowEpochMs: Long): MetaVideo =
    if (ownDate != null && ownDate > nowEpochMs) copy(released = null) else this

private fun ShowReleaseFacts.hold(notBeforeEpochMs: Long?, expected: String? = null) =
    ReleaseHold(notBeforeEpochMs = notBeforeEpochMs, expected = expected, checkedAtEpochMs = checkedAtEpochMs)

private val ShowReleaseFacts.fullStartDate: String? get() = parseIsoCalendarDate(startDate)

/**
 * True when something this record was waiting for has happened since it was stored, so it can no longer
 * tell which episodes are out and should be fetched again before it is used.
 */
internal fun ShowReleaseFacts.isOvertaken(nowEpochMs: Long): Boolean {
    val start = mayBeOutFromEpochMs(fullStartDate).takeIf { phase == ShowReleasePhase.NOT_YET_RELEASED }
    return listOfNotNull(firstUpcoming?.value, start).any { it > checkedAtEpochMs && it <= nowEpochMs }
}

private fun AniListFuzzyDate.toRoughIsoDate(): String? = roughIsoDate(year, month, day)

internal fun roughIsoDate(year: Int?, month: Int?, day: Int?): String? {
    val yearPart = year?.takeIf { it > 0 }?.toString()?.padStart(4, '0') ?: return null
    val monthPart = month?.takeIf { it in 1..12 }?.toString()?.padStart(2, '0') ?: return yearPart
    val dayPart = day?.takeIf { it in 1..31 }?.toString()?.padStart(2, '0') ?: return "$yearPart-$monthPart"
    return "$yearPart-$monthPart-$dayPart"
}

private fun nextAiring(episode: Int?, airingAtSeconds: Long?): Map<Int, Long> =
    if (episode != null && episode > 0 && airingAtSeconds != null && airingAtSeconds > 0) {
        mapOf(episode to airingAtSeconds * 1000L)
    } else {
        emptyMap()
    }

private fun Long.toIsoInstant(): String = Instant.fromEpochMilliseconds(this).toString()

private const val DAY_MS = 24L * 60 * 60 * 1000
private const val SOURCES_DISAGREE_MS = 2 * DAY_MS
