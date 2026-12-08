package com.nuvio.app.core.anilist

import com.nuvio.app.core.network.retryAfterDelayMillis
import com.nuvio.app.features.addons.RawHttpResponse
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val WINDOW_MS = 60_000L
private const val MAX_REQUESTS_PER_WINDOW = 18
private const val REQUEST_SPACING_MS = 1_250L
private const val LOW_BUDGET_SPACING_MS = 5_000L
private const val LOW_BUDGET_THRESHOLD = 3

internal class AniListRequestThrottle(
    private val nowMs: () -> Long,
    private val loadCooldown: () -> Long = { 0L },
    private val saveCooldown: (Long) -> Unit = {},
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val lock = Mutex()
    private val sends = ArrayDeque<Long>()
    private var rejectedUntilMs: Long? = null
    private var exhaustedUntilMs = 0L
    private var lowBudgetUntilMs = 0L
    private var budget = MAX_REQUESTS_PER_WINDOW
    private val _rateLimitUntilMs = MutableStateFlow(0L)
    val rateLimitUntilMs = _rateLimitUntilMs.asStateFlow()

    // Call while holding a transport permit. Only reserve a slot when it can actually be used.
    suspend fun awaitSendSlot() {
        while (true) {
            val waitMs = lock.withLock {
                val now = nowMs()
                val rejectedUntil = rejectedUntilMs ?: loadCooldown().also { rejectedUntilMs = it }
                if (rejectedUntil > now) {
                    _rateLimitUntilMs.value = rejectedUntil
                    throw AniListRateLimitedException()
                }
                _rateLimitUntilMs.value = 0L
                if (exhaustedUntilMs > now) throw AniListRateLimitedException()

                while (sends.isNotEmpty() && now - sends.first() >= WINDOW_MS) sends.removeFirst()
                val spacing = if (lowBudgetUntilMs > now) LOW_BUDGET_SPACING_MS else REQUEST_SPACING_MS
                val spacingAt = sends.lastOrNull()?.plus(spacing) ?: now
                val windowAt = if (sends.size >= budget) sends[sends.size - budget] + WINDOW_MS else now
                val wait = maxOf(spacingAt, windowAt) - now
                if (wait <= 0L) sends.addLast(now)
                wait
            }
            if (waitMs <= 0L) return
            pause(waitMs)
        }
    }

    suspend fun record(response: RawHttpResponse) = lock.withLock {
        response.header("X-RateLimit-Limit")?.toIntOrNull()?.takeIf { it > 0 }?.let {
            budget = minOf(it, MAX_REQUESTS_PER_WINDOW)
        }
        val now = nowMs()
        if (response.status == 429) {
            val until = now + response.aniListCooldownMs(now).coerceAtMost(Long.MAX_VALUE - now)
            val previous = rejectedUntilMs ?: loadCooldown()
            val deadline = maxOf(previous, until)
            rejectedUntilMs = deadline
            _rateLimitUntilMs.value = deadline
            if (deadline > previous) saveCooldown(deadline)
        } else if (response.status in 200..299) {
            val remaining = response.header("X-RateLimit-Remaining")?.toIntOrNull() ?: return@withLock
            val until = now + response.aniListCooldownMs(now).coerceAtMost(Long.MAX_VALUE - now)
            exhaustedUntilMs = if (remaining == 0) until else 0L
            lowBudgetUntilMs = if (remaining in 1..LOW_BUDGET_THRESHOLD) until else 0L
        }
    }
}

internal fun RawHttpResponse.aniListCooldownMs(nowMs: Long): Long {
    val retryDelay = retryAfterDelayMillis(header("Retry-After"), nowMs, fallbackDelayMs = 0L)
    val resetDelay = header("X-RateLimit-Reset")?.toLongOrNull()
        ?.takeIf { it in 1..Long.MAX_VALUE / 1_000L }
        ?.let { it * 1_000L - nowMs }
        ?: 0L
    return maxOf(retryDelay, resetDelay).takeIf { it > 0L } ?: WINDOW_MS
}

private fun RawHttpResponse.header(name: String): String? =
    headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.trim()
