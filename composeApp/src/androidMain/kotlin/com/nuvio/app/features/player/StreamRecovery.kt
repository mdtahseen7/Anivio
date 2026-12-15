package com.nuvio.app.features.player

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import java.io.EOFException
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal fun isRecoverableNetworkError(errorCode: Int, cause: Throwable?): Boolean {
    val causes = generateSequence(cause) { it.cause }.take(8).toList()
    val httpError = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
    if (httpError != null) return httpError.responseCode in setOf(408, 502, 503, 504)
    if (causes.any { it is SSLException }) return false
    return when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> true
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> causes.any {
            it is SocketException || it is UnknownHostException || it is InterruptedIOException ||
                it is EOFException || it is HttpDataSource.HttpDataSourceException
        }
        else -> false
    }
}

/** One playback session. All times use the monotonic clock from the player loop. */
internal class StreamRecovery(initialPositionMs: Long) {
    enum class Action { Wait, Retry, GiveUp }

    var positionMs = initialPositionMs.coerceAtLeast(0L)
        private set
    private var durationMs = 0L
    private var hasBeenReady = false
    val canResume: Boolean get() = hasBeenReady || positionMs > 0L
    private var startedAt: Long? = null
    private var lastBufferGrowth = 0L
    private var bufferedUntil = 0L
    private var retryAt: Long? = null
    private var attempts = 0
    private var wasOffline = false
    private var stopped = false

    fun onSeek(targetMs: Long) {
        positionMs = targetMs.coerceAtLeast(0L)
        bufferedUntil = 0L
    }

    fun snapshot(raw: PlayerPlaybackSnapshot): PlayerPlaybackSnapshot {
        if (!raw.isLoading) {
            hasBeenReady = true
            positionMs = raw.positionMs
            durationMs = raw.durationMs
            onSourceReload()
            return raw
        }
        if (raw.positionMs > 0L) positionMs = raw.positionMs
        return raw.copy(
            positionMs = positionMs,
            durationMs = raw.durationMs.takeIf { it > 0L } ?: durationMs,
            bufferedPositionMs = maxOf(raw.bufferedPositionMs, positionMs),
        )
    }

    fun onNetworkError(now: Long) {
        if (startedAt == null) startedAt = now
        retryAt = now + retryDelays[attempts.coerceAtMost(retryDelays.lastIndex)]
    }

    fun stop() {
        stopped = true
        retryAt = null
    }

    fun onSourceReload() {
        stopped = false
        startedAt = null
        wasOffline = false
        retryAt = null
        attempts = 0
    }

    fun poll(now: Long, buffering: Boolean, bufferedMs: Long, connected: () -> Boolean): Action {
        if (stopped || (!buffering && retryAt == null)) return Action.Wait
        if (startedAt == null) {
            if (!canResume) return Action.Wait
            startedAt = now
            lastBufferGrowth = now
            bufferedUntil = bufferedMs
        }
        if (buffering && bufferedMs > bufferedUntil) {
            lastBufferGrowth = now
            bufferedUntil = bufferedMs
        }
        val elapsed = now - (startedAt ?: now)
        if (elapsed >= 120_000L) {
            stop()
            return Action.GiveUp
        }
        if (elapsed < 2_000L) return Action.Wait
        if (!connected()) {
            wasOffline = true
            return Action.Wait
        }
        val due = retryAt ?: (lastBufferGrowth + 18_000L)
        if (!wasOffline && now < due) return Action.Wait
        wasOffline = false
        retryAt = null
        lastBufferGrowth = now
        bufferedUntil = 0L
        attempts++
        return Action.Retry
    }

    private companion object {
        val retryDelays = longArrayOf(2_000L, 4_000L, 8_000L, 15_000L)
    }
}
