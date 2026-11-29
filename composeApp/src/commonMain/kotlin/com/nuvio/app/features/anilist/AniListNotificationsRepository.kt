package com.nuvio.app.features.anilist

import com.nuvio.app.core.anilist.AniListClient
import com.nuvio.app.features.details.DantotsuCommentNotification
import com.nuvio.app.features.details.DantotsuCommentsApi
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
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
    val isAuthenticated: Boolean = false,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val items: List<AniListNotification> = emptyList(),
    /** Authoritative unread badge from `Viewer.unreadNotificationCount`. */
    val unreadCount: Int = 0,
    /** Epoch seconds of the newest notification the user has seen in-app. */
    val lastClearedAtEpochSec: Long? = null,
    val error: String? = null,
    /** True once `hasNextPage` came back false — no more pages to load. */
    val hasReachedEnd: Boolean = false,
    val lastReadDantotsuNotificationId: Int? = null,
) {
    fun isNew(item: AniListNotification): Boolean {
        if (item.source == NotificationSource.DANTOTSU) {
            return item.sourceNotificationId != null &&
                item.sourceNotificationId > (lastReadDantotsuNotificationId ?: 0)
        }
        val cleared = lastClearedAtEpochSec ?: return item.createdAtEpochSec != null
        return (item.createdAtEpochSec ?: 0L) > cleared
    }
}

/**
 * The signed-in AniList account's notification feed (`Page.notifications` union + `Viewer`).
 *
 * Every query carries the stored access token, so the shared client's cache keys are already
 * viewer-scoped. The badge count is the server's `Viewer.unreadNotificationCount`; clearing it
 * uses the documented `Viewer(resetNotificationCount: true)` read (a query, not a mutation).
 */
object AniListNotificationsRepository {
    private const val PAGE_SIZE = 25
    private const val MAX_ITEMS = 200

    private val log = Logger.withTag("AniListNotifications")
    private val json = Json { ignoreUnknownKeys = true }

    private val _uiState = MutableStateFlow(AniListNotificationsUiState())
    val uiState: StateFlow<AniListNotificationsUiState> = _uiState.asStateFlow()

    private val loadMutex = Mutex()
    private var page = 1
    private var lastReadDantotsuNotificationId: Int? = null

    /** Home only needs the badge. The feed and comment notifications load when it is opened. */
    suspend fun refreshBadge() {
        val token = AniListAuthRepository.accessTokenOrNull()
        if (token == null) {
            _uiState.value = AniListNotificationsUiState()
            return
        }
        loadMutex.withLock {
            try {
                val data = AniListClient.query(
                    query = "query { Viewer { id unreadNotificationCount } }",
                    accessToken = token,
                )
                if (AniListAuthRepository.accessTokenOrNull() != token) return@withLock
                val unread = data["Viewer"]?.jsonObject
                    ?.get("unreadNotificationCount")?.jsonPrimitive?.intOrNull ?: return@withLock
                val state = _uiState.value
                val unreadComments = state.items.count { it.source == NotificationSource.DANTOTSU && state.isNew(it) }
                _uiState.value = state.copy(isAuthenticated = true, unreadCount = unread + unreadComments)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log.d { "AniList badge refresh deferred: ${error::class.simpleName}" }
            }
        }
    }

    /**
     * Opens the feed: resets to page 1, refetches, and refreshes the badge. Cheap enough to run
     * on every screen open; cached within [AniListClient]'s normal TTL otherwise.
     */
    suspend fun refresh() {
        val token = AniListAuthRepository.accessTokenOrNull()
        if (token == null) {
            _uiState.value = AniListNotificationsUiState()
            return
        }
        page = 1
        _uiState.value = _uiState.value.copy(isLoading = true, error = null)
        loadPage(token, targetPage = 1)
    }

    /** Loads the next page for infinite scroll; no-op at the end, while loading, or signed out. */
    suspend fun loadMore() {
        val token = AniListAuthRepository.accessTokenOrNull() ?: return
        val state = _uiState.value
        if (state.hasReachedEnd || state.isLoading || state.isLoadingMore || state.items.isEmpty()) return
        _uiState.value = state.copy(isLoadingMore = true)
        loadPage(token, targetPage = page + 1)
    }

    /**
     * Marks the whole feed read: resets the server counter via the documented Viewer argument and
     * records "now" so nothing currently in the list renders as new afterwards.
     */
    suspend fun markAllRead(nowEpochSec: Long) {
        val token = AniListAuthRepository.accessTokenOrNull() ?: return
        val latestCommentNotificationId = _uiState.value.items
            .filter { it.source == NotificationSource.DANTOTSU }
            .mapNotNull { it.sourceNotificationId }
            .maxOrNull()
        lastReadDantotsuNotificationId = maxOf(
            lastReadDantotsuNotificationId ?: 0,
            latestCommentNotificationId ?: 0,
        ).takeIf { it > 0 }
        _uiState.value = _uiState.value.copy(
            unreadCount = 0,
            lastClearedAtEpochSec = nowEpochSec,
            lastReadDantotsuNotificationId = lastReadDantotsuNotificationId,
        )
        try {
            AniListClient.query(
                query = "query { Viewer { id unreadNotificationCount(resetNotificationCount: true) } }",
                forceRefresh = true,
                accessToken = token,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            log.w(error) { "AniList mark-all-read failed" }
        }
    }

    private suspend fun loadPage(token: String, targetPage: Int, forceRefresh: Boolean = false) {
        loadMutex.withLock {
            try {
                val data = AniListClient.query(
                    query = PAGE_QUERY,
                    variables = buildJsonObject {
                        put("page", targetPage)
                        put("perPage", PAGE_SIZE)
                    },
                    accessToken = token,
                    forceRefresh = forceRefresh,
                )
                val unread = data["Viewer"]?.jsonObject
                    ?.get("unreadNotificationCount")?.jsonPrimitive?.intOrNull ?: 0
                val pageObj = data["Page"]?.jsonObject
                val hasNext = pageObj?.get("pageInfo")?.jsonObject
                    ?.get("hasNextPage")?.jsonPrimitive?.booleanOrNull ?: false
                val parsed = pageObj?.get("notifications")?.jsonArray.orEmpty()
                    .mapNotNull { element -> (element as? JsonObject)?.let(::parseNotification) }
                val commentNotifications = if (targetPage == 1) {
                    runCatching { DantotsuCommentsApi.notifications() }
                        .getOrDefault(emptyList())
                        .map(::toDantotsuNotification)
                } else {
                    emptyList()
                }
                val unreadComments = commentNotifications.count { notification ->
                    notification.sourceNotificationId != null &&
                        notification.sourceNotificationId > (lastReadDantotsuNotificationId ?: 0)
                }

                val existing = _uiState.value.items
                val merged = (if (targetPage == 1) parsed + commentNotifications else existing + parsed)
                    .distinctBy { "${it.source}:$it.id" }
                    .sortedWith(compareByDescending<AniListNotification> { it.createdAtEpochSec ?: 0L }
                        .thenByDescending { it.id })
                    .take(MAX_ITEMS)
                page = targetPage
                _uiState.value = _uiState.value.copy(
                    isAuthenticated = true,
                    isLoading = false,
                    isLoadingMore = false,
                    items = merged,
                    unreadCount = unread + unreadComments,
                    error = null,
                    hasReachedEnd = !hasNext || merged.size >= MAX_ITEMS,
                    lastReadDantotsuNotificationId = lastReadDantotsuNotificationId,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                log.w(error) { "AniList notifications page $targetPage failed" }
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    isLoadingMore = false,
                    error = error.message?.takeIf { it.isNotBlank() } ?: "Failed to load notifications",
                )
            }
        }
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
                    ... on AiringNotification { id type createdAt episode media { id bannerImage coverImage { medium } title { userPreferred romaji } } }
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
