package com.nuvio.app.features.plugins.runtime.host

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.function
import com.nuvio.app.features.plugins.runtime.pluginDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

private const val MAX_TIMER_DELAY_MS = 60_000L

/**
 * Gives one plugin run its requests and timers. QuickJS has neither, and its Kotlin wrapper's own
 * async functions don't fit: they hold a finished script back until the last one ends, and cancel
 * all of them as soon as any promise is rejected before the script gets round to handling it.
 *
 * Here a script only *starts* something and gets an id. The outcome is queued, and the script is
 * told about it through `__host_pump` once it's idle, one event at a time as in a browser.
 * Everything except the requests themselves happens on the coroutine that runs the plugin.
 */
internal class PluginEventLoop : HostModule {
    private class Timer(val id: Int, val due: ComparableTimeMark)
    private class Event(val id: Int, val value: String?)

    // Not a child of the run, so that cancelling a plugin never waits for a request that can't stop.
    private val requestScope = CoroutineScope(SupervisorJob() + pluginDispatcher)
    private val requests = mutableMapOf<Int, Job>()
    private val answers = Channel<Event>(Channel.UNLIMITED)
    private val timers = mutableListOf<Timer>()
    private var lastId = 0
    private var current: Event? = null

    val hasRequests: Boolean get() = requests.isNotEmpty()
    val isIdle: Boolean get() = requests.isEmpty() && timers.isEmpty()

    override fun register(runtime: QuickJs) {
        runtime.function("__host_start_timer") { args ->
            val delayMs = (args.getOrNull(0) as? Number)?.toLong() ?: 0L
            val delay = delayMs.coerceIn(0L, MAX_TIMER_DELAY_MS).milliseconds
            Timer(++lastId, TimeSource.Monotonic.markNow() + delay).also(timers::add).id
        }
        runtime.function("__host_clear_timer") { args ->
            val id = (args.getOrNull(0) as? Number)?.toInt()
            timers.removeAll { it.id == id }
            null
        }
        runtime.function("__host_event_id") { current?.id ?: 0 }
        runtime.function("__host_event_value") { current?.value }
    }

    /** Runs [request] in the background and returns the id its answer will carry. */
    fun startRequest(request: suspend () -> String): Int {
        val id = ++lastId
        requests[id] = requestScope.launch { answers.send(Event(id, request())) }
        return id
    }

    /** Waits for the next answer or due timer and makes it the current event. Not for an idle loop. */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun awaitEvent() {
        // Timers with the same delay must fire in the order they were set.
        val timer = timers.minWithOrNull(compareBy<Timer> { it.due }.thenBy { it.id })
        val answer = answers.tryReceive().getOrNull() ?: if (timer == null) {
            answers.receive()
        } else {
            val wait = (-timer.due.elapsedNow()).coerceAtLeast(Duration.ZERO)
            select<Event?> {
                answers.onReceive { it }
                onTimeout(wait) { null }
            }
        }
        if (answer != null) {
            requests.remove(answer.id)
            current = answer
        } else if (timer != null) {
            timers.remove(timer)
            current = Event(timer.id, null)
        }
    }

    /** Aborts whatever is still running. */
    fun close() = requestScope.cancel()
}
