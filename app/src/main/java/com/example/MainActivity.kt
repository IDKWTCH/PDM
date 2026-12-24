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
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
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
import com.example.data.model.DownloadTaskEntity
import com.example.data.model.ProxyMode
import com.example.ui.components.AddDownloadSheet
import com.example.ui.components.MediaStudioSheet
import com.example.ui.i18n.Strings
import com.example.ui.screens.BrowserSnifferScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.ProxyAndSpeedScreen
import com.example.ui.screens.SettingsAndSchedulerScreen
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.JetDmTheme
import com.example.ui.theme.TurboEmerald
import com.example.viewmodel.JetDmViewModel
import kotlinx.coroutines.launch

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
    val sniffedMedia by viewModel.sniffedMedia.collectAsStateWithLifecycle()
    val incomingSharedUrl by viewModel.incomingSharedUrl.collectAsStateWithLifecycle()

    val strings = remember(settings.isPersian) { Strings(settings.isPersian) }
    var currentTab by rememberSaveable { mutableIntStateOf(0) }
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

    BackHandler(enabled = currentTab != 0) {
        currentTab = 0
    }

    val destinations = remember(strings) {
        listOf(
            NavDestination(0, strings.tabDownloads, Icons.Rounded.Download, Icons.Outlined.Download, "nav_downloads"),
            NavDestination(1, strings.tabBrowser, Icons.Rounded.Explore, Icons.Outlined.Explore, "nav_browser"),
            NavDestination(2, strings.tabNetwork, Icons.Rounded.VpnLock, Icons.Outlined.VpnLock, "nav_network"),
            NavDestination(3, strings.tabSettings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
        )
    }

    val cs = MaterialTheme.colorScheme
    val proxyOn = settings.proxyMode == ProxyMode.HTTP || settings.proxyMode == ProxyMode.SOCKS5

    // Atmospheric Cyber-Glass Radial Backdrop
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.background)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(ElectricCyan.copy(alpha = 0.14f), Color.Transparent),
                        center = Offset(size.width * 0.15f, size.height * 0.06f),
                        radius = size.width * 0.75f
                    ),
                    center = Offset(size.width * 0.15f, size.height * 0.06f),
                    radius = size.width * 0.75f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(CyberViolet.copy(alpha = 0.11f), Color.Transparent),
                        center = Offset(size.width * 0.9f, size.height * 0.25f),
                        radius = size.width * 0.65f
                    ),
                    center = Offset(size.width * 0.9f, size.height * 0.25f),
                    radius = size.width * 0.65f
                )
            }
    ) {
        val useNavRail = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (useNavRail) {
                NavigationRail(containerColor = cs.surface.copy(alpha = 0.92f)) {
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
                    BrandGlassTopBar(
                        title = when (currentTab) {
                            0 -> "JetDM"
                            1 -> strings.tabBrowser
                            2 -> strings.tabNetwork
                            else -> strings.tabSettings
                        },
                        subtitle = if (proxyOn) {
                            "${settings.proxyMode.name} ${settings.proxyHost}:${settings.proxyPort}"
                        } else {
                            strings.t("موتور ۱۶-پارت + استودیو مدیا", "16-Thread ADM + Media Studio")
                        },
                        proxyActive = proxyOn,
                        activeSpeedText = if (activeCount > 0 || totalSpeed > 0L) {
                            com.example.engine.FileExportHelper.formatSpeed(totalSpeed)
                        } else {
                            null
                        },
                        isPersian = settings.isPersian,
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
                },
                bottomBar = {
                    if (!useNavRail) {
                        FloatingGlassBottomBar(
                            destinations = destinations,
                            currentTab = currentTab,
                            onSelectTab = { currentTab = it }
                        )
                    }
                },
                floatingActionButton = {
                    if (currentTab == 0) {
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
                        .padding(innerPadding),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val contentModifier = if (currentTab == 1) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier
                            .fillMaxSize()
                            .widthIn(max = 760.dp)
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
                            onOpenBrowserTab = { currentTab = 1 },
                            onOpenNetworkTab = { currentTab = 2 },
                            onPauseAll = viewModel::pauseAll,
                            onResumeAll = viewModel::resumeAll,
                            onPauseTask = viewModel::pauseTask,
                            onResumeTask = viewModel::resumeTask,
                            onRestartTask = viewModel::restartTask,
                            onDeleteTask = viewModel::deleteTask,
                            onUpdateTaskSpeed = viewModel::updateTaskSpeedLimit,
                            onRefreshTaskUrl = viewModel::refreshTaskUrl,
                            onComputeHash = viewModel::computeTaskHash,
                            modifier = contentModifier
                        )

                        1 -> BrowserSnifferScreen(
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
                            onAnalyzeCurrentPage = { pageUrl, cookies, ua ->
                                addSheetInitialUrl = pageUrl
                                showAddSheet = true
                                viewModel.analyzeUrl(url = pageUrl, referer = pageUrl, cookies = cookies, userAgent = ua)
                            },
                            externalUrlToLoad = browserExternalUrl,
                            onExternalUrlConsumed = { browserExternalUrl = null },
                            modifier = contentModifier
                        )

                        2 -> ProxyAndSpeedScreen(
                            settings = settings,
                            totalSpeedBytesPerSec = totalSpeed,
                            activeCount = activeCount,
                            proxyTestState = proxyTestState,
                            strings = strings,
                            onUpdateSettings = viewModel::updateSettings,
                            onTestProxy = { viewModel.testCurrentProxy() },
                            modifier = contentModifier
                        )

                        3 -> SettingsAndSchedulerScreen(
                            settings = settings,
                            strings = strings,
                            onUpdateSettings = viewModel::updateSettings,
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
    isPersian: Boolean,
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
                shape = RoundedCornerShape(13.dp),
                border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.5f)),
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
            if (!activeSpeedText.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ElectricCyan.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.45f)),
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
                color = CyberViolet.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, CyberViolet.copy(alpha = 0.45f)),
                modifier = Modifier
                    .size(42.dp)
                    .testTag("topbar_media_studio_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.MovieFilter,
                        contentDescription = "Media Studio",
                        tint = CyberViolet,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Surface(
                onClick = onToggleLanguage,
                shape = RoundedCornerShape(12.dp),
                color = cs.surfaceVariant.copy(alpha = 0.75f),
                border = BorderStroke(1.dp, cs.outline.copy(alpha = 0.45f)),
                modifier = Modifier
                    .height(42.dp)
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
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = cs.surface.copy(alpha = 0.94f),
            border = BorderStroke(
                width = 1.dp,
                brush = Brush.horizontalGradient(
                    listOf(
                        ElectricCyan.copy(alpha = 0.35f),
                        cs.outline.copy(alpha = 0.5f),
                        CyberViolet.copy(alpha = 0.35f)
                    )
                )
            ),
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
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
                        targetValue = if (selected) ElectricCyan.copy(alpha = 0.18f) else Color.Transparent,
                        label = "nav_pill_bg"
                    )
                    val iconTint by animateColorAsState(
                        targetValue = if (selected) ElectricCyan else cs.onSurfaceVariant,
                        label = "nav_icon_tint"
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(18.dp))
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
                            modifier = Modifier.size(22.dp)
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
