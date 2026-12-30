package com.nuvio.app.features.downloads

import co.touchlab.kermit.Logger
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.skip.SkipInterval
import com.nuvio.app.features.player.skip.SkipLookup
import com.nuvio.app.features.player.skip.segmentCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The first wait before asking again about an episode that nobody had submitted all times for. */
private const val FIRST_RECHECK_AFTER_MS = 24L * 60 * 60 * 1000

/** Between two episodes, so that a big library doesn't reach the services all at once. */
private const val PAUSE_BETWEEN_EPISODES_MS = 2_000L

/**
 * Whether to look up the skip times of this download. An episode without any, or whose services weren't
 * all reachable, is asked about again after a day, then after two, four and so on: new episodes often
 * get their times a little later, and old ones that have none rarely do.
 */
internal fun DownloadItem.needsSkipTimes(nowEpochMs: Long): Boolean {
    if (!isEpisode) return false
    val last = skipTimes ?: return true
    if (last.isComplete && last.intervals.isNotEmpty()) return false
    val wait = maxOf(FIRST_RECHECK_AFTER_MS, last.checkedAtEpochMs - createdAtEpochMs)
    // A check in the future means the clock was changed; don't wait for it to come round.
    return nowEpochMs - last.checkedAtEpochMs !in 0 until wait
}

/**
 * The times to use now that the services were asked again. A full answer replaces the [saved] ones. One
 * that is empty or lacks a service only adds to them, so a bad connection never takes a button away.
 */
internal fun SkipLookup.updating(saved: List<SkipInterval>): List<SkipInterval> {
    if (isComplete && intervals.isNotEmpty()) return intervals
    val found = intervals.map { segmentCategory(it.type) }
    return intervals + saved.filter { segmentCategory(it.type) !in found }
}

/**
 * Looks up the skip times of downloads that don't have them, one at a time and newest first. It stops at
 * the first episode that no service could be reached for, and goes on with the next [request].
 */
internal class DownloadSkipTimesFinder(
    scope: CoroutineScope,
    private val items: () -> List<DownloadItem>,
    private val lookUp: suspend (DownloadItem) -> SkipLookup,
    private val save: (DownloadItem, SkipLookup) -> Unit,
    private val isWanted: () -> Boolean = ::areSkipTimesWanted,
) {
    // One request can wait while a round is running, and more would only repeat it.
    private val requests = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            for (request in requests) {
                try {
                    findMissing()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    // The downloads matter more than their skip buttons.
                    Logger.withTag("DownloadSkipTimes").w(error) { "Looking up skip times failed" }
                }
            }
        }
    }

    fun request() {
        requests.trySend(Unit)
    }

    private suspend fun findMissing() {
        val triedIds = mutableSetOf<String>()
        while (isWanted()) {
            val now = DownloadsClock.nowEpochMs()
            val item = items()
                .filter { it.id !in triedIds && it.needsSkipTimes(now) }
                .maxByOrNull { it.createdAtEpochMs } ?: return
            triedIds += item.id
            val lookup = lookUp(item)
            if (lookup.isUnreachable) return
            save(item, lookup)
            delay(PAUSE_BETWEEN_EPISODES_MS)
        }
    }
}

/** No service is asked while neither the skip buttons nor an external player would use the times. */
private fun areSkipTimesWanted(): Boolean {
    PlayerSettingsRepository.ensureLoaded()
    val settings = PlayerSettingsRepository.uiState.value
    return settings.skipIntroEnabled || settings.externalPlayerSendSkipSegments
}
