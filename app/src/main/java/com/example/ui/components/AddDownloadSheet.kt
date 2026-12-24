package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AppSettings
import com.example.engine.ExtractedMediaItem
import com.example.engine.FileExportHelper
import com.example.engine.UniversalMediaExtractor
import com.example.ui.i18n.Strings
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.ThrottleAmber
import com.example.ui.theme.TurboEmerald
import com.example.viewmodel.AnalysisUiState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddDownloadSheet(
    initialUrl: String,
    settings: AppSettings,
    analysisState: AnalysisUiState,
    strings: Strings,
    onDismiss: () -> Unit,
    onOpenInSnifferBrowser: (url: String) -> Unit,
    onStreamUrl: (url: String, title: String, referer: String, cookies: String, ua: String) -> Unit,
    onAnalyzeUrl: (url: String, referer: String, cookies: String, ua: String, proxyMode: String, proxyHost: String, proxyPort: Int) -> Unit,
    onStartDirect: (
        url: String,
        fileName: String,
        threads: Int,
        speedLimitKbps: Long,
        ua: String,
        referer: String,
        cookies: String,
        customHeaders: String,
        proxyMode: String,
        proxyHost: String,
        proxyPort: Int,
        startNow: Boolean
    ) -> Unit,
    onStartExtracted: (
        items: List<ExtractedMediaItem>,
        customFileName: String,
        threads: Int,
        speedLimitKbps: Long,
        ua: String,
        referer: String,
        cookies: String,
        customHeaders: String,
        proxyMode: String,
        proxyHost: String,
        proxyPort: Int,
        startNow: Boolean
    ) -> Unit,
    onStartBatch: (
        rawBatch: String,
        threads: Int,
        speedLimitKbps: Long,
        proxyMode: String,
        proxyHost: String,
        proxyPort: Int
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    val cs = MaterialTheme.colorScheme

    var activeTab by remember { mutableIntStateOf(0) } // 0 = Single + Extractor, 1 = Batch/Range
    var urlInput by remember { mutableStateOf(initialUrl) }
    var batchInput by remember { mutableStateOf("") }
    var fileNameInput by remember { mutableStateOf("") }
    var threadsSlider by remember { mutableFloatStateOf(settings.defaultThreads.toFloat()) }
    var taskSpeedLimitInput by remember { mutableStateOf("") }
    var showAdvanced by remember { mutableStateOf(false) }

    var proxyOverrideMode by remember { mutableStateOf("INHERIT") }
    var proxyOverrideHost by remember { mutableStateOf(settings.proxyHost) }
    var proxyOverridePort by remember { mutableStateOf(settings.proxyPort.toString()) }
    var userAgentInput by remember { mutableStateOf(settings.defaultUserAgent) }
    var refererInput by remember { mutableStateOf("") }
    var cookiesInput by remember { mutableStateOf("") }
    var headersInput by remember { mutableStateOf("") }

    val selectedExtracted = remember { mutableStateListOf<ExtractedMediaItem>() }

    LaunchedEffect(analysisState) {
        if (analysisState is AnalysisUiState.Result) {
            selectedExtracted.clear()
            val first = analysisState.extraction.items.firstOrNull()
            if (first != null) {
                selectedExtracted.add(first)
                fileNameInput = first.fileName
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = strings.t("افزودن دانلود جدید و استخراج‌گر لینک", "New Download & Media Extractor"),
                style = MaterialTheme.typography.titleLarge,
                color = cs.onSurface
            )
            Spacer(Modifier.height(10.dp))

            TabRow(
                selectedTabIndex = activeTab,
                containerColor = cs.surfaceVariant,
                modifier = Modifier.clip(RoundedCornerShape(14.dp))
            ) {
                Tab(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    text = { Text(strings.t("لینک تکی / استخراج مدیا", "Single / Extractor")) }
                )
                Tab(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    text = { Text(strings.t("دانلود گروهی / الگویی", "Batch / Pattern")) }
                )
            }

            Spacer(Modifier.height(14.dp))

            if (activeTab == 0) {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_url_input"),
                    label = { Text(strings.t("آدرس لینک مستقیم، M3U8 یا صفحه ویدیو", "Direct URL, HLS .m3u8, or Media Page")) },
                    placeholder = { Text("https://...", fontFamily = JetBrainsMonoFamily) },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val text = clipboard.getText()?.text?.trim().orEmpty()
                                if (text.isNotBlank()) urlInput = text
                            },
                            modifier = Modifier.testTag("paste_url_button")
                        ) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = strings.t("جای‌گذاری", "Paste"), tint = ElectricCyan)
                        }
                    },
                    shape = RoundedCornerShape(14.dp)
                )

                Spacer(Modifier.height(10.dp))

                // Universal Analyze & Extract button
                OutlinedButton(
                    onClick = {
                        onAnalyzeUrl(
                            urlInput,
                            refererInput,
                            cookiesInput,
                            userAgentInput,
                            proxyOverrideMode,
                            proxyOverrideHost,
                            proxyOverridePort.toIntOrNull() ?: settings.proxyPort
                        )
                    },
                    enabled = urlInput.isNotBlank() && analysisState !is AnalysisUiState.Loading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("analyze_url_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.6f))
                ) {
                    if (analysisState is AnalysisUiState.Loading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = ElectricCyan)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.t("در حال بررسی و استخراج کیفیت‌ها...", "Analyzing & verifying qualities..."))
                    } else {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(strings.t("تحلیل هوشمند و استخراج کیفیت‌ها", "Smart Analyze & Extract Qualities"))
                    }
                }

                // Extraction Results Panel
                if (analysisState is AnalysisUiState.Result) {
                    Spacer(Modifier.height(12.dp))
                    val res = analysisState.extraction
                    if (!res.error.isNullOrBlank() && res.items.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = SignalCrimson.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, SignalCrimson.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = res.error,
                                    color = SignalCrimson,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (urlInput.isNotBlank()) {
                                    Spacer(Modifier.height(10.dp))
                                    Button(
                                        onClick = {
                                            val target = UniversalMediaExtractor.normalizeUrl(urlInput)
                                            onDismiss()
                                            onOpenInSnifferBrowser(target)
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = CyberViolet,
                                            contentColor = cs.onPrimary
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Rounded.Explore, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            strings.t("باز کردن در مرورگر شکارچی", "Open in Sniffer Browser"),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    } else if (res.items.isNotEmpty()) {
                        if (!res.pageTitle.isNullOrBlank()) {
                            Text(
                                text = res.pageTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = cs.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                        Text(
                            text = if (res.isSingleMediaQualities) {
                                strings.t(
                                    "کیفیت مورد نظر را انتخاب کنید (${res.items.size} کیفیت سالم):",
                                    "Select quality (${res.items.size} verified formats):"
                                )
                            } else {
                                strings.t(
                                    "${res.items.size} فایل سالم و قابل دانلود یافت شد:",
                                    "${res.items.size} verified downloadable item(s):"
                                )
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = TurboEmerald
                        )
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            res.items.forEach { item ->
                                val isChecked = selectedExtracted.any { it.url == item.url }
                                val badgeColor = when {
                                    item.isAudioOnly -> TurboEmerald
                                    item.isHlsStream -> CyberViolet
                                    else -> ElectricCyan
                                }
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isChecked) ElectricCyan.copy(alpha = 0.14f) else cs.surfaceVariant,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isChecked) ElectricCyan else cs.outline.copy(alpha = 0.3f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (res.isSingleMediaQualities) {
                                                // Clean single quality selection for a video
                                                selectedExtracted.clear()
                                                selectedExtracted.add(item)
                                                fileNameInput = item.fileName
                                            } else {
                                                if (isChecked) {
                                                    selectedExtracted.removeAll { it.url == item.url }
                                                } else {
                                                    selectedExtracted.add(item)
                                                    if (selectedExtracted.size == 1) {
                                                        fileNameInput = item.fileName
                                                    }
                                                }
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = if (isChecked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                            contentDescription = null,
                                            tint = if (isChecked) ElectricCyan else cs.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        // Crisp Quality Badge (1080p, 720p, 480p, M4A, MP4...)
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = badgeColor.copy(alpha = 0.18f),
                                            border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f))
                                        ) {
                                            Text(
                                                text = item.formatBadge.ifBlank { "FILE" },
                                                fontFamily = JetBrainsMonoFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                color = badgeColor,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier
                                                    .widthIn(min = 52.dp)
                                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val sizeSuffix = if (item.contentLength > 0L) {
                                                " • ${FileExportHelper.formatBytes(item.contentLength)}"
                                            } else ""
                                            Text(
                                                text = "${item.qualityLabel}$sizeSuffix",
                                                fontFamily = JetBrainsMonoFamily,
                                                fontSize = 11.sp,
                                                color = cs.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = fileNameInput,
                    onValueChange = { fileNameInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(strings.t("نام فایل ذخیره (اختیاری)", "Custom Filename (optional)")) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
            } else {
                // Batch / Pattern Download Mode
                val expandedPreview = remember(batchInput) { UniversalMediaExtractor.expandBatchUrls(batchInput) }
                OutlinedTextField(
                    value = batchInput,
                    onValueChange = { batchInput = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .testTag("batch_url_input"),
                    label = {
                        Text(
                            strings.t(
                                "هر خط یک لینک یا الگوی عددی مثل [01-10]",
                                "One URL per line or range pattern like [01-10]"
                            )
                        )
                    },
                    placeholder = { Text("https://example.com/episode_[01-12].mp4", fontFamily = JetBrainsMonoFamily) },
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = strings.t(
                        "تعداد لینک‌های شناسایی‌شده برای صف دانلود: ${expandedPreview.size}",
                        "Detected URLs ready to enqueue: ${expandedPreview.size}"
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
            }

            Spacer(Modifier.height(14.dp))

            // Thread slider + Per-task speed limit
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.t("تعداد پارت / اتصال هم‌زمان (ADM Threads)", "Parallel Threads / Segments"),
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    text = "${threadsSlider.toInt()}x",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    color = ElectricCyan
                )
            }
            Slider(
                value = threadsSlider,
                onValueChange = { threadsSlider = it },
                valueRange = 1f..16f,
                steps = 14
            )

            OutlinedTextField(
                value = taskSpeedLimitInput,
                onValueChange = { taskSpeedLimitInput = it.filter { c -> c.isDigit() } },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(strings.t("محدودیت سرعت اختصاصی این فایل (KB/s - خالی = سراسری)", "Per-task Speed Limit (KB/s, empty = global)")) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )

            Spacer(Modifier.height(10.dp))

            // Collapsible Advanced ADM Options
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = cs.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showAdvanced = !showAdvanced }
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = ThrottleAmber, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings.t("تنظیمات پیشرفته (پروکسی اختصاصی، هدر، کوکی، User-Agent)", "Advanced (Proxy Override, Headers, Cookies, UA)"),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Icon(
                        imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null
                    )
                }
            }

            AnimatedVisibility(visible = showAdvanced) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = strings.t("حالت پروکسی این دانلود:", "Proxy Override for this Task:"),
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("INHERIT", "DIRECT", "HTTP", "SOCKS5").forEach { mode ->
                            FilterChip(
                                selected = proxyOverrideMode == mode,
                                onClick = { proxyOverrideMode = mode },
                                label = {
                                    Text(
                                        when (mode) {
                                            "INHERIT" -> strings.t("سراسری", "Global")
                                            "DIRECT" -> strings.t("مستقیم", "Direct")
                                            else -> mode
                                        }
                                    )
                                }
                            )
                        }
                    }

                    if (proxyOverrideMode == "HTTP" || proxyOverrideMode == "SOCKS5") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = proxyOverrideHost,
                                onValueChange = { proxyOverrideHost = it },
                                modifier = Modifier.weight(2f),
                                label = { Text("Host (127.0.0.1)") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                            OutlinedTextField(
                                value = proxyOverridePort,
                                onValueChange = { proxyOverridePort = it.filter(Char::isDigit) },
                                modifier = Modifier.weight(1f),
                                label = { Text("Port") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = userAgentInput,
                        onValueChange = { userAgentInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("User-Agent") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = refererInput,
                        onValueChange = { refererInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Referer") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = cookiesInput,
                        onValueChange = { cookiesInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Cookie") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = headersInput,
                        onValueChange = { headersInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(strings.t("هدرهای سفارشی (Key: Value در هر خط)", "Custom Headers (Key: Value per line)")) },
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            val speedLimitKbps = taskSpeedLimitInput.toLongOrNull() ?: 0L
            val portInt = proxyOverridePort.toIntOrNull() ?: settings.proxyPort

            if (activeTab == 0 && (urlInput.isNotBlank() || selectedExtracted.isNotEmpty())) {
                com.example.ui.components.GlassGradientButton(
                    text = strings.t("پخش آنلاین بدون دانلود (با کش هوشمند)", "Watch Online (Smart Cached Player)"),
                    icon = androidx.compose.material.icons.Icons.Rounded.PlayArrow,
                    gradientColors = listOf(com.example.ui.theme.PlasmaPink, CyberViolet, ElectricCyan),
                    modifier = Modifier.fillMaxWidth().testTag("watch_online_button"),
                    onClick = {
                        val chosen = selectedExtracted.firstOrNull()
                        val targetUrl = chosen?.url ?: urlInput
                        val title = fileNameInput.ifBlank { chosen?.title.orEmpty() }
                        val ref = refererInput.ifBlank { chosen?.referer.orEmpty() }
                        val ck = cookiesInput.ifBlank { chosen?.cookies.orEmpty() }
                        val ua = chosen?.userAgent?.ifBlank { userAgentInput } ?: userAgentInput
                        onStreamUrl(targetUrl, title, ref, ck, ua)
                        onDismiss()
                    }
                )
                Spacer(Modifier.height(10.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        if (activeTab == 0) {
                            if (selectedExtracted.isNotEmpty()) {
                                onStartExtracted(
                                    selectedExtracted.toList(),
                                    fileNameInput,
                                    threadsSlider.toInt(),
                                    speedLimitKbps,
                                    userAgentInput,
                                    refererInput,
                                    cookiesInput,
                                    headersInput,
                                    proxyOverrideMode,
                                    proxyOverrideHost,
                                    portInt,
                                    false
                                )
                            } else if (urlInput.isNotBlank()) {
                                onStartDirect(
                                    urlInput,
                                    fileNameInput,
                                    threadsSlider.toInt(),
                                    speedLimitKbps,
                                    userAgentInput,
                                    refererInput,
                                    cookiesInput,
                                    headersInput,
                                    proxyOverrideMode,
                                    proxyOverrideHost,
                                    portInt,
                                    false
                                )
                            }
                            onDismiss()
                        }
                    },
                    enabled = activeTab == 0 && (urlInput.isNotBlank() || selectedExtracted.isNotEmpty()),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(strings.t("افزودن به صف", "Add Paused"))
                }

                Button(
                    onClick = {
                        if (activeTab == 0) {
                            if (selectedExtracted.isNotEmpty()) {
                                onStartExtracted(
                                    selectedExtracted.toList(),
                                    fileNameInput,
                                    threadsSlider.toInt(),
                                    speedLimitKbps,
                                    userAgentInput,
                                    refererInput,
                                    cookiesInput,
                                    headersInput,
                                    proxyOverrideMode,
                                    proxyOverrideHost,
                                    portInt,
                                    true
                                )
                            } else if (urlInput.isNotBlank()) {
                                onStartDirect(
                                    urlInput,
                                    fileNameInput,
                                    threadsSlider.toInt(),
                                    speedLimitKbps,
                                    userAgentInput,
                                    refererInput,
                                    cookiesInput,
                                    headersInput,
                                    proxyOverrideMode,
                                    proxyOverrideHost,
                                    portInt,
                                    true
                                )
                            }
                        } else if (batchInput.isNotBlank()) {
                            onStartBatch(
                                batchInput,
                                threadsSlider.toInt(),
                                speedLimitKbps,
                                proxyOverrideMode,
                                proxyOverrideHost,
                                portInt
                            )
                        }
                        onDismiss()
                    },
                    enabled = (activeTab == 0 && (urlInput.isNotBlank() || selectedExtracted.isNotEmpty())) ||
                        (activeTab == 1 && batchInput.isNotBlank()),
                    modifier = Modifier
                        .weight(1.4f)
                        .height(50.dp)
                        .testTag("start_download_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = cs.onPrimary)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (activeTab == 1) {
                            strings.t("شروع دانلود گروهی", "Start Batch")
                        } else if (selectedExtracted.size > 1) {
                            strings.t("دانلود (${selectedExtracted.size} فایل)", "Download (${selectedExtracted.size})")
                        } else {
                            strings.t("شروع دانلود", "Start Download")
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
