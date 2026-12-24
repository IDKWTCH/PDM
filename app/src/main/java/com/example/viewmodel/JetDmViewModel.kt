package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.JetDmApplication
import com.example.data.model.AppSettings
import com.example.data.model.DownloadCategory
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTaskEntity
import com.example.data.model.ProxyConfig
import com.example.data.model.ProxyMode
import com.example.engine.AppUpdater
import com.example.engine.ExtractedMediaItem
import com.example.engine.FileExportHelper
import com.example.engine.InstallResult
import com.example.engine.MediaExtractionResult
import com.example.engine.ProxyOkHttpFactory
import com.example.engine.ProxyTestResult
import com.example.engine.UniversalMediaExtractor
import com.example.engine.UpdateInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

enum class QueueFilter {
    ALL, ACTIVE, QUEUED, COMPLETED, FAILED
}

sealed interface AnalysisUiState {
    data object Idle : AnalysisUiState
    data object Loading : AnalysisUiState
    data class Result(val extraction: MediaExtractionResult) : AnalysisUiState
}

sealed interface ProxyTestUiState {
    data object Idle : ProxyTestUiState
    data object Testing : ProxyTestUiState
    data class Finished(val result: ProxyTestResult) : ProxyTestUiState
}

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val currentVersion: String) : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(
        val info: UpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long
    ) : UpdateUiState
    data class ReadyToInstall(val info: UpdateInfo, val apkFile: File) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

data class PlayerMediaRequest(
    val url: String,
    val title: String = "",
    val mimeType: String = "video/mp4",
    val referer: String = "",
    val cookies: String = "",
    val userAgent: String = "",
    val isLocalFile: Boolean = false,
    val requestedAt: Long = System.currentTimeMillis()
)

data class SniffedMediaItem(
    val url: String,
    val fileName: String,
    val mimeType: String,
    val pageUrl: String,
    val cookies: String,
    val userAgent: String,
    val isHls: Boolean,
    val detectedAt: Long = System.currentTimeMillis()
)

class JetDmViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as JetDmApplication
    private val dao = app.database.downloadDao()
    private val settingsRepo = app.settingsRepository
    private val engine = app.downloadEngine
    val mediaCacheManager = app.mediaCacheManager

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val allDownloads: StateFlow<List<DownloadTaskEntity>> = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalSpeedBytesPerSec: StateFlow<Long> = engine.totalSpeedBytesPerSec
    val speedHistoryBytesPerSec: StateFlow<List<Long>> = engine.speedHistoryBytesPerSec
    val activeCount: StateFlow<Int> = engine.activeCount
    val cacheUsedBytes: StateFlow<Long> = mediaCacheManager.totalUsedBytes

    private val _selectedFilter = MutableStateFlow(QueueFilter.ALL)
    val selectedFilter: StateFlow<QueueFilter> = _selectedFilter.asStateFlow()

    private val _selectedCategory = MutableStateFlow<DownloadCategory?>(null)
    val selectedCategory: StateFlow<DownloadCategory?> = _selectedCategory.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val filteredDownloads: StateFlow<List<DownloadTaskEntity>> = combine(
        allDownloads,
        selectedFilter,
        selectedCategory,
        searchQuery
    ) { list, filter, cat, query ->
        list.filter { item ->
            val filterMatch = when (filter) {
                QueueFilter.ALL -> true
                QueueFilter.ACTIVE -> item.statusEnum in setOf(
                    DownloadStatus.DOWNLOADING,
                    DownloadStatus.ANALYZING,
                    DownloadStatus.MERGING
                )
                QueueFilter.QUEUED -> item.statusEnum in setOf(
                    DownloadStatus.QUEUED,
                    DownloadStatus.PAUSED,
                    DownloadStatus.SCHEDULED
                )
                QueueFilter.COMPLETED -> item.statusEnum == DownloadStatus.COMPLETED
                QueueFilter.FAILED -> item.statusEnum == DownloadStatus.FAILED
            }
            val catMatch = cat == null || item.categoryEnum == cat
            val queryMatch = query.isBlank() ||
                item.fileName.contains(query, ignoreCase = true) ||
                item.url.contains(query, ignoreCase = true)
            filterMatch && catMatch && queryMatch
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _analysisState = MutableStateFlow<AnalysisUiState>(AnalysisUiState.Idle)
    val analysisState: StateFlow<AnalysisUiState> = _analysisState.asStateFlow()

    private val _proxyTestState = MutableStateFlow<ProxyTestUiState>(ProxyTestUiState.Idle)
    val proxyTestState: StateFlow<ProxyTestUiState> = _proxyTestState.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()
    private var updateDownloadJob: Job? = null

    private val _playerRequest = MutableStateFlow<PlayerMediaRequest?>(null)
    val playerRequest: StateFlow<PlayerMediaRequest?> = _playerRequest.asStateFlow()

    private val _sniffedMedia = MutableStateFlow<List<SniffedMediaItem>>(emptyList())
    val sniffedMedia: StateFlow<List<SniffedMediaItem>> = _sniffedMedia.asStateFlow()

    private val _incomingSharedUrl = MutableStateFlow<String?>(null)
    val incomingSharedUrl: StateFlow<String?> = _incomingSharedUrl.asStateFlow()

    private val _hashResult = MutableStateFlow<Pair<Long, String>?>(null)
    val hashResult: StateFlow<Pair<Long, String>?> = _hashResult.asStateFlow()

    fun setFilter(filter: QueueFilter) {
        _selectedFilter.value = filter
    }

    fun setCategory(category: DownloadCategory?) {
        _selectedCategory.value = category
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun onIncomingSharedUrl(url: String) {
        _incomingSharedUrl.value = url
    }

    fun consumeIncomingSharedUrl() {
        _incomingSharedUrl.value = null
    }

    fun clearAnalysis() {
        _analysisState.value = AnalysisUiState.Idle
    }

    fun analyzeUrl(
        url: String,
        referer: String = "",
        cookies: String = "",
        userAgent: String = "",
        proxyOverrideMode: String = "INHERIT",
        proxyOverrideHost: String = "",
        proxyOverridePort: Int = 0
    ) {
        if (url.isBlank()) return
        viewModelScope.launch {
            _analysisState.value = AnalysisUiState.Loading
            val s = settings.value
            val proxyConfig = if (proxyOverrideMode != "INHERIT") {
                ProxyConfig(
                    mode = runCatching { ProxyMode.valueOf(proxyOverrideMode) }.getOrDefault(ProxyMode.DIRECT),
                    host = proxyOverrideHost.ifBlank { s.proxyHost },
                    port = if (proxyOverridePort in 1..65535) proxyOverridePort else s.proxyPort,
                    username = s.proxyUsername,
                    password = s.proxyPassword
                )
            } else {
                ProxyOkHttpFactory.resolveProxyConfig(s, null)
            }
            val result = UniversalMediaExtractor.analyzeUrl(
                rawUrl = url,
                proxyConfig = proxyConfig,
                userAgent = userAgent.ifBlank { s.defaultUserAgent },
                referer = referer,
                cookies = cookies,
                ytDlpBridgeUrl = s.ytDlpBridgeUrl
            )
            _analysisState.value = AnalysisUiState.Result(result)
        }
    }

    fun startSingleDownload(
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
    ) {
        viewModelScope.launch {
            engine.enqueueDownload(
                url = url,
                fileName = fileName,
                category = category,
                threadCount = threadCount,
                speedLimitKbps = speedLimitKbps,
                isHlsStream = isHlsStream,
                mimeType = mimeType,
                totalBytes = totalBytes,
                supportsRanges = supportsRanges,
                userAgent = userAgent,
                referer = referer,
                cookies = cookies,
                customHeaders = customHeaders,
                proxyOverrideMode = proxyOverrideMode,
                proxyOverrideHost = proxyOverrideHost,
                proxyOverridePort = proxyOverridePort,
                thumbnailUrl = thumbnailUrl,
                startImmediately = startImmediately
            )
        }
    }

    fun startExtractedItems(
        items: List<ExtractedMediaItem>,
        customFileName: String = "",
        threadCount: Int,
        speedLimitKbps: Long,
        userAgent: String,
        referer: String,
        cookies: String,
        customHeaders: String,
        proxyOverrideMode: String,
        proxyOverrideHost: String,
        proxyOverridePort: Int,
        startImmediately: Boolean = true
    ) {
        viewModelScope.launch {
            items.forEach { item ->
                val chosenName = if (items.size == 1 && customFileName.isNotBlank()) {
                    customFileName.trim()
                } else {
                    item.fileName
                }
                val effectiveReferer = referer.ifBlank { item.referer }
                val effectiveCookies = cookies.ifBlank { item.cookies }
                val effectiveUa = item.userAgent.ifBlank { userAgent }
                engine.enqueueDownload(
                    url = item.url,
                    fileName = chosenName,
                    category = item.category,
                    threadCount = threadCount,
                    speedLimitKbps = speedLimitKbps,
                    isHlsStream = item.isHlsStream,
                    mimeType = item.mimeType,
                    totalBytes = item.contentLength,
                    supportsRanges = item.supportsRanges,
                    userAgent = effectiveUa,
                    referer = effectiveReferer,
                    cookies = effectiveCookies,
                    customHeaders = customHeaders,
                    proxyOverrideMode = proxyOverrideMode,
                    proxyOverrideHost = proxyOverrideHost,
                    proxyOverridePort = proxyOverridePort,
                    thumbnailUrl = item.thumbnailUrl,
                    startImmediately = startImmediately
                )
            }
        }
    }

    fun startBatchDownloads(
        rawBatchInput: String,
        threadCount: Int,
        speedLimitKbps: Long,
        proxyOverrideMode: String,
        proxyOverrideHost: String,
        proxyOverridePort: Int
    ) {
        val urls = UniversalMediaExtractor.expandBatchUrls(rawBatchInput)
        if (urls.isEmpty()) return
        viewModelScope.launch {
            urls.forEach { url ->
                engine.enqueueDownload(
                    url = url,
                    threadCount = threadCount,
                    speedLimitKbps = speedLimitKbps,
                    proxyOverrideMode = proxyOverrideMode,
                    proxyOverrideHost = proxyOverrideHost,
                    proxyOverridePort = proxyOverridePort
                )
            }
        }
    }

    fun pauseTask(id: Long) = engine.pauseTask(id)
    fun resumeTask(id: Long) = engine.resumeTask(id)
    fun restartTask(id: Long) = engine.restartTask(id)
    fun pauseAll() = engine.pauseAll()
    fun resumeAll() = engine.resumeAll()
    fun deleteTask(id: Long, deleteFile: Boolean) = engine.deleteTask(id, deleteFile)
    fun updateTaskSpeedLimit(id: Long, limitKbps: Long) = engine.updateTaskSpeedLimit(id, limitKbps)
    fun refreshTaskUrl(id: Long, newUrl: String) = engine.refreshTaskUrl(id, newUrl)

    fun clearCompleted() {
        viewModelScope.launch { dao.clearCompleted() }
    }

    fun computeTaskHash(task: DownloadTaskEntity) {
        viewModelScope.launch {
            val sha = FileExportHelper.computeHash(task.localPath, "SHA-256")
            if (sha != null) {
                dao.updateSha256(task.id, sha)
                _hashResult.value = task.id to sha
            }
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            settingsRepo.updateSettings(transform)
        }
    }

    fun testCurrentProxy(testUrl: String = "https://www.google.com/generate_204") {
        viewModelScope.launch {
            _proxyTestState.value = ProxyTestUiState.Testing
            val cfg = ProxyOkHttpFactory.resolveProxyConfig(settings.value, null)
            val result = ProxyOkHttpFactory.testProxyConnection(cfg, testUrl)
            _proxyTestState.value = ProxyTestUiState.Finished(result)
        }
    }

    fun clearProxyTest() {
        _proxyTestState.value = ProxyTestUiState.Idle
    }

    fun recordSniffedMedia(item: SniffedMediaItem) {
        val current = _sniffedMedia.value
        if (current.any { it.url == item.url }) return
        _sniffedMedia.value = (listOf(item) + current).take(50)
    }

    fun clearSniffedMedia() {
        _sniffedMedia.value = emptyList()
    }

    fun openInPlayer(request: PlayerMediaRequest) {
        _playerRequest.value = request
    }

    fun consumePlayerRequest() {
        _playerRequest.value = null
    }

    fun clearAllMediaCache() {
        viewModelScope.launch {
            mediaCacheManager.clearAllCache(settings.value.playerCacheMaxMb)
        }
    }

    fun applyMediaCacheSettings(maxMb: Int, ttlDays: Int) {
        viewModelScope.launch {
            settingsRepo.updateSettings {
                it.copy(playerCacheMaxMb = maxMb, playerCacheTtlDays = ttlDays)
            }
            mediaCacheManager.pruneExpiredEntries(ttlDays = ttlDays, maxMb = maxMb)
        }
    }

    fun saveStreamFromCacheToDownloads(
        url: String,
        title: String,
        mimeType: String,
        totalBytes: Long,
        referer: String,
        cookies: String,
        userAgent: String,
        onResult: (reusedBytes: Long) -> Unit
    ) {
        viewModelScope.launch {
            val (_, reusedBytes) = engine.enqueueFromCache(
                url = url,
                mediaCacheManager = mediaCacheManager,
                fileName = title.takeIf { it.isNotBlank() },
                mimeType = mimeType,
                totalBytes = totalBytes,
                userAgent = userAgent,
                referer = referer,
                cookies = cookies
            )
            onResult(reusedBytes)
        }
    }

    fun checkForUpdates(silentIfUpToDate: Boolean = false) {
        if (_updateState.value is UpdateUiState.Checking || _updateState.value is UpdateUiState.Downloading) return
        viewModelScope.launch {
            if (!silentIfUpToDate) {
                _updateState.value = UpdateUiState.Checking
            }
            val cfg = ProxyOkHttpFactory.resolveProxyConfig(settings.value, null)
            val result = AppUpdater.checkForUpdate(cfg)
            result.onSuccess { info ->
                if (info.hasUpdate) {
                    _updateState.value = UpdateUiState.Available(info)
                } else if (!silentIfUpToDate) {
                    _updateState.value = UpdateUiState.UpToDate(com.example.BuildConfig.VERSION_NAME)
                }
            }.onFailure { err ->
                if (!silentIfUpToDate) {
                    _updateState.value = UpdateUiState.Error(err.localizedMessage ?: "Failed to check updates")
                }
            }
        }
    }

    fun downloadUpdate(info: UpdateInfo) {
        updateDownloadJob?.cancel()
        updateDownloadJob = viewModelScope.launch {
            _updateState.value = UpdateUiState.Downloading(info, 0L, info.apkSizeBytes, 0L)
            val cfg = ProxyOkHttpFactory.resolveProxyConfig(settings.value, null)
            val result = AppUpdater.downloadUpdateApk(app, info, cfg) { downloaded, total, speed ->
                _updateState.value = UpdateUiState.Downloading(info, downloaded, total, speed)
            }
            result.onSuccess { file ->
                _updateState.value = UpdateUiState.ReadyToInstall(info, file)
            }.onFailure { err ->
                _updateState.value = UpdateUiState.Error(err.localizedMessage ?: "APK download failed")
            }
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        val cur = _updateState.value
        if (cur is UpdateUiState.Downloading) {
            _updateState.value = UpdateUiState.Available(cur.info)
        } else {
            _updateState.value = UpdateUiState.Idle
        }
    }

    fun installDownloadedUpdate(apkFile: File): InstallResult {
        return AppUpdater.installApk(app, apkFile)
    }
}
