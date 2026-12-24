package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTaskEntity
import com.example.data.model.ProxyMode
import com.example.engine.FileExportHelper
import com.example.engine.InstallResult
import com.example.ui.components.AddDownloadSheet
import com.example.ui.components.AuroraGlassBackdrop
import com.example.ui.components.MediaStudioSheet
import com.example.ui.i18n.Strings
import com.example.ui.screens.BrowserSnifferScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.ProxyAndSpeedScreen
import com.example.ui.screens.SettingsAndSchedulerScreen
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassFill
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.JetDmTheme
import com.example.ui.theme.PlasmaPink
import com.example.ui.theme.TurboEmerald
import com.example.viewmodel.JetDmViewModel
import com.example.viewmodel.PlayerMediaRequest
import com.example.viewmodel.UpdateUiState
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    private val viewModel: JetDmViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()

            DisposableEffect(settings.keepScreenAwake) {
                if (settings.keepScreenAwake) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                onDispose {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            val direction = if (settings.isPersian) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                JetDmTheme(darkTheme = true) {
                    JetDmAppRoot(viewModel = viewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val urlMatch = Regex("""https?://\S+""").find(sharedText)?.value
            if (!urlMatch.isNullOrBlank()) {
                viewModel.onIncomingSharedUrl(urlMatch)
            }
        }
    }
}

private data class NavDestination(
    val index: Int,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
private fun JetDmAppRoot(viewModel: JetDmViewModel) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val allDownloads by viewModel.allDownloads.collectAsStateWithLifecycle()
    val downloads by viewModel.filteredDownloads.collectAsStateWithLifecycle()
    val totalSpeed by viewModel.totalSpeedBytesPerSec.collectAsStateWithLifecycle()
    val speedHistory by viewModel.speedHistoryBytesPerSec.collectAsStateWithLifecycle()
    val activeCount by viewModel.activeCount.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val analysisState by viewModel.analysisState.collectAsStateWithLifecycle()
    val proxyTestState by viewModel.proxyTestState.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val cacheUsedBytes by viewModel.cacheUsedBytes.collectAsStateWithLifecycle()
    val playerRequest by viewModel.playerRequest.collectAsStateWithLifecycle()
    val sniffedMedia by viewModel.sniffedMedia.collectAsStateWithLifecycle()
    val incomingSharedUrl by viewModel.incomingSharedUrl.collectAsStateWithLifecycle()

    val strings = remember(settings.isPersian) { Strings(settings.isPersian) }
    var currentTab by rememberSaveable { mutableIntStateOf(0) }
    var playerFullscreen by remember { mutableStateOf(false) }
    var showAddSheet by remember { mutableStateOf(false) }
    var addSheetInitialUrl by remember { mutableStateOf("") }
    var browserExternalUrl by remember { mutableStateOf<String?>(null) }
    var showMediaStudio by remember { mutableStateOf(false) }
    var mediaStudioInitialTask by remember { mutableStateOf<DownloadTaskEntity?>(null) }
    var detectedClipboardUrl by remember { mutableStateOf<String?>(null) }
    var dismissedClipboardText by remember { mutableStateOf<String?>(null) }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = {}
    )
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // Silently check GitHub Releases for newer builds once on launch if enabled
    var checkedUpdatesOnce by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(settings.autoCheckUpdates) {
        if (settings.autoCheckUpdates && !checkedUpdatesOnce) {
            checkedUpdatesOnce = true
            viewModel.checkForUpdates(silentIfUpToDate = true)
        }
    }

    LaunchedEffect(incomingSharedUrl) {
        val url = incomingSharedUrl
        if (!url.isNullOrBlank()) {
            addSheetInitialUrl = url
            showAddSheet = true
            viewModel.consumeIncomingSharedUrl()
            viewModel.analyzeUrl(url)
        }
    }

    LaunchedEffect(currentTab, settings.smartClipboardDetection) {
        if (settings.smartClipboardDetection && currentTab == 0) {
            val clip = clipboard.getText()?.text?.trim().orEmpty()
            val match = Regex("""https?://\S+""").find(clip)?.value
            if (!match.isNullOrBlank() && match != dismissedClipboardText) {
                detectedClipboardUrl = match
            }
        } else if (!settings.smartClipboardDetection) {
            detectedClipboardUrl = null
        }
    }

    BackHandler(enabled = currentTab != 0 && !playerFullscreen) {
        currentTab = 0
    }

    val destinations = remember(strings) {
        listOf(
            NavDestination(0, strings.tabDownloads, Icons.Rounded.Download, Icons.Outlined.Download, "nav_downloads"),
            NavDestination(1, strings.tabPlayer, Icons.Rounded.PlayCircle, Icons.Outlined.PlayCircle, "nav_player"),
            NavDestination(2, strings.tabBrowser, Icons.Rounded.Explore, Icons.Outlined.Explore, "nav_browser"),
            NavDestination(3, strings.tabNetwork, Icons.Rounded.VpnLock, Icons.Outlined.VpnLock, "nav_network"),
            NavDestination(4, strings.tabSettings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
        )
    }

    val cs = MaterialTheme.colorScheme
    val proxyOn = settings.proxyMode == ProxyMode.HTTP || settings.proxyMode == ProxyMode.SOCKS5
    val hasUpdateBadge = updateState is UpdateUiState.Available || updateState is UpdateUiState.ReadyToInstall

    // Vibrant Aurora Glassmorphism Backdrop shining through every frosted card
    AuroraGlassBackdrop {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp && !playerFullscreen

            Row(modifier = Modifier.fillMaxSize()) {
                if (useNavRail) {
                    NavigationRail(containerColor = GlassFill) {
                        destinations.forEach { dest ->
                            NavigationRailItem(
                                selected = currentTab == dest.index,
                                onClick = { currentTab = dest.index },
                                icon = {
                                    Icon(
                                        imageVector = if (currentTab == dest.index) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Scaffold(
                    modifier = Modifier.weight(1f),
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        if (!playerFullscreen) {
                            BrandGlassTopBar(
                                title = when (currentTab) {
                                    0 -> "JetDM"
                                    1 -> strings.tabPlayer
                                    2 -> strings.tabBrowser
                                    3 -> strings.tabNetwork
                                    else -> strings.tabSettings
                                },
                                subtitle = if (proxyOn) {
                                    "${settings.proxyMode.name} ${settings.proxyHost}:${settings.proxyPort}"
                                } else {
                                    "v${BuildConfig.VERSION_NAME} • Aurora Glass"
                                },
                                proxyActive = proxyOn,
                                activeSpeedText = if (activeCount > 0 || totalSpeed > 0L) {
                                    FileExportHelper.formatSpeed(totalSpeed)
                                } else {
                                    null
                                },
                                hasUpdate = hasUpdateBadge,
                                isPersian = settings.isPersian,
                                onOpenUpdates = { currentTab = 4 },
                                onOpenMediaStudio = {
                                    mediaStudioInitialTask = null
                                    showMediaStudio = true
                                },
                                onToggleLanguage = {
                                    viewModel.updateSettings {
                                        it.copy(languageCode = if (it.isPersian) "en" else "fa")
                                    }
                                }
                            )
                        }
                    },
                    bottomBar = {
                        if (!useNavRail && !playerFullscreen) {
                            FloatingGlassBottomBar(
                                destinations = destinations,
                                currentTab = currentTab,
                                onSelectTab = { currentTab = it }
                            )
                        }
                    },
                    floatingActionButton = {
                        if (currentTab == 0 && !playerFullscreen) {
                            FloatingActionButton(
                                onClick = {
                                    addSheetInitialUrl = ""
                                    viewModel.clearAnalysis()
                                    showAddSheet = true
                                },
                                containerColor = ElectricCyan,
                                contentColor = cs.onPrimary,
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.testTag("add_download_fab")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = strings.addDownload, modifier = Modifier.size(26.dp))
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(if (playerFullscreen) androidx.compose.foundation.layout.PaddingValues(0.dp) else innerPadding),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        val contentModifier = if (currentTab == 2 || playerFullscreen) {
                            Modifier.fillMaxSize()
                        } else {
                            Modifier
                                .fillMaxSize()
                                .widthIn(max = 780.dp)
                        }

                        when (currentTab) {
                            0 -> DownloadsScreen(
                                downloads = downloads,
                                totalSpeed = totalSpeed,
                                speedHistory = speedHistory,
                                activeCount = activeCount,
                                settings = settings,
                                selectedFilter = selectedFilter,
                                selectedCategory = selectedCategory,
                                searchQuery = searchQuery,
                                clipboardUrl = detectedClipboardUrl,
                                strings = strings,
                                onSelectFilter = viewModel::setFilter,
                                onSelectCategory = viewModel::setCategory,
                                onSearchQueryChange = viewModel::setSearchQuery,
                                onDismissClipboard = {
                                    dismissedClipboardText = detectedClipboardUrl
                                    detectedClipboardUrl = null
                                },
                                onOpenAddWithUrl = { url ->
                                    addSheetInitialUrl = url
                                    viewModel.clearAnalysis()
                                    showAddSheet = true
                                    if (url.isNotBlank()) viewModel.analyzeUrl(url)
                                },
                                onOpenMediaStudio = { task ->
                                    mediaStudioInitialTask = task
                                    showMediaStudio = true
                                },
                                onOpenBrowserTab = { currentTab = 2 },
                                onOpenNetworkTab = { currentTab = 3 },
                                onPauseAll = viewModel::pauseAll,
                                onResumeAll = viewModel::resumeAll,
                                onPauseTask = viewModel::pauseTask,
                                onResumeTask = viewModel::resumeTask,
                                onPlayTask = { task ->
                                    val localExists = File(task.localPath).let { it.exists() && it.length() > 0L }
                                    val useLocal = localExists && task.statusEnum == DownloadStatus.COMPLETED
                                    viewModel.openInPlayer(
                                        PlayerMediaRequest(
                                            url = if (useLocal) task.localPath else task.url,
                                            title = task.fileName,
                                            mimeType = task.mimeType,
                                            referer = task.referer,
                                            cookies = task.cookies,
                                            userAgent = task.userAgent,
                                            isLocalFile = useLocal
                                        )
                                    )
                                    currentTab = 1
                                },
                                onRestartTask = viewModel::restartTask,
                                onDeleteTask = viewModel::deleteTask,
                                onUpdateTaskSpeed = viewModel::updateTaskSpeedLimit,
                                onRefreshTaskUrl = viewModel::refreshTaskUrl,
                                onComputeHash = viewModel::computeTaskHash,
                                modifier = contentModifier
                            )

                            1 -> PlayerScreen(
                                settings = settings,
                                mediaCacheManager = viewModel.mediaCacheManager,
                                cacheUsedBytes = cacheUsedBytes,
                                incomingRequest = playerRequest,
                                onRequestConsumed = viewModel::consumePlayerRequest,
                                recentDownloads = allDownloads,
                                sniffedItems = sniffedMedia,
                                strings = strings,
                                isFullscreen = playerFullscreen,
                                onFullscreenChange = { playerFullscreen = it },
                                onUpdateCacheSettings = viewModel::applyMediaCacheSettings,
                                onClearAllCache = {
                                    viewModel.clearAllMediaCache()
                                    uiScope.launch {
                                        snackbarHostState.showSnackbar(
                                            strings.t("کش پلیر پاکسازی شد", "Player cache cleared")
                                        )
                                    }
                                },
                                onSaveStreamToDownloads = { url, title, mime, totalBytes, ref, ck, ua ->
                                    viewModel.saveStreamFromCacheToDownloads(
                                        url = url,
                                        title = title,
                                        mimeType = mime,
                                        totalBytes = totalBytes,
                                        referer = ref,
                                        cookies = ck,
                                        userAgent = ua
                                    ) { reused ->
                                        uiScope.launch {
                                            val msg = if (reused > 0L) {
                                                strings.t(
                                                    "به صف اضافه شد — ${FileExportHelper.formatBytes(reused)} از کش استفاده شد!",
                                                    "Queued — reused ${FileExportHelper.formatBytes(reused)} from cache!"
                                                )
                                            } else {
                                                strings.t("ویدیو به صف دانلود اضافه شد", "Video added to download queue")
                                            }
                                            snackbarHostState.showSnackbar(msg)
                                        }
                                    }
                                },
                                modifier = contentModifier
                            )

                            2 -> BrowserSnifferScreen(
                                settings = settings,
                                sniffedItems = sniffedMedia,
                                strings = strings,
                                onSniffedMedia = viewModel::recordSniffedMedia,
                                onClearSniffed = viewModel::clearSniffedMedia,
                                onDownloadSniffed = { item ->
                                    viewModel.startSingleDownload(
                                        url = item.url,
                                        fileName = item.fileName,
                                        isHlsStream = item.isHls,
                                        mimeType = item.mimeType,
                                        userAgent = item.userAgent,
                                        referer = item.pageUrl,
                                        cookies = item.cookies
                                    )
                                    uiScope.launch {
                                        snackbarHostState.showSnackbar(
                                            strings.t("به صف دانلود اضافه شد: ${item.fileName}", "Added to queue: ${item.fileName}")
                                        )
                                    }
                                },
                                onStreamSniffed = { item ->
                                    viewModel.openInPlayer(
                                        PlayerMediaRequest(
                                            url = item.url,
                                            title = item.fileName,
                                            mimeType = item.mimeType,
                                            referer = item.pageUrl,
                                            cookies = item.cookies,
                                            userAgent = item.userAgent,
                                            isLocalFile = false
                                        )
                                    )
                                    currentTab = 1
                                },
                                onAnalyzeCurrentPage = { pageUrl, cookies, ua ->
                                    addSheetInitialUrl = pageUrl
                                    showAddSheet = true
                                    viewModel.analyzeUrl(url = pageUrl, referer = pageUrl, cookies = cookies, userAgent = ua)
                                },
                                externalUrlToLoad = browserExternalUrl,
                                onExternalUrlConsumed = { browserExternalUrl = null },
                                modifier = contentModifier
                            )

                            3 -> ProxyAndSpeedScreen(
                                settings = settings,
                                totalSpeedBytesPerSec = totalSpeed,
                                activeCount = activeCount,
                                proxyTestState = proxyTestState,
                                strings = strings,
                                onUpdateSettings = viewModel::updateSettings,
                                onTestProxy = { viewModel.testCurrentProxy() },
                                modifier = contentModifier
                            )

                            4 -> SettingsAndSchedulerScreen(
                                settings = settings,
                                updateState = updateState,
                                cacheUsedBytes = cacheUsedBytes,
                                strings = strings,
                                onUpdateSettings = viewModel::updateSettings,
                                onCheckUpdates = { viewModel.checkForUpdates(silentIfUpToDate = false) },
                                onDownloadUpdate = viewModel::downloadUpdate,
                                onCancelUpdateDownload = viewModel::cancelUpdateDownload,
                                onInstallUpdate = { apk ->
                                    when (val res = viewModel.installDownloadedUpdate(apk)) {
                                        InstallResult.Launched -> {}
                                        InstallResult.NeedsPermission -> {
                                            uiScope.launch {
                                                snackbarHostState.showSnackbar(
                                                    strings.t(
                                                        "اجازه نصب از این منبع را فعال کنید و دوباره دکمه نصب را بزنید",
                                                        "Allow installing from this source, then tap Install again"
                                                    )
                                                )
                                            }
                                        }
                                        is InstallResult.Failed -> {
                                            uiScope.launch {
                                                snackbarHostState.showSnackbar(res.message)
                                            }
                                        }
                                    }
                                },
                                onUpdateCacheSettings = viewModel::applyMediaCacheSettings,
                                onClearAllCache = {
                                    viewModel.clearAllMediaCache()
                                    uiScope.launch {
                                        snackbarHostState.showSnackbar(
                                            strings.t("کش پلیر پاکسازی شد", "Player cache cleared")
                                        )
                                    }
                                },
                                onClearCompleted = {
                                    viewModel.clearCompleted()
                                    uiScope.launch {
                                        snackbarHostState.showSnackbar(
                                            strings.t("تاریخچه تکمیل‌شده پاک شد", "Completed history cleared")
                                        )
                                    }
                                },
                                modifier = contentModifier
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        AddDownloadSheet(
            initialUrl = addSheetInitialUrl,
            settings = settings,
            analysisState = analysisState,
            strings = strings,
            onDismiss = {
                showAddSheet = false
                viewModel.clearAnalysis()
            },
            onOpenInSnifferBrowser = { targetUrl ->
                browserExternalUrl = targetUrl
                currentTab = 2
            },
            onStreamUrl = { url, title, ref, ck, ua ->
                viewModel.openInPlayer(
                    PlayerMediaRequest(
                        url = url,
                        title = title,
                        referer = ref,
                        cookies = ck,
                        userAgent = ua,
                        isLocalFile = false
                    )
                )
                currentTab = 1
            },
            onAnalyzeUrl = { url, ref, cookies, ua, pMode, pHost, pPort ->
                viewModel.analyzeUrl(url, ref, cookies, ua, pMode, pHost, pPort)
            },
            onStartDirect = { url, fileName, threads, limitKbps, ua, ref, cookies, headers, pMode, pHost, pPort, startNow ->
                viewModel.startSingleDownload(
                    url = url,
                    fileName = fileName.ifBlank { null },
                    threadCount = threads,
                    speedLimitKbps = limitKbps,
                    userAgent = ua,
                    referer = ref,
                    cookies = cookies,
                    customHeaders = headers,
                    proxyOverrideMode = pMode,
                    proxyOverrideHost = pHost,
                    proxyOverridePort = pPort,
                    startImmediately = startNow
                )
            },
            onStartExtracted = { items, customFileName, threads, limitKbps, ua, ref, cookies, headers, pMode, pHost, pPort, startNow ->
                viewModel.startExtractedItems(
                    items = items,
                    customFileName = customFileName,
                    threadCount = threads,
                    speedLimitKbps = limitKbps,
                    userAgent = ua,
                    referer = ref,
                    cookies = cookies,
                    customHeaders = headers,
                    proxyOverrideMode = pMode,
                    proxyOverrideHost = pHost,
                    proxyOverridePort = pPort,
                    startImmediately = startNow
                )
            },
            onStartBatch = { rawBatch, threads, limitKbps, pMode, pHost, pPort ->
                viewModel.startBatchDownloads(
                    rawBatchInput = rawBatch,
                    threadCount = threads,
                    speedLimitKbps = limitKbps,
                    proxyOverrideMode = pMode,
                    proxyOverrideHost = pHost,
                    proxyOverridePort = pPort
                )
            }
        )
    }

    if (showMediaStudio) {
        MediaStudioSheet(
            completedDownloads = allDownloads,
            initialTask = mediaStudioInitialTask,
            strings = strings,
            onDismiss = { showMediaStudio = false }
        )
    }
}

@Composable
private fun BrandGlassTopBar(
    title: String,
    subtitle: String,
    proxyActive: Boolean,
    activeSpeedText: String?,
    hasUpdate: Boolean,
    isPersian: Boolean,
    onOpenUpdates: () -> Unit,
    onOpenMediaStudio: () -> Unit,
    onToggleLanguage: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(
                    1.2.dp,
                    Brush.linearGradient(listOf(ElectricCyan, CyberViolet, PlasmaPink))
                ),
                color = Color(0xFF0B1220),
                modifier = Modifier.size(42.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.jetdm_launcher_icon_1797258745747),
                    contentDescription = "JetDM Logo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = cs.onBackground,
                    maxLines = 1
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (proxyActive) TurboEmerald else ElectricCyan)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = subtitle,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        color = if (proxyActive) TurboEmerald else cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (hasUpdate) {
                Surface(
                    onClick = onOpenUpdates,
                    shape = RoundedCornerShape(12.dp),
                    color = PlasmaPink.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, PlasmaPink.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("topbar_update_badge")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = "Update Available",
                            tint = PlasmaPink,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            if (!activeSpeedText.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ElectricCyan.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("topbar_live_speed_pill")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Text(
                            text = activeSpeedText,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = ElectricCyan,
                            maxLines = 1,
                            softWrap = false,
                            style = androidx.compose.ui.text.TextStyle(
                                textDirection = androidx.compose.ui.text.style.TextDirection.Ltr
                            )
                        )
                    }
                }
            }

            Surface(
                onClick = onOpenMediaStudio,
                shape = RoundedCornerShape(12.dp),
                color = CyberViolet.copy(alpha = 0.2f),
                border = BorderStroke(1.dp, CyberViolet.copy(alpha = 0.55f)),
                modifier = Modifier
                    .size(40.dp)
                    .testTag("topbar_media_studio_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.MovieFilter,
                        contentDescription = "Media Studio",
                        tint = CyberViolet,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Surface(
                onClick = onToggleLanguage,
                shape = RoundedCornerShape(12.dp),
                color = GlassFill,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                modifier = Modifier
                    .height(40.dp)
                    .testTag("topbar_language_toggle")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 10.dp)
                ) {
                    Text(
                        text = if (isPersian) "EN" else "فا",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = ElectricCyan
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingGlassBottomBar(
    destinations: List<NavDestination>,
    currentTab: Int,
    onSelectTab: (Int) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color(0xB80C132B),
            border = BorderStroke(
                width = 1.dp,
                brush = Brush.horizontalGradient(
                    listOf(
                        ElectricCyan.copy(alpha = 0.55f),
                        Color.White.copy(alpha = 0.2f),
                        CyberViolet.copy(alpha = 0.55f),
                        PlasmaPink.copy(alpha = 0.45f)
                    )
                )
            ),
            shadowElevation = 14.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                destinations.forEach { dest ->
                    val selected = currentTab == dest.index
                    val pillBg by animateColorAsState(
                        targetValue = if (selected) ElectricCyan.copy(alpha = 0.22f) else Color.Transparent,
                        label = "nav_pill_bg"
                    )
                    val iconTint by animateColorAsState(
                        targetValue = when {
                            selected && dest.index == 1 -> PlasmaPink
                            selected -> ElectricCyan
                            else -> cs.onSurfaceVariant
                        },
                        label = "nav_icon_tint"
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(pillBg)
                            .clickable { onSelectTab(dest.index) }
                            .padding(vertical = 8.dp)
                            .testTag(dest.testTag),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                            contentDescription = dest.label,
                            tint = iconTint,
                            modifier = Modifier.size(21.dp)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = dest.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = iconTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
