package com.nuvio.app.features.details

import com.nuvio.app.features.anilist.AniListFeedPhase
import com.nuvio.app.features.anilist.AniListSession
import com.nuvio.app.features.details.components.DantotsuCommentSort
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DantotsuCommentsStoreTest {
    private val first = AniListSession(profileId = 1, accessToken = "one")
    private val second = AniListSession(profileId = 2, accessToken = "two")
    private var session: AniListSession? = first
    private val service = FakeService()

    private fun TestScope.store() = DantotsuCommentsStore(service, { session }, backgroundScope)

    private fun comment(id: Int, text: String = "text $id") =
        DantotsuComment(id = id, userId = "7", mediaId = 1, content = text, timestamp = "", username = "Someone")

    private inner class FakeService : DantotsuCommentsService {
        var load: suspend (mediaId: Int, page: Int, sort: DantotsuCommentSort) -> DantotsuCommentPage =
            { _, _, _ -> DantotsuCommentPage(listOf(comment(1)), 1) }
        var create: suspend (AniListSession, String) -> DantotsuComment = { _, text -> comment(99, text) }
        val createdAs = mutableListOf<AniListSession>()

        override suspend fun comments(mediaId: Int, page: Int, sort: DantotsuCommentSort) = load(mediaId, page, sort)
        override suspend fun replies(commentId: Int) = emptyList<DantotsuComment>()
        override suspend fun create(
            session: AniListSession, mediaId: Int, content: String, parentCommentId: Int?, tag: Int?,
        ): DantotsuComment {
            createdAs += session
            return create(session, content)
        }
        override suspend fun edit(commentId: Int, content: String) = true
        override suspend fun delete(commentId: Int) = true
        override suspend fun vote(commentId: Int, score: Int): Boolean = throw Exception("timeout")
        override suspend fun report(commentId: Int, reason: String) = true
        override suspend fun ban(username: String) = true
        override fun cachedUser() = DantotsuUser(id = "7", username = "Me")
    }

    @Test
    fun `a connected account goes from loading to ready and never to not connected`() = runTest {
        val store = store()
        assertEquals(AniListFeedPhase.LOADING, store.uiState.value.forTitle(1, session).phase)
        store.start(1)
        assertEquals(AniListFeedPhase.LOADING, store.uiState.value.phase)
        runCurrent()
        assertEquals(AniListFeedPhase.READY, store.uiState.value.phase)
        assertEquals("Me", store.uiState.value.signedInUser?.username)
    }

    @Test
    fun `only a missing account is not connected`() = runTest {
        session = null
        service.load = { _, _, _ -> error("must not load") }
        val store = store()
        store.start(1)
        runCurrent()
        assertEquals(AniListFeedPhase.NOT_CONNECTED, store.uiState.value.phase)
        assertFalse(store.post(1, "hello"))
    }

    @Test
    fun `offline shows a failure and still lets the user write and post`() = runTest {
        service.load = { _, _, _ -> throw Exception("timeout") }
        val store = store()
        store.start(1)
        runCurrent()
        assertEquals(AniListFeedPhase.FAILED, store.uiState.value.phase)
        assertContains(store.uiState.value.errorMessage.orEmpty(), "Check your connection")
        assertTrue(store.post(1, "hello"))
    }

    @Test
    fun `a rejected sign in says to reconnect`() = runTest {
        service.load = { _, _, _ -> throw DantotsuSignInRejectedException() }
        val store = store()
        store.start(1)
        runCurrent()
        assertContains(store.uiState.value.errorMessage.orEmpty(), "reconnect AniList")
    }

    @Test
    fun `signing in and out while the page is open`() = runTest {
        session = null
        val store = store()
        store.start(1)
        assertEquals(AniListFeedPhase.NOT_CONNECTED, store.uiState.value.phase)
        session = first
        store.start(1)
        runCurrent()
        assertEquals(AniListFeedPhase.READY, store.uiState.value.phase)
        session = null
        store.start(1)
        assertEquals(AniListFeedPhase.NOT_CONNECTED, store.uiState.value.phase)
        assertTrue(store.uiState.value.comments.isEmpty())
    }

    @Test
    fun `a late answer for the previous profile is dropped`() = runTest {
        val slow = CompletableDeferred<DantotsuCommentPage>()
        service.load = { _, _, _ -> if (session == first) slow.await() else DantotsuCommentPage(listOf(comment(2)), 1) }
        val store = store()
        store.start(1)
        runCurrent()
        session = second
        store.start(1)
        slow.complete(DantotsuCommentPage(listOf(comment(1)), 1))
        runCurrent()
        assertEquals(listOf(2), store.uiState.value.comments.map { it.id })
    }

    @Test
    fun `a late answer for the previous title is dropped`() = runTest {
        val slow = CompletableDeferred<DantotsuCommentPage>()
        service.load = { media, _, _ -> if (media == 1) slow.await() else DantotsuCommentPage(listOf(comment(2)), 1) }
        val store = store()
        store.start(1)
        runCurrent()
        store.start(2)
        slow.complete(DantotsuCommentPage(listOf(comment(1)), 1))
        runCurrent()
        assertEquals(listOf(2), store.uiState.value.comments.map { it.id })
    }

    @Test
    fun `changing the order while loading shows the new order`() = runTest {
        val slow = CompletableDeferred<DantotsuCommentPage>()
        service.load = { _, _, sort ->
            if (sort == DantotsuCommentSort.NEWEST) slow.await() else DantotsuCommentPage(listOf(comment(3)), 1)
        }
        val store = store()
        store.start(1)
        runCurrent()
        store.setSort(DantotsuCommentSort.OLDEST)
        runCurrent()
        assertEquals(listOf(3), store.uiState.value.comments.map { it.id })
        assertFalse(store.uiState.value.isLoading)
        assertNull(store.uiState.value.errorMessage)
    }

    @Test
    fun `posting while loading keeps the composer connected`() = runTest {
        service.load = { _, _, _ -> CompletableDeferred<DantotsuCommentPage>().await() }
        val answer = CompletableDeferred<DantotsuComment>()
        service.create = { _, _ -> answer.await() }
        val store = store()
        store.start(1)
        val posted = async { store.post(1, "hello") }
        runCurrent()
        assertTrue(store.uiState.value.isPosting)
        assertTrue(store.uiState.value.phase != AniListFeedPhase.NOT_CONNECTED)
        assertFalse(store.post(1, "twice"))
        answer.complete(comment(99, "hello"))
        assertTrue(posted.await())
        assertFalse(store.uiState.value.isPosting)
        assertEquals("hello", store.uiState.value.comments.first().content)
    }

    @Test
    fun `a failed post reports back so the text is kept`() = runTest {
        service.create = { _, _ -> throw Exception("timeout") }
        val store = store()
        store.start(1)
        runCurrent()
        assertFalse(store.post(1, "hello"))
        assertContains(store.uiState.value.postError.orEmpty(), "Check your connection")
        assertNull(store.uiState.value.errorMessage)
        assertEquals(1, store.uiState.value.comments.size)
        service.create = { _, text -> comment(99, text) }
        assertTrue(store.post(1, "hello"))
        assertNull(store.uiState.value.postError)
    }

    @Test
    fun `a post goes out as the account that wrote it and only to its own title`() = runTest {
        val answer = CompletableDeferred<DantotsuComment>()
        service.create = { _, _ -> answer.await() }
        val store = store()
        store.start(1)
        runCurrent()
        assertFalse(store.post(2, "wrong title"))
        val posted = async { store.post(1, "hello") }
        runCurrent()
        session = second
        store.start(1)
        answer.complete(comment(99, "hello"))
        assertTrue(posted.await())
        runCurrent()
        assertEquals(listOf(first), service.createdAs)
        assertEquals(listOf(1), store.uiState.value.comments.map { it.id })
    }

    @Test
    fun `a reply lands under its parent and leaves the other replies to load`() = runTest {
        service.load = { _, _, _ -> DantotsuCommentPage(listOf(comment(1).copy(replyCount = 3)), 1) }
        val store = store()
        store.start(1)
        runCurrent()
        store.post(1, "hi", parentCommentId = 1)
        val parent = store.uiState.value.comments.single()
        assertEquals(4, parent.replyCount)
        assertEquals("hi", parent.replies.single().content)
    }

    @Test
    fun `a failed vote keeps the comments`() = runTest {
        val store = store()
        store.start(1)
        runCurrent()
        store.vote(1, 1)
        runCurrent()
        assertEquals(AniListFeedPhase.READY, store.uiState.value.phase)
        assertTrue(store.uiState.value.errorMessage != null)
    }
}
