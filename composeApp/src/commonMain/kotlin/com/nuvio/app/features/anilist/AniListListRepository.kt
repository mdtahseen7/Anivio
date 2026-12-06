package com.nuvio.app.features.anilist

import co.touchlab.kermit.Logger
import com.nuvio.app.core.anilist.ANILIST_LIST_MEDIA_FIELDS
import com.nuvio.app.core.anilist.AniListClient
import com.nuvio.app.core.anilist.AniListMediaListCollection
import com.nuvio.app.core.anilist.AniListMediaListEntry
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** AniList's `MediaListStatus` values, as the app cares about them. */
internal object AniListListStatus {
    const val CURRENT = "CURRENT"
    const val PLANNING = "PLANNING"
    const val COMPLETED = "COMPLETED"
    const val DROPPED = "DROPPED"
    const val PAUSED = "PAUSED"
    const val REPEATING = "REPEATING"
}

/** AniList's `MediaStatus` value for a still-airing / still-publishing title. */
internal const val ANILIST_MEDIA_STATUS_RELEASING = "RELEASING"

private const val ANILIST_LIST_FRESHNESS_MS = 5 * 60_000L
private const val ANILIST_LIST_RETRY_INTERVAL_MS = 60_000L

internal fun shouldRefreshAniListLists(
    force: Boolean,
    loadedAtMs: Long?,
    lastFailureAtMs: Long?,
    nowMs: Long,
): Boolean = force ||
    (loadedAtMs?.let { nowMs - it in 0L until ANILIST_LIST_FRESHNESS_MS } != true &&
        lastFailureAtMs?.let { nowMs - it in 0L until ANILIST_LIST_RETRY_INTERVAL_MS } != true)

data class AniListListsSnapshot(
    val anime: List<AniListMediaListEntry> = emptyList(),
    val manga: List<AniListMediaListEntry> = emptyList(),
    val loadedAtEpochMs: Long? = null,
) {
    val isEmpty: Boolean get() = anime.isEmpty() && manga.isEmpty()
}

data class AniListListsUiState(
    val snapshot: AniListListsSnapshot = AniListListsSnapshot(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Reads the signed-in user's AniList anime and manga lists.
 *
 * `MediaListCollection` returns every status in one request per media type, so a full refresh is two
 * requests total — which matters against AniList's 30/minute cap. Entries are kept raw here; turning
 * them into library sections is [aniListLibraryProjection]'s job.
 */
object AniListListRepository {
    private val log = Logger.withTag("AniListLists")
    private val refreshMutex = Mutex()
    private val stateLock = SynchronizedObject()
    private var activeConnection: ListConnection? = null
    private var cacheHydrated = false
    private var lastFailureAtMs: Long? = null

    private val _uiState = MutableStateFlow(AniListListsUiState())
    val uiState: StateFlow<AniListListsUiState> = _uiState.asStateFlow()

    fun snapshot(): AniListListsSnapshot = _uiState.value.snapshot

    fun clearLocalState() = synchronized(stateLock) {
        resetSnapshot()
    }

    internal fun onProfileChanged() = synchronized(stateLock) {
        // The library and progress repositories notify us independently during the same switch.
        if (activeConnection?.let(::isCurrent) != true) resetSnapshot()
    }

    private fun resetSnapshot() {
        activeConnection = null
        cacheHydrated = false
        lastFailureAtMs = null
        _uiState.value = AniListListsUiState()
    }

    /**
     * Publishes the previous session's lists from [AniListListCache], so the library rows are there
     * on the first frame instead of after a viewer lookup plus two list requests. Runs at most once
     * per connection, never overwrites lists already in memory, and does nothing when no account is
     * connected.
     */
    suspend fun ensureLoaded() {
        val connection = currentConnection() ?: return
        refreshMutex.withLock {
            hydrate(connection)
        }
    }

    /**
     * Shares one cache and refresh lock across library, progress and watched-history reads.
     * Manual refreshes and post-write reads bypass freshness.
     */
    suspend fun refresh(forceRefresh: Boolean = false) = refresh(forceRefresh, useSnapshotFreshness = !forceRefresh)

    // A write needs to see a newly added list entry or status. Use the client's short response cache here.
    internal suspend fun refreshForProgressWrite() = refresh(forceRefresh = false, useSnapshotFreshness = false)

    private suspend fun refresh(forceRefresh: Boolean, useSnapshotFreshness: Boolean) {
        val connection = currentConnection() ?: return
        refreshMutex.withLock {
            hydrate(connection)
            synchronized(stateLock) {
                if (!isCurrent(connection)) return
                val now = EpisodeReleaseDatePlatform.nowEpochMs()
                if (!shouldRefreshAniListLists(!useSnapshotFreshness, snapshot().loadedAtEpochMs, lastFailureAtMs, now)) {
                    return
                }
                _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
            }
            try {
                val userId = AniListAuthRepository.snapshot().accountId ?: run {
                    AniListAuthRepository.refreshViewer()
                    if (!isCurrentConnection(connection)) return
                    hydrate(connection)
                    AniListAuthRepository.snapshot().accountId ?: run {
                        updateFor(connection) {
                            lastFailureAtMs = EpisodeReleaseDatePlatform.nowEpochMs()
                            it
                        }
                        return
                    }
                }
                val snapshot = withContext(Dispatchers.Default) {
                    coroutineScope {
                        val animeDeferred = async { entries(userId, "ANIME", connection.token, forceRefresh) }
                        val mangaDeferred = async { entries(userId, "MANGA", connection.token, forceRefresh) }
                        // Continue Watching and every anime library row read the anime list only, so
                        // publish it the moment it lands instead of holding it behind the manga
                        // request. The previous manga entries stay until the new ones arrive.
                        val anime = animeDeferred.await()
                        updateFor(connection) { it.copy(snapshot = it.snapshot.copy(anime = anime)) }
                        AniListListsSnapshot(
                            anime = anime,
                            manga = mangaDeferred.await(),
                            loadedAtEpochMs = EpisodeReleaseDatePlatform.nowEpochMs(),
                        )
                    }
                }
                updateFor(connection) {
                    lastFailureAtMs = null
                    AniListListsUiState(snapshot = snapshot, isLoading = false)
                }
                withContext(Dispatchers.Default) {
                    if (isCurrentConnection(connection)) AniListListCache.save(snapshot, userId, connection.profileId)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                log.w(error) { "AniList list refresh failed" }
                updateFor(connection) {
                    lastFailureAtMs = EpisodeReleaseDatePlatform.nowEpochMs()
                    it.copy(errorMessage = error.message)
                }
            } finally {
                updateFor(connection) { if (it.isLoading) it.copy(isLoading = false) else it }
            }
        }
    }

    private suspend fun hydrate(connection: ListConnection) {
        if (synchronized(stateLock) { cacheHydrated || !isCurrent(connection) }) return
        val accountId = AniListAuthRepository.snapshot().accountId ?: return
        val cached = withContext(Dispatchers.Default) { AniListListCache.load(accountId, connection.profileId) }
        updateFor(connection) { state ->
            cacheHydrated = true
            if (state.snapshot.loadedAtEpochMs == null && cached != null) state.copy(snapshot = cached) else state
        }
    }

    private fun currentConnection(): ListConnection? = synchronized(stateLock) {
        val profileId = ProfileRepository.activeProfileId
        val token = AniListAuthRepository.accessTokenOrNull() ?: return@synchronized null
        if (profileId != ProfileRepository.activeProfileId) return@synchronized null
        activeConnection?.takeIf { it.profileId == profileId && it.token == token }?.let { return@synchronized it }
        resetSnapshot()
        ListConnection(profileId, token).also { activeConnection = it }
    }

    private fun isCurrent(connection: ListConnection): Boolean =
        connection === activeConnection && connection.profileId == ProfileRepository.activeProfileId &&
            connection.token == AniListAuthRepository.accessTokenOrNull()

    private fun isCurrentConnection(connection: ListConnection): Boolean =
        synchronized(stateLock) { isCurrent(connection) }

    private inline fun updateFor(connection: ListConnection, transform: (AniListListsUiState) -> AniListListsUiState) {
        synchronized(stateLock) {
            if (isCurrent(connection)) _uiState.value = transform(_uiState.value)
        }
    }

    private class ListConnection(val profileId: Int, val token: String)

    private suspend fun entries(
        userId: Int,
        mediaType: String,
        token: String,
        forceRefresh: Boolean,
    ): List<AniListMediaListEntry> {
        val query = """
            query {
                MediaListCollection(userId: $userId, type: $mediaType) {
                    lists {
                        name
                        status
                        entries {
                            id
                            status
                            progress
                            progressVolumes
                            score
                            updatedAt
                            media { $ANILIST_LIST_MEDIA_FIELDS }
                        }
                    }
                }
            }
        """.trimIndent()

        val data = AniListClient.query(
            query = query,
            forceRefresh = forceRefresh,
            accessToken = token,
            // This is the user's own progress, and it feeds Continue Watching. Ten minutes of it was
            // enough for an episode marked watched elsewhere — or in this app a moment ago — to keep
            // showing the old position.
            cacheTtlMs = AniListClient.VOLATILE_CACHE_TTL_MS,
        )
        val collectionObject = data["MediaListCollection"] as? JsonObject ?: return emptyList()
        val collection = AniListClient.json.decodeFromJsonElement(
            AniListMediaListCollection.serializer(),
            collectionObject,
        )

        // AniList splits entries into named custom lists, so the same entry can appear more than
        // once; the entry id is the stable identity.
        return collection.lists
            .flatMap { group ->
                group.entries.map { entry ->
                    if (entry.status != null) entry else entry.copy(status = group.status)
                }
            }
            .filter { it.media != null }
            .distinctBy { entry -> entry.id ?: entry.media?.id }
    }
}
