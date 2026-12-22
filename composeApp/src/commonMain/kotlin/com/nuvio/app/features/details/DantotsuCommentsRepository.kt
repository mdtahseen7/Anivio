package com.nuvio.app.features.details

import co.touchlab.kermit.Logger
import com.nuvio.app.features.anilist.AniListAuthRepository
import com.nuvio.app.features.anilist.AniListFeedPhase
import com.nuvio.app.features.anilist.AniListSession
import com.nuvio.app.features.anilist.aniListFeedPhase
import com.nuvio.app.features.details.components.DantotsuCommentSort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DantotsuCommentsUiState(
    val mediaId: Int? = null,
    /** The account these comments were loaded for; null when AniList isn't connected. */
    val session: AniListSession? = null,
    val comments: List<DantotsuComment> = emptyList(),
    val totalPages: Int = 0,
    val page: Int = 0,
    val sort: DantotsuCommentSort = DantotsuCommentSort.NEWEST,
    val isLoading: Boolean = false,
    /** True once the first page has arrived, even if it was empty. */
    val isLoaded: Boolean = false,
    val isLoadingMore: Boolean = false,
    val isPosting: Boolean = false,
    val errorMessage: String? = null,
    /** Why the last comment wasn't posted. Shown at the composer, which keeps the text. */
    val postError: String? = null,
    val signedInUser: DantotsuUser? = null,
    val replyingTo: DantotsuComment? = null,
) {
    val phase: AniListFeedPhase
        get() = aniListFeedPhase(
            isConnected = session != null,
            isLoading = isLoading,
            isLoaded = isLoaded,
            hasItems = comments.isNotEmpty(),
            hasError = errorMessage != null,
        )

    /** These comments as this title and account should see them, or an empty state still to load. */
    fun forTitle(mediaId: Int, session: AniListSession?): DantotsuCommentsUiState =
        if (this.mediaId == mediaId && this.session == session) this
        else DantotsuCommentsUiState(mediaId = mediaId, session = session)
}

internal object DantotsuCommentsRepository : DantotsuCommentsStore(
    service = DantotsuCommentsApi,
    currentSession = { AniListAuthRepository.session.value },
    scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
)

internal open class DantotsuCommentsStore(
    private val service: DantotsuCommentsService,
    private val currentSession: () -> AniListSession?,
    private val scope: CoroutineScope,
) {
    private val log = Logger.withTag("DantotsuComments")
    private val _uiState = MutableStateFlow(DantotsuCommentsUiState())
    val uiState: StateFlow<DantotsuCommentsUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    /** Shows [mediaId]'s comments for the connected account. Call again when the account changes. */
    fun start(mediaId: Int) {
        val session = currentSession()
        val current = _uiState.value
        val isSame = current.mediaId == mediaId && current.session == session
        if (isSame && (session == null || current.isLoaded || current.isLoading)) return
        loadJob?.cancel()
        _uiState.value = DantotsuCommentsUiState(
            mediaId = mediaId,
            session = session,
            sort = if (current.mediaId == mediaId) current.sort else DantotsuCommentSort.NEWEST,
        )
        refresh()
    }

    fun setSort(sort: DantotsuCommentSort) {
        if (_uiState.value.sort == sort) return
        _uiState.update {
            it.copy(sort = sort, comments = emptyList(), page = 0, totalPages = 0, isLoaded = false)
        }
        refresh()
    }

    fun refresh() {
        val request = _uiState.value
        val mediaId = request.mediaId ?: return
        if (request.session == null) return
        loadJob?.cancel()
        // Set before launching, so the screen never shows an empty list between the two.
        _uiState.update { it.copy(isLoading = true, isLoadingMore = false, errorMessage = null) }
        loadJob = scope.launch {
            attempt(request, onError = { copy(isLoading = false, errorMessage = it) }) {
                val page = service.comments(mediaId, page = 0, sort = request.sort)
                updateFor(request) {
                    it.copy(
                        comments = page.comments,
                        totalPages = page.totalPages,
                        page = 0,
                        isLoading = false,
                        isLoaded = true,
                        signedInUser = service.cachedUser(),
                    )
                }
            }
        }
    }

    fun loadMore() {
        val request = _uiState.value
        val mediaId = request.mediaId ?: return
        if (request.isLoadingMore || request.isLoading || request.totalPages <= request.page + 1) return
        _uiState.update { it.copy(isLoadingMore = true) }
        loadJob = scope.launch {
            attempt(request, onError = { copy(isLoadingMore = false, errorMessage = it) }) {
                val page = service.comments(mediaId, request.page + 1, request.sort)
                updateFor(request) {
                    it.copy(
                        comments = (it.comments + page.comments).distinctBy(DantotsuComment::id),
                        page = request.page + 1,
                        totalPages = page.totalPages,
                        isLoadingMore = false,
                    )
                }
            }
        }
    }

    /**
     * Posts a comment and returns whether it went through, so the composer clears its text only then.
     * The request keeps going if the caller is cancelled.
     */
    suspend fun post(
        mediaId: Int,
        content: String,
        parentCommentId: Int? = null,
        tag: Int? = null,
    ): Boolean {
        val request = _uiState.value
        if (request.mediaId != mediaId) return false
        val session = request.session ?: return false
        val clean = content.trim()
        if (clean.isBlank() || clean.length > 300 || request.isPosting) return false
        _uiState.update { it.copy(isPosting = true, postError = null) }
        return scope.async {
            var posted = false
            attempt(request, onError = { copy(isPosting = false, postError = it) }) {
                val comment = service.create(
                    session = session,
                    mediaId = mediaId,
                    content = clean,
                    parentCommentId = parentCommentId,
                    tag = tag,
                )
                posted = true
                updateFor(request, anySort = true) {
                    val updated = if (parentCommentId == null) {
                        it.copy(comments = listOf(comment) + it.comments)
                    } else {
                        it.withComment(parentCommentId) { parent ->
                            parent.copy(replyCount = parent.replyCount + 1, replies = parent.replies + comment)
                        }
                    }
                    updated.copy(isPosting = false, signedInUser = service.cachedUser() ?: it.signedInUser)
                }
            }
            posted
        }.await()
    }

    fun edit(commentId: Int, content: String) {
        val clean = content.trim()
        if (clean.isBlank() || clean.length > 300) return
        act { request ->
            if (service.edit(commentId, clean)) updateComment(request, commentId) { it.copy(content = clean) }
        }
    }

    fun delete(commentId: Int) = act { request ->
        if (service.delete(commentId)) {
            updateComment(request, commentId) { it.copy(deleted = true, content = "Comment deleted") }
        }
    }

    fun vote(commentId: Int, score: Int) {
        if (score !in -1..1 || score == 0) return
        act { request ->
            if (service.vote(commentId, score)) updateComment(request, commentId) { comment ->
                val previous = comment.userVoteType ?: 0
                val nextTotal = comment.totalVotes + when {
                    previous == score -> -score
                    previous == 0 -> score
                    else -> score * 2
                }
                comment.copy(
                    userVoteType = if (previous == score) null else score,
                    totalVotes = nextTotal,
                )
            }
        }
    }

    fun loadReplies(commentId: Int) = act { request ->
        val replies = service.replies(commentId)
        updateComment(request, commentId) {
            it.copy(replies = replies, replyCount = maxOf(it.replyCount, replies.size))
        }
    }

    fun report(commentId: Int, reason: String) = act { service.report(commentId, reason) }

    fun ban(username: String) = act { service.ban(username) }

    fun clearError() = _uiState.update { it.copy(errorMessage = null) }

    fun setReplyingTo(comment: DantotsuComment?) {
        _uiState.update { it.copy(replyingTo = comment) }
    }

    private fun act(block: suspend (request: DantotsuCommentsUiState) -> Unit) {
        val request = _uiState.value
        scope.launch {
            attempt(request, onError = { copy(errorMessage = it) }) { block(request) }
        }
    }

    private suspend fun attempt(
        request: DantotsuCommentsUiState,
        onError: DantotsuCommentsUiState.(message: String) -> DantotsuCommentsUiState,
        block: suspend () -> Unit,
    ) {
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            log.w(error) { "Comments request failed" }
            updateFor(request, anySort = true) { it.onError(error.commentsErrorMessage()) }
        }
    }

    /** Applies an answer only while its title and account are still the ones on screen. */
    private fun updateFor(
        request: DantotsuCommentsUiState,
        anySort: Boolean = false,
        transform: (DantotsuCommentsUiState) -> DantotsuCommentsUiState,
    ) {
        if (currentSession() != request.session) return
        _uiState.update { state ->
            val isCurrent = state.mediaId == request.mediaId &&
                state.session == request.session &&
                (anySort || state.sort == request.sort)
            if (isCurrent) transform(state) else state
        }
    }

    private fun updateComment(
        request: DantotsuCommentsUiState,
        id: Int,
        transform: (DantotsuComment) -> DantotsuComment,
    ) = updateFor(request, anySort = true) { it.withComment(id, transform) }

    private fun DantotsuCommentsUiState.withComment(
        id: Int,
        transform: (DantotsuComment) -> DantotsuComment,
    ): DantotsuCommentsUiState = copy(
        comments = comments.map { parent ->
            when {
                parent.id == id -> transform(parent)
                parent.replies.any { it.id == id } -> parent.copy(
                    replies = parent.replies.map { reply -> if (reply.id == id) transform(reply) else reply },
                )
                else -> parent
            }
        },
    )
}
