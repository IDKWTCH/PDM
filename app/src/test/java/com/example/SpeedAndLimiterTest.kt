package com.example

import com.example.engine.FileExportHelper
import com.example.engine.SpeedTracker
import com.example.engine.TokenBucketRateLimiter
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedAndLimiterTest {

    @Test
    fun `unlimited rate limiter returns immediately`() = runBlocking {
        val limiter = TokenBucketRateLimiter()
        limiter.setLimitKbps(0L)
        val start = System.currentTimeMillis()
        limiter.acquire(256 * 1024)
        val elapsed = System.currentTimeMillis() - start
        assertTrue("Expected immediate return when unlimited, took ${elapsed}ms", elapsed < 200L)
    }

    @Test
    fun `rate limiter enforces target throughput accurately`() = runBlocking {
        val limiter = TokenBucketRateLimiter()
        // 64 KB/s => 64 KB should take ~0.75-1.25s (accounting for initial small burst)
        limiter.setLimitKbps(64L)
        val chunk = 4 * 1024
        val iterations = 16 // 64 KB total
        val start = System.currentTimeMillis()
        repeat(iterations) {
            limiter.acquire(chunk)
        }
        val elapsed = System.currentTimeMillis() - start
        assertTrue("Expected throttling >= 600ms, got ${elapsed}ms", elapsed >= 600L)
        assertTrue("Expected throttling <= 2500ms, got ${elapsed}ms", elapsed <= 2500L)
    }

    @Test
    fun `concurrent callers share bandwidth within cap`() = runBlocking {
        val limiter = TokenBucketRateLimiter()
        limiter.setLimitKbps(128L) // 128 KB/s
        val start = System.currentTimeMillis()
        // 4 workers x 32 KB = 128 KB total (~1s at 128 KB/s)
        val results = (1..4).map {
            async {
                repeat(8) {
                    limiter.acquire(4 * 1024)
                }
                true
            }
        }.awaitAll()
        val elapsed = System.currentTimeMillis() - start
        assertTrue(results.all { it })
        assertTrue("Expected combined rate to be capped (>= 600ms), got ${elapsed}ms", elapsed >= 600L)
        assertTrue("Expected no deadlock/starvation (<= 3000ms), got ${elapsed}ms", elapsed <= 3000L)
    }

    @Test
    fun `recommendedChunkSize scales with limit`() {
        val limiter = TokenBucketRateLimiter()
        limiter.setLimitKbps(0L)
        assertEquals(16 * 1024, limiter.recommendedChunkSize())

        limiter.setLimitKbps(2048L)
        assertEquals(16 * 1024, limiter.recommendedChunkSize())

        limiter.setLimitKbps(512L)
        assertEquals(8 * 1024, limiter.recommendedChunkSize())

        limiter.setLimitKbps(128L)
        assertEquals(4 * 1024, limiter.recommendedChunkSize())

        limiter.setLimitKbps(32L)
        assertEquals(2 * 1024, limiter.recommendedChunkSize())

        limiter.setLimitKbps(8L)
        assertEquals(1024, limiter.recommendedChunkSize())
    }

    @Test
    fun `speed tracker smooths brief dips and drops to zero when stale`() {
        val tracker = SpeedTracker(smoothingAlpha = 0.5, staleTimeoutMs = 2000L, initialTimeMs = 1000L)

        val first = tracker.record(100_000L, nowMs = 1500L) // 200 KB/s
        assertEquals(200_000L, first)

        // Brief zero-byte sample should decay gently instead of dropping straight to 0
        val dipped = tracker.record(0L, nowMs = 2000L)
        assertTrue("Expected smoothed non-zero speed during brief dip, got $dipped", dipped > 100_000L)

        // Recovery blends smoothly
        val recovered = tracker.record(100_000L, nowMs = 2500L)
        assertTrue("Expected recovery near 170 KB/s, got $recovered", recovered in 150_000L..200_000L)

        // After staleTimeoutMs with no bytes, speed drops cleanly to 0
        val stale = tracker.record(0L, nowMs = 4600L)
        assertEquals(0L, stale)
    }

    @Test
    fun `speed limit formatting helpers produce concise consistent strings`() {
        assertEquals("Unlimited", FileExportHelper.formatSpeedLimitKbps(0L, "Unlimited"))
        assertEquals("512 KB/s", FileExportHelper.formatSpeedLimitKbps(512L))
        assertEquals("2 MB/s", FileExportHelper.formatSpeedLimitKbps(2048L))
        assertEquals("1.50 MB/s", FileExportHelper.formatSpeedLimitKbps(1536L))

        assertEquals("", FileExportHelper.formatSpeedLimitBadge(0L))
        assertEquals("512K", FileExportHelper.formatSpeedLimitBadge(512L))
        assertEquals("2M", FileExportHelper.formatSpeedLimitBadge(2048L))
        assertEquals("1.5M", FileExportHelper.formatSpeedLimitBadge(1536L))

        assertEquals("0 KB/s", FileExportHelper.formatSpeed(0L))
        assertEquals("1.00 MB/s", FileExportHelper.formatSpeed(1024L * 1024L))
        assertEquals("01:05", FileExportHelper.formatEta(65L))
    }
}
