package com.example.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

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

    init {
        scope.launch {
            settingsRepository.settingsFlow.collect { settings ->
                currentSettings = settings
                globalRateLimiter.setLimitKbps(settings.globalSpeedLimitKbps)
                dispatchQueue()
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
        // Telemetry & Scheduler loop (1 Hz)
        scope.launch {
            while (isActive) {
                delay(1000L)
                val sumSpeed = taskCurrentSpeeds.values.sum()
                _totalSpeedBytesPerSec.value = sumSpeed
                _activeCount.value = activeJobs.size
                val prev = _speedHistoryBytesPerSec.value
                _speedHistoryBytesPerSec.value = prev.drop(1) + sumSpeed

                checkSchedulerTick()
            }
        }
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

    fun pauseTask(taskId: Long) {
        scope.launch {
            activeJobs.remove(taskId)?.cancel()
            taskCurrentSpeeds.remove(taskId)
            taskRateLimiters.remove(taskId)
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
            val task = dao.getById(taskId) ?: return@launch
            runCatching { File(task.localPath).delete() }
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
            dao.updateTaskSpeedLimit(taskId, limitKbps.coerceAtLeast(0L))
            taskRateLimiters[taskId]?.setLimitKbps(limitKbps.coerceAtLeast(0L))
        }
    }

    fun refreshTaskUrl(taskId: Long, newUrl: String) {
        scope.launch {
            activeJobs.remove(taskId)?.cancel()
            taskCurrentSpeeds.remove(taskId)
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
                dao.updateStatus(id, DownloadStatus.SCHEDULED.name, 0L, -1L, null)
            }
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
        if (active > 0) {
            DownloadForegroundService.startOrUpdate(context)
        } else {
            DownloadForegroundService.stop(context)
        }
    }

    private suspend fun runTaskWithRetry(taskId: Long) {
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
                } catch (e: Exception) {
                    attempt++
                    val maxRetries = if (settings.autoRetryEnabled) settings.maxRetries else 0
                    if (attempt <= maxRetries) {
                        val backoffMs = (attempt * 2000L).coerceAtMost(10000L)
                        dao.updateStatus(
                            taskId,
                            DownloadStatus.ANALYZING.name,
                            0L,
                            -1L,
                            "Retry $attempt/$maxRetries: ${e.localizedMessage ?: "Network error"}"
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
            activeJobs.remove(taskId)
            taskCurrentSpeeds.remove(taskId)
            taskRateLimiters.remove(taskId)
            scope.launch { dispatchQueue() }
        }
    }

    private suspend fun executeHttpDownload(
        initialTask: DownloadTaskEntity,
        settings: AppSettings,
        taskLimiter: TokenBucketRateLimiter
    ) {
        dao.updateStatus(initialTask.id, DownloadStatus.ANALYZING.name, 0L, -1L, null)
        val proxyConfig = ProxyOkHttpFactory.resolveProxyConfig(settings, initialTask)
        val client = ProxyOkHttpFactory.createClient(proxyConfig)

        var task = initialTask
        // Probe server if totalBytes unknown or segments not yet initialized
        if (task.totalBytes <= 0L || task.segmentsJson.isBlank()) {
            val probeReq = buildBaseRequest(task, settings)
                .header("Range", "bytes=0-0")
                .get()
                .build()
            client.newCall(probeReq).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) {
                    throw IllegalStateException("HTTP ${resp.code} ${resp.message}")
                }
                val supportsRanges = resp.code == 206 ||
                    resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
                val totalLength = UniversalMediaExtractor.parseTotalLength(
                    resp.header("Content-Range"),
                    resp.header("Content-Length")
                )
                val mime = resp.header("Content-Type")?.substringBefore(';')?.trim()
                    ?.takeIf { it.isNotBlank() } ?: task.mimeType

                val segments = if (supportsRanges && totalLength >= 512 * 1024L && task.threadCount > 1) {
                    buildSegments(totalLength, task.threadCount.coerceIn(1, 16))
                } else {
                    emptyList()
                }

                task = task.copy(
                    totalBytes = totalLength,
                    supportsRanges = supportsRanges,
                    mimeType = mime,
                    segmentsJson = SegmentState.encodeList(segments),
                    status = DownloadStatus.DOWNLOADING.name,
                    errorMessage = null
                )
                dao.update(task)
            }
        } else {
            dao.updateStatus(task.id, DownloadStatus.DOWNLOADING.name, 0L, -1L, null)
        }

        val targetFile = File(task.localPath)
        targetFile.parentFile?.mkdirs()

        val existingSegments = task.segments
        if (task.supportsRanges && task.totalBytes > 0L && existingSegments.isNotEmpty()) {
            runMultiSegmentDownload(task, existingSegments, targetFile, client, settings, taskLimiter)
        } else {
            runSingleStreamDownload(task, targetFile, client, settings, taskLimiter)
        }

        finalizeCompletedTask(task, targetFile, settings)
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

        // Ensure file exists and pre-allocate size on disk
        RandomAccessFile(targetFile, "rw").use { raf ->
            if (raf.length() != task.totalBytes) {
                raf.setLength(task.totalBytes)
            }
        }

        val totalDownloaded = AtomicLong(segmentStates.sumOf { it.downloadedBytes })
        val windowBytes = AtomicLong(0L)

        // Periodic DB + speed updater
        val reporterJob = launch {
            var lastTime = System.currentTimeMillis()
            while (isActive) {
                delay(500L)
                val now = System.currentTimeMillis()
                val elapsedMs = (now - lastTime).coerceAtLeast(1L)
                lastTime = now
                val bytesDelta = windowBytes.getAndSet(0L)
                val speed = (bytesDelta * 1000L) / elapsedMs
                taskCurrentSpeeds[task.id] = speed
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
                    val seg = synchronized(segmentLock) { segmentStates[idx] }
                    if (seg.done || seg.downloadedBytes >= seg.totalBytes) {
                        synchronized(segmentLock) {
                            segmentStates[idx] = seg.copy(done = true, downloadedBytes = seg.totalBytes)
                        }
                        return@async
                    }

                    val resumeFrom = seg.startByte + seg.downloadedBytes
                    val req = buildBaseRequest(task, settings)
                        .header("Range", "bytes=$resumeFrom-${seg.endByte}")
                        .get()
                        .build()

                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful && resp.code != 206) {
                            throw IllegalStateException("Segment #$idx HTTP ${resp.code}")
                        }
                        val bodyStream = resp.body?.byteStream()
                            ?: throw IllegalStateException("Empty body for segment #$idx")

                        RandomAccessFile(targetFile, "rw").use { raf ->
                            val channel = raf.channel
                            var writePos = resumeFrom
                            var segDone = seg.downloadedBytes
                            val buf = ByteArray(16 * 1024)
                            while (isActive) {
                                val read = bodyStream.read(buf)
                                if (read <= 0) break
                                // Apply both global and per-task rate limiters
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
                            synchronized(segmentLock) {
                                val finished = segDone >= seg.totalBytes
                                segmentStates[idx] = segmentStates[idx].copy(
                                    downloadedBytes = segDone,
                                    done = finished
                                )
                            }
                        }
                    }
                }
            }
            jobs.awaitAll()
        } finally {
            reporterJob.cancel()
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
        val reqBuilder = buildBaseRequest(task, settings)
        if (existingLen > 0L && task.supportsRanges) {
            reqBuilder.header("Range", "bytes=$existingLen-")
        }

        client.newCall(reqBuilder.get().build()).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 206) {
                throw IllegalStateException("HTTP ${resp.code} ${resp.message}")
            }
            val appendMode = resp.code == 206 && existingLen > 0L
            val startOffset = if (appendMode) existingLen else 0L
            val totalBytes = UniversalMediaExtractor.parseTotalLength(
                resp.header("Content-Range"),
                resp.header("Content-Length")
            ).let { detected ->
                when {
                    detected > 0L && resp.code == 206 -> detected
                    detected > 0L -> detected
                    else -> task.totalBytes
                }
            }
            val input = resp.body?.byteStream() ?: throw IllegalStateException("Empty response body")
            val downloaded = AtomicLong(startOffset)
            val windowBytes = AtomicLong(0L)

            val reporter = launch {
                var lastTime = System.currentTimeMillis()
                while (isActive) {
                    delay(500L)
                    val now = System.currentTimeMillis()
                    val elapsedMs = (now - lastTime).coerceAtLeast(1L)
                    lastTime = now
                    val speed = (windowBytes.getAndSet(0L) * 1000L) / elapsedMs
                    taskCurrentSpeeds[task.id] = speed
                    val done = downloaded.get()
                    val eta = if (speed > 0L && totalBytes > 0L) (totalBytes - done).coerceAtLeast(0L) / speed else -1L
                    dao.updateProgress(task.id, done, totalBytes, speed, eta, "", 0, 0)
                }
            }

            try {
                FileOutputStream(targetFile, appendMode).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (isActive) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        globalRateLimiter.acquire(read)
                        taskLimiter.acquire(read)
                        out.write(buf, 0, read)
                        downloaded.addAndGet(read.toLong())
                        windowBytes.addAndGet(read.toLong())
                    }
                }
            } finally {
                reporter.cancel()
                dao.updateProgress(task.id, downloaded.get(), totalBytes, 0L, -1L, "", 0, 0)
            }
        }
    }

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
        val segmentUrls = playlistText.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line -> base?.resolve(line)?.toString() ?: line }

        if (segmentUrls.isEmpty()) {
            throw IllegalStateException("HLS playlist contains no media segments")
        }

        dao.updateStatus(task.id, DownloadStatus.DOWNLOADING.name, 0L, -1L, null)
        val tmpDir = File("${task.localPath}.hls_tmp").apply { mkdirs() }
        val totalSegs = segmentUrls.size
        val doneSegs = AtomicInteger(0)
        val totalBytes = AtomicLong(0L)
        val windowBytes = AtomicLong(0L)
        val sem = Semaphore(task.threadCount.coerceIn(1, 8))

        val reporter = launch {
            var lastTime = System.currentTimeMillis()
            while (isActive) {
                delay(500L)
                val now = System.currentTimeMillis()
                val elapsedMs = (now - lastTime).coerceAtLeast(1L)
                lastTime = now
                val speed = (windowBytes.getAndSet(0L) * 1000L) / elapsedMs
                taskCurrentSpeeds[task.id] = speed
                val done = doneSegs.get()
                val bytesSoFar = totalBytes.get()
                val estTotal = if (done > 0) (bytesSoFar * totalSegs) / done else -1L
                val eta = if (speed > 0L && estTotal > bytesSoFar) (estTotal - bytesSoFar) / speed else -1L
                dao.updateProgress(task.id, bytesSoFar, estTotal, speed, eta, "", totalSegs, done)
            }
        }

        try {
            segmentUrls.mapIndexed { idx, segUrl ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val segFile = File(tmpDir, "seg_${idx.toString().padStart(6, '0')}.ts")
                        if (segFile.exists() && segFile.length() > 0L) {
                            totalBytes.addAndGet(segFile.length())
                            doneSegs.incrementAndGet()
                            return@withPermit
                        }
                        val req = buildBaseRequest(task, settings).url(segUrl).get().build()
                        client.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) throw IllegalStateException("HLS segment $idx HTTP ${resp.code}")
                            val input = resp.body?.byteStream() ?: throw IllegalStateException("Empty HLS segment")
                            FileOutputStream(segFile).use { out ->
                                val buf = ByteArray(16 * 1024)
                                while (isActive) {
                                    val r = input.read(buf)
                                    if (r <= 0) break
                                    globalRateLimiter.acquire(r)
                                    taskLimiter.acquire(r)
                                    out.write(buf, 0, r)
                                    totalBytes.addAndGet(r.toLong())
                                    windowBytes.addAndGet(r.toLong())
                                }
                            }
                        }
                        doneSegs.incrementAndGet()
                    }
                }
            }.awaitAll()
        } finally {
            reporter.cancel()
        }

        // Merge segments into final file
        dao.updateStatus(task.id, DownloadStatus.MERGING.name, 0L, 0L, null)
        val outFile = File(task.localPath)
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            val buf = ByteArray(64 * 1024)
            for (idx in segmentUrls.indices) {
                val segFile = File(tmpDir, "seg_${idx.toString().padStart(6, '0')}.ts")
                if (segFile.exists()) {
                    segFile.inputStream().use { input ->
                        while (true) {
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
        if (task.referer.isNotBlank()) builder.header("Referer", task.referer)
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
