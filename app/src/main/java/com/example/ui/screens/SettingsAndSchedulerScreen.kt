package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.data.model.AppSettings
import com.example.engine.FileExportHelper
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassGradientButton
import com.example.ui.components.GlassIconBadge
import com.example.ui.i18n.Strings
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassFillSoft
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PlasmaPink
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.ThrottleAmber
import com.example.ui.theme.TurboEmerald
import com.example.viewmodel.UpdateUiState
import java.io.File
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsAndSchedulerScreen(
    settings: AppSettings,
    updateState: UpdateUiState,
    cacheUsedBytes: Long,
    strings: Strings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: (com.example.engine.UpdateInfo) -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onInstallUpdate: (File) -> Unit,
    onUpdateCacheSettings: (maxMb: Int, ttlDays: Int) -> Unit,
    onClearAllCache: () -> Unit,
    onClearCompleted: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    var uaInput by remember(settings.defaultUserAgent) { mutableStateOf(settings.defaultUserAgent) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // SECTION 0: IN-APP AUTO UPDATER (GITHUB RELEASES)
        item(key = "app_updater") {
            SettingsCard(
                title = strings.t("بروزرسانی برنامه (JetDM Updater)", "In-App Updates"),
                icon = Icons.Rounded.SystemUpdate,
                accent = PlasmaPink
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = strings.t("نسخه فعلی نصب‌شده", "Installed Version"),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant
                        )
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE} • ${BuildConfig.BUILD_COMMIT})",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = ElectricCyan
                        )
                    }
                    OutlinedButton(
                        onClick = onCheckUpdates,
                        enabled = updateState !is UpdateUiState.Checking && updateState !is UpdateUiState.Downloading,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, PlasmaPink.copy(alpha = 0.55f))
                    ) {
                        if (updateState is UpdateUiState.Checking) {
                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = PlasmaPink)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(strings.t("بررسی", "Check"), color = PlasmaPink, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(Modifier.height(6.dp))
                SwitchSettingRow(
                    title = strings.t("بررسی خودکار هنگام باز کردن برنامه", "Auto-check on launch"),
                    subtitle = strings.t("اطلاع‌رسانی خودکار وقتی نسخه جدید منتشر شود", "Notify when a new GitHub release is available"),
                    checked = settings.autoCheckUpdates,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(autoCheckUpdates = checked) } }
                )

                when (updateState) {
                    is UpdateUiState.UpToDate -> {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = TurboEmerald, modifier = Modifier.size(18.dp))
                            Text(
                                text = strings.t("برنامه به‌روز است (v${updateState.currentVersion})", "You're up to date (v${updateState.currentVersion})"),
                                style = MaterialTheme.typography.bodySmall,
                                color = TurboEmerald
                            )
                        }
                    }
                    is UpdateUiState.Available -> {
                        val info = updateState.info
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = GlassFillSoft,
                            border = BorderStroke(1.dp, TurboEmerald.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = strings.t(
                                        "نسخه جدید موجود است: v${info.latestVersionName}",
                                        "Update available: v${info.latestVersionName}"
                                    ),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TurboEmerald
                                )
                                if (info.apkSizeBytes > 0L) {
                                    Text(
                                        text = "${FileExportHelper.formatBytes(info.apkSizeBytes)} • ${info.commitShort}",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        color = cs.onSurfaceVariant
                                    )
                                }
                                if (info.releaseNotes.isNotBlank()) {
                                    Text(
                                        text = info.releaseNotes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurface.copy(alpha = 0.85f),
                                        maxLines = 4
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                GlassGradientButton(
                                    text = strings.t("دانلود نسخه جدید", "Download Update"),
                                    icon = Icons.Rounded.Download,
                                    gradientColors = listOf(PlasmaPink, CyberViolet, ElectricCyan),
                                    modifier = Modifier.fillMaxWidth().testTag("download_update_button"),
                                    onClick = { onDownloadUpdate(info) }
                                )
                            }
                        }
                    }
                    is UpdateUiState.Downloading -> {
                        Spacer(Modifier.height(10.dp))
                        val pct = if (updateState.totalBytes > 0L) {
                            (updateState.downloadedBytes.toFloat() / updateState.totalBytes.toFloat()).coerceIn(0f, 1f)
                        } else 0f
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${FileExportHelper.formatBytes(updateState.downloadedBytes)} / ${FileExportHelper.formatBytes(updateState.totalBytes)} • ${FileExportHelper.formatSpeed(updateState.speedBytesPerSec)}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    color = ElectricCyan
                                )
                                IconButton(onClick = onCancelUpdateDownload, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Cancel", tint = SignalCrimson, modifier = Modifier.size(16.dp))
                                }
                            }
                            LinearProgressIndicator(
                                progress = { pct },
                                modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(6.dp)),
                                color = ElectricCyan,
                                trackColor = GlassFillSoft
                            )
                        }
                    }
                    is UpdateUiState.ReadyToInstall -> {
                        Spacer(Modifier.height(10.dp))
                        GlassGradientButton(
                            text = strings.t(
                                "نصب نسخه جدید (v${updateState.info.latestVersionName})",
                                "Install Update (v${updateState.info.latestVersionName})"
                            ),
                            icon = Icons.Rounded.SystemUpdate,
                            gradientColors = listOf(TurboEmerald, ElectricCyan),
                            contentColor = Color(0xFF021E18),
                            modifier = Modifier.fillMaxWidth().testTag("install_update_button"),
                            onClick = { onInstallUpdate(updateState.apkFile) }
                        )
                    }
                    is UpdateUiState.Error -> {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = SignalCrimson, modifier = Modifier.size(18.dp))
                            Text(updateState.message, style = MaterialTheme.typography.bodySmall, color = SignalCrimson)
                        }
                    }
                    UpdateUiState.Idle, UpdateUiState.Checking -> {}
                }
            }
        }

        // SECTION 0.5: PLAYER SMART CACHE SETTINGS
        item(key = "player_cache_settings") {
            SettingsCard(
                title = strings.t("کش هوشمند مدیا پلیر", "Player Smart Cache"),
                icon = Icons.Rounded.Cached,
                accent = TurboEmerald
            ) {
                Text(
                    text = strings.t(
                        "مصرف فعلی کش: ${FileExportHelper.formatBytes(cacheUsedBytes)} / ${settings.playerCacheMaxMb} MB",
                        "Current usage: ${FileExportHelper.formatBytes(cacheUsedBytes)} / ${settings.playerCacheMaxMb} MB"
                    ),
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 12.sp,
                    color = TurboEmerald
                )
                Spacer(Modifier.height(8.dp))
                Text(strings.t("حداکثر حجم کش:", "Max Cache Size:"), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(256 to "256 MB", 512 to "512 MB", 1024 to "1 GB", 2048 to "2 GB", 4096 to "4 GB", 8192 to "8 GB").forEach { (mb, label) ->
                        FilterChip(
                            selected = settings.playerCacheMaxMb == mb,
                            onClick = { onUpdateCacheSettings(mb, settings.playerCacheTtlDays) },
                            label = { Text(label, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TurboEmerald.copy(alpha = 0.22f),
                                selectedLabelColor = TurboEmerald
                            )
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(strings.t("پاکسازی خودکار کش بعد از:", "Auto-delete after:"), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        1 to strings.t("۱ روز", "1d"),
                        3 to strings.t("۳ روز", "3d"),
                        7 to strings.t("۷ روز", "7d"),
                        14 to strings.t("۱۴ روز", "14d"),
                        30 to strings.t("۳۰ روز", "30d"),
                        0 to strings.t("هرگز", "Manual")
                    ).forEach { (days, label) ->
                        FilterChip(
                            selected = settings.playerCacheTtlDays == days,
                            onClick = { onUpdateCacheSettings(settings.playerCacheMaxMb, days) },
                            label = { Text(label, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricCyan.copy(alpha = 0.22f),
                                selectedLabelColor = ElectricCyan
                            )
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onClearAllCache,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SignalCrimson.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = SignalCrimson, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.t("پاکسازی کل کش پلیر", "Clear Player Cache"), color = SignalCrimson)
                }
            }
        }

        // SECTION 1: ADM ENGINE TUNING
        item(key = "engine_tuning") {
            SettingsCard(
                title = strings.t("موتور دانلود چندپارت (ADM Engine)", "Multi-Thread Engine (ADM)"),
                icon = Icons.Rounded.Tune,
                accent = ElectricCyan
            ) {
                SliderSettingRow(
                    label = strings.t("تعداد پارت پیش‌فرض هر دانلود", "Default Threads per Download"),
                    valueText = "${settings.defaultThreads}x",
                    value = settings.defaultThreads.toFloat(),
                    range = 1f..16f,
                    steps = 14,
                    onValueChange = { v -> onUpdateSettings { it.copy(defaultThreads = v.toInt()) } }
                )

                SliderSettingRow(
                    label = strings.t("حداکثر دانلودهای هم‌زمان", "Max Simultaneous Downloads"),
                    valueText = "${settings.maxConcurrentDownloads}",
                    value = settings.maxConcurrentDownloads.toFloat(),
                    range = 1f..8f,
                    steps = 6,
                    onValueChange = { v -> onUpdateSettings { it.copy(maxConcurrentDownloads = v.toInt()) } }
                )

                SwitchSettingRow(
                    title = strings.t("تلاش مجدد خودکار هنگام خطا", "Auto-Retry on Network Failure"),
                    subtitle = strings.t("تا ${settings.maxRetries} بار تلاش مجدد با تاخیر هوشمند", "Up to ${settings.maxRetries} automatic retries"),
                    checked = settings.autoRetryEnabled,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(autoRetryEnabled = checked) } }
                )

                if (settings.autoRetryEnabled) {
                    SliderSettingRow(
                        label = strings.t("تعداد تلاش مجدد", "Max Retries"),
                        valueText = "${settings.maxRetries}",
                        value = settings.maxRetries.toFloat(),
                        range = 1f..20f,
                        steps = 18,
                        onValueChange = { v -> onUpdateSettings { it.copy(maxRetries = v.toInt()) } }
                    )
                }

                SwitchSettingRow(
                    title = strings.t("فقط روی Wi-Fi دانلود شود", "Download on Wi-Fi Only"),
                    subtitle = strings.t("جلوگیری از مصرف اینترنت سیم‌کارت", "Prevent mobile data usage"),
                    checked = settings.wifiOnly,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(wifiOnly = checked) } }
                )

                SwitchSettingRow(
                    title = strings.t("ذخیره خودکار در پوشه عمومی Downloads/JetDM", "Auto-Export to Public Downloads/JetDM"),
                    subtitle = strings.t("بدون نیاز به مجوز خاص حافظه (MediaStore)", "Zero-permission MediaStore export"),
                    checked = settings.autoExportToPublicDownloads,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(autoExportToPublicDownloads = checked) } }
                )

                SwitchSettingRow(
                    title = strings.t("تشخیص هوشمند لینک در کلیپ‌بورد", "Smart Clipboard URL Detection"),
                    subtitle = strings.t("نمایش بنر دانلود سریع هنگام کپی لینک", "Show quick-download banner for copied URLs"),
                    checked = settings.smartClipboardDetection,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(smartClipboardDetection = checked) } }
                )

                SwitchSettingRow(
                    title = strings.t("روشن نگه داشتن صفحه‌نمایش", "Keep Screen Awake"),
                    subtitle = strings.t("جلوگیری از خاموش شدن صفحه هنگام استفاده", "Keep display on while app is open"),
                    checked = settings.keepScreenAwake,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(keepScreenAwake = checked) } }
                )
            }
        }

        // SECTION 2: NIGHT / TIME SCHEDULER
        item(key = "scheduler") {
            SettingsCard(
                title = strings.t("زمان‌بندی دانلود (ساعات شبانه / رایگان)", "Download Scheduler (Night Mode)"),
                icon = Icons.Rounded.Schedule,
                accent = CyberViolet
            ) {
                SwitchSettingRow(
                    title = strings.t("فعال‌سازی زمان‌بند خودکار", "Enable Automatic Scheduler"),
                    subtitle = strings.t(
                        "شروع و توقف خودکار صف در بازه زمانی تعیین‌شده",
                        "Automatically start and pause queue in chosen hours"
                    ),
                    checked = settings.schedulerEnabled,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(schedulerEnabled = checked) } }
                )

                if (settings.schedulerEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TimeStepperBox(
                            label = strings.t("ساعت شروع", "Start Time"),
                            hour = settings.scheduleStartHour,
                            minute = settings.scheduleStartMinute,
                            onChange = { h, m ->
                                onUpdateSettings { it.copy(scheduleStartHour = h, scheduleStartMinute = m) }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        TimeStepperBox(
                            label = strings.t("ساعت توقف", "Stop Time"),
                            hour = settings.scheduleEndHour,
                            minute = settings.scheduleEndMinute,
                            onChange = { h, m ->
                                onUpdateSettings { it.copy(scheduleEndHour = h, scheduleEndMinute = m) }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    SwitchSettingRow(
                        title = strings.t("توقف خودکار خارج از بازه زمانی", "Auto-Pause Outside Window"),
                        subtitle = strings.t("دانلودها بعد از ساعت پایان متوقف می‌شوند", "Pause active tasks when window ends"),
                        checked = settings.autoPauseOutsideSchedule,
                        onCheckedChange = { checked -> onUpdateSettings { it.copy(autoPauseOutsideSchedule = checked) } }
                    )
                }
            }
        }

        // SECTION 3: USER-AGENT & LANGUAGE
        item(key = "ua_and_lang") {
            SettingsCard(
                title = strings.t("هویت مرورگر (User-Agent) و زبان", "User-Agent & Language"),
                icon = Icons.Rounded.Language,
                accent = TurboEmerald
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = settings.languageCode == "fa",
                        onClick = { onUpdateSettings { it.copy(languageCode = "fa") } },
                        label = { Text("فارسی (RTL)") },
                        modifier = Modifier.testTag("lang_fa_chip")
                    )
                    FilterChip(
                        selected = settings.languageCode == "en",
                        onClick = { onUpdateSettings { it.copy(languageCode = "en") } },
                        label = { Text("English (LTR)") },
                        modifier = Modifier.testTag("lang_en_chip")
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = strings.t("User-Agent پیش‌فرض:", "Default User-Agent:"),
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "Android Chrome" to AppSettings.DEFAULT_MOBILE_UA,
                        "Desktop Chrome" to AppSettings.DESKTOP_CHROME_UA,
                        "Firefox" to AppSettings.FIREFOX_UA,
                        "cURL" to AppSettings.CURL_UA
                    ).forEach { (label, ua) ->
                        FilterChip(
                            selected = settings.defaultUserAgent == ua,
                            onClick = {
                                uaInput = ua
                                onUpdateSettings { it.copy(defaultUserAgent = ua) }
                            },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = uaInput,
                    onValueChange = {
                        uaInput = it
                        onUpdateSettings { s -> s.copy(defaultUserAgent = it) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )

                Spacer(Modifier.height(10.dp))
                var bridgeInput by remember(settings.ytDlpBridgeUrl) { mutableStateOf(settings.ytDlpBridgeUrl) }
                Text(
                    text = strings.t("سرور پل yt-dlp (اختیاری - مثلاً Termux یا سرور شخصی):", "External yt-dlp API Bridge (optional, e.g. Termux/PC):"),
                    style = MaterialTheme.typography.labelLarge,
                    color = ElectricCyan
                )
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = bridgeInput,
                    onValueChange = {
                        bridgeInput = it
                        onUpdateSettings { s -> s.copy(ytDlpBridgeUrl = it) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("http://127.0.0.1:8080/extract?url={url}", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )

                Spacer(Modifier.height(14.dp))
                OutlinedButton(
                    onClick = onClearCompleted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("clear_completed_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SignalCrimson.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = SignalCrimson)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        strings.t("پاکسازی لیست دانلودهای تکمیل‌شده", "Clear Completed History"),
                        color = SignalCrimson
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: androidx.compose.ui.graphics.Color,
    content: @Composable () -> Unit
) {
    GlassCard(
        accentColor = accent,
        shape = RoundedCornerShape(24.dp),
        contentPadding = PaddingValues(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassIconBadge(icon = icon, accentColor = accent, size = 38.dp, iconSize = 20.dp)
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun SliderSettingRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = valueText,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                color = ElectricCyan
            )
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun TimeStepperBox(
    label: String,
    hour: Int,
    minute: Int,
    onChange: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceVariant,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(
                    onClick = {
                        val total = ((hour * 60 + minute) - 30 + 1440) % 1440
                        onChange(total / 60, total % 60)
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Rounded.Remove, contentDescription = "-30m")
                }
                Text(
                    text = String.format(Locale.US, "%02d:%02d", hour, minute),
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = ElectricCyan
                )
                IconButton(
                    onClick = {
                        val total = (hour * 60 + minute + 30) % 1440
                        onChange(total / 60, total % 60)
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "+30m")
                }
            }
        }
    }
}
