package com.nuvio.app.features.player

import androidx.media3.common.PlaybackException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StreamRecoveryTest {
    private val ready = PlayerPlaybackSnapshot(isLoading = false, positionMs = 412_000L, durationMs = 1_440_000L)
    private val empty = PlayerPlaybackSnapshot()
    private val recovery = StreamRecovery(0L)

    @Test
    fun oneMinuteOutageKeepsTheEpisodePositionAndRetriesOnReturn() {
        recovery.snapshot(ready)
        recovery.onNetworkError(0)
        for (second in 1L..60L) {
            val snapshot = recovery.snapshot(empty)
            assertEquals(ready.positionMs, snapshot.positionMs)
            assertEquals(ready.durationMs, snapshot.durationMs)
            assertEquals(StreamRecovery.Action.Wait, recovery.poll(second * 1000, false, 0) { false })
        }
        assertEquals(StreamRecovery.Action.Retry, recovery.poll(61_000, false, 0) { true })
        assertEquals(ready.positionMs, recovery.positionMs)
        recovery.snapshot(ready.copy(positionMs = 420_000L))
        assertEquals(StreamRecovery.Action.Wait, recovery.poll(200_000, false, 0) { true })
        assertEquals(420_000L, recovery.positionMs)
    }

    @Test
    fun bufferingWithoutAnErrorRetriesOnlyAfterBufferGrowthStops() {
        recovery.snapshot(ready)
        assertEquals(StreamRecovery.Action.Wait, recovery.poll(0, true, 412_000) { true })
        assertEquals(StreamRecovery.Action.Wait, recovery.poll(17_000, true, 415_000) { true })
        assertEquals(StreamRecovery.Action.Wait, recovery.poll(25_000, true, 415_000) { true })
        assertEquals(StreamRecovery.Action.Retry, recovery.poll(35_000, true, 415_000) { true })
        assertEquals(StreamRecovery.Action.Wait, recovery.poll(36_000, true, 415_000) { true })
    }

    @Test
    fun repeatedErrorsBackOffAndTerminateOnce() {
        recovery.snapshot(ready)
        recovery.onNetworkError(0)
        assertEquals(StreamRecovery.Action.Retry, recovery.poll(2_000, false, 0) { true })
        recovery.onNetworkError(3_000)
        assertEquals(StreamRecovery.Action.Wait, recovery.poll(5_000, false, 0) { true })
        assertEquals(StreamRecovery.Action.Retry, recovery.poll(7_000, false, 0) { true })
        recovery.onNetworkError(10_000)
        assertEquals(StreamRecovery.Action.GiveUp, recovery.poll(120_000, false, 0) { false })
        assertEquals(StreamRecovery.Action.Wait, recovery.poll(121_000, false, 0) { true })
        assertEquals(ready.positionMs, recovery.snapshot(empty).positionMs)
    }

    @Test
    fun explicitSeekToStartWinsOverEarlierProgress() {
        recovery.snapshot(ready)
        recovery.onSeek(0)
        assertEquals(0L, recovery.snapshot(empty).positionMs)
        assertEquals(90_000L, StreamRecovery(90_000L).snapshot(empty).positionMs)
    }

    @Test
    fun networkFailuresAreDistinctFromCredentialAndFormatErrors() {
        val io = PlaybackException.ERROR_CODE_IO_UNSPECIFIED
        assertTrue(isRecoverableNetworkError(io, IOException(SocketTimeoutException())))
        assertTrue(isRecoverableNetworkError(io, UnknownHostException()))
        assertFalse(isRecoverableNetworkError(io, SSLHandshakeException("TLS")))
        assertFalse(isRecoverableNetworkError(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, IOException()))
        assertFalse(isRecoverableNetworkError(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, IOException()))
    }
}
