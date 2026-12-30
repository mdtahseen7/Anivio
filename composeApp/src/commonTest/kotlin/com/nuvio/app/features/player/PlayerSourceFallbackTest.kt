package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerSourceFallbackTest {
    private val failing = PlaybackFailureInput(
        failure = PlaybackFailure.Error,
        isOffline = false,
        isDownload = false,
        canSwitchEngine = false,
        fallbackEnabled = true,
        sourceAutoSelected = true,
        fallbackCount = 0,
    )

    @Test
    fun `the other engine comes before the next source and the next source before the error`() {
        assertEquals(PlaybackFailureStep.SwitchEngine, nextPlaybackFailureStep(failing.copy(canSwitchEngine = true)))
        assertEquals(PlaybackFailureStep.NextSource, nextPlaybackFailureStep(failing))
        assertEquals(
            PlaybackFailureStep.ShowError,
            nextPlaybackFailureStep(failing.copy(fallbackCount = MAX_FALLBACK_SOURCES)),
        )
    }

    @Test
    fun `a source the user picked is never replaced`() {
        val picked = failing.copy(sourceAutoSelected = false)
        assertEquals(PlaybackFailureStep.ShowError, nextPlaybackFailureStep(picked))
        assertEquals(PlaybackFailureStep.SwitchEngine, nextPlaybackFailureStep(picked.copy(canSwitchEngine = true)))
        assertEquals(
            PlaybackFailureStep.ShowError,
            nextPlaybackFailureStep(picked.copy(failure = PlaybackFailure.ConnectionLost)),
        )
        assertEquals(
            PlaybackFailureStep.KeepWaiting,
            nextPlaybackFailureStep(picked.copy(failure = PlaybackFailure.SlowStart)),
        )
    }

    @Test
    fun `the setting turns the next source off`() {
        assertEquals(PlaybackFailureStep.ShowError, nextPlaybackFailureStep(failing.copy(fallbackEnabled = false)))
    }

    @Test
    fun `a download is never replaced by a stream but may change engine`() {
        val download = failing.copy(isDownload = true, isOffline = true)
        assertEquals(PlaybackFailureStep.ShowError, nextPlaybackFailureStep(download))
        assertEquals(PlaybackFailureStep.SwitchEngine, nextPlaybackFailureStep(download.copy(canSwitchEngine = true)))
    }

    @Test
    fun `without a connection the error shows at once`() {
        val offline = failing.copy(isOffline = true, canSwitchEngine = true)
        assertEquals(PlaybackFailureStep.ShowError, nextPlaybackFailureStep(offline))
        assertEquals(
            PlaybackFailureStep.ShowError,
            nextPlaybackFailureStep(offline.copy(failure = PlaybackFailure.ConnectionLost)),
        )
        assertEquals(
            PlaybackFailureStep.KeepWaiting,
            nextPlaybackFailureStep(offline.copy(failure = PlaybackFailure.SlowStart)),
        )
    }

    @Test
    fun `a lost connection or slow server skips the other engine`() {
        for (failure in listOf(PlaybackFailure.ConnectionLost, PlaybackFailure.SlowStart)) {
            assertEquals(
                PlaybackFailureStep.NextSource,
                nextPlaybackFailureStep(failing.copy(failure = failure, canSwitchEngine = true)),
            )
        }
    }

    @Test
    fun `tried sources don't come back`() {
        val a = stream("a", label = "Server A")
        val b = stream("b", label = "Server B")
        val history = SourceFallbackHistory()
        history.add(a.asTriedSource())
        assertEquals(listOf(b), history.untried(listOf(a, b)))
        history.add(b.asTriedSource())
        assertTrue(history.untried(listOf(a, b)).isEmpty())
        history.reset()
        assertEquals(listOf(a, b), history.untried(listOf(a, b)))
    }

    @Test
    fun `a tried source is recognised under a new link`() {
        val old = stream("a?token=1", label = "Server A")
        val fresh = stream("a?token=2", label = "Server A")
        val b = stream("b", label = "Server B")
        val history = SourceFallbackHistory().apply { add(old.asTriedSource()) }
        assertEquals(listOf(b), history.untried(listOf(fresh, b)))
    }

    @Test
    fun `another link of the same server is still a candidate when the tried one is listed`() {
        val first = stream("mirror1", label = "Server A")
        val second = stream("mirror2", label = "Server A")
        val history = SourceFallbackHistory().apply { add(first.asTriedSource()) }
        assertEquals(listOf(second), history.untried(listOf(first, second)))
    }

    @Test
    fun `the closest source comes first`() {
        val dub1080 = stream("1", label = "One", description = "Dub 1080p")
        val sub720 = stream("2", label = "Two", description = "Sub 720p")
        val dual1080 = stream("3", label = "Three", description = "Dual Audio 1080p")
        val sub1080 = stream("4", label = "Four", description = "Sub 1080p")
        val sub1080SameGroup = stream("5", label = "Five", description = "Sub 1080p", group = "g")

        assertEquals(
            listOf(sub1080SameGroup, sub1080, sub720, dual1080, dub1080),
            rankFallbackSources(
                listOf(dub1080, sub720, dual1080, sub1080, sub1080SameGroup),
                sourceProfile("g", "Server", "SUB 1080p"),
            ),
        )
    }

    @Test
    fun `the list order stays when nothing is known about the failed source`() {
        val streams = listOf(
            stream("1", label = "One", description = "Dub 720p"),
            stream("2", label = "Two", description = "Sub 1080p"),
        )
        assertEquals(streams, rankFallbackSources(streams, sourceProfile(null, "Server")))
    }

    @Test
    fun `audio kinds are read from common wordings`() {
        assertEquals(StreamAudioKind.Sub, streamAudioKind("Kiwi 1080p SUB"))
        assertEquals(StreamAudioKind.Sub, streamAudioKind("[Group] Show 05 (Multi-Subs)"))
        assertEquals(StreamAudioKind.Sub, streamAudioKind("Softsub HD-1"))
        assertEquals(StreamAudioKind.Dub, streamAudioKind("English_Dub"))
        assertEquals(StreamAudioKind.Dub, streamAudioKind("Dubbed 720p"))
        assertEquals(StreamAudioKind.Both, streamAudioKind("Dual-Audio FLAC"))
        assertEquals(StreamAudioKind.Both, streamAudioKind("Sub | Dub"))
        assertEquals(StreamAudioKind.Unknown, streamAudioKind("Subaru Dublin 1080p"))
    }

    @Test
    fun `a resolution is not mistaken for an episode number`() {
        assertEquals(1080, streamResolution("Show_720_[1080p]"))
        assertEquals(720, streamResolution("1280x720 AAC"))
        assertEquals(2160, streamResolution("Show 4K WEB"))
        assertNull(streamResolution("One Piece 1080"))
    }

    private fun stream(path: String, label: String, description: String? = null, group: String? = null) = StreamItem(
        name = label,
        description = description,
        url = "https://cdn.example.com/$path",
        addonName = "Addon",
        addonId = "addon",
        behaviorHints = StreamBehaviorHints(bingeGroup = group),
    )
}
