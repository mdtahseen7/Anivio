package com.nuvio.app.core.anilist

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.CoroutineContext

/**
 * Marks a coroutine as work nobody is waiting for: badges, reminders, refreshing a copy that is already
 * on screen. Its AniList requests let everything else go first and never use up a whole minute.
 */
internal object AniListBackgroundWork : CoroutineContext.Element, CoroutineContext.Key<AniListBackgroundWork> {
    override val key: CoroutineContext.Key<*> get() = this
}

/** Sends AniList requests one at a time: the user's first, then background work, each in order. */
internal class AniListRequestQueue(private val throttle: AniListRequestThrottle) {
    internal class Ticket(internal var background: Boolean) {
        internal var number = 0L
    }

    private val lock = SynchronizedObject()
    private val waiting = mutableListOf<Ticket>()
    private var isSending = false
    private var lastNumber = 0L
    private val changes = MutableStateFlow(0)

    /** Moves a queued background request ahead because the user now needs its answer. */
    fun promote(ticket: Ticket) {
        val changed = synchronized(lock) { ticket.background.also { ticket.background = false } }
        if (changed) signal()
    }

    suspend fun <T> send(ticket: Ticket, block: suspend () -> T): T {
        synchronized(lock) {
            ticket.number = ++lastNumber
            waiting += ticket
        }
        signal()
        try {
            while (true) {
                val beforeAsking = changes.value
                if (!tryStart(ticket)) {
                    changes.first { it != beforeAsking }
                    continue
                }
                val waitMs = try {
                    val wait = throttle.reserve(background = ticket.background)
                    if (wait <= 0L) return block()
                    wait
                } finally {
                    synchronized(lock) { isSending = false }
                    signal()
                }
                val beforeWaiting = changes.value
                withTimeoutOrNull(waitMs) { changes.first { it != beforeWaiting } }
            }
        } finally {
            synchronized(lock) { waiting -= ticket }
            signal()
        }
    }

    private fun tryStart(ticket: Ticket): Boolean = synchronized(lock) {
        val next = waiting.minWith(compareBy(Ticket::background, Ticket::number))
        (!isSending && next === ticket).also { starts -> if (starts) isSending = true }
    }

    private fun signal() = changes.update { it + 1 }
}
