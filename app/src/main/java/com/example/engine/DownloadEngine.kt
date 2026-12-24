package com.example.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import com.example.data.db.DownloadDao
import com.example.data.model.AppSettings
import com.example.data.model.DownloadCategory
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTaskEntity
import com.example.data.model.SegmentState
import com.example.data.prefs.SettingsRepository
import com.example.service.DownloadForegroundService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min

class DownloadEngine(
    private val context: Context,
    private val dao: DownloadDao,
    private val settingsRepository: SettingsRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dispatchMutex = Mutex()
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val taskRateLimiters = ConcurrentHashMap<Long, TokenBucketRateLimiter>()
    private val taskCurrentSpeeds = ConcurrentHashMap<Long, Long>()

    val globalRateLimiter = TokenBucketRateLimiter()

    private val _totalSpeedBytesPerSec = MutableStateFlow(0L)
    val totalSpeedBytesPerSec: StateFlow<Long> = _totalSpeedBytesPerSec.asStateFlow()

    private val _speedHistoryBytesPerSec = MutableStateFlow(List(48) { 0L })
    val speedHistoryBytesPerSec: StateFlow<List<Long>> = _speedHistoryBytesPerSec.asStateFlow()

    private val _activeCount = MutableStateFlow(0)
    val activeCount: StateFlow<Int> = _activeCount.asStateFlow()

    @Volatile
    private var currentSettings: AppSettings = AppSettings()

    private var lastSpeedLimitKbps: Long = Long.MIN_VALUE
    private var lastMaxConcurrent: Int = -1
    private var lastWifiOnly: Boolean = false
    private var lastSchedulerEnabled: Boolean = false

    private val lockGuard = Any()
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    init {
        registerNetworkCallback()

        scope.launch {
            settingsRepository.settingsFlow.collect { settings ->
                currentSettings = settings
                val speedChanged = settings.globalSpeedLimitKbps != lastSpeedLimitKbps
                val dispatchRelevantChanged =
                    settings.maxConcurrentDownloads != lastMaxConcurrent ||
                        settings.wifiOnly != lastWifiOnly ||
                        settings.schedulerEnabled != lastSchedulerEnabled

                if (speedChanged) {
                    lastSpeedLimitKbps = settings.globalSpeedLimitKbps
                    globalRateLimiter.setLimitKbps(settings.globalSpeedLimitKbps)
                }
                if (dispatchRelevantChanged) {
                    lastMaxConcurrent = settings.maxConcurrentDownloads
                    lastWifiOnly = settings.wifiOnly
                    lastSchedulerEnabled = settings.schedulerEnabled
                    dispatchQueue()
                }
            }
        }
        // Reset any interrupted tasks from a prior process kill into PAUSED
        scope.launch {
            val stale = dao.getActiveTasks()
            stale.forEach { task ->
                dao.updateStatus(task.id, DownloadStatus.PAUSED.name, 0L, -1L, null)
            }
            dispatchQueue()
        }
        // Telemetry loop (2 Hz instant readout, 1 Hz sparkline history & scheduler)
        scope.launch {
            var tick = 0
            while (isActive) {
                delay(500L)
                tick++
                val sumSpeed = taskCurrentSpeeds.values.sum()
                _totalSpeedBytesPerSec.value = sumSpeed
                _activeCount.value = activeJobs.size

                if (tick % 2 == 0) {
                    val prev = _speedHistoryBytesPerSec.value
                    _speedHistoryBytesPerSec.value = prev.drop(1) + sumSpeed
                    checkSchedulerTick()
                }
            }
        }
    }

    private fun registerNetworkCallback() {
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch { dispatchQueue() }
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    ) {
                        scope.launch { dispatchQueue() }
                    }
                }
            })
        }
    }

    private fun updateWakeLocks(hasActiveDownloads: Boolean) {
        synchronized(lockGuard) {
            if (hasActiveDownloads) {
                runCatching {
                    if (wakeLock == null) {
                        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                        wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JetDM::DownloadWakeLock")
                            ?.apply { setReferenceCounted(false) }
                    }
                    if (wakeLock?.isHeld == false) {
                        wakeLock?.acquire(60 * 60 * 1000L) // 1 hour safety cap
                    }
                }
                runCatching {
                    if (wifiLock == null) {
                        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                        } else {
                            @Suppress("DEPRECATION")
                            WifiManager.WIFI_MODE_FULL_HIGH_PERF
                        }
                        wifiLock = wm?.createWifiLock(mode, "JetDM::DownloadWifiLock")
                            ?.apply { setReferenceCounted(false) }
                    }
                    if (wifiLock?.isHeld == false) {
                        wifiLock?.acquire()
                    }
                }
            } else {
                runCatching {
                    if (wakeLock?.isHeld == true) wakeLock?.release()
                }
                runCatching {
                    if (wifiLock?.isHeld == true) wifiLock?.release()
                }
            }
        }
    }

    private fun updateInstantTelemetry() {
        _totalSpeedBytesPerSec.value = taskCurrentSpeeds.values.sum()
        _activeCount.value = activeJobs.size
    }

    private fun effectiveChunkSize(taskLimiter: TokenBucketRateLimiter): Int {
        return min(
            globalRateLimiter.recommendedChunkSize(TokenBucketRateLimiter.DEFAULT_CHUNK_SIZE),
            taskLimiter.recommendedChunkSize(TokenBucketRateLimiter.DEFAULT_CHUNK_SIZE)
        ).coerceIn(1024, TokenBucketRateLimiter.DEFAULT_CHUNK_SIZE)
    }

    suspend fun enqueueDownload(
        url: String,
        fileName: String? = null,
        category: DownloadCategory? = null,
        threadCount: Int? = null,
        speedLimitKbps: Long = 0L,
        isHlsStream: Boolean = false,
        mimeType: String = "application/octet-stream",
        totalBytes: Long = -1L,
        supportsRanges: Boolean = false,
        userAgent: String = "",
        referer: String = "",
        cookies: String = "",
        customHeaders: String = "",
        proxyOverrideMode: String = "INHERIT",
        proxyOverrideHost: String = "",
        proxyOverridePort: Int = 0,
        thumbnailUrl: String? = null,
        startImmediately: Boolean = true
    ): Long {
        val settings = settingsRepository.settingsFlow.first()
        val normalizedUrl = UniversalMediaExtractor.normalizeUrl(url)
        val effectiveHls = isHlsStream || normalizedUrl.contains(".m3u8", ignoreCase = true)
        val rawName = fileName?.takeIf { it.isNotBlank() }
            ?: UniversalMediaExtractor.extractFileName(normalizedUrl, null, mimeType)
        val finalName = if (effectiveHls && !rawName.endsWith(".ts", true) && !rawName.endsWith(".mp4", true)) {
            "${rawName.substringBeforeLast('.')}.ts"
        } else {
            rawName
        }
        val effectiveMime = if (mimeType.isBlank() || mimeType == "application/octet-stream") {
            FileExportHelper.guessMimeType(finalName)
        } else {
            mimeType
        }
        val effectiveCategory = category ?: DownloadCategory.fromFileNameAndMime(finalName, effectiveMime)
        val dir = FileExportHelper.getAppDownloadDir(context, effectiveCategory)
        val targetFile = FileExportHelper.uniqueFile(dir, finalName)

        val initialStatus = when {
            !startImmediately -> DownloadStatus.PAUSED
            settings.schedulerEnabled && !isWithinScheduleWindow(settings) -> DownloadStatus.SCHEDULED
            else -> DownloadStatus.QUEUED
        }

        val entity = DownloadTaskEntity(
            url = normalizedUrl,
            fileName = targetFile.name,
            localPath = targetFile.absolutePath,
            mimeType = effectiveMime,
            category = effectiveCategory.name,
            status = initialStatus.name,
            totalBytes = totalBytes,
            threadCount = (threadCount ?: settings.defaultThreads).coerceIn(1, 16),
            supportsRanges = supportsRanges,
            isHlsStream = effectiveHls,
            speedLimitKbps = speedLimitKbps.coerceAtLeast(0L),
            userAgent = userAgent.ifBlank { settings.defaultUserAgent },
            referer = referer,
            cookies = cookies,
            customHeaders = customHeaders,
            proxyOverrideMode = proxyOverrideMode,
            proxyOverrideHost = proxyOverrideHost,
            proxyOverridePort = proxyOverridePort,
            thumbnailUrl = thumbnailUrl
        )
        val id = dao.insert(entity)
        dispatchQueue()
        return id
    }

    /**
     * Enqueues a download pre-seeded with already-cached byte ranges from the streaming player,
     * so JetDM skips every cached span and downloads ONLY the missing ranges in parallel.
     */
    suspend fun enqueueFromCache(
        url: String,
        mediaCacheManager: MediaCacheManager,
        fileName: String? = null,
        mimeType: String = "video/mp4",
        totalBytes: Long = -1L,
        userAgent: String = "",
        referer: String = "",
        cookies: String = ""
    ): Pair<Long, Long> {
        val settings = settingsRepository.settingsFlow.first()
        val normalizedUrl = UniversalMediaExtractor.normalizeUrl(url)
        val effectiveHls = normalizedUrl.contains(".m3u8", ignoreCase = true)
        val rawName = fileName?.takeIf { it.isNotBlank() }
            ?: UniversalMediaExtractor.extractFileName(normalizedUrl, null, mimeType)
        val finalName = if (effectiveHls && !rawName.endsWith(".ts", true) && !rawName.endsWith(".mp4", true)) {
            "${rawName.substringBeforeLast('.')}.ts"
        } else {
            rawName
        }
        val effectiveMime = if (mimeType.isBlank() || mimeType == "application/octet-stream") {
            FileExportHelper.guessMimeType(finalName)
        } else {
            mimeType
        }
        val effectiveCategory = DownloadCategory.fromFileNameAndMime(finalName, effectiveMime)
        val dir = FileExportHelper.getAppDownloadDir(context, effectiveCategory)
        val targetFile = FileExportHelper.uniqueFile(dir, finalName)

        if (effectiveHls) {
            val id = enqueueDownload(
                url = normalizedUrl,
                fileName = finalName,
                category = effectiveCategory,
                isHlsStream = true,
                mimeType = effectiveMime,
                userAgent = userAgent,
                referer = referer,
                cookies = cookies
            )
            return id to 0L
        }

        val export = mediaCacheManager.exportCachedRangesToFile(
            rawUrl = normalizedUrl,
            targetFile = targetFile,
            desiredThreads = settings.defaultThreads,
            knownTotalBytes = totalBytes
        )

        if (export.reusedCache && export.totalBytes > 0L && export.segments.isNotEmpty()) {
            val allDone = export.copiedBytes >= export.totalBytes
            val entity = DownloadTaskEntity(
                url = normalizedUrl,
                fileName = targetFile.name,
                localPath = targetFile.absolutePath,
                mimeType = effectiveMime,
                category = effectiveCategory.name,
                status = if (allDone) DownloadStatus.COMPLETED.name else DownloadStatus.QUEUED.name,
                totalBytes = export.totalBytes,
                downloadedBytes = export.copiedBytes.coerceAtMost(export.totalBytes),
                threadCount = settings.defaultThreads.coerceIn(1, 16),
                supportsRanges = true,
                segmentsJson = SegmentState.encodeList(export.segments),
                isHlsStream = false,
                userAgent = userAgent.ifBlank { settings.defaultUserAgent },
                referer = referer,
                cookies = cookies
            )
            val id = dao.insert(entity)
            if (allDone) {
                finalizeCompletedTask(entity.copy(id = id), targetFile, settings)
            } else {
                dispatchQueue()
            }
            return id to export.copiedBytes
        }

        val id = enqueueDownload(
            url = normalizedUrl,
            fileName = finalName,
            category = effectiveCategory,
            isHlsStream = false,
            mimeType = effectiveMime,
            totalBytes = export.totalBytes,
            userAgent = userAgent,
            referer = referer,
            cookies = cookies
        )
        return id to 0L
    }

    fun pauseTask(taskId: Long) {
        scope.launch {
            activeJobs.remove(taskId)?.cancel()
            taskCurrentSpeeds.remove(taskId)
            taskRateLimiters.remove(taskId)
            updateInstantTelemetry()
            dao.updateStatus(taskId, DownloadStatus.PAUSED.name, 0L, -1L, null)
            dispatchQueue()
        }
    }

    fun resumeTask(taskId: Long) {
        scope.launch {
            val task = dao.getById(taskId) ?: return@launch
            if (task.statusEnum == DownloadStatus.COMPLETED) return@launch
            dao.updateStatus(taskId, DownloadStatus.QUEUED.name, 0L, -1L, null)
            dispatchQueue()
        }
    }

    fun restartTask(taskId: Long) {
        scope.launch {
            activeJobs.remove(taskId)?.cancel()
            taskCurrentSpeeds.remove(taskId)
            taskRateLimiters.remove(taskId)
            updateInstantTelemetry()
            val task = dao.getById(taskId) ?: return@launch
            runCatching { File(task.localPath).delete() }
            runCatching { File("${task.localPath}.hls_tmp").deleteRecursively() }
            dao.update(
                task.copy(
                    status = DownloadStatus.QUEUED.name,
                    downloadedBytes = 0L,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
                    segmentsJson = "",
                    hlsDoneSegments = 0,
                    errorMessage = null,
                    retryCount = 0
                )
            )
            dispatchQueue()
        }
    }

    fun pauseAll() {
        scope.launch {
            val ids = activeJobs.keys.toList()
            ids.forEach { id ->
                activeJobs.remove(id)?.cancel()
                taskCurrentSpeeds.remove(id)
                taskRateLimiters.remove(id)
            }
            updateInstantTelemetry()
            val all = dao.getAllSnapshot()
            all.filter {
                it.statusEnum in setOf(
                    DownloadStatus.DOWNLOADING,
                    DownloadStatus.QUEUED,
                    DownloadStatus.ANALYZING,
                    DownloadStatus.MERGING
                )
            }.forEach {
                dao.updateStatus(it.id, DownloadStatus.PAUSED.name, 0L, -1L, null)
            }
            syncForegroundService()
        }
    }

    fun resumeAll() {
        scope.launch {
            val all = dao.getAllSnapshot()
            all.filter {
                it.statusEnum in setOf(DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.SCHEDULED)
            }.forEach {
                dao.updateStatus(it.id, DownloadStatus.QUEUED.name, 0L, -1L, null)
            }
            dispatchQueue()
        }
    }

    fun deleteTask(taskId: Long, deleteFileFromDisk: Boolean) {
        scope.launch {
            activeJobs.remove(taskId)?.cancel()
            taskCurrentSpeeds.remove(taskId)
            taskRateLimiters.remove(taskId)
            updateInstantTelemetry()
            val task = dao.getById(taskId)
            if (deleteFileFromDisk && task != null) {
                runCatching { File(task.localPath).delete() }
                runCatching { File("${task.localPath}.hls_tmp").deleteRecursively() }
            }
            dao.deleteById(taskId)
            dispatchQueue()
        }
    }

    fun updateTaskSpeedLimit(taskId: Long, limitKbps: Long) {
        scope.launch {
            val clean = limitKbps.coerceAtLeast(0L)
            dao.updateTaskSpeedLimit(taskId, clean)
            taskRateLimiters[taskId]?.setLimitKbps(clean)
        }
    }

    fun refreshTaskUrl(taskId: Long, newUrl: String) {
        scope.launch {
            activeJobs.remove(taskId)?.cancel()
            taskCurrentSpeeds.remove(taskId)
            taskRateLimiters.remove(taskId)
            updateInstantTelemetry()
            dao.updateUrl(taskId, UniversalMediaExtractor.normalizeUrl(newUrl))
            dao.updateStatus(taskId, DownloadStatus.QUEUED.name, 0L, -1L, null)
            dispatchQueue()
        }
    }

    suspend fun dispatchQueue() = dispatchMutex.withLock {
        val settings = currentSettings
        if (settings.wifiOnly && !isOnWifi()) {
            syncForegroundService()
            return
        }
        val queued = dao.getQueuedTasks()
        for (task in queued) {
            if (activeJobs.size >= settings.maxConcurrentDownloads) break
            if (activeJobs.containsKey(task.id)) continue
            if (task.statusEnum == DownloadStatus.SCHEDULED &&
                settings.schedulerEnabled && !isWithinScheduleWindow(settings)
            ) {
                continue
            }
            val job = scope.launch {
                runTaskWithRetry(task.id)
            }
            activeJobs[task.id] = job
        }
        syncForegroundService()
    }

    private suspend fun checkSchedulerTick() {
        val settings = currentSettings
        if (!settings.schedulerEnabled) return
        val inWindow = isWithinScheduleWindow(settings)
        if (inWindow) {
            dispatchQueue()
        } else if (settings.autoPauseOutsideSchedule && activeJobs.isNotEmpty()) {
            val ids = activeJobs.keys.toList()
            ids.forEach { id ->
                activeJobs.remove(id)?.cancel()
                taskCurrentSpeeds.remove(id)
                taskRateLimiters.remove(id)
                dao.updateStatus(id, DownloadStatus.SCHEDULED.name, 0L, -1L, null)
            }
            updateInstantTelemetry()
            syncForegroundService()
        }
    }

    private fun isWithinScheduleWindow(settings: AppSettings): Boolean {
        val now = Calendar.getInstance()
        val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val startMin = settings.scheduleStartHour * 60 + settings.scheduleStartMinute
        val endMin = settings.scheduleEndHour * 60 + settings.scheduleEndMinute
        return if (startMin <= endMin) {
            nowMin in startMin until endMin
        } else {
            nowMin >= startMin || nowMin < endMin
        }
    }

    private fun isOnWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun syncForegroundService() {
        val active = activeJobs.size
        _activeCount.value = active
        updateWakeLocks(active > 0)
        if (active > 0) {
            DownloadForegroundService.startOrUpdate(context)
        } else {
            DownloadForegroundService.stop(context)
        }
    }

    private suspend fun runTaskWithRetry(taskId: Long) {
        val myJob = coroutineContext[Job]
        val taskLimiter = TokenBucketRateLimiter()
        taskRateLimiters[taskId] = taskLimiter

        try {
            var attempt = 0
            while (true) {
                val task = dao.getById(taskId) ?: return
                val settings = currentSettings
                taskLimiter.setLimitKbps(task.speedLimitKbps)

                try {
                    if (task.isHlsStream) {
                        executeHlsDownload(task, settings, taskLimiter)
                    } else {
                        executeHttpDownload(task, settings, taskLimiter)
                    }
                    return
                } catch (e: CancellationException) {
                    throw e
                } catch (e: NonRetryableDownloadException) {
                    taskCurrentSpeeds.remove(taskId)
                    updateInstantTelemetry()
                    dao.updateStatus(
                        taskId,
                        DownloadStatus.FAILED.name,
                        0L,
                        -1L,
                        e.localizedMessage ?: "Download failed"
                    )
                    return
                } catch (e: Exception) {
                    taskCurrentSpeeds.remove(taskId)
                    updateInstantTelemetry()
                    attempt++
                    val maxRetries = if (settings.autoRetryEnabled) settings.maxRetries.coerceIn(0, 20) else 0
                    if (attempt <= maxRetries) {
                        val backoffMs = (attempt * 2000L).coerceAtMost(10000L)
                        dao.updateStatus(
                            taskId,
                            DownloadStatus.ANALYZING.name,
                            0L,
                            -1L,
                            "تلاش مجدد $attempt/$maxRetries: ${e.localizedMessage ?: "خطای شبکه"}"
                        )
                        delay(backoffMs)
                    } else {
                        dao.updateStatus(
                            taskId,
                            DownloadStatus.FAILED.name,
                            0L,
                            -1L,
                            e.localizedMessage ?: e.javaClass.simpleName
                        )
                        return
                    }
                }
            }
        } finally {
            if (myJob == null || activeJobs.remove(taskId, myJob)) {
                if (myJob == null) activeJobs.remove(taskId)
                taskCurrentSpeeds.remove(taskId)
                taskRateLimiters.remove(taskId, taskLimiter)
                updateInstantTelemetry()
            } else {
                taskRateLimiters.remove(taskId, taskLimiter)
            }
            scope.launch { dispatchQueue() }
        }
    }

    private class NonRetryableDownloadException(message: String) : Exception(message)
    private class RangeRejectedException(message: String) : Exception(message)

    private suspend fun executeHttpDownload(
        initialTask: DownloadTaskEntity,
        settings: AppSettings,
        taskLimiter: TokenBucketRateLimiter
    ) {
        dao.updateStatus(initialTask.id, DownloadStatus.ANALYZING.name, 0L, -1L, null)
        val proxyConfig = ProxyOkHttpFactory.resolveProxyConfig(settings, initialTask)
        val client = ProxyOkHttpFactory.createClient(proxyConfig)

        var task = initialTask
        // Safe probe: try HEAD first, then optional Range 0-0; NEVER fail if server rejects HEAD or Range!
        if (task.totalBytes <= 0L || task.segmentsJson.isBlank()) {
            var probedSupportsRanges = task.supportsRanges
            var probedTotalLength = task.totalBytes
            var probedMime = task.mimeType
            var probedIsHls = false
            var probedIsHtml = false
            var gotProbe = false

            // 1) Try lightweight HEAD first
            runCatching {
                val headReq = buildBaseRequest(task, settings).head().build()
                client.newCall(headReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val ct = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase(Locale.US) ?: ""
                        probedIsHls = resp.request.url.toString().contains(".m3u8", true) ||
                            ct.contains("mpegurl") || ct.contains("vnd.apple")
                        probedIsHtml = ct.contains("text/html") || ct.contains("application/xhtml")
                        probedSupportsRanges = resp.header("Accept-Ranges")?.contains("bytes", true) == true
                        val len = resp.header("Content-Length")?.trim()?.toLongOrNull() ?: -1L
                        if (len > 0L) probedTotalLength = len
                        if (ct.isNotBlank()) probedMime = ct
                        gotProbe = true
                    }
                }
            }

            // 2) If HEAD didn't tell us size or range support, gently try Range: bytes=0-0
            if (!gotProbe || (probedTotalLength <= 0L && !probedIsHls && !probedIsHtml)) {
                runCatching {
                    val rangeReq = buildBaseRequest(task, settings)
                        .header("Range", "bytes=0-0")
                        .get()
                        .build()
                    client.newCall(rangeReq).execute().use { resp ->
                        if (resp.isSuccessful || resp.code == 206) {
                            val ct = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase(Locale.US) ?: ""
                            probedIsHls = resp.request.url.toString().contains(".m3u8", true) ||
                                ct.contains("mpegurl") || ct.contains("vnd.apple")
                            probedIsHtml = ct.contains("text/html") || ct.contains("application/xhtml")
                            probedSupportsRanges = resp.code == 206 ||
                                resp.header("Accept-Ranges")?.contains("bytes", true) == true
                            val len = UniversalMediaExtractor.parseTotalLengthSafe(
                                resp.code,
                                resp.header("Content-Range"),
                                resp.header("Content-Length")
                            )
                            if (len > 0L) probedTotalLength = len
                            if (ct.isNotBlank()) probedMime = ct
                        } else if (resp.code == 416 || resp.code == 400 || resp.code == 501) {
                            probedSupportsRanges = false
                        }
                    }
                }
            }

            // Auto-switch to HLS engine if server returned an M3U8 playlist!
            if (probedIsHls) {
                task = task.copy(isHlsStream = true, mimeType = "video/mp2t", supportsRanges = false)
                dao.update(task)
                executeHlsDownload(task, settings, taskLimiter)
                return
            }

            // Guard against downloading HTML error/login pages as video/audio!
            if (probedIsHtml && task.categoryEnum in setOf(DownloadCategory.VIDEO, DownloadCategory.AUDIO, DownloadCategory.ARCHIVE, DownloadCategory.PROGRAM)) {
                throw NonRetryableDownloadException("لینک منقضی شده یا صفحه HTML برگرداند (از مرورگر شکارچی لینک تازه بگیرید)")
            }

            val segments = if (probedSupportsRanges && probedTotalLength >= 1024 * 1024L && task.threadCount > 1) {
                buildSegments(probedTotalLength, task.threadCount.coerceIn(1, 16))
            } else {
                emptyList()
            }

            task = task.copy(
                totalBytes = probedTotalLength,
                supportsRanges = probedSupportsRanges,
                mimeType = probedMime,
                segmentsJson = SegmentState.encodeList(segments),
                status = DownloadStatus.DOWNLOADING.name,
                errorMessage = null
            )
            dao.update(task)
        } else {
            dao.updateStatus(task.id, DownloadStatus.DOWNLOADING.name, 0L, -1L, null)
        }

        val targetFile = File(task.localPath)
        targetFile.parentFile?.mkdirs()

        val existingSegments = task.segments
        if (task.supportsRanges && task.totalBytes > 0L && existingSegments.isNotEmpty()) {
            // If partial file was deleted/corrupted on disk, reset segment progress so we never write zero-filled holes.
            val fileReadyForResume = targetFile.exists() && targetFile.length() == task.totalBytes
            val safeSegments = if (fileReadyForResume) {
                existingSegments
            } else {
                buildSegments(task.totalBytes, existingSegments.size)
            }
            if (!fileReadyForResume && existingSegments.any { it.downloadedBytes > 0L }) {
                task = task.copy(
                    downloadedBytes = 0L,
                    segmentsJson = SegmentState.encodeList(safeSegments)
                )
                dao.update(task)
            }

            try {
                runMultiSegmentDownload(task, safeSegments, targetFile, client, settings, taskLimiter)
                finalizeCompletedTask(task, targetFile, settings)
            } catch (e: CancellationException) {
                throw e
            } catch (e: RangeRejectedException) {
                // Only fall back to single-stream when the server explicitly rejects parallel ranged requests.
                runCatching { targetFile.delete() }
                val fallbackTask = task.copy(
                    supportsRanges = false,
                    segmentsJson = "",
                    downloadedBytes = 0L
                )
                dao.update(fallbackTask)
                runSingleStreamDownload(fallbackTask, targetFile, client, settings, taskLimiter)
                finalizeCompletedTask(fallbackTask, targetFile, settings)
            }
        } else {
            runSingleStreamDownload(task, targetFile, client, settings, taskLimiter)
            finalizeCompletedTask(task, targetFile, settings)
        }
    }

    private suspend fun runMultiSegmentDownload(
        task: DownloadTaskEntity,
        initialSegments: List<SegmentState>,
        targetFile: File,
        client: OkHttpClient,
        settings: AppSettings,
        taskLimiter: TokenBucketRateLimiter
    ) = coroutineScope {
        val segmentStates = initialSegments.toMutableList()
        val segmentLock = Any()

        RandomAccessFile(targetFile, "rw").use { raf ->
            if (raf.length() != task.totalBytes) {
                raf.setLength(task.totalBytes)
            }
        }

        val totalDownloaded = AtomicLong(segmentStates.sumOf { it.downloadedBytes })
        val windowBytes = AtomicLong(0L)
        val speedTracker = SpeedTracker()

        val reporterJob = launch {
            while (isActive) {
                delay(500L)
                val now = System.currentTimeMillis()
                val bytesDelta = windowBytes.getAndSet(0L)
                val speed = speedTracker.record(bytesDelta, now)
                taskCurrentSpeeds[task.id] = speed
                updateInstantTelemetry()
                val done = totalDownloaded.get().coerceAtMost(task.totalBytes)
                val remaining = (task.totalBytes - done).coerceAtLeast(0L)
                val eta = if (speed > 0L) remaining / speed else -1L
                val encoded = synchronized(segmentLock) { SegmentState.encodeList(segmentStates) }
                dao.updateProgress(
                    id = task.id,
                    downloadedBytes = done,
                    totalBytes = task.totalBytes,
                    speedBytesPerSec = speed,
                    etaSeconds = eta,
                    segmentsJson = encoded,
                    hlsTotalSegments = 0,
                    hlsDoneSegments = 0
                )
            }
        }

        try {
            val jobs = segmentStates.indices.map { idx ->
                async(Dispatchers.IO) {
                    val maxSegRetries = 4
                    var segAttempt = 0
                    while (isActive) {
                        val seg = synchronized(segmentLock) { segmentStates[idx] }
                        if (seg.done || seg.downloadedBytes >= seg.totalBytes) return@async

                        val resumeFrom = seg.startByte + seg.downloadedBytes
                        try {
                            val req = buildBaseRequest(task, settings)
                                .header("Range", "bytes=$resumeFrom-${seg.endByte}")
                                .get()
                                .build()

                            client.newCall(req).execute().use { resp ->
                                if (resp.code == 200 || resp.code == 403 || resp.code == 416 ||
                                    resp.code == 429 || resp.code == 501 || resp.code == 503
                                ) {
                                    throw RangeRejectedException("Segment #$idx rejected range with HTTP ${resp.code}")
                                }
                                if (resp.code != 206) {
                                    throw IOException("Segment #$idx expected 206 but got HTTP ${resp.code}")
                                }
                                val bodyStream = resp.body?.byteStream()
                                    ?: throw IOException("Empty body for segment #$idx")

                                RandomAccessFile(targetFile, "rw").use { raf ->
                                    val channel = raf.channel
                                    var writePos = resumeFrom
                                    var segDone = seg.downloadedBytes
                                    val buf = ByteArray(TokenBucketRateLimiter.DEFAULT_CHUNK_SIZE)
                                    while (isActive) {
                                        val maxRead = effectiveChunkSize(taskLimiter).coerceAtMost(buf.size)
                                        val read = bodyStream.read(buf, 0, maxRead)
                                        if (read <= 0) break
                                        globalRateLimiter.acquire(read)
                                        taskLimiter.acquire(read)

                                        val bb = ByteBuffer.wrap(buf, 0, read)
                                        while (bb.hasRemaining()) {
                                            writePos += channel.write(bb, writePos)
                                        }
                                        segDone += read
                                        totalDownloaded.addAndGet(read.toLong())
                                        windowBytes.addAndGet(read.toLong())
                                        synchronized(segmentLock) {
                                            segmentStates[idx] = segmentStates[idx].copy(downloadedBytes = segDone)
                                        }
                                    }
                                    val finished = segDone >= seg.totalBytes
                                    synchronized(segmentLock) {
                                        segmentStates[idx] = segmentStates[idx].copy(
                                            downloadedBytes = segDone,
                                            done = finished
                                        )
                                    }
                                    if (!finished && isActive) {
                                        throw IOException("Unexpected EOF on segment #$idx ($segDone/${seg.totalBytes})")
                                    }
                                }
                            }
                            return@async
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: RangeRejectedException) {
                            throw e
                        } catch (e: Exception) {
                            segAttempt++
                            if (segAttempt > maxSegRetries || !isActive) throw e
                            delay((segAttempt * 1500L).coerceAtMost(6000L))
                        }
                    }
                }
            }
            jobs.awaitAll()
        } finally {
            reporterJob.cancel()
            taskCurrentSpeeds.remove(task.id)
            updateInstantTelemetry()
            val encoded = synchronized(segmentLock) { SegmentState.encodeList(segmentStates) }
            dao.updateProgress(
                id = task.id,
                downloadedBytes = totalDownloaded.get().coerceAtMost(task.totalBytes),
                totalBytes = task.totalBytes,
                speedBytesPerSec = 0L,
                etaSeconds = -1L,
                segmentsJson = encoded,
                hlsTotalSegments = 0,
                hlsDoneSegments = 0
            )
        }
    }

    private suspend fun runSingleStreamDownload(
        task: DownloadTaskEntity,
        targetFile: File,
        client: OkHttpClient,
        settings: AppSettings,
        taskLimiter: TokenBucketRateLimiter
    ) = coroutineScope {
        val existingLen = if (targetFile.exists() && task.supportsRanges) targetFile.length() else 0L
        if (task.supportsRanges && task.totalBytes > 0L && existingLen >= task.totalBytes) {
            return@coroutineScope
        }
        val reqBuilder = buildBaseRequest(task, settings)
        if (existingLen > 0L && task.supportsRanges) {
            reqBuilder.header("Range", "bytes=$existingLen-")
        }

        client.newCall(reqBuilder.get().build()).execute().use { resp ->
            if (resp.code == 416 && existingLen > 0L) {
                if (task.totalBytes > 0L && existingLen >= task.totalBytes) {
                    return@coroutineScope
                }
                runCatching { targetFile.delete() }
                throw IOException("Server returned HTTP 416; restarting stream from byte 0")
            }
            if (!resp.isSuccessful && resp.code != 206) {
                throw IOException("HTTP ${resp.code} ${resp.message}")
            }
            val ct = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase(Locale.US) ?: ""
            if (ct.contains("mpegurl") || ct.contains("vnd.apple")) {
                val hlsTask = task.copy(isHlsStream = true, mimeType = "video/mp2t")
                dao.update(hlsTask)
                executeHlsDownload(hlsTask, settings, taskLimiter)
                return@coroutineScope
            }
            if ((ct.contains("text/html") || ct.contains("application/xhtml")) &&
                task.categoryEnum in setOf(DownloadCategory.VIDEO, DownloadCategory.AUDIO, DownloadCategory.ARCHIVE, DownloadCategory.PROGRAM)
            ) {
                throw NonRetryableDownloadException("سرور به جای فایل، صفحه HTML برگرداند (لینک منقضی یا نیازمند کوکی مرورگر است)")
            }

            val appendMode = resp.code == 206 && existingLen > 0L
            val startOffset = if (appendMode) existingLen else 0L
            val totalBytes = UniversalMediaExtractor.parseTotalLengthSafe(
                resp.code,
                resp.header("Content-Range"),
                resp.header("Content-Length")
            ).let { detected ->
                when {
                    detected > 0L -> detected
                    else -> task.totalBytes
                }
            }
            val input = resp.body?.byteStream() ?: throw IOException("Empty response body")
            val downloaded = AtomicLong(startOffset)
            val windowBytes = AtomicLong(0L)
            val speedTracker = SpeedTracker()

            val reporter = launch {
                while (isActive) {
                    delay(500L)
                    val now = System.currentTimeMillis()
                    val speed = speedTracker.record(windowBytes.getAndSet(0L), now)
                    taskCurrentSpeeds[task.id] = speed
                    updateInstantTelemetry()
                    val done = downloaded.get()
                    val eta = if (speed > 0L && totalBytes > 0L) (totalBytes - done).coerceAtLeast(0L) / speed else -1L
                    dao.updateProgress(task.id, done, totalBytes, speed, eta, "", 0, 0)
                }
            }

            try {
                FileOutputStream(targetFile, appendMode).use { out ->
                    val buf = ByteArray(TokenBucketRateLimiter.DEFAULT_CHUNK_SIZE)
                    while (isActive) {
                        val maxRead = effectiveChunkSize(taskLimiter).coerceAtMost(buf.size)
                        val read = input.read(buf, 0, maxRead)
                        if (read <= 0) break
                        globalRateLimiter.acquire(read)
                        taskLimiter.acquire(read)
                        out.write(buf, 0, read)
                        downloaded.addAndGet(read.toLong())
                        windowBytes.addAndGet(read.toLong())
                    }
                }
                if (isActive && totalBytes > 0L && downloaded.get() < totalBytes) {
                    throw IOException("Incomplete download (${downloaded.get()}/$totalBytes)")
                }
            } finally {
                reporter.cancel()
                taskCurrentSpeeds.remove(task.id)
                updateInstantTelemetry()
                dao.updateProgress(task.id, downloaded.get(), totalBytes, 0L, -1L, "", 0, 0)
            }
        }
    }

    private data class HlsSegmentSpec(
        val index: Int,
        val url: String,
        val mediaSequence: Long,
        val keyUrl: String? = null,
        val ivHex: String? = null,
        val byteRangeLength: Long = -1L,
        val byteRangeOffset: Long = -1L
    )

    private suspend fun executeHlsDownload(
        task: DownloadTaskEntity,
        settings: AppSettings,
        taskLimiter: TokenBucketRateLimiter
    ) = coroutineScope {
        dao.updateStatus(task.id, DownloadStatus.ANALYZING.name, 0L, -1L, null)
        val proxyConfig = ProxyOkHttpFactory.resolveProxyConfig(settings, task)
        val client = ProxyOkHttpFactory.createClient(proxyConfig)

        var playlistUrl = task.url
        var playlistText = fetchText(client, playlistUrl, task, settings)
        // If master playlist, pick highest bandwidth variant automatically
        if (playlistText.contains("#EXT-X-STREAM-INF:")) {
            val base = playlistUrl.toHttpUrlOrNull()
            val lines = playlistText.lines().map { it.trim() }
            var bestBw = -1L
            var bestVariant: String? = null
            for (i in lines.indices) {
                if (lines[i].startsWith("#EXT-X-STREAM-INF:")) {
                    val bw = Regex("""BANDWIDTH=(\d+)""").find(lines[i])?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    val next = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                    if (next != null && bw >= bestBw) {
                        bestBw = bw
                        bestVariant = base?.resolve(next)?.toString() ?: next
                    }
                }
            }
            if (bestVariant != null) {
                playlistUrl = bestVariant
                playlistText = fetchText(client, playlistUrl, task, settings)
            }
        }

        val base = playlistUrl.toHttpUrlOrNull()
        val lines = playlistText.lines().map { it.trim() }
        var mediaSequence = 0L
        var currentKeyUrl: String? = null
        var currentIvHex: String? = null
        var initMapUrl: String? = null
        var pendingByteRangeLen = -1L
        var pendingByteRangeOff = -1L
        var runningByteOffset = 0L
        val segments = mutableListOf<HlsSegmentSpec>()

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSequence = line.substringAfter(":").trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val uri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.get(1)
                    if (!uri.isNullOrBlank()) {
                        initMapUrl = base?.resolve(uri)?.toString() ?: uri
                    }
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = Regex("""METHOD=([A-Za-z0-9-]+)""").find(line)?.groupValues?.get(1)?.uppercase(Locale.US)
                    if (method == "NONE") {
                        currentKeyUrl = null
                        currentIvHex = null
                    } else if (method == "AES-128") {
                        val uri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.get(1)
                        currentKeyUrl = uri?.let { base?.resolve(it)?.toString() ?: it }
                        currentIvHex = Regex("""IV=0[xX]([0-9a-fA-F]+)""").find(line)?.groupValues?.get(1)
                    } else if (method != null) {
                        throw NonRetryableDownloadException("این استریم HLS دارای رمزنگاری DRM ($method) است و قابل دانلود مستقیم نیست")
                    }
                }
                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    val br = line.substringAfter(":").trim()
                    val parts = br.split("@")
                    pendingByteRangeLen = parts[0].toLongOrNull() ?: -1L
                    pendingByteRangeOff = if (parts.size > 1) parts[1].toLongOrNull() ?: runningByteOffset else runningByteOffset
                    if (pendingByteRangeLen > 0L) {
                        runningByteOffset = pendingByteRangeOff + pendingByteRangeLen
                    }
                }
                line.isNotBlank() && !line.startsWith("#") -> {
                    val segUrl = base?.resolve(line)?.toString() ?: line
                    val idx = segments.size
                    segments.add(
                        HlsSegmentSpec(
                            index = idx,
                            url = segUrl,
                            mediaSequence = mediaSequence + idx,
                            keyUrl = currentKeyUrl,
                            ivHex = currentIvHex,
                            byteRangeLength = pendingByteRangeLen,
                            byteRangeOffset = pendingByteRangeOff
                        )
                    )
                    pendingByteRangeLen = -1L
                    pendingByteRangeOff = -1L
                }
            }
        }

        if (segments.isEmpty()) {
            throw IllegalStateException("پلی‌لیست HLS هیچ سگمنت ویدیویی ندارد")
        }

        // Cache AES-128 keys by URL so we fetch each key only once
        val keyCache = ConcurrentHashMap<String, ByteArray>()
        val uniqueKeyUrls = segments.mapNotNull { it.keyUrl }.distinct()
        for (kUrl in uniqueKeyUrls) {
            val kReq = buildBaseRequest(task, settings).url(kUrl).get().build()
            client.newCall(kReq).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("خطا در دریافت کلید AES-128 (HTTP ${resp.code})")
                val keyBytes = resp.body?.bytes() ?: throw IllegalStateException("کلید رمزنگاری خالی است")
                keyCache[kUrl] = keyBytes
            }
        }

        dao.updateStatus(task.id, DownloadStatus.DOWNLOADING.name, 0L, -1L, null)
        val tmpDir = File("${task.localPath}.hls_tmp").apply { mkdirs() }

        // Download fMP4 init segment if present
        val initMapFile = if (initMapUrl != null) {
            val f = File(tmpDir, "init_map.mp4")
            if (!f.exists() || f.length() == 0L) {
                val req = buildBaseRequest(task, settings).url(initMapUrl).get().build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        resp.body?.byteStream()?.use { inp ->
                            FileOutputStream(f).use { out -> inp.copyTo(out) }
                        }
                    }
                }
            }
            f.takeIf { it.exists() && it.length() > 0L }
        } else null

        val totalSegs = segments.size
        val doneSegs = AtomicInteger(0)
        val totalBytes = AtomicLong(0L)
        val windowBytes = AtomicLong(0L)
        val sem = Semaphore(task.threadCount.coerceIn(1, 6))
        val speedTracker = SpeedTracker()

        val reporter = launch {
            while (isActive) {
                delay(500L)
                val now = System.currentTimeMillis()
                val speed = speedTracker.record(windowBytes.getAndSet(0L), now)
                taskCurrentSpeeds[task.id] = speed
                updateInstantTelemetry()
                val done = doneSegs.get()
                val bytesSoFar = totalBytes.get()
                val estTotal = if (done > 0) (bytesSoFar * totalSegs) / done else -1L
                val eta = if (speed > 0L && estTotal > bytesSoFar) (estTotal - bytesSoFar) / speed else -1L
                dao.updateProgress(task.id, bytesSoFar, estTotal, speed, eta, "", totalSegs, done)
            }
        }

        try {
            segments.map { seg ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val segFile = File(tmpDir, "seg_${seg.index.toString().padStart(6, '0')}.ts")
                        val partFile = File(tmpDir, "seg_${seg.index.toString().padStart(6, '0')}.ts.part")
                        if (segFile.exists() && segFile.length() > 0L) {
                            totalBytes.addAndGet(segFile.length())
                            doneSegs.incrementAndGet()
                            return@withPermit
                        }

                        var segAttempt = 0
                        var lastErr: Exception? = null
                        while (segAttempt < 4 && isActive) {
                            var segBytesAdded = 0L
                            try {
                                runCatching { partFile.delete() }
                                val reqBuilder = buildBaseRequest(task, settings).url(seg.url)
                                if (seg.byteRangeLength > 0L && seg.byteRangeOffset >= 0L) {
                                    reqBuilder.header(
                                        "Range",
                                        "bytes=${seg.byteRangeOffset}-${seg.byteRangeOffset + seg.byteRangeLength - 1L}"
                                    )
                                }
                                client.newCall(reqBuilder.get().build()).execute().use { resp ->
                                    if (!resp.isSuccessful && resp.code != 206) {
                                        throw IOException("HLS segment ${seg.index} HTTP ${resp.code}")
                                    }
                                    val input = resp.body?.byteStream()
                                        ?: throw IOException("Empty HLS segment ${seg.index}")
                                    val buf = ByteArray(TokenBucketRateLimiter.DEFAULT_CHUNK_SIZE)

                                    if (seg.keyUrl != null) {
                                        val baos = ByteArrayOutputStream()
                                        while (isActive) {
                                            val maxRead = effectiveChunkSize(taskLimiter).coerceAtMost(buf.size)
                                            val read = input.read(buf, 0, maxRead)
                                            if (read <= 0) break
                                            globalRateLimiter.acquire(read)
                                            taskLimiter.acquire(read)
                                            baos.write(buf, 0, read)
                                            segBytesAdded += read
                                            totalBytes.addAndGet(read.toLong())
                                            windowBytes.addAndGet(read.toLong())
                                        }
                                        if (!isActive) throw CancellationException("HLS download cancelled")
                                        val key = keyCache[seg.keyUrl]
                                            ?: throw IllegalStateException("Missing AES-128 key")
                                        val decrypted = decryptAes128(baos.toByteArray(), key, seg.ivHex, seg.mediaSequence)
                                        FileOutputStream(partFile).use { out -> out.write(decrypted) }
                                    } else {
                                        FileOutputStream(partFile).use { out ->
                                            while (isActive) {
                                                val maxRead = effectiveChunkSize(taskLimiter).coerceAtMost(buf.size)
                                                val read = input.read(buf, 0, maxRead)
                                                if (read <= 0) break
                                                globalRateLimiter.acquire(read)
                                                taskLimiter.acquire(read)
                                                out.write(buf, 0, read)
                                                segBytesAdded += read
                                                totalBytes.addAndGet(read.toLong())
                                                windowBytes.addAndGet(read.toLong())
                                            }
                                        }
                                        if (!isActive) {
                                            runCatching { partFile.delete() }
                                            throw CancellationException("HLS download cancelled")
                                        }
                                    }

                                    if (!partFile.exists() || partFile.length() == 0L) {
                                        throw IOException("Empty HLS segment file ${seg.index}")
                                    }
                                    if (!partFile.renameTo(segFile)) {
                                        partFile.copyTo(segFile, overwrite = true)
                                        partFile.delete()
                                    }
                                }
                                lastErr = null
                                break
                            } catch (e: CancellationException) {
                                runCatching { partFile.delete() }
                                if (segBytesAdded > 0L) totalBytes.addAndGet(-segBytesAdded)
                                throw e
                            } catch (e: Exception) {
                                runCatching { partFile.delete() }
                                if (segBytesAdded > 0L) totalBytes.addAndGet(-segBytesAdded)
                                lastErr = e
                                segAttempt++
                                if (segAttempt < 4) delay(segAttempt * 1000L)
                            }
                        }
                        if (lastErr != null) throw lastErr
                        doneSegs.incrementAndGet()
                    }
                }
            }.awaitAll()
        } finally {
            reporter.cancel()
            taskCurrentSpeeds.remove(task.id)
            updateInstantTelemetry()
        }

        // Merge init segment (if fMP4) + all segments into final file
        dao.updateStatus(task.id, DownloadStatus.MERGING.name, 0L, 0L, null)
        val outFile = File(task.localPath)
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            val buf = ByteArray(64 * 1024)
            if (initMapFile != null) {
                initMapFile.inputStream().use { inp ->
                    while (isActive) {
                        val r = inp.read(buf)
                        if (r <= 0) break
                        out.write(buf, 0, r)
                    }
                }
            }
            for (seg in segments) {
                if (!isActive) throw CancellationException("Merge cancelled")
                val segFile = File(tmpDir, "seg_${seg.index.toString().padStart(6, '0')}.ts")
                if (segFile.exists()) {
                    segFile.inputStream().use { input ->
                        while (isActive) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            out.write(buf, 0, r)
                        }
                    }
                }
            }
        }
        tmpDir.deleteRecursively()
        finalizeCompletedTask(task.copy(hlsTotalSegments = totalSegs, hlsDoneSegments = totalSegs), outFile, settings)
    }

    private fun decryptAes128(data: ByteArray, key: ByteArray, ivHex: String?, mediaSequence: Long): ByteArray {
        val iv = ByteArray(16)
        if (!ivHex.isNullOrBlank()) {
            val padded = ivHex.padStart(32, '0').takeLast(32)
            for (i in 0 until 16) {
                iv[i] = padded.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } else {
            // HLS spec: default IV is big-endian 128-bit media sequence number
            ByteBuffer.wrap(iv, 8, 8).putLong(mediaSequence)
        }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    private suspend fun finalizeCompletedTask(
        task: DownloadTaskEntity,
        file: File,
        settings: AppSettings
    ) {
        val finalSize = file.length()
        val publicUri = if (settings.autoExportToPublicDownloads) {
            FileExportHelper.exportToPublicDownloads(
                context = context,
                sourceFile = file,
                fileName = task.fileName,
                mimeType = task.mimeType,
                category = task.categoryEnum
            )
        } else {
            null
        }
        val latest = dao.getById(task.id) ?: task
        dao.update(
            latest.copy(
                status = DownloadStatus.COMPLETED.name,
                downloadedBytes = finalSize,
                totalBytes = max(finalSize, latest.totalBytes),
                speedBytesPerSec = 0L,
                etaSeconds = 0L,
                publicUri = publicUri,
                completedAt = System.currentTimeMillis(),
                errorMessage = null
            )
        )
    }

    private fun buildBaseRequest(task: DownloadTaskEntity, settings: AppSettings): Request.Builder {
        val builder = Request.Builder()
            .url(task.url)
            .header("User-Agent", task.userAgent.ifBlank { settings.defaultUserAgent })
            .header("Accept", "*/*")
            .header("Accept-Language", "fa,en-US;q=0.9,en;q=0.8")
        if (task.referer.isNotBlank()) {
            builder.header("Referer", task.referer)
            task.referer.toHttpUrlOrNull()?.let { refUrl ->
                val portSuffix = if (refUrl.port != 80 && refUrl.port != 443) ":${refUrl.port}" else ""
                builder.header("Origin", "${refUrl.scheme}://${refUrl.host}$portSuffix")
            }
        }
        if (task.cookies.isNotBlank()) builder.header("Cookie", task.cookies)
        if (task.customHeaders.isNotBlank()) {
            task.customHeaders.lines().forEach { line ->
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val key = line.substring(0, idx).trim()
                    val value = line.substring(idx + 1).trim()
                    if (key.isNotBlank() && value.isNotBlank()) {
                        runCatching { builder.header(key, value) }
                    }
                }
            }
        }
        return builder
    }

    private fun fetchText(
        client: OkHttpClient,
        url: String,
        task: DownloadTaskEntity,
        settings: AppSettings
    ): String {
        val req = buildBaseRequest(task, settings).url(url).get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code} fetching playlist")
            return resp.body?.string() ?: throw IllegalStateException("Empty playlist response")
        }
    }

    private fun buildSegments(totalBytes: Long, threadCount: Int): List<SegmentState> {
        val count = threadCount.coerceIn(1, 16)
        val chunkSize = totalBytes / count
        return (0 until count).map { i ->
            val start = i * chunkSize
            val end = if (i == count - 1) totalBytes - 1L else (start + chunkSize - 1L)
            SegmentState(index = i, startByte = start, endByte = end)
        }
    }
}
