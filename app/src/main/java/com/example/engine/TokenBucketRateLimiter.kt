package com.example.engine

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min

/**
 * FIFO-fair, thread-safe token bucket bandwidth limiter supporting instant live speed-cap changes.
 * A limit of 0 bytes/sec means unlimited.
 *
 * Uses a coroutine Mutex so concurrent segment workers take turns fairly (no thundering herd
 * or thread starvation) and sleeps in short slices (<= 50 ms) so live cap raises/removal take
 * effect almost instantaneously.
 */
class TokenBucketRateLimiter {
    private val limitBytesPerSec = AtomicLong(0L)
    private val acquireMutex = Mutex()
    private var availableTokens: Double = 0.0
    private var lastRefillNanos: Long = System.nanoTime()

    fun setLimitKbps(kbps: Long) {
        val bytesPerSec = if (kbps <= 0L) 0L else kbps * 1024L
        val prev = limitBytesPerSec.getAndSet(bytesPerSec)
        if (prev == bytesPerSec) return
        synchronized(this) {
            lastRefillNanos = System.nanoTime()
            availableTokens = if (bytesPerSec <= 0L) {
                0.0
            } else {
                min(availableTokens, burstLimitFor(bytesPerSec, 0))
            }
        }
    }

    fun getLimitBytesPerSec(): Long = limitBytesPerSec.get()

    /**
     * Suggests a read buffer size suited to the current speed cap so throttled downloads
     * update telemetry smoothly instead of bursting and pausing.
     */
    fun recommendedChunkSize(defaultSize: Int = DEFAULT_CHUNK_SIZE): Int {
        val rate = limitBytesPerSec.get()
        if (rate <= 0L) return defaultSize
        return when {
            rate < 16L * 1024L -> 1024
            rate < 64L * 1024L -> 2 * 1024
            rate < 256L * 1024L -> 4 * 1024
            rate < 1024L * 1024L -> 8 * 1024
            else -> defaultSize
        }.coerceAtMost(defaultSize)
    }

    suspend fun acquire(bytesRequested: Int) {
        if (bytesRequested <= 0) return
        if (limitBytesPerSec.get() <= 0L) return

        acquireMutex.withLock {
            var remaining = bytesRequested
            while (remaining > 0) {
                val rate = limitBytesPerSec.get()
                if (rate <= 0L) return

                val stepBytes = min(remaining, recommendedChunkSize(DEFAULT_CHUNK_SIZE))
                val sleepMs = synchronized(this) {
                    val now = System.nanoTime()
                    val elapsedSec = max(0L, now - lastRefillNanos) / 1_000_000_000.0
                    lastRefillNanos = now

                    val burstCapacity = burstLimitFor(rate, stepBytes)
                    availableTokens = min(burstCapacity, availableTokens + elapsedSec * rate)

                    if (availableTokens >= stepBytes) {
                        availableTokens -= stepBytes
                        0L
                    } else {
                        val deficit = stepBytes - availableTokens
                        ((deficit / rate) * 1000.0).toLong().coerceIn(5L, MAX_SLEEP_SLICE_MS)
                    }
                }

                if (sleepMs <= 0L) {
                    remaining -= stepBytes
                } else {
                    delay(sleepMs)
                }
            }
        }
    }

    private fun burstLimitFor(rateBytesPerSec: Long, minBytes: Int): Double {
        return max(rateBytesPerSec * 0.25, max(minBytes, MIN_BURST_BYTES).toDouble())
    }

    companion object {
        const val DEFAULT_CHUNK_SIZE = 16 * 1024
        private const val MIN_BURST_BYTES = 2 * 1024
        private const val MAX_SLEEP_SLICE_MS = 50L
    }
}
