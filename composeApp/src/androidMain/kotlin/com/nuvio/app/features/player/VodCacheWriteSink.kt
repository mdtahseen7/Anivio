package com.nuvio.app.features.player

import android.os.SystemClock
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSink
import androidx.media3.datasource.DataSpec
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Writes to [delegate] on a background thread, so slow storage doesn't slow the download that playback
 * waits for. When storage can't keep up, the rest of the span is left out of the cache.
 */
@UnstableApi
internal class VodCacheWriteSink(
    private val delegate: DataSink,
) : DataSink {

    @Volatile
    private var failed = false

    private val queuedBytes = AtomicLong(0L)

    private var pending: ByteArray? = null
    private var pendingLength = 0

    override fun open(dataSpec: DataSpec) {
        failed = false
        queuedBytes.set(0L)
        pending = null
        pendingLength = 0
        delegate.open(dataSpec)
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        if (failed) return
        val waitUntilMs = SystemClock.elapsedRealtime() + MAX_BACKPRESSURE_WAIT_MS
        while (queuedBytes.get() + length > MAX_QUEUED_BYTES &&
            SystemClock.elapsedRealtime() < waitUntilMs
        ) {
            try {
                Thread.sleep(BACKPRESSURE_SLEEP_MS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }
        if (queuedBytes.get() + length > MAX_QUEUED_BYTES) {
            failed = true
            return
        }
        var consumed = 0
        while (consumed < length) {
            val target = pending ?: takeBuffer().also {
                pending = it
                pendingLength = 0
            }
            val chunk = minOf(BUFFER_BYTES - pendingLength, length - consumed)
            System.arraycopy(buffer, offset + consumed, target, pendingLength, chunk)
            pendingLength += chunk
            consumed += chunk
            if (pendingLength == BUFFER_BYTES) flushPending()
        }
    }

    private fun flushPending() {
        val buffer = pending ?: return
        val length = pendingLength
        pending = null
        pendingLength = 0
        if (length == 0) {
            recycleBuffer(buffer)
            return
        }
        queuedBytes.addAndGet(length.toLong())
        writer.execute { drainOne(buffer, length) }
    }

    override fun close() {
        if (failed) {
            pending?.let(::recycleBuffer)
            pending = null
            pendingLength = 0
        } else {
            flushPending()
        }
        val done = CountDownLatch(1)
        writer.execute { done.countDown() }
        var interrupted = Thread.interrupted()
        val drained = try {
            done.await(MAX_CLOSE_WAIT_MS, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            interrupted = true
            false
        }
        if (!drained) {
            // Queued writes are skipped from here on, so the second wait is short. It can't be left
            // out: the delegate must not be closed while a write is still using it.
            failed = true
            Log.w(TAG, "gave up on the rest of this span (interrupted=$interrupted)")
            while (true) {
                try {
                    done.await()
                    break
                } catch (e: InterruptedException) {
                    interrupted = true
                }
            }
        }
        try {
            delegate.close()
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    private fun drainOne(data: ByteArray, length: Int) {
        if (!failed) {
            try {
                delegate.write(data, 0, length)
            } catch (e: IOException) {
                Log.w(TAG, "write failed", e)
                failed = true
            }
        }
        queuedBytes.addAndGet(-length.toLong())
        recycleBuffer(data)
    }

    private companion object {
        const val TAG = "VodCache"
        const val MAX_QUEUED_BYTES = 24L * 1024L * 1024L
        const val BACKPRESSURE_SLEEP_MS = 2L
        const val MAX_BACKPRESSURE_WAIT_MS = 2_000L
        const val MAX_CLOSE_WAIT_MS = 500L
        const val POOL_CAPACITY = 64
        const val BUFFER_BYTES = 64 * 1024

        private val writer = Executors.newSingleThreadExecutor { runnable ->
            Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                runnable.run()
            }, "VodCacheWrite")
        }

        private val bufferPool = ArrayDeque<ByteArray>()

        fun takeBuffer(): ByteArray =
            synchronized(bufferPool) { bufferPool.removeLastOrNull() } ?: ByteArray(BUFFER_BYTES)

        fun recycleBuffer(buffer: ByteArray) {
            synchronized(bufferPool) {
                if (bufferPool.size < POOL_CAPACITY) bufferPool.addLast(buffer)
            }
        }
    }
}
