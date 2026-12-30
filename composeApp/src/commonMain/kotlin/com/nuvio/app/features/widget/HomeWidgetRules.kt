package com.nuvio.app.features.widget

import com.nuvio.app.features.anilist.AniListListsSnapshot
import com.nuvio.app.features.anilist.parseAniListMediaId
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.search.CalendarMatch
import com.nuvio.app.features.search.CalendarRelease
import com.nuvio.app.features.search.CalendarTrackedTitle
import com.nuvio.app.features.search.matchesTrackedTitle
import com.nuvio.app.features.watched.watchedItemKeys
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.buildContinueWatchingEpisodeSubtitle
import com.nuvio.app.features.watchprogress.parseReleaseDateToEpochMs
import com.nuvio.app.features.watchprogress.toContinueWatchingItem

/** A PIN outranks everything; incognito hides a profile that is otherwise open. */
internal fun homeWidgetAccess(pinEnabled: Boolean, incognito: Boolean): HomeWidgetAccess = when {
    pinEnabled -> HomeWidgetAccess.Locked
    incognito -> HomeWidgetAccess.Incognito
    else -> HomeWidgetAccess.Open
}

/**
 * Nothing of a hidden profile, or of the profile before this one, stays in the snapshot. [homeCards] is
 * what Home shows for this profile, or null while that is not known.
 */
internal fun HomeWidgetSnapshot.withAccess(
    access: HomeWidgetAccess,
    profileId: Int,
    homeCards: List<HomeWidgetResumeItem>?,
): HomeWidgetSnapshot = when {
    access != HomeWidgetAccess.Open -> HomeWidgetSnapshot(access = access, profileId = profileId)
    this.access != HomeWidgetAccess.Open || this.profileId != profileId ->
        HomeWidgetSnapshot(access = access, profileId = profileId, resume = homeCards.orEmpty())
    else -> copy(resume = homeCards ?: resume)
}

/** [hidesStills] keeps episode pictures off the widget when the user has them off or blurred on Home. */
internal fun ContinueWatchingItem.toHomeWidgetItem(hidesStills: Boolean): HomeWidgetResumeItem {
    val still = episodeThumbnail?.takeUnless { hidesStills || isNextUp }
    return HomeWidgetResumeItem(
        contentId = parentMetaId,
        contentType = parentMetaType,
        videoId = videoId,
        title = title,
        season = seasonNumber,
        episode = episodeNumber,
        displaySeason = seasonForDisplay,
        episodeTitle = episodeTitle,
        poster = poster,
        backdrop = background ?: still,
        logo = logo,
        positionMs = resumePositionMs,
        durationMs = durationMs,
        progress = progressFraction,
        isNextUp = isNextUp,
        availableAtMs = if (isNextUp) parseReleaseDateToEpochMs(released) else null,
    )
}

/**
 * The Continue Watching card a tap stands for, with the position saved since the widget was drawn.
 * An episode finished in the meantime starts over.
 */
internal fun HomeWidgetTap.toContinueWatchingItem(
    progress: WatchProgressEntry? = savedProgress(),
): ContinueWatchingItem {
    val resumable = progress?.takeIf { it.isResumable }?.toContinueWatchingItem()
    return ContinueWatchingItem(
        parentMetaId = contentId,
        parentMetaType = contentType,
        videoId = resumable?.videoId ?: videoId,
        title = title,
        subtitle = buildContinueWatchingEpisodeSubtitle(displaySeason ?: season, episode, episodeTitle),
        imageUrl = backdrop ?: poster,
        logo = logo,
        poster = poster,
        background = backdrop,
        seasonNumber = season,
        episodeNumber = episode,
        episodeTitle = episodeTitle,
        episodeThumbnail = resumable?.episodeThumbnail,
        pauseDescription = resumable?.pauseDescription,
        isNextUp = resumable == null,
        resumePositionMs = resumable?.resumePositionMs ?: 0L,
        resumeProgressFraction = resumable?.resumeProgressFraction,
        durationMs = resumable?.durationMs ?: 0L,
        progressFraction = resumable?.progressFraction ?: 0f,
        displaySeasonNumber = displaySeason,
    )
}

private fun HomeWidgetTap.savedProgress(): WatchProgressEntry? {
    WatchProgressRepository.ensureLoaded()
    return WatchProgressRepository.progressForVideo(
        videoId = videoId,
        parentMetaId = contentId,
        seasonNumber = season,
        episodeNumber = episode,
    )
}

/**
 * Applies what has been watched since Home last published its row, so leaving the app from the player
 * does not leave an old position, or a finished episode, on the home screen.
 */
internal fun HomeWidgetSnapshot.withWatchState(
    entries: List<WatchProgressEntry>,
    watchedKeys: Set<String>,
    listProgress: Map<Int, Int>,
): HomeWidgetSnapshot {
    if (access != HomeWidgetAccess.Open) return this
    val byEpisode = entries.groupBy { Triple(it.parentMetaId, it.seasonNumber, it.episodeNumber) }
        .mapValues { (_, same) -> same.maxBy { it.lastUpdatedEpochMs } }
    val updated = resume.mapNotNull { item ->
        val entry = byEpisode[Triple(item.contentId, item.season, item.episode)] ?: return@mapNotNull item
        when {
            entry.isEffectivelyCompleted -> null
            entry.lastPositionMs <= 0L && entry.progressPercent == null -> item
            else -> item.copy(
                positionMs = entry.lastPositionMs,
                durationMs = entry.durationMs,
                progress = entry.progressFraction,
                isNextUp = false,
                availableAtMs = null,
            )
        }
    }
    return copy(
        // An episode that was just started moves to the front, as it does on Home.
        resume = entries.filter { it.isResumable && it.lastPositionMs > 0L }
            .maxByOrNull { it.lastUpdatedEpochMs }
            ?.let { latest -> updated.withLatestFirst(latest) }
            ?: updated,
        releases = releases.map { release ->
            val season = if (release.episode != null) RELEASE_SEASON else null
            val entry = byEpisode[Triple(release.contentId, season, release.episode)]
            val watched = entry?.isEffectivelyCompleted == true ||
                watchedItemKeys(release.contentType, release.contentId, season, release.episode).any(watchedKeys::contains) ||
                (release.episode != null && (parseAniListMediaId(release.contentId)?.let(listProgress::get) ?: 0) >= release.episode)
            if (watched == release.watched) release else release.copy(watched = watched)
        },
    )
}

private fun List<HomeWidgetResumeItem>.withLatestFirst(latest: WatchProgressEntry): List<HomeWidgetResumeItem> {
    val index = indexOfFirst { it.contentId == latest.parentMetaId }
    // A show Home left out, because it was removed or hidden, is not brought back here.
    if (index < 0) return this
    val current = this[index]
    val sameEpisode = current.season == latest.seasonNumber && current.episode == latest.episodeNumber
    if (sameEpisode) return if (index == 0 || current.isNextUp) this else listOf(current) + (this - current)
    // Behind what Home already offers, so this is an old, unfinished episode.
    if ((latest.episodeNumber ?: 0) < (current.episode ?: 0) && current.season == latest.seasonNumber) return this
    val started = latest.toContinueWatchingItem().toHomeWidgetItem(hidesStills = true)
        .let { it.copy(poster = it.poster ?: current.poster, backdrop = it.backdrop ?: current.backdrop, logo = it.logo ?: current.logo) }
    return listOf(started) + (this - current)
}

/** The user's shows on the calendar, one row per episode, soonest first. */
internal fun homeWidgetReleases(
    releases: List<CalendarRelease>,
    tracked: List<CalendarTrackedTitle>,
    matches: Map<String, CalendarMatch>,
    artwork: Map<String, HomeWidgetArtwork>,
): List<HomeWidgetRelease> = releases
    .filter { release -> tracked.any { release.matchesTrackedTitle(it, matches[release.route]) } }
    .mapNotNull { release ->
        val preview = release.preview(matches[release.route]) ?: return@mapNotNull null
        val art = artwork[preview.id]
        val row = HomeWidgetRelease(
            contentId = preview.id,
            contentType = preview.type,
            title = art?.title ?: preview.name,
            episode = release.episode.takeIf { preview.type != "movie" },
            airAtMs = release.airAtMs ?: return@mapNotNull null,
            poster = art?.poster ?: preview.poster,
            backdrop = art?.backdrop,
        )
        release.airType to row
    }
    .groupBy { (_, row) -> row.contentId to row.episode }
    // The subtitled release is the one most people can watch; the raw broadcast comes hours earlier.
    .mapNotNull { (_, tracks) -> tracks.minByOrNull { (track, _) -> AIR_TRACK_ORDER.indexOf(track).let { if (it < 0) 9 else it } }?.second }
    .sortedBy { it.airAtMs }

private val AIR_TRACK_ORDER = listOf("sub", "raw", "dub")

/** The title and pictures the app already has for a show. */
internal data class HomeWidgetArtwork(val title: String?, val poster: String?, val backdrop: String?)

internal fun homeWidgetArtwork(aniList: AniListListsSnapshot, library: List<LibraryItem>): Map<String, HomeWidgetArtwork> = buildMap {
    for (item in library) put(item.id, HomeWidgetArtwork(item.name.ifBlank { null }, item.poster, item.banner))
    for (entry in aniList.anime) {
        val media = entry.media ?: continue
        val id = "anilist:${media.id}"
        val saved = get(id)
        put(
            id,
            HomeWidgetArtwork(
                title = saved?.title,
                poster = media.coverImage?.extraLarge?.ifBlank { null } ?: media.coverImage?.large ?: saved?.poster,
                backdrop = media.bannerImage?.ifBlank { null } ?: saved?.backdrop,
            ),
        )
    }
}
