package com.nuvio.app.features.downloads

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** Knows which downloaded files a player is reading, so that a finished move leaves them alone for now. */
internal class DownloadPlaybackUse(
    private val nowMs: () -> Long = DownloadsClock::nowEpochMs,
) {
    private val lock = SynchronizedObject()
    private val players = mutableMapOf<String, Int>()
    private val handedOutAtMs = mutableMapOf<String, Long>()
    private val newUris = mutableMapOf<String, String>()

    /** The file's address was given to a screen, which may take a moment to open the player with it. */
    fun handedOut(uri: String) = synchronized(lock) { handedOutAtMs[uri] = nowMs() }

    fun started(uri: String) = synchronized(lock) { players[uri] = (players[uri] ?: 0) + 1 }

    fun ended(uri: String) = synchronized(lock) {
        val left = (players[uri] ?: 0) - 1
        if (left > 0) players[uri] = left else players.remove(uri)
        handedOutAtMs.remove(uri)
        Unit
    }

    fun isInUse(uri: String): Boolean = synchronized(lock) {
        val handedOutAt = handedOutAtMs[uri]
        uri in players || (handedOutAt != null && nowMs() - handedOutAt in 0 until OPENING_MS)
    }

    fun moved(from: String, to: String) = synchronized(lock) { newUris[from] = to }

    /** Where a file is now that may have moved while it was playing. */
    fun currentUri(uri: String): String = synchronized(lock) { newUris[uri] ?: uri }

    private companion object {
        const val OPENING_MS = 15_000L
    }
}
