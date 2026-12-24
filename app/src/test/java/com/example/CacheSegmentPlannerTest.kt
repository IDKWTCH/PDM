package com.example

import com.example.engine.CacheSegmentPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheSegmentPlannerTest {

    @Test
    fun `merges overlapping and adjacent cached byte ranges`() {
        val merged = CacheSegmentPlanner.mergeRanges(
            listOf(100L..200L, 50L..120L, 201L..300L, 500L..600L)
        )
        assertEquals(listOf(50L..300L, 500L..600L), merged)
    }

    @Test
    fun `builds segments reusing cached ranges and only scheduling missing gaps`() {
        val total = 10_000_000L // 10 MB
        val cached = listOf(
            0L..1_999_999L,        // first 2 MB watched
            5_000_000L..6_999_999L // jumped ahead and watched 2 MB
        )
        val segments = CacheSegmentPlanner.buildDownloadSegments(total, cached, desiredMissingThreads = 4)

        val doneBytes = segments.filter { it.done }.sumOf { it.totalBytes }
        val pendingBytes = segments.filter { !it.done }.sumOf { it.totalBytes }
        val coveredBytes = segments.sumOf { it.totalBytes }

        assertEquals("Should preserve exact 4 MB cached", 4_000_000L, doneBytes)
        assertEquals("Should only download remaining 6 MB", 6_000_000L, pendingBytes)
        assertEquals("Full file must be covered with no gaps or overlaps", total, coveredBytes)

        // Verify contiguous non-overlapping coverage from 0 to total-1
        var cursor = 0L
        segments.forEach { seg ->
            assertEquals("Expected contiguous start at $cursor", cursor, seg.startByte)
            cursor = seg.endByte + 1L
        }
        assertEquals(total, cursor)
    }

    @Test
    fun `fully cached file marks all bytes as done`() {
        val total = 5_000_000L
        val segments = CacheSegmentPlanner.buildDownloadSegments(total, listOf(0L..(total - 1L)), desiredMissingThreads = 4)
        assertTrue(segments.isNotEmpty())
        assertTrue(segments.all { it.done })
        assertEquals(total, segments.sumOf { it.downloadedBytes })
    }
}
