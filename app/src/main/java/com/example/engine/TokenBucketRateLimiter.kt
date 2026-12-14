package com.example.engine

import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min

/**
 * Thread-safe token bucket bandwidth limiter supporting instant live speed-cap changes.
 * A limit of 0 bytes/sec means unlimited.
 */
class TokenBucketRateLimiter {
    private val limitBytesPerSec = AtomicLong(0L)
    private var availableTokens: Double = 0.0
    private var lastRefillNanos: Long = System.nanoTime()

    fun setLimitKbps(kbps: Long) {
        val bytesPerSec = if (kbps <= 0L) 0L else kbps * 1024L
        limitBytesPerSec.set(bytesPerSec)
        synchronized(this) {
            lastRefillNanos = System.nanoTime()
            availableTokens = min(availableTokens, bytesPerSec.toDouble())
        }
    }

    fun getLimitBytesPerSec(): Long = limitBytesPerSec.get()

    suspend fun acquire(bytesRequested: Int) {
        if (bytesRequested <= 0) return
        while (true) {
            val rate = limitBytesPerSec.get()
            if (rate <= 0L) return

            val sleepMs: Long = synchronized(this) {
                val now = System.nanoTime()
                val elapsedSec = max(0L, now - lastRefillNanos) / 1_000_000_000.0
                lastRefillNanos = now

                val burstCapacity = max(rate.toDouble() * 0.5, bytesRequested.toDouble())
                availableTokens = min(burstCapacity, availableTokens + elapsedSec * rate)

                if (availableTokens >= bytesRequested) {
                    availableTokens -= bytesRequested
                    0L
                } else {
                    val deficit = bytesRequested - availableTokens
                    availableTokens = 0.0
                    ((deficit / rate) * 1000.0).toLong().coerceIn(5L, 500L)
                }
            }

            if (sleepMs <= 0L) return
            delay(sleepMs)
        }
    }
}
