package com.nuvio.app.features.anilist

import com.nuvio.app.core.anilist.AniListClient
import com.nuvio.app.features.details.DantotsuCommentNotification
import com.nuvio.app.features.details.DantotsuCommentsApi
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import co.touchlab.kermit.Logger

/**
 * One row in the signed-in user's AniList notification feed.
 *
 * AniList's notification union carries no per-item unread flag (verified against the live schema),
 * so "new" is derived locally from [createdAtEpochSec] versus the time the feed was last cleared.
 */
data class AniListNotification(
    val id: Long,
    val type: String,
    val createdAtEpochSec: Long? = null,
    val context: String? = null,
    val mediaId: Int? = null,
    val mediaTitle: String? = null,
    val mediaCover: String? = null,
    val mediaBanner: String? = null,
    /** The cover in a size for a whole screen; only new episodes carry it. */
    val mediaArtwork: String? = null,
    val episode: Int? = null,
    val userId: Int? = null,
    val userName: String? = null,
    val userAvatar: String? = null,
    /** Server-provided free text (message body, deletion title, merge reason) when present. */
    val message: String? = null,
    val source: NotificationSource = NotificationSource.ANILIST,
    val commentId: Int? = null,
    val sourceNotificationId: Int? = null,
)

enum class NotificationSource { ANILIST, DANTOTSU }

data class AniListNotificationsUiState(
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    /** True once the first page has arrived for this account, even if it was empty. */
    val isLoaded: Boolean = false,
    val items: List<AniListNotification> = emptyList(),
    /** Authoritative unread badge from `Viewer.unreadNotificationCount`. */
    val unreadCount: Int = 0,
    /** Epoch seconds of the newest notification the user has seen in-app. */
    val lastClearedAtEpochSec: Long? = null,
    /** Why the newest refresh failed. Earlier items stay visible next to it. */
    val error: String? = null,
    val loadMoreError: String? = null,
    /** True once `hasNextPage` came back false — no more pages to load. */
    val hasReachedEnd: Boolean = false,
    val lastReadDantotsuNotificationId: Int? = null,
    /** The account this feed belongs to; null when AniList isn't connected. */
    internal val session: AniListSession? = null,
) {
    internal val profileId: Int? get() = session?.profileId

    fun isNew(item: AniListNotification): Boolean {
        if (item.source == NotificationSource.DANTOTSU) {
            return item.sourceNotificationId != null &&
                item.sourceNotificationId > (lastReadDantotsuNotificationId ?: 0)
        }
        val cleared = lastClearedAtEpochSec ?: return item.createdAtEpochSec != null
        return (item.createdAtEpochSec ?: 0L) > cleared
    }

    /** The feed as [current] should see it: never another account's items, even for one frame. */
    internal fun forSession(current: AniListSession?): AniListNotificationsUiState =
        if (session == current) this else AniListNotificationsUiState(session = current)

    internal val phase: AniListFeedPhase
        get() = aniListFeedPhase(
            isConnected = session != null,
            isLoading = isLoading,
            isLoaded = isLoaded,
            hasItems = items.isNotEmpty(),
            hasError = error != null,
        )
}

internal data class AniListNotificationsPage(
    val items: List<AniListNotification>,
    val unreadCount: Int,
    val hasNextPage: Boolean,
)

/** Holds the feed of whichever account is connected, and drops answers meant for another one. */
internal class AniListNotificationsStore(
    private val currentSession: () -> AniListSession?,
    private val fetchPage: suspend (session: AniListSession, page: Int, forceRefresh: Boolean) -> AniListNotificationsPage,
    private val onFailure: (page: Int, error: Throwable) -> Unit = { _, _ -> },
) {
    private data class ReadMarks(val clearedAtEpochSec: Long? = null, val commentNotificationId: Int? = null)

    private val _uiState = MutableStateFlow(AniListNotificationsUiState())
    val uiState: StateFlow<AniListNotificationsUiState> = _uiState.asStateFlow()

    private val loadMutex = Mutex()
    private var page = 1
    private var revalidateAfterMarkRead: AniListSession? = null
    private val readMarks = mutableMapOf<AniListSession, ReadMarks>()

    /** Opens the feed at page 1 using a recent response when available. */
    suspend fun refresh() {
        val session = currentSession()
        if (session == null) {
            _uiState.value = AniListNotificationsUiState()
            return
        }
        _uiState.update { state ->
            val own = if (state.session == session) state else emptyFeed(session)
            own.copy(isLoading = true, error = null, loadMoreError = null)
        }
        load(session, targetPage = 1)
    }

    /** Loads the next page for infinite scroll; no-op at the end, while loading, or signed out. */
    suspend fun loadMore() {
        val session = currentSession() ?: return
        val state = _uiState.value
        if (state.session != session || state.hasReachedEnd || state.items.isEmpty()) return
        if (state.isLoading || state.isLoadingMore) return
        updateFor(session) { it.copy(isLoadingMore = true, loadMoreError = null) }
        load(session, targetPage = page + 1)
    }

    /** Marks everything in the feed read locally and returns the account the server has to reset. */
    fun markAllRead(nowEpochSec: Long): AniListSession? {
        val session = currentSession() ?: return null
        val state = _uiState.value.forSession(session)
        val latestCommentId = state.items
            .filter { it.source == NotificationSource.DANTOTSU }
            .mapNotNull { it.sourceNotificationId }
            .maxOrNull()
        val lastReadCommentId = maxOf(readMarks[session]?.commentNotificationId ?: 0, latestCommentId ?: 0)
            .takeIf { it > 0 }
        readMarks[session] = ReadMarks(nowEpochSec, lastReadCommentId)
        updateFor(session) {
            it.copy(
                unreadCount = 0,
                lastClearedAtEpochSec = nowEpochSec,
                lastReadDantotsuNotificationId = lastReadCommentId,
            )
        }
        return session
    }

    fun revalidateNextRefresh(session: AniListSession) {
        revalidateAfterMarkRead = session
    }

    private suspend fun load(session: AniListSession, targetPage: Int) {
        try {
            loadMutex.withLock {
                val revalidating = targetPage == 1 && revalidateAfterMarkRead == session
                val result = fetchPage(session, targetPage, revalidating)
                // The account changed while this was loading; its own refresh is already on the way.
                if (currentSession() != session) return@withLock
                if (revalidating) revalidateAfterMarkRead = null
                val lastReadCommentId = readMarks[session]?.commentNotificationId
                updateFor(session) { state ->
                    val merged = (if (targetPage == 1) result.items else state.items + result.items)
                        .distinctBy { "${it.source}:${it.id}" }
                        .sortedWith(
                            compareByDescending<AniListNotification> { it.createdAtEpochSec ?: 0L }
                                .thenByDescending { it.id },
                        )
                        .take(MAX_ITEMS)
                    state.copy(
                        isLoaded = true,
                        items = merged,
                        unreadCount = result.unreadCount + merged.count {
                            it.source == NotificationSource.DANTOTSU &&
                                (it.sourceNotificationId ?: 0) > (lastReadCommentId ?: 0)
                        },
                        error = null,
                        hasReachedEnd = !result.hasNextPage || merged.size >= MAX_ITEMS,
                        lastReadDantotsuNotificationId = lastReadCommentId,
                    )
                }
                page = targetPage
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            onFailure(targetPage, error)
            val message = error.aniListFeedErrorMessage()
            updateFor(session) {
                if (targetPage == 1) it.copy(error = message) else it.copy(loadMoreError = message)
            }
        } finally {
            // Also runs when the screen closes mid-request, so a reopened feed is never stuck loading.
            updateFor(session) {
                if (targetPage == 1) it.copy(isLoading = false) else it.copy(isLoadingMore = false)
            }
        }
    }

    private fun emptyFeed(session: AniListSession): AniListNotificationsUiState {
        val marks = readMarks[session]
        return AniListNotificationsUiState(
            session = session,
            lastClearedAtEpochSec = marks?.clearedAtEpochSec,
            lastReadDantotsuNotificationId = marks?.commentNotificationId,
        )
    }

    private fun updateFor(
        session: AniListSession,
        transform: (AniListNotificationsUiState) -> AniListNotificationsUiState,
    ) = _uiState.update { if (it.session == session) transform(it) else it }

    private companion object {
        const val MAX_ITEMS = 200
    }
}

/**
 * The signed-in AniList account's notification feed (`Page.notifications` union + `Viewer`).
 *
 * Every query carries the stored access token, so the shared client's cache keys are already
 * viewer-scoped. The badge count is the server's `Viewer.unreadNotificationCount`; clearing it
 * uses AniList's reset argument on the notifications field.
 */
object AniListNotificationsRepository {
    private const val PAGE_SIZE = 25
    private const val FEED_CACHE_TTL_MS = 30 * 60_000L

    private val log = Logger.withTag("AniListNotifications")

    private val store = AniListNotificationsStore(
        currentSession = { AniListAuthRepository.session.value },
        fetchPage = ::fetchPage,
        onFailure = { page, error -> log.w(error) { "AniList notifications page $page failed" } },
    )
    val uiState: StateFlow<AniListNotificationsUiState> = store.uiState

    suspend fun refresh() = store.refresh()

    suspend fun loadMore() = store.loadMore()

    /**
     * Marks the whole feed read: resets the server counter via the documented Viewer argument and
     * records "now" so nothing currently in the list renders as new afterwards.
     */
    suspend fun markAllRead(nowEpochSec: Long) {
        val session = store.markAllRead(nowEpochSec) ?: return
        try {
            AniListClient.mutate(
                mutation = "query { Page(page: 1, perPage: 1) { notifications(resetNotificationCount: true) { __typename } } }",
                accessToken = session.accessToken,
            )
            AniListListRepository.updateUnreadNotificationCount(session.profileId, session.accessToken, 0)
            store.revalidateNextRefresh(session)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            log.w(error) { "AniList mark-all-read failed" }
        }
    }

    private suspend fun fetchPage(
        session: AniListSession,
        page: Int,
        forceRefresh: Boolean,
    ): AniListNotificationsPage = coroutineScope {
        val comments = if (page == 1) async { fetchCommentNotifications() } else null
        val data = AniListClient.query(
            query = PAGE_QUERY,
            variables = buildJsonObject {
                put("page", page)
                put("perPage", PAGE_SIZE)
            },
            accessToken = session.accessToken,
            forceRefresh = forceRefresh,
            cacheTtlMs = FEED_CACHE_TTL_MS,
        )
        val pageObj = data["Page"]?.jsonObject
        AniListNotificationsPage(
            items = pageObj?.get("notifications")?.jsonArray.orEmpty()
                .mapNotNull { element -> (element as? JsonObject)?.let(::parseNotification) } +
                comments?.await().orEmpty(),
            unreadCount = data["Viewer"]?.jsonObject
                ?.get("unreadNotificationCount")?.jsonPrimitive?.intOrNull ?: 0,
            hasNextPage = pageObj?.get("pageInfo")?.jsonObject
                ?.get("hasNextPage")?.jsonPrimitive?.booleanOrNull ?: false,
        )
    }

    /** Comment replies come from a separate service, which must not take the AniList feed down. */
    private suspend fun fetchCommentNotifications(): List<AniListNotification> = try {
        DantotsuCommentsApi.notifications().map(::toDantotsuNotification)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        log.w(error) { "Comment notifications failed" }
        emptyList()
    }

    private fun toDantotsuNotification(item: DantotsuCommentNotification): AniListNotification {
        val type = when (item.type) {
            4 -> "DANTOTSU_COMMENT_LIKE"
            2 -> "DANTOTSU_COMMENT_WARNING"
            3 -> "DANTOTSU_UPDATE"
            else -> "DANTOTSU_COMMENT_REPLY"
        }
        return AniListNotification(
            id = item.notificationId.toLong(),
            type = type,
            createdAtEpochSec = EpisodeReleaseDatePlatform.nowEpochMs() / 1000L,
            context = item.content,
            mediaId = item.mediaId,
            userName = item.username,
            message = item.content,
            source = NotificationSource.DANTOTSU,
            commentId = item.commentId,
            sourceNotificationId = item.notificationId,
        )
    }

    private fun parseNotification(obj: JsonObject): AniListNotification? {
        val id = obj["id"]?.jsonPrimitive?.longOrNull ?: return null
        val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: return null
        val media = obj["media"]?.jsonObject
        val mediaTitleObj = media?.get("title")?.jsonObject
        val user = obj["user"]?.jsonObject
        val thread = obj["thread"]?.jsonObject
        return AniListNotification(
            id = id,
            type = type,
            createdAtEpochSec = obj["createdAt"]?.jsonPrimitive?.longOrNull,
            context = obj["context"]?.jsonPrimitive?.contentOrNull,
            mediaId = media?.get("id")?.jsonPrimitive?.intOrNull,
            mediaTitle = (mediaTitleObj?.get("userPreferred") ?: mediaTitleObj?.get("romaji"))
                ?.jsonPrimitive?.contentOrNull,
            mediaCover = media?.get("coverImage")?.jsonObject?.get("medium")?.jsonPrimitive?.contentOrNull,
            mediaArtwork = media?.get("coverImage")?.jsonObject?.get("extraLarge")?.jsonPrimitive?.contentOrNull,
            mediaBanner = media?.get("bannerImage")?.jsonPrimitive?.contentOrNull,
            episode = obj["episode"]?.jsonPrimitive?.intOrNull,
            userId = user?.get("id")?.jsonPrimitive?.intOrNull,
            userName = user?.get("name")?.jsonPrimitive?.contentOrNull,
            userAvatar = user?.get("avatar")?.jsonObject?.get("medium")?.jsonPrimitive?.contentOrNull,
            message = obj["message"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                ?: obj["deletedMediaTitle"]?.jsonPrimitive?.contentOrNull
                ?: obj["reason"]?.jsonPrimitive?.contentOrNull,
        )
    }

    private val PAGE_QUERY = """
        query Notifications(${'$'}page: Int, ${'$'}perPage: Int) {
            Page(page: ${'$'}page, perPage: ${'$'}perPage) {
                pageInfo { hasNextPage }
                notifications {
                    ... on AiringNotification { id type createdAt episode media { id bannerImage coverImage { medium extraLarge } title { userPreferred romaji } } }
                    ... on FollowingNotification { id type createdAt user { id name avatar { medium } } }
                    ... on ActivityReplyNotification { id type createdAt activityId user { id name avatar { medium } } }
                    ... on ActivityMentionNotification { id type createdAt activityId user { id name avatar { medium } } }
                    ... on ActivityMessageNotification { id type createdAt message { id message(asHtml: false) } user { id name avatar { medium } } }
                    ... on ActivityReplySubscribedNotification { id type createdAt activityId user { id name avatar { medium } } }
                    ... on ActivityLikeNotification { id type createdAt activityId user { id name avatar { medium } } }
                    ... on ActivityReplyLikeNotification { id type createdAt activityId user { id name avatar { medium } } }
                    ... on ThreadCommentMentionNotification { id type createdAt thread { id title } user { id name avatar { medium } } }
                    ... on ThreadCommentReplyNotification { id type createdAt thread { id title } user { id name avatar { medium } } }
                    ... on ThreadCommentSubscribedNotification { id type createdAt thread { id title } user { id name avatar { medium } } }
                    ... on ThreadCommentLikeNotification { id type createdAt thread { id title } user { id name avatar { medium } } }
                    ... on ThreadLikeNotification { id type createdAt thread { id title } user { id name avatar { medium } } }
                    ... on MediaDeletionNotification { id type createdAt deletedMediaTitle }
                    ... on MediaDataChangeNotification { id type createdAt reason media { id title { userPreferred } } }
                    ... on MediaMergeNotification { id type createdAt deletedMediaTitles media { id title { userPreferred } } }
                }
            }
            Viewer { id unreadNotificationCount }
        }
    """.trimIndent()
}
