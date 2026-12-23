package com.nuvio.app.features.widget

import kotlinx.serialization.Serializable

/** What the home screen widget may show for the profile in use. */
@Serializable
internal enum class HomeWidgetAccess {
    /** Nobody is signed in, or the app has not been opened since the widget was added. */
    NotReady,

    /** The profile is behind a PIN, so nothing of it leaves the app. */
    Locked,

    /** Incognito mode is on. */
    Incognito,
    Open,
}

/** One Continue Watching card, in the order Home shows them. */
@Serializable
internal data class HomeWidgetResumeItem(
    val contentId: String,
    val contentType: String,
    val videoId: String,
    val title: String,
    val season: Int? = null,
    val episode: Int? = null,
    /** The season to print; sequels are filed under season 1 of their own entry. */
    val displaySeason: Int? = null,
    val episodeTitle: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val logo: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val progress: Float = 0f,
    val isNextUp: Boolean = false,
    /** Set when the episode has a release time, so one that is not out stays off the widget. */
    val availableAtMs: Long? = null,
)

/** An episode of one of the user's shows on the release calendar. */
@Serializable
internal data class HomeWidgetRelease(
    val contentId: String,
    val contentType: String,
    val title: String,
    val episode: Int? = null,
    val airAtMs: Long,
    val poster: String? = null,
    val backdrop: String? = null,
    val watched: Boolean = false,
)

/**
 * Everything the widget knows. The app writes it; the widget only ever reads it, because a launcher
 * can ask for a redraw when none of the app's repositories are running.
 */
@Serializable
internal data class HomeWidgetSnapshot(
    val access: HomeWidgetAccess = HomeWidgetAccess.NotReady,
    val profileId: Int = 0,
    val resume: List<HomeWidgetResumeItem> = emptyList(),
    val releases: List<HomeWidgetRelease> = emptyList(),
    /** Whether the user follows anything the calendar could list. */
    val followsShows: Boolean = false,
    val releasesFetchedAtMs: Long = 0L,
    /** The calendar was read up to here; past it "nothing today" would be a guess. */
    val releasesUntilMs: Long = 0L,
    /** Calendar routes already matched to a title, so a refresh does not look them up again. */
    val matches: List<HomeWidgetMatch> = emptyList(),
)

@Serializable
internal data class HomeWidgetMatch(val route: String, val aniListId: Int? = null, val malId: Int? = null)

/** What to draw at one moment. */
internal data class HomeWidgetContent(
    val access: HomeWidgetAccess,
    val profileId: Int = 0,
    val resume: List<HomeWidgetResumeItem> = emptyList(),
    /** Today's episodes by air time, without the ones already watched. */
    val today: List<HomeWidgetRelease> = emptyList(),
    val todayStatus: HomeWidgetToday = HomeWidgetToday.Unknown,
    /** The next episode after today. */
    val next: HomeWidgetRelease? = null,
    /** When this picture goes out of date by itself: an episode airs, or the day ends. */
    val changesAtMs: Long,
)

internal enum class HomeWidgetToday {
    Episodes,

    /** Everything that came out today has been watched. */
    AllWatched,
    Nothing,
    FollowsNothing,

    /** The calendar has not been read, or what was read has run out. */
    Unknown,
}

internal fun HomeWidgetRelease.isOut(nowMs: Long): Boolean = airAtMs <= nowMs

/** Works out what to show at [nowMs], in a day that runs from [dayStartMs] to [dayEndMs] local time. */
internal fun homeWidgetContent(
    snapshot: HomeWidgetSnapshot?,
    nowMs: Long,
    dayStartMs: Long,
    dayEndMs: Long,
): HomeWidgetContent {
    if (snapshot == null || snapshot.access != HomeWidgetAccess.Open) {
        return HomeWidgetContent(access = snapshot?.access ?: HomeWidgetAccess.NotReady, changesAtMs = dayEndMs)
    }
    val (resume, waiting) = snapshot.resume.partition { (it.availableAtMs ?: 0L) <= nowMs }
    val allToday = snapshot.releases.filter { it.airAtMs in dayStartMs until dayEndMs }
    val today = allToday.filterNot { it.watched }.sortedBy { it.airAtMs }
    val calendarCoversToday = snapshot.releasesUntilMs >= dayEndMs
    return HomeWidgetContent(
        access = HomeWidgetAccess.Open,
        profileId = snapshot.profileId,
        resume = resume,
        today = today,
        todayStatus = when {
            today.isNotEmpty() -> HomeWidgetToday.Episodes
            snapshot.releasesFetchedAtMs <= 0L -> HomeWidgetToday.Unknown
            !snapshot.followsShows -> HomeWidgetToday.FollowsNothing
            allToday.isNotEmpty() -> HomeWidgetToday.AllWatched
            calendarCoversToday -> HomeWidgetToday.Nothing
            else -> HomeWidgetToday.Unknown
        },
        next = snapshot.releases.filter { it.airAtMs >= dayEndMs }.minByOrNull { it.airAtMs },
        changesAtMs = (
            today.map { it.airAtMs } + waiting.mapNotNull { it.availableAtMs }
            ).filter { it > nowMs }.minOrNull()?.coerceAtMost(dayEndMs) ?: dayEndMs,
    )
}

/**
 * A tap on the widget. It carries what the card needs to open, because the launcher may be starting
 * the app from nothing.
 */
@Serializable
internal data class HomeWidgetTap(
    val profileId: Int,
    val contentId: String,
    val contentType: String,
    val videoId: String,
    val title: String,
    val season: Int? = null,
    val episode: Int? = null,
    val displaySeason: Int? = null,
    val episodeTitle: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val logo: String? = null,
    /** Not playable before this; the title page opens instead. */
    val availableAtMs: Long? = null,
) {
    fun canPlay(nowMs: Long): Boolean = (availableAtMs ?: 0L) <= nowMs
}

internal fun HomeWidgetResumeItem.toTap(profileId: Int): HomeWidgetTap = HomeWidgetTap(
    profileId = profileId,
    contentId = contentId,
    contentType = contentType,
    videoId = videoId,
    title = title,
    season = season,
    episode = episode,
    displaySeason = displaySeason,
    episodeTitle = episodeTitle,
    poster = poster,
    backdrop = backdrop,
    logo = logo,
    availableAtMs = availableAtMs,
)

internal fun HomeWidgetRelease.toTap(profileId: Int): HomeWidgetTap {
    val season = if (episode != null) RELEASE_SEASON else null
    return HomeWidgetTap(
        profileId = profileId,
        contentId = contentId,
        contentType = contentType,
        videoId = if (episode != null) "$contentId:$RELEASE_SEASON:$episode" else contentId,
        title = title,
        season = season,
        episode = episode,
        poster = poster,
        backdrop = backdrop,
        availableAtMs = airAtMs,
    )
}

/** AniList and MAL list every season as its own entry, so its episodes are always season 1. */
internal const val RELEASE_SEASON = 1
