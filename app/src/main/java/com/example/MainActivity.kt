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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.AddDownloadSheet
import com.example.ui.i18n.Strings
import com.example.ui.screens.BrowserSnifferScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.ProxyAndSpeedScreen
import com.example.ui.screens.SettingsAndSchedulerScreen
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetDmTheme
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

            // Keep screen awake toggle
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JetDmAppRoot(viewModel: JetDmViewModel) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()

    val settings by viewModel.settings.collectAsStateWithLifecycle()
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
    var detectedClipboardUrl by remember { mutableStateOf<String?>(null) }
    var dismissedClipboardText by remember { mutableStateOf<String?>(null) }

    // Runtime notification permission for Android 13+ foreground download progress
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

    // Handle shared links from external apps
    LaunchedEffect(incomingSharedUrl) {
        val url = incomingSharedUrl
        if (!url.isNullOrBlank()) {
            addSheetInitialUrl = url
            showAddSheet = true
            viewModel.consumeIncomingSharedUrl()
            viewModel.analyzeUrl(url)
        }
    }

    // Smart clipboard URL detection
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

    // Back press from secondary tabs returns to Downloads tab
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

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (useNavRail) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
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
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = when (currentTab) {
                                    0 -> "JetDM"
                                    1 -> strings.tabBrowser
                                    2 -> strings.tabNetwork
                                    else -> strings.tabSettings
                                },
                                fontWeight = FontWeight.Bold
                            )
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            titleContentColor = MaterialTheme.colorScheme.onBackground
                        )
                    )
                },
                bottomBar = {
                    if (!useNavRail) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            destinations.forEach { dest ->
                                NavigationBarItem(
                                    selected = currentTab == dest.index,
                                    onClick = { currentTab = dest.index },
                                    icon = {
                                        Icon(
                                            imageVector = if (currentTab == dest.index) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = { Text(dest.label, maxLines = 1) },
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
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
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.testTag("add_download_fab")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = strings.addDownload)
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
                            modifier = contentModifier
                        )

                        2 -> ProxyAndSpeedScreen(
                            settings = settings,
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
            onStartExtracted = { items, threads, limitKbps, ua, ref, cookies, headers, pMode, pHost, pPort, startNow ->
                viewModel.startExtractedItems(
                    items = items,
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
}
