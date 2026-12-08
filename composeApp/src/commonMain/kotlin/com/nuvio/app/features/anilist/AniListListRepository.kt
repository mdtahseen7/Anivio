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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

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

private const val ANILIST_LIST_FRESHNESS_MS = 30 * 60_000L
private const val ANILIST_LIST_RETRY_INTERVAL_MS = 60_000L
private const val ANILIST_LIST_RESPONSE_MAX_BYTES = 8 * 1024 * 1024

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
    val unreadNotificationCount: Int? = null,
) {
    val isEmpty: Boolean get() = anime.isEmpty() && manga.isEmpty()
}

data class AniListListsUiState(
    val snapshot: AniListListsSnapshot = AniListListsSnapshot(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Reads both lists and the unread badge in one request shared by Library, Continue Watching, and Home.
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
                    fetchSnapshot(userId, connection.token, forceRefresh)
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

    internal suspend fun updateUnreadNotificationCount(profileId: Int, token: String, unread: Int) {
        val connection = currentConnection()?.takeIf { it.profileId == profileId && it.token == token } ?: return
        refreshMutex.withLock {
            hydrate(connection)
            if (snapshot().unreadNotificationCount == unread) return@withLock
            updateFor(connection) { it.copy(snapshot = it.snapshot.copy(unreadNotificationCount = unread.coerceAtLeast(0))) }
            val accountId = AniListAuthRepository.snapshot().accountId ?: return@withLock
            val updated = snapshot()
            if (updated.loadedAtEpochMs != null && isCurrentConnection(connection)) {
                withContext(Dispatchers.Default) { AniListListCache.save(updated, accountId, profileId) }
            }
        }
    }

    private suspend fun fetchSnapshot(userId: Int, token: String, forceRefresh: Boolean): AniListListsSnapshot {
        val payload = AniListClient.query(
            query = buildAniListSnapshotQuery(userId),
            forceRefresh = forceRefresh,
            accessToken = token,
            cacheTtlMs = AniListClient.VOLATILE_CACHE_TTL_MS,
            maxResponseBytes = ANILIST_LIST_RESPONSE_MAX_BYTES,
        )
        return decodeAniListSnapshot(payload, EpisodeReleaseDatePlatform.nowEpochMs())
    }
}

internal fun buildAniListSnapshotQuery(userId: Int): String {
    val fields = """
        lists {
            name
            status
            entries {
                id status progress progressVolumes score updatedAt
                media { $ANILIST_LIST_MEDIA_FIELDS }
            }
        }
    """.trimIndent()
    return """
        query AnivioLists {
            anime: MediaListCollection(userId: $userId, type: ANIME) { $fields }
            manga: MediaListCollection(userId: $userId, type: MANGA) { $fields }
            Viewer { unreadNotificationCount }
        }
    """.trimIndent()
}

internal fun decodeAniListSnapshot(payload: JsonObject, nowMs: Long): AniListListsSnapshot {
    fun entries(alias: String): List<AniListMediaListEntry> {
        val data = payload[alias] as? JsonObject ?: error("AniList did not return the $alias list")
        val collection = AniListClient.json.decodeFromJsonElement(AniListMediaListCollection.serializer(), data)
        return collection.lists
            .flatMap { group ->
                group.entries.map { entry ->
                    if (entry.status != null) entry else entry.copy(status = group.status)
                }
            }
            .filter { it.media != null }
            .distinctBy { it.id ?: it.media?.id }
    }
    val viewer = payload["Viewer"] as? JsonObject
    return AniListListsSnapshot(
        anime = entries("anime"),
        manga = entries("manga"),
        loadedAtEpochMs = nowMs,
        unreadNotificationCount = viewer?.get("unreadNotificationCount")?.jsonPrimitive?.intOrNull,
    )
}
