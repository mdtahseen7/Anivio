package com.nuvio.app.features.anilist

import com.nuvio.app.core.anilist.AniListSignInRejectedException
import com.nuvio.app.core.anilist.isAniListSignInRejection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AniListNotificationsStoreTest {
    private val first = AniListSession(profileId = 1, accessToken = "one")
    private val second = AniListSession(profileId = 2, accessToken = "two")
    private var session: AniListSession? = first

    private fun page(vararg ids: Long, hasNext: Boolean = false) = AniListNotificationsPage(
        items = ids.map { AniListNotification(id = it, type = "AIRING", createdAtEpochSec = it) },
        unreadCount = 0,
        hasNextPage = hasNext,
    )

    private fun store(fetch: suspend (AniListSession, Int) -> AniListNotificationsPage) =
        AniListNotificationsStore(currentSession = { session }, fetchPage = { account, page, _ -> fetch(account, page) })

    @Test
    fun `a connected account never sees the connect message before anything has loaded`() {
        val state = AniListNotificationsUiState().forSession(first)
        assertEquals(AniListFeedPhase.LOADING, state.phase)
    }

    @Test
    fun `without an account the connect message shows and nothing is requested`() = runTest {
        session = null
        val store = store { _, _ -> error("must not load") }
        store.refresh()
        assertEquals(AniListFeedPhase.NOT_CONNECTED, store.uiState.value.phase)
    }

    @Test
    fun `loading then ready`() = runTest {
        val answer = CompletableDeferred<AniListNotificationsPage>()
        val store = store { _, _ -> answer.await() }
        launch { store.refresh() }
        runCurrent()
        assertEquals(AniListFeedPhase.LOADING, store.uiState.value.phase)
        answer.complete(page(1, 2))
        runCurrent()
        assertEquals(AniListFeedPhase.READY, store.uiState.value.phase)
        assertEquals(listOf(2L, 1L), store.uiState.value.items.map { it.id })
    }

    @Test
    fun `an empty feed is ready and not failed`() = runTest {
        val store = store { _, _ -> page() }
        store.refresh()
        assertEquals(AniListFeedPhase.READY, store.uiState.value.phase)
    }

    @Test
    fun `a failed load offers a retry and the retry recovers`() = runTest {
        var offline = true
        val store = store { _, _ -> if (offline) throw Exception("timeout") else page(1) }
        store.refresh()
        assertEquals(AniListFeedPhase.FAILED, store.uiState.value.phase)
        assertContains(store.uiState.value.error.orEmpty(), "Check your connection")
        offline = false
        store.refresh()
        assertEquals(AniListFeedPhase.READY, store.uiState.value.phase)
        assertNull(store.uiState.value.error)
    }

    @Test
    fun `a failed refresh keeps the earlier notifications`() = runTest {
        var offline = false
        val store = store { _, _ -> if (offline) throw Exception("timeout") else page(1) }
        store.refresh()
        offline = true
        store.refresh()
        assertEquals(AniListFeedPhase.READY, store.uiState.value.phase)
        assertEquals(1, store.uiState.value.items.size)
        assertTrue(store.uiState.value.error != null)
    }

    @Test
    fun `a rejected token asks to reconnect instead of blaming the connection`() = runTest {
        val store = store { _, _ -> throw AniListSignInRejectedException("Invalid token") }
        store.refresh()
        assertEquals(AniListFeedPhase.FAILED, store.uiState.value.phase)
        assertContains(store.uiState.value.error.orEmpty(), "Reconnect")
        assertTrue(isAniListSignInRejection(400, "Invalid token"))
        assertTrue(isAniListSignInRejection(401, null))
        assertFalse(isAniListSignInRejection(400, "Validation error"))
    }

    @Test
    fun `switching profile hides the old feed at once and drops its late answer`() = runTest {
        val slow = CompletableDeferred<AniListNotificationsPage>()
        val store = store { account, _ -> if (account == first) slow.await() else page(20) }
        launch { store.refresh() }
        runCurrent()
        session = second
        assertEquals(AniListFeedPhase.LOADING, store.uiState.value.forSession(session).phase)
        launch { store.refresh() }
        slow.complete(page(10))
        runCurrent()
        assertEquals(listOf(20L), store.uiState.value.items.map { it.id })
        assertEquals(2, store.uiState.value.profileId)
    }

    @Test
    fun `a late failure of the old account does not reach the new one`() = runTest {
        val slow = CompletableDeferred<AniListNotificationsPage>()
        val store = store { account, _ -> if (account == first) slow.await() else page(20) }
        launch { store.refresh() }
        runCurrent()
        session = second
        launch { store.refresh() }
        slow.completeExceptionally(Exception("timeout"))
        runCurrent()
        assertNull(store.uiState.value.error)
        assertEquals(listOf(20L), store.uiState.value.items.map { it.id })
    }

    @Test
    fun `signing out while loading shows the connect message and clears the feed`() = runTest {
        val slow = CompletableDeferred<AniListNotificationsPage>()
        val store = store { _, _ -> slow.await() }
        launch { store.refresh() }
        runCurrent()
        session = null
        store.refresh()
        slow.complete(page(1))
        runCurrent()
        assertEquals(AniListFeedPhase.NOT_CONNECTED, store.uiState.value.phase)
        assertTrue(store.uiState.value.items.isEmpty())
    }

    @Test
    fun `closing the screen mid load does not leave it stuck`() = runTest {
        val store = store { _, _ -> CompletableDeferred<AniListNotificationsPage>().await() }
        val job = launch { store.refresh() }
        runCurrent()
        job.cancel()
        runCurrent()
        assertFalse(store.uiState.value.isLoading)
        assertEquals(AniListFeedPhase.LOADING, store.uiState.value.phase)
    }

    @Test
    fun `more pages append and a failed one can be tried again`() = runTest {
        var fail = true
        val store = store { _, page ->
            when {
                page == 1 -> page(9, 8, hasNext = true)
                fail -> throw Exception("timeout")
                else -> page(8, 7)
            }
        }
        store.refresh()
        store.loadMore()
        assertTrue(store.uiState.value.loadMoreError != null)
        assertNull(store.uiState.value.error)
        fail = false
        store.loadMore()
        assertEquals(listOf(9L, 8L, 7L), store.uiState.value.items.map { it.id })
        assertNull(store.uiState.value.loadMoreError)
        assertTrue(store.uiState.value.hasReachedEnd)
    }

    @Test
    fun `read marks belong to one account and survive switching back`() = runTest {
        val store = store { _, _ -> page(5) }
        store.refresh()
        assertEquals(first, store.markAllRead(nowEpochSec = 100))
        session = second
        store.refresh()
        assertTrue(store.uiState.value.isNew(store.uiState.value.items.single()))
        session = first
        store.refresh()
        assertFalse(store.uiState.value.isNew(store.uiState.value.items.single()))
    }

    @Test
    fun `the token stays out of printed state`() {
        assertFalse(AniListNotificationsUiState(session = first).toString().contains("one"))
    }
}
