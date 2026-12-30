package com.nuvio.app.features.downloads

/** Measures transferred bytes, skipping the initial byte count restored from a partial file. */
internal class DownloadSpeedSampler {
    private var sampleTime: Long? = null
    private var sampleBytes = 0L
    private var rate = 0L

    fun sample(bytes: Long, nowMs: Long): Long {
        val previousTime = sampleTime
        if (previousTime == null || bytes < sampleBytes || nowMs < previousTime) {
            sampleTime = nowMs
            sampleBytes = bytes
            rate = 0L
            return rate
        }
        val elapsed = nowMs - previousTime
        if (elapsed < 500) return rate

        val currentRate = ((bytes - sampleBytes) * (1000.0 / elapsed)).toLong()
        rate = if (rate == 0L || currentRate == 0L) currentRate else (rate * 0.4 + currentRate * 0.6).toLong()
        sampleTime = nowMs
        sampleBytes = bytes
        return rate
    }
}
