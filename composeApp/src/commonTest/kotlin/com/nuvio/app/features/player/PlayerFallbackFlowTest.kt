package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The player's own handling of a failure, with the source search replaced. */
class PlayerFallbackFlowTest {
    private val announced = mutableListOf<String>()

    private fun CoroutineScope.player(
        engine: AndroidPlaybackEngine = AndroidPlaybackEngine.ExoPlayer,
        autoSelected: Boolean = true,
        findNext: suspend PlayerScreenRuntime.(SourceProfile) -> StreamItem?,
    ): PlayerScreenRuntime {
        val runtime = PlayerScreenRuntime(playerScreenArgsForTest().copy(sourceAutoSelected = autoSelected))
        runtime.scope = this
        runtime.playerSettingsUiState = PlayerSettingsUiState(androidPlaybackEngine = engine)
        runtime.sourceFallbackServices = SourceFallbackServices(
            findNext = findNext,
            switchingText = { "Trying $it" },
            triedText = { message, count -> "$message ($count tried)" },
            announce = { announced += it },
        )
        runtime.resetIdentityStateIfNeeded()
        return runtime
    }

    private suspend fun settle() = repeat(10) { yield() }

    /** What a composition does after the source changed. */
    private fun PlayerScreenRuntime.recompose() = resetIdentityStateIfNeeded()

    @Test
    fun `a source failing at the start is replaced and keeps the resume position`() = runBlocking {
        val player = player { stream("next") }
        player.activeInitialPositionMs = 300_000L

        player.handlePlaybackFailure("broken")
        assertNull(player.errorMessage)
        assertTrue(player.playbackSnapshot.isLoading)
        settle()

        assertEquals("https://cdn.example.com/next", player.activeSourceUrl)
        assertEquals(300_000L, player.activeInitialPositionMs)
        assertTrue(player.sourceAutoSelected)
        assertFalse(player.isFallingBackToNextSource)
        assertEquals(listOf("Trying next"), announced)
    }

    @Test
    fun `a source failing midway is replaced at the same position with speed and pause kept`() = runBlocking {
        val player = player { stream("next") }
        player.initialLoadCompleted = true
        player.initialSeekApplied = true
        player.shouldPlay = false
        player.playbackSnapshot = PlayerPlaybackSnapshot(
            isLoading = false,
            durationMs = 1_400_000L,
            positionMs = 700_000L,
            playbackSpeed = 1.5f,
        )

        player.handlePlaybackFailure("gone", PlaybackFailure.ConnectionLost)
        settle()
        player.recompose()

        assertEquals("https://cdn.example.com/next", player.activeSourceUrl)
        assertEquals(700_000L, player.activeInitialPositionMs)
        assertEquals(1.5f, player.carriedPlaybackSpeed)
        assertFalse(player.shouldPlay)
    }

    @Test
    fun `the audio and subtitle choice moves to the next source`() = runBlocking {
        val player = player { stream("next") }
        player.audioTracks = listOf(
            AudioTrack(index = 0, id = "1", label = "Japanese", language = "ja", isSelected = false),
            AudioTrack(index = 1, id = "2", label = "English", language = "en", isSelected = true),
        )
        player.selectedAudioIndex = 1
        player.isUserExplicitSubtitleSelection = true

        player.handlePlaybackFailure("broken")
        settle()

        val carried = player.carriedTrackPreference
        assertEquals("en", carried?.audioLanguage)
        assertEquals("English", carried?.audioName)
        assertNull(carried?.audioTrackId)
        assertEquals(PersistedSubtitleSelectionType.DISABLED, carried?.subtitleType)
    }

    @Test
    fun `closing the sources panel leaves the search alone while a source is being replaced`() = runBlocking {
        val answer = CompletableDeferred<StreamItem?>()
        val player = player { answer.await() }
        var stops = 0

        player.handlePlaybackFailure("broken")
        settle()
        player.onSourcesPanelClosed { stops++ }
        assertEquals(0, stops)

        answer.complete(stream("next"))
        settle()
        assertEquals("https://cdn.example.com/next", player.activeSourceUrl)
        player.onSourcesPanelClosed { stops++ }
        assertEquals(1, stops)
    }

    @Test
    fun `closing the sources panel leaves the search alone during try next server and a link refresh`() = runBlocking {
        val player = player { error("must not search") }
        var stops = 0

        player.isFindingRecoverySource = true
        player.onSourcesPanelClosed { stops++ }
        player.isFindingRecoverySource = false
        val refresh = Job()
        player.credentialRefreshJob = refresh
        player.onSourcesPanelClosed { stops++ }
        assertEquals(0, stops)

        refresh.complete()
        player.onSourcesPanelClosed { stops++ }
        assertEquals(1, stops)
    }

    @Test
    fun `it stops after three more sources and says so`() = runBlocking {
        var searches = 0
        val player = player { stream("next${++searches}") }
        repeat(MAX_FALLBACK_SOURCES) {
            player.handlePlaybackFailure("broken")
            settle()
            player.recompose()
        }
        assertEquals("https://cdn.example.com/next3", player.activeSourceUrl)
        assertNull(player.errorMessage)

        player.handlePlaybackFailure("broken")
        settle()

        assertEquals(MAX_FALLBACK_SOURCES, searches)
        assertEquals("broken", player.errorMessage)
    }

    @Test
    fun `when no other source is left the error shows with the number tried`() = runBlocking {
        val sources = ArrayDeque(listOf(stream("next")))
        val player = player { sources.removeFirstOrNull() }
        player.handlePlaybackFailure("first")
        settle()
        player.recompose()
        player.handlePlaybackFailure("second")
        settle()

        assertEquals("second (1 tried)", player.errorMessage)
        assertFalse(player.isFallingBackToNextSource)
    }

    @Test
    fun `a source the user picked shows its error`() = runBlocking {
        val player = player(autoSelected = false) { error("must not search") }
        player.handlePlaybackFailure("broken")
        settle()
        assertEquals("broken", player.errorMessage)
        assertEquals("https://example.com/video.mp4", player.activeSourceUrl)
    }

    @Test
    fun `picking a source by hand during the search wins and is kept`() = runBlocking {
        val search = CompletableDeferred<StreamItem?>()
        val player = player { search.await() }
        player.handlePlaybackFailure("broken")
        settle()
        assertTrue(player.isFallingBackToNextSource)

        player.switchToSource(stream("mine"))
        search.complete(stream("next"))
        settle()
        player.recompose()

        assertEquals("https://cdn.example.com/mine", player.activeSourceUrl)
        assertFalse(player.sourceAutoSelected)
        player.handlePlaybackFailure("mine is broken")
        settle()
        assertEquals("mine is broken", player.errorMessage)
    }

    @Test
    fun `a slow source stays when it starts during the search`() = runBlocking {
        val search = CompletableDeferred<StreamItem?>()
        val player = player { search.await() }
        player.handlePlaybackFailure(message = null, failure = PlaybackFailure.SlowStart)
        settle()
        player.keepSourceIfItStarted(PlayerPlaybackSnapshot(isLoading = false, durationMs = 1_000L))
        search.complete(stream("next"))
        settle()

        assertEquals("https://example.com/video.mp4", player.activeSourceUrl)
        assertFalse(player.isFallingBackToNextSource)
    }

    @Test
    fun `a slow source without a replacement keeps loading but its later error shows`() = runBlocking {
        val player = player { null }
        player.handlePlaybackFailure(message = null, failure = PlaybackFailure.SlowStart)
        settle()
        assertNull(player.errorMessage)
        assertFalse(player.isFallingBackToNextSource)

        player.handlePlaybackFailure("broken")
        settle()
        assertEquals("broken", player.errorMessage)
    }

    @Test
    fun `auto tries the other engine once per source and starts the next source with its own engine`() = runBlocking {
        val player = player(engine = AndroidPlaybackEngine.Auto) { stream("next") }
        assertEquals(AndroidPlaybackEngine.ExoPlayer, player.activePlaybackEngine)

        player.handlePlaybackFailure("exo failed")
        settle()
        assertEquals(AndroidPlaybackEngine.Libmpv, player.activePlaybackEngine)
        assertEquals("https://example.com/video.mp4", player.activeSourceUrl)
        assertNull(player.errorMessage)

        player.handlePlaybackFailure("mpv failed")
        settle()
        player.recompose()
        assertEquals("https://cdn.example.com/next", player.activeSourceUrl)
        assertEquals(AndroidPlaybackEngine.ExoPlayer, player.activePlaybackEngine)

        player.handlePlaybackFailure("exo failed again")
        assertEquals(AndroidPlaybackEngine.Libmpv, player.activePlaybackEngine)
    }

    @Test
    fun `an engine the user chose is not switched back and stays for the next source`() = runBlocking {
        val player = player(engine = AndroidPlaybackEngine.Auto) { stream("next") }
        player.switchPlaybackEngine()
        assertEquals(AndroidPlaybackEngine.Libmpv, player.playbackEngineOverride)

        player.handlePlaybackFailure("mpv failed")
        settle()
        player.recompose()

        assertEquals("https://cdn.example.com/next", player.activeSourceUrl)
        assertEquals(AndroidPlaybackEngine.Libmpv, player.activePlaybackEngine)
    }

    @Test
    fun `another episode starts with a clean slate`() = runBlocking {
        val player = player { stream("next") }
        player.handlePlaybackFailure("broken")
        settle()
        player.recompose()
        assertEquals(1, player.sourceFallbackHistory.fallbackCount)

        player.activeVideoId = "tt7654321"
        player.recompose()

        assertEquals(0, player.sourceFallbackHistory.fallbackCount)
    }

    private fun stream(path: String) = StreamItem(
        name = path,
        url = "https://cdn.example.com/$path",
        addonName = "Addon",
        addonId = "addon",
    )
}
