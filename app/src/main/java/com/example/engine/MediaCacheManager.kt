package com.example.engine

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.example.data.model.AppSettings
import com.example.data.model.ProxyConfig
import com.example.data.model.SegmentState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import kotlin.math.max
import kotlin.math.min

data class CachedRangeInfo(
    val totalLengthBytes: Long,
    val cachedBytes: Long,
    val ranges: List<LongRange>
) {
    val cachedFraction: Float
        get() = if (totalLengthBytes > 0L) {
            (cachedBytes.toFloat() / totalLengthBytes.toFloat()).coerceIn(0f, 1f)
        } else 0f
}

data class CacheExportResult(
    val targetFile: File,
    val totalBytes: Long,
    val copiedBytes: Long,
    val segments: List<SegmentState>,
    val reusedCache: Boolean
)

/**
 * Pure, unit-testable helper that merges overlapping byte ranges and builds the exact
 * SegmentState plan so JetDM's multi-segment engine skips every already-cached byte range
 * and only downloads missing gaps in parallel.
 */
object CacheSegmentPlanner {

    fun mergeRanges(rawRanges: List<LongRange>): List<LongRange> {
        if (rawRanges.isEmpty()) return emptyList()
        val sorted = rawRanges
            .filter { it.last >= it.first && it.first >= 0L }
            .sortedBy { it.first }
        if (sorted.isEmpty()) return emptyList()

        val merged = mutableListOf<LongRange>()
        var curStart = sorted.first().first
        var curEnd = sorted.first().last
        for (i in 1 until sorted.size) {
            val r = sorted[i]
            if (r.first <= curEnd + 1L) {
                curEnd = max(curEnd, r.last)
            } else {
                merged.add(curStart..curEnd)
                curStart = r.first
                curEnd = r.last
            }
        }
        merged.add(curStart..curEnd)
        return merged
    }

    fun buildDownloadSegments(
        totalBytes: Long,
        cachedRanges: List<LongRange>,
        desiredMissingThreads: Int = 8
    ): List<SegmentState> {
        if (totalBytes <= 0L) return emptyList()
        val clipped = cachedRanges.mapNotNull { r ->
            val s = r.first.coerceIn(0L, totalBytes - 1L)
            val e = r.last.coerceIn(0L, totalBytes - 1L)
            if (e >= s) s..e else null
        }
        val merged = mergeRanges(clipped)
        if (merged.isEmpty()) {
            val threads = desiredMissingThreads.coerceIn(1, 16)
            val chunk = totalBytes / threads
            return (0 until threads).map { i ->
                val s = i * chunk
                val e = if (i == threads - 1) totalBytes - 1L else (s + chunk - 1L)
                SegmentState(index = i, startByte = s, endByte = e)
            }
        }

        val gaps = mutableListOf<LongRange>()
        var cursor = 0L
        for (range in merged) {
            if (range.first > cursor) {
                gaps.add(cursor..(range.first - 1L))
            }
            cursor = range.last + 1L
        }
        if (cursor < totalBytes) {
            gaps.add(cursor..(totalBytes - 1L))
        }

        val result = mutableListOf<SegmentState>()
        var idx = 0

        // Mark cached ranges as already done
        for (cached in merged) {
            val len = cached.last - cached.first + 1L
            result.add(
                SegmentState(
                    index = idx++,
                    startByte = cached.first,
                    endByte = cached.last,
                    downloadedBytes = len,
                    done = true
                )
            )
        }

        // Split missing gaps proportionally across desiredMissingThreads for max ADM speed
        val totalGapBytes = gaps.sumOf { it.last - it.first + 1L }
        val maxSplits = desiredMissingThreads.coerceIn(1, 12)
        for (gap in gaps) {
            val gapLen = gap.last - gap.first + 1L
            val splitCount = if (totalGapBytes > 0L && gapLen >= 1024L * 1024L) {
                max(1, ((gapLen.toDouble() / totalGapBytes.toDouble()) * maxSplits).toInt())
                    .coerceAtMost(maxSplits)
            } else {
                1
            }
            val chunk = gapLen / splitCount
            for (sIdx in 0 until splitCount) {
                val start = gap.first + sIdx * chunk
                val end = if (sIdx == splitCount - 1) gap.last else (start + chunk - 1L)
                result.add(
                    SegmentState(
                        index = idx++,
                        startByte = start,
                        endByte = end,
                        downloadedBytes = 0L,
                        done = false
                    )
                )
            }
        }

        return result.sortedBy { it.startByte }.mapIndexed { newIdx, seg ->
            seg.copy(index = newIdx)
        }
    }
}

/**
 * Manages a persistent, user-configurable Media3 SimpleCache with:
 * - Configurable max disk size (LRU eviction)
 * - Configurable TTL auto-expiration (days)
 * - Exact cached byte-range inspection for the seekbar UI
 * - Seamless cache-to-download exporter that copies cached ranges straight into the target file
 *   so JetDM's multi-thread engine downloads ONLY the missing byte ranges.
 */
@OptIn(UnstableApi::class)
class MediaCacheManager(private val context: Context) {
    private val cacheLock = Any()
    private val cacheDir = File(context.cacheDir, "jetdm_media_cache").apply { mkdirs() }
    private val dbProvider = StandaloneDatabaseProvider(context)
    private val metaPrefs = context.getSharedPreferences("jetdm_media_cache_meta", Context.MODE_PRIVATE)

    @Volatile
    private var activeMaxMb: Int = 1024

    @Volatile
    private var simpleCache: SimpleCache? = null

    private val _cacheVersion = MutableStateFlow(0)
    val cacheVersion: StateFlow<Int> = _cacheVersion.asStateFlow()

    private val _totalUsedBytes = MutableStateFlow(0L)
    val totalUsedBytes: StateFlow<Long> = _totalUsedBytes.asStateFlow()

    fun ensureCache(maxMb: Int): SimpleCache {
        val safeMb = maxMb.coerceIn(128, 16384)
        synchronized(cacheLock) {
            val current = simpleCache
            if (current != null && activeMaxMb == safeMb) {
                return current
            }
            if (current != null) {
                runCatching { current.release() }
                simpleCache = null
            }
            activeMaxMb = safeMb
            val maxBytes = safeMb.toLong() * 1024L * 1024L
            val created = SimpleCache(
                cacheDir,
                LeastRecentlyUsedCacheEvictor(maxBytes),
                dbProvider
            )
            simpleCache = created
            _totalUsedBytes.value = runCatching { created.cacheSpace }.getOrDefault(0L)
            _cacheVersion.value++
            return created
        }
    }

    fun getCacheKey(rawUrl: String): String = UniversalMediaExtractor.normalizeUrl(rawUrl)

    fun recordAccess(rawUrl: String) {
        val key = getCacheKey(rawUrl)
        val map = loadMetaMap()
        map.put(key, System.currentTimeMillis())
        metaPrefs.edit().putString(META_KEY, map.toString()).apply()
    }

    private fun loadMetaMap(): JSONObject {
        val raw = metaPrefs.getString(META_KEY, null) ?: return JSONObject()
        return runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
    }

    fun pruneExpiredEntries(ttlDays: Int, maxMb: Int) {
        val cache = ensureCache(maxMb)
        if (ttlDays <= 0) {
            refreshUsedBytes()
            return
        }
        val cutoffMs = System.currentTimeMillis() - ttlDays.toLong() * 24L * 60L * 60L * 1000L
        synchronized(cacheLock) {
            val map = loadMetaMap()
            val keys = cache.keys.toList()
            var changed = false
            for (key in keys) {
                val lastAccess = if (map.has(key)) map.optLong(key, 0L) else 0L
                val effectiveTs = if (lastAccess > 0L) {
                    lastAccess
                } else {
                    // Fallback to span timestamp if metadata missing
                    runCatching { cache.getCachedSpans(key).maxOfOrNull { it.lastTouchTimestamp } ?: 0L }.getOrDefault(0L)
                }
                if (effectiveTs in 1 until cutoffMs) {
                    runCatching { cache.removeResource(key) }
                    map.remove(key)
                    changed = true
                }
            }
            if (changed) {
                metaPrefs.edit().putString(META_KEY, map.toString()).apply()
            }
            _totalUsedBytes.value = runCatching { cache.cacheSpace }.getOrDefault(0L)
        }
    }

    fun removeUrlCache(rawUrl: String) {
        val key = getCacheKey(rawUrl)
        synchronized(cacheLock) {
            val cache = simpleCache ?: return
            runCatching { cache.removeResource(key) }
            val map = loadMetaMap()
            map.remove(key)
            metaPrefs.edit().putString(META_KEY, map.toString()).apply()
            _totalUsedBytes.value = runCatching { cache.cacheSpace }.getOrDefault(0L)
        }
    }

    fun clearAllCache(maxMb: Int) {
        synchronized(cacheLock) {
            val cache = simpleCache
            if (cache != null) {
                cache.keys.toList().forEach { key ->
                    runCatching { cache.removeResource(key) }
                }
                runCatching { cache.release() }
                simpleCache = null
            }
            runCatching { cacheDir.deleteRecursively() }
            cacheDir.mkdirs()
            metaPrefs.edit().clear().apply()
            ensureCache(maxMb)
        }
    }

    fun refreshUsedBytes(): Long {
        val bytes = synchronized(cacheLock) {
            runCatching { simpleCache?.cacheSpace ?: dirSize(cacheDir) }.getOrDefault(0L)
        }
        _totalUsedBytes.value = bytes
        return bytes
    }

    fun getCachedRangeInfo(rawUrl: String): CachedRangeInfo {
        val key = getCacheKey(rawUrl)
        synchronized(cacheLock) {
            val cache = simpleCache ?: return CachedRangeInfo(-1L, 0L, emptyList())
            val spans = runCatching { cache.getCachedSpans(key) }.getOrDefault(emptySet())
            val totalLen = runCatching {
                ContentMetadata.getContentLength(cache.getContentMetadata(key))
            }.getOrDefault(-1L)

            val rawRanges = spans
                .filter { it.isCached && it.length > 0L }
                .map { it.position..(it.position + it.length - 1L) }
            val merged = CacheSegmentPlanner.mergeRanges(rawRanges)
            val totalCached = merged.sumOf { it.last - it.first + 1L }
            return CachedRangeInfo(
                totalLengthBytes = totalLen,
                cachedBytes = totalCached,
                ranges = merged
            )
        }
    }

    fun buildDataSourceFactory(
        proxyConfig: ProxyConfig,
        settings: AppSettings,
        userAgent: String = "",
        referer: String = "",
        cookies: String = ""
    ): DataSource.Factory {
        val cache = ensureCache(settings.playerCacheMaxMb)
        val okClient = ProxyOkHttpFactory.createClient(
            proxyConfig = proxyConfig,
            connectTimeoutSec = 15L,
            readTimeoutSec = 30L
        )
        val headers = mutableMapOf<String, String>()
        if (referer.isNotBlank()) {
            headers["Referer"] = referer
            runCatching {
                val uri = Uri.parse(referer)
                if (!uri.scheme.isNullOrBlank() && !uri.host.isNullOrBlank()) {
                    val portSuffix = if (uri.port > 0 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
                    headers["Origin"] = "${uri.scheme}://${uri.host}$portSuffix"
                }
            }
        }
        if (cookies.isNotBlank()) headers["Cookie"] = cookies

        val httpFactory = OkHttpDataSource.Factory(okClient)
            .setUserAgent(userAgent.ifBlank { settings.defaultUserAgent })
            .setDefaultRequestProperties(headers)

        val upstreamFactory = DefaultDataSource.Factory(context, httpFactory)

        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .setCacheKeyFactory { dataSpec ->
                dataSpec.key ?: getCacheKey(dataSpec.uri.toString())
            }
    }

    /**
     * Copies every cached byte range for [rawUrl] straight into [targetFile] at its exact offset
     * and returns a SegmentState plan where cached ranges are marked done=true so JetDM's
     * multi-segment downloader skips them and fetches ONLY the missing byte gaps!
     */
    suspend fun exportCachedRangesToFile(
        rawUrl: String,
        targetFile: File,
        desiredThreads: Int,
        knownTotalBytes: Long = -1L
    ): CacheExportResult = withContext(Dispatchers.IO) {
        val key = getCacheKey(rawUrl)
        val spansCopy: List<CacheSpan>
        val resolvedTotal: Long

        synchronized(cacheLock) {
            val cache = simpleCache
            if (cache == null) {
                return@withContext CacheExportResult(
                    targetFile = targetFile,
                    totalBytes = knownTotalBytes,
                    copiedBytes = 0L,
                    segments = emptyList(),
                    reusedCache = false
                )
            }
            val metaLen = runCatching {
                ContentMetadata.getContentLength(cache.getContentMetadata(key))
            }.getOrDefault(-1L)
            resolvedTotal = if (metaLen > 0L) metaLen else knownTotalBytes
            spansCopy = runCatching { cache.getCachedSpans(key).filter { it.isCached && it.length > 0L && it.file != null } }
                .getOrDefault(emptyList())
        }

        if (resolvedTotal <= 0L || spansCopy.isEmpty()) {
            return@withContext CacheExportResult(
                targetFile = targetFile,
                totalBytes = resolvedTotal,
                copiedBytes = 0L,
                segments = emptyList(),
                reusedCache = false
            )
        }

        targetFile.parentFile?.mkdirs()
        val copiedRanges = mutableListOf<LongRange>()
        var totalCopied = 0L

        RandomAccessFile(targetFile, "rw").use { raf ->
            raf.setLength(resolvedTotal)
            val buf = ByteArray(64 * 1024)
            for (span in spansCopy) {
                val src = span.file ?: continue
                if (!src.exists() || span.position >= resolvedTotal) continue
                val maxCopyLen = min(span.length, resolvedTotal - span.position)
                if (maxCopyLen <= 0L) continue

                runCatching {
                    raf.seek(span.position)
                    var remaining = maxCopyLen
                    FileInputStream(src).use { inp ->
                        while (remaining > 0L) {
                            val toRead = min(buf.size.toLong(), remaining).toInt()
                            val r = inp.read(buf, 0, toRead)
                            if (r <= 0) break
                            raf.write(buf, 0, r)
                            remaining -= r
                        }
                    }
                    val actuallyCopied = maxCopyLen - remaining
                    if (actuallyCopied > 0L) {
                        copiedRanges.add(span.position..(span.position + actuallyCopied - 1L))
                        totalCopied += actuallyCopied
                    }
                }
            }
        }

        val merged = CacheSegmentPlanner.mergeRanges(copiedRanges)
        val exactCopied = merged.sumOf { it.last - it.first + 1L }
        val segments = CacheSegmentPlanner.buildDownloadSegments(resolvedTotal, merged, desiredThreads)

        CacheExportResult(
            targetFile = targetFile,
            totalBytes = resolvedTotal,
            copiedBytes = exactCopied,
            segments = segments,
            reusedCache = exactCopied > 0L
        )
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    companion object {
        private const val META_KEY = "last_access_json"
    }
}
