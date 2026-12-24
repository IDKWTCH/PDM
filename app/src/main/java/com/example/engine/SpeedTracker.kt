package com.example.engine

/**
 * Computes smoothed download speed (bytes/sec) from periodic byte deltas so the UI
 * does not flicker between 0 KB/s and double speed on bursty or throttled links.
 * Drops cleanly to 0 after [staleTimeoutMs] without new bytes.
 */
class SpeedTracker(
    private val smoothingAlpha: Double = 0.45,
    private val staleTimeoutMs: Long = 2500L,
    initialTimeMs: Long = System.currentTimeMillis()
) {
    private var lastSampleTimeMs: Long = initialTimeMs
    private var lastNonZeroTimeMs: Long = initialTimeMs
    private var smoothedSpeed: Double = 0.0
    private var hasReceivedBytes: Boolean = false

    fun record(bytesDelta: Long, nowMs: Long = System.currentTimeMillis()): Long {
        val elapsedMs = (nowMs - lastSampleTimeMs).coerceAtLeast(1L)
        lastSampleTimeMs = nowMs

        if (bytesDelta > 0L) {
            val instantSpeed = (bytesDelta * 1000.0) / elapsedMs
            smoothedSpeed = if (!hasReceivedBytes || smoothedSpeed <= 0.0) {
                instantSpeed
            } else {
                smoothingAlpha * instantSpeed + (1.0 - smoothingAlpha) * smoothedSpeed
            }
            hasReceivedBytes = true
            lastNonZeroTimeMs = nowMs
        } else if (hasReceivedBytes) {
            if (nowMs - lastNonZeroTimeMs >= staleTimeoutMs) {
                smoothedSpeed = 0.0
            } else {
                // Gentle decay while waiting between chunks/segments so speed stays readable
                smoothedSpeed *= 0.72
                if (smoothedSpeed < 512.0) smoothedSpeed = 0.0
            }
        }
        return smoothedSpeed.toLong().coerceAtLeast(0L)
    }

    fun reset(nowMs: Long = System.currentTimeMillis()) {
        lastSampleTimeMs = nowMs
        lastNonZeroTimeMs = nowMs
        smoothedSpeed = 0.0
        hasReceivedBytes = false
    }
}
