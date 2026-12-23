package com.nuvio.app.features.widget

import co.touchlab.kermit.Logger
import com.nuvio.app.core.sync.AppForegroundMonitor
import com.nuvio.app.core.sync.AppVisibility
import com.nuvio.app.core.anilist.AniListBackgroundWork
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.anilist.AniListListRepository
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.search.CalendarMatch
import com.nuvio.app.features.search.ReleaseCalendarRepository
import com.nuvio.app.features.search.calendarLocalDate
import com.nuvio.app.features.search.calendarMatchCandidates
import com.nuvio.app.features.search.calendarTitleKey
import com.nuvio.app.features.search.calendarTrackedTitles
import com.nuvio.app.features.search.calendarWeekStart
import com.nuvio.app.features.settings.IncognitoModeRepository
import com.nuvio.app.features.streams.runCatchingUnlessCancelled
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.serialization.json.Json

/**
 * Keeps the home screen widget's snapshot in step with the app while the app is open.
 *
 * The widget never fetches episode data on its own: it stays right for the days the calendar covers
 * without waking the phone, and it can only show what the app itself last showed for this profile.
 */
internal object HomeWidgetPublisher {
    private const val MAX_RESUME_ITEMS = 8
    private const val CALENDAR_MAX_AGE_MS = 6 * 60 * 60_000L

    /** AniList's own calendar takes several requests a week, so it is read far less often. */
    private const val ANILIST_CALENDAR_MAX_AGE_MS = 24 * 60 * 60_000L
    private const val TRACKED_SHOWS_SETTLE_MS = 8_000L
    private const val WATCH_STATE_SETTLE_MS = 2_000L

    private val log = Logger.withTag("HomeWidget")
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val refreshMutex = Mutex()
    private var loaded = false
    private var snapshot = HomeWidgetSnapshot()
    private var trackedAtFetch: Set<String> = emptySet()

    /** Kept in memory only, so that leaving incognito mode can bring the cards back. */
    private var lastHomeCards: Pair<Int, List<HomeWidgetResumeItem>>? = null
    private var calendarMaxAgeMs = CALENDAR_MAX_AGE_MS
    private val placements = MutableStateFlow(0)

    /** Runs for as long as the signed-in part of the app is on screen or behind the player. */
    @OptIn(FlowPreview::class)
    suspend fun run() {
        if (!HomeWidgetPlatform.isSupported) return
        IncognitoModeRepository.ensureLoaded()
        ContinueWatchingPreferencesRepository.ensureLoaded()
        coroutineScope {
            launch {
                combine(
                    ProfileRepository.state.map { it.activeProfile?.let { p -> p.profileIndex to p.pinEnabled } }
                        .distinctUntilChanged(),
                    IncognitoModeRepository.enabled,
                    ContinueWatchingPreferencesRepository.uiState.map { it.isVisible },
                    ::Triple,
                ).distinctUntilChanged().collectLatest { (profile, incognito, showsContinueWatching) ->
                    val profileId = profile?.first ?: 0
                    val access = if (profile == null) {
                        HomeWidgetAccess.NotReady
                    } else {
                        homeWidgetAccess(pinEnabled = profile.second, incognito = incognito)
                    }
                    update { it.withAccess(access, profileId, if (showsContinueWatching) homeCards(profileId) else emptyList()) }
                    if (WatchProgressRepository.uiState.value.entries.isNotEmpty()) syncWatchState()
                    refreshReleases()
                }
            }
            launch {
                // Both flows change with every few seconds of playback; the widget only needs the
                // outcome, and the player hides it meanwhile.
                combine(WatchProgressRepository.uiState, WatchedRepository.uiState) { _, _ -> }
                    .debounce(WATCH_STATE_SETTLE_MS)
                    .collectLatest { syncWatchState() }
            }
            launch {
                combine(LibraryRepository.uiState, AniListListRepository.uiState) { _, _ -> trackedKeys() }
                    .debounce(TRACKED_SHOWS_SETTLE_MS)
                    .distinctUntilChanged()
                    .collectLatest { refreshReleases() }
            }
            launch { placements.drop(1).collectLatest { refreshReleases() } }
            launch {
                AppForegroundMonitor.events().collect { visibility ->
                    when (visibility) {
                        AppVisibility.Foreground -> launch { refreshReleases() }
                        AppVisibility.Background -> syncWatchState()
                    }
                }
            }
        }
    }

    /** The first widget was just added. If the app is running, today's episodes need not wait for it to be opened. */
    fun onWidgetPlaced() {
        placements.update { it + 1 }
    }

    /** Called by Home with exactly the cards it shows. */
    suspend fun publishContinueWatching(profileId: Int, items: List<ContinueWatchingItem>) {
        if (!HomeWidgetPlatform.isSupported) return
        val preferences = ContinueWatchingPreferencesRepository.uiState.value
        val hidesStills = preferences.blurNextUp || !preferences.useEpisodeThumbnails
        val cards = items.take(MAX_RESUME_ITEMS).map { it.toHomeWidgetItem(hidesStills) }
        lastHomeCards = profileId to cards
        if (!preferences.isVisible) return
        update { current ->
            if (current.access != HomeWidgetAccess.Open || current.profileId != profileId) current else current.copy(resume = cards)
        }
    }

    /** What Home last showed for a profile, or null when it has not shown it since the app started. */
    private fun homeCards(profileId: Int): List<HomeWidgetResumeItem>? = lastHomeCards?.takeIf { it.first == profileId }?.second

    /** Forgets everything, for a sign-out. */
    fun clearLocalState() {
        if (!HomeWidgetPlatform.isSupported) return
        lastHomeCards = null
        scope.launch { update { HomeWidgetSnapshot() } }
    }

    private suspend fun syncWatchState() {
        val entries = WatchProgressRepository.uiState.value.entries
        val watchedKeys = WatchedRepository.uiState.value.watchedKeys
        val listProgress = AniListListRepository.uiState.value.snapshot.anime
            .mapNotNull { entry -> entry.media?.id?.let { it to (entry.progress ?: 0) } }
            .toMap()
        update { it.withWatchState(entries, watchedKeys, listProgress) }
    }

    /**
     * Reads the release calendar for this week and the next, at most a few times a day and only for a
     * widget that is on a home screen.
     */
    private suspend fun refreshReleases() = refreshMutex.withLock {
        if (!HomeWidgetPlatform.isPlaced()) return@withLock
        val before = mutex.withLock { current() }
        if (before.access != HomeWidgetAccess.Open) return@withLock
        val now = EpisodeReleaseDatePlatform.nowEpochMs()
        val tracked = trackedTitles()
        val trackedKeys = tracked.mapTo(mutableSetOf()) { "${it.aniListId}:${it.malId}" }
        val fresh = before.releasesFetchedAtMs > 0L &&
            now - before.releasesFetchedAtMs in 0L..calendarMaxAgeMs &&
            (trackedKeys == trackedAtFetch || trackedAtFetch.isEmpty() && before.followsShows == tracked.isNotEmpty())
        if (fresh) return@withLock
        if (tracked.isEmpty()) {
            trackedAtFetch = emptySet()
            update { it.copy(releases = emptyList(), followsShows = false, releasesFetchedAtMs = now) }
            return@withLock
        }

        val zone = TimeZone.currentSystemDefault()
        val thisWeek = calendarWeekStart(calendarLocalDate(now, zone))
        val first = readWeek(thisWeek, zone) ?: return@withLock
        val second = if (first.fromAnimeSchedule) readWeek(thisWeek + DatePeriod(days = 7), zone) else null
        val releases = first.releases + second?.releases.orEmpty()

        val known = before.matches.associate { it.route to CalendarMatch(it.route, it.aniListId, it.malId) }
        val names = tracked.map { calendarTitleKey(it.name) }.filter(String::isNotEmpty).toSet()
        val unknown = calendarMatchCandidates(releases, names).filterNot(known::containsKey)
        val found = if (unknown.isEmpty()) {
            emptyMap()
        } else {
            withTimeoutOrNull(12_000L) { ReleaseCalendarRepository.resolve(unknown) }.orEmpty()
        }
        val matches = known + found
        val routes = releases.mapTo(mutableSetOf()) { it.route }
        val weeksRead = if (second != null) 14 else 7

        calendarMaxAgeMs = if (first.fromAnimeSchedule) CALENDAR_MAX_AGE_MS else ANILIST_CALENDAR_MAX_AGE_MS
        trackedAtFetch = trackedKeys
        val shows = homeWidgetReleases(
            releases = releases,
            tracked = tracked,
            matches = matches,
            artwork = homeWidgetArtwork(
                aniList = AniListListRepository.uiState.value.snapshot,
                library = LibraryRepository.uiState.value.items,
            ),
        )
        update {
            if (it.access != HomeWidgetAccess.Open || it.profileId != before.profileId) return@update it
            it.copy(
                releases = shows,
                followsShows = true,
                releasesFetchedAtMs = now,
                releasesUntilMs = (thisWeek + DatePeriod(days = weeksRead)).atStartOfDayIn(zone).toEpochMilliseconds(),
                matches = matches.values.filter { match -> match.route in routes }
                    .map { match -> HomeWidgetMatch(match.route, match.aniListId, match.malId) },
            )
        }
        syncWatchState()
    }

    private suspend fun readWeek(week: LocalDate, zone: TimeZone) =
        runCatchingUnlessCancelled { withContext(AniListBackgroundWork) { ReleaseCalendarRepository.week(week, zone) } }
            .onFailure { error -> log.w { "Release calendar unavailable for the widget: ${error.message}" } }
            .getOrNull()

    private fun trackedTitles() = calendarTrackedTitles(
        aniList = AniListListRepository.uiState.value.snapshot,
        library = LibraryRepository.uiState.value,
        progress = WatchProgressRepository.uiState.value.entries,
        watchedKeys = WatchedRepository.uiState.value.watchedKeys,
        fullyWatched = WatchedRepository.fullyWatchedSeriesKeys.value,
    )

    private fun trackedKeys(): Set<String> = trackedTitles().mapTo(mutableSetOf()) { "${it.aniListId}:${it.malId}" }

    private suspend fun update(change: (HomeWidgetSnapshot) -> HomeWidgetSnapshot) = mutex.withLock {
        val before = current()
        val after = change(before)
        if (after == before) return@withLock
        snapshot = after
        HomeWidgetPlatform.publishSnapshot(json.encodeToString(HomeWidgetSnapshot.serializer(), after))
    }

    private fun current(): HomeWidgetSnapshot {
        if (!loaded) {
            loaded = true
            snapshot = decodeHomeWidgetSnapshot(HomeWidgetPlatform.loadSnapshot()) ?: HomeWidgetSnapshot()
        }
        return snapshot
    }
}

private val snapshotJson = Json { ignoreUnknownKeys = true }

internal fun decodeHomeWidgetSnapshot(payload: String?): HomeWidgetSnapshot? =
    payload?.takeIf(String::isNotBlank)?.let {
        runCatching { snapshotJson.decodeFromString(HomeWidgetSnapshot.serializer(), it) }.getOrNull()
    }
