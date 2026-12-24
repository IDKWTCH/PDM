package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AppSettings
import com.example.data.model.ProxyMode
import com.example.data.model.ProxyPreset
import com.example.ui.i18n.Strings
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.ThrottleAmber
import com.example.ui.theme.TurboEmerald
import com.example.viewmodel.ProxyTestUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProxyAndSpeedScreen(
    settings: AppSettings,
    totalSpeedBytesPerSec: Long,
    activeCount: Int,
    proxyTestState: ProxyTestUiState,
    strings: Strings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onTestProxy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val speedStops = remember {
        listOf(
            0L, 64L, 128L, 256L, 384L, 512L, 768L, 1024L,
            1536L, 2048L, 3072L, 4096L, 5120L, 7680L, 10240L, 20480L
        )
    }

    var customSpeedInput by remember {
        mutableStateOf(if (settings.globalSpeedLimitKbps > 0L) settings.globalSpeedLimitKbps.toString() else "")
    }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderIndex by remember {
        val nearestIdx = speedStops.indices.minByOrNull { kotlin.math.abs(speedStops[it] - settings.globalSpeedLimitKbps) } ?: 0
        mutableFloatStateOf(nearestIdx.toFloat())
    }
    var speedAppliedLabel by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(settings.globalSpeedLimitKbps) {
        if (!isDraggingSlider) {
            val nearestIdx = speedStops.indices.minByOrNull {
                kotlin.math.abs(speedStops[it] - settings.globalSpeedLimitKbps)
            } ?: 0
            sliderIndex = nearestIdx.toFloat()
            val formatted = if (settings.globalSpeedLimitKbps > 0L) settings.globalSpeedLimitKbps.toString() else ""
            if (customSpeedInput != formatted) {
                customSpeedInput = formatted
            }
        }
    }

    var hostInput by remember { mutableStateOf(settings.proxyHost) }
    var portInput by remember { mutableStateOf(settings.proxyPort.toString()) }
    var userInput by remember { mutableStateOf(settings.proxyUsername) }
    var passInput by remember { mutableStateOf(settings.proxyPassword) }

    LaunchedEffect(settings.proxyHost, settings.proxyPort) {
        hostInput = settings.proxyHost
        portInput = settings.proxyPort.toString()
    }

    val speedPresets = listOf(
        0L to strings.unlimited,
        64L to "64 KB/s",
        128L to "128 KB/s",
        256L to "256 KB/s",
        512L to "512 KB/s",
        1024L to "1 MB/s",
        2048L to "2 MB/s",
        5120L to "5 MB/s",
        10240L to "10 MB/s"
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // SECTION 1: LIVE SPEED LIMITER (ADM BANDWIDTH THROTTLE)
        item(key = "speed_limiter") {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = cs.surface,
                border = BorderStroke(1.dp, ThrottleAmber.copy(alpha = 0.4f)),
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(ThrottleAmber.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Speed, contentDescription = null, tint = ThrottleAmber)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = strings.t("محدودکننده زنده سرعت اینترنت", "Live Internet Speed Limiter"),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = strings.t("اعمال لحظه‌ای روی تمام دانلودهای فعال", "Applies immediately to active downloads"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Live Speed vs Active Cap Readout
                    val displayedLimitKbps = if (isDraggingSlider) {
                        speedStops[sliderIndex.toInt().coerceIn(0, speedStops.lastIndex)]
                    } else {
                        settings.globalSpeedLimitKbps
                    }
                    val activeLimitLabel = when {
                        displayedLimitKbps <= 0L -> strings.unlimited
                        displayedLimitKbps >= 1024L -> String.format(
                            java.util.Locale.US,
                            "%.2f MB/s (%d KB/s)",
                            displayedLimitKbps / 1024.0,
                            displayedLimitKbps
                        )
                        else -> "$displayedLimitKbps KB/s"
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.background.copy(alpha = 0.6f),
                        border = BorderStroke(1.dp, cs.outline.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "${strings.activeSpeed} ($activeCount)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant
                                )
                                Text(
                                    text = com.example.engine.FileExportHelper.formatSpeed(totalSpeedBytesPerSec),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp,
                                    color = if (activeCount > 0 || totalSpeedBytesPerSec > 0L) ElectricCyan else cs.onSurface,
                                    style = androidx.compose.ui.text.TextStyle(
                                        textDirection = androidx.compose.ui.text.style.TextDirection.Ltr
                                    )
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = strings.speedLimit,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant
                                )
                                Text(
                                    text = activeLimitLabel,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = if (displayedLimitKbps > 0L) ThrottleAmber else TurboEmerald,
                                    style = androidx.compose.ui.text.TextStyle(
                                        textDirection = androidx.compose.ui.text.style.TextDirection.Ltr
                                    )
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    Slider(
                        value = sliderIndex,
                        onValueChange = { idx ->
                            isDraggingSlider = true
                            sliderIndex = idx
                            val chosen = speedStops[kotlin.math.round(idx).toInt().coerceIn(0, speedStops.lastIndex)]
                            customSpeedInput = if (chosen > 0L) chosen.toString() else ""
                            speedAppliedLabel = null
                        },
                        onValueChangeFinished = {
                            val chosen = speedStops[kotlin.math.round(sliderIndex).toInt().coerceIn(0, speedStops.lastIndex)]
                            sliderIndex = kotlin.math.round(sliderIndex).toInt().coerceIn(0, speedStops.lastIndex).toFloat()
                            isDraggingSlider = false
                            onUpdateSettings { s -> s.copy(globalSpeedLimitKbps = chosen) }
                            speedAppliedLabel = strings.t(
                                "سقف سرعت اعمال شد: ${com.example.engine.FileExportHelper.formatSpeedLimitKbps(chosen, strings.unlimited)}",
                                "Speed cap applied: ${com.example.engine.FileExportHelper.formatSpeedLimitKbps(chosen, strings.unlimited)}"
                            )
                        },
                        valueRange = 0f..speedStops.lastIndex.toFloat(),
                        steps = speedStops.size - 2,
                        colors = SliderDefaults.colors(
                            thumbColor = ThrottleAmber,
                            activeTrackColor = ThrottleAmber
                        ),
                        modifier = Modifier.testTag("speed_limit_slider")
                    )

                    Spacer(Modifier.height(6.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        speedPresets.forEach { (kbps, label) ->
                            FilterChip(
                                selected = settings.globalSpeedLimitKbps == kbps,
                                onClick = {
                                    isDraggingSlider = false
                                    customSpeedInput = if (kbps > 0L) kbps.toString() else ""
                                    onUpdateSettings { it.copy(globalSpeedLimitKbps = kbps) }
                                    speedAppliedLabel = strings.t(
                                        "سقف سرعت اعمال شد: ${com.example.engine.FileExportHelper.formatSpeedLimitKbps(kbps, strings.unlimited)}",
                                        "Speed cap applied: ${com.example.engine.FileExportHelper.formatSpeedLimitKbps(kbps, strings.unlimited)}"
                                    )
                                },
                                label = { Text(label, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ThrottleAmber.copy(alpha = 0.22f),
                                    selectedLabelColor = ThrottleAmber
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customSpeedInput,
                            onValueChange = {
                                customSpeedInput = it.filter(Char::isDigit)
                                speedAppliedLabel = null
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("custom_speed_limit_input"),
                            label = { Text(strings.t("مقدار دلخواه (KB/s - صفر = نامحدود)", "Custom KB/s (0 = Unlimited)")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp)
                        )
                        Button(
                            onClick = {
                                val valKbps = customSpeedInput.toLongOrNull() ?: 0L
                                isDraggingSlider = false
                                onUpdateSettings { it.copy(globalSpeedLimitKbps = valKbps) }
                                speedAppliedLabel = strings.t(
                                    "سقف سرعت اعمال شد: ${com.example.engine.FileExportHelper.formatSpeedLimitKbps(valKbps, strings.unlimited)}",
                                    "Speed cap applied: ${com.example.engine.FileExportHelper.formatSpeedLimitKbps(valKbps, strings.unlimited)}"
                                )
                            },
                            modifier = Modifier
                                .height(56.dp)
                                .testTag("apply_speed_limit_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ThrottleAmber, contentColor = cs.onTertiary)
                        ) {
                            Text(strings.t("اعمال", "Apply"), fontWeight = FontWeight.Bold)
                        }
                    }
                    if (!speedAppliedLabel.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = speedAppliedLabel!!,
                            style = MaterialTheme.typography.labelMedium,
                            color = TurboEmerald
                        )
                    }
                }
            }
        }

        // SECTION 2: PROXY ENGINE (127.0.0.1 HTTP / SOCKS5 / SYSTEM)
        item(key = "proxy_manager") {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = cs.surface,
                border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.45f)),
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(ElectricCyan.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.VpnLock, contentDescription = null, tint = ElectricCyan)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = strings.t("پروکسی پیشرفته (127.0.0.1 / HTTP / SOCKS5)", "Advanced Proxy (127.0.0.1 / HTTP / SOCKS5)"),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = strings.t("اتصال مستقیم به V2Ray، Clash، NekoBox، Tor و پروکسی‌های لوکال", "Route downloads through V2Ray, Clash, NekoBox, Tor, or any proxy"),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Proxy Mode Chips
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ProxyMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.proxyMode == mode,
                                onClick = {
                                    onUpdateSettings { it.copy(proxyMode = mode) }
                                },
                                label = { Text(strings.proxyModeLabel(mode)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricCyan.copy(alpha = 0.22f),
                                    selectedLabelColor = ElectricCyan
                                ),
                                modifier = Modifier.testTag("proxy_mode_${mode.name.lowercase()}")
                            )
                        }
                    }

                    if (settings.proxyMode == ProxyMode.HTTP || settings.proxyMode == ProxyMode.SOCKS5) {
                        Spacer(Modifier.height(14.dp))

                        // One-Tap 127.0.0.1 Localhost Presets
                        Text(
                            text = strings.t("پریست‌های سریع لوکال‌هاست (127.0.0.1):", "Quick Localhost (127.0.0.1) Presets:"),
                            style = MaterialTheme.typography.labelLarge,
                            color = ElectricCyan
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ProxyPreset.ALL.forEach { preset ->
                                val isCurrent = settings.proxyMode == preset.mode &&
                                    settings.proxyHost == preset.host &&
                                    settings.proxyPort == preset.port
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isCurrent) ElectricCyan.copy(alpha = 0.2f) else cs.surfaceVariant,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isCurrent) ElectricCyan else cs.outline.copy(alpha = 0.35f)
                                    ),
                                    modifier = Modifier.clickable {
                                        hostInput = preset.host
                                        portInput = preset.port.toString()
                                        onUpdateSettings {
                                            it.copy(
                                                proxyMode = preset.mode,
                                                proxyHost = preset.host,
                                                proxyPort = preset.port
                                            )
                                        }
                                    }
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                                        Text(
                                            text = if (strings.fa) preset.nameFa else preset.nameEn,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (isCurrent) ElectricCyan else cs.onSurface
                                        )
                                        Text(
                                            text = "${preset.host}:${preset.port}",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 10.sp,
                                            color = cs.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = hostInput,
                                onValueChange = { hostInput = it },
                                modifier = Modifier
                                    .weight(2f)
                                    .testTag("proxy_host_input"),
                                label = { Text(strings.t("آدرس هاست / IP", "Proxy Host / IP")) },
                                placeholder = { Text("127.0.0.1", fontFamily = JetBrainsMonoFamily) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                            OutlinedTextField(
                                value = portInput,
                                onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("proxy_port_input"),
                                label = { Text(strings.t("پورت", "Port")) },
                                placeholder = { Text("10808", fontFamily = JetBrainsMonoFamily) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                        }

                        Spacer(Modifier.height(8.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = userInput,
                                onValueChange = { userInput = it },
                                modifier = Modifier.weight(1f),
                                label = { Text(strings.t("نام کاربری (اختیاری)", "Username (optional)")) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                            OutlinedTextField(
                                value = passInput,
                                onValueChange = { passInput = it },
                                modifier = Modifier.weight(1f),
                                label = { Text(strings.t("رمز عبور (اختیاری)", "Password (optional)")) },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                        }

                        Spacer(Modifier.height(12.dp))

                        Button(
                            onClick = {
                                val parsedPort = portInput.toIntOrNull()?.coerceIn(1, 65535) ?: 10808
                                onUpdateSettings {
                                    it.copy(
                                        proxyHost = hostInput.trim().ifBlank { "127.0.0.1" },
                                        proxyPort = parsedPort,
                                        proxyUsername = userInput.trim(),
                                        proxyPassword = passInput
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("save_proxy_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = cs.onPrimary)
                        ) {
                            Text(strings.t("ذخیره تنظیمات پروکسی", "Save Proxy Config"), fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Real Live Proxy Connection Test
                    Button(
                        onClick = {
                            if (settings.proxyMode == ProxyMode.HTTP || settings.proxyMode == ProxyMode.SOCKS5) {
                                val parsedPort = portInput.toIntOrNull()?.coerceIn(1, 65535) ?: 10808
                                onUpdateSettings {
                                    it.copy(
                                        proxyHost = hostInput.trim().ifBlank { "127.0.0.1" },
                                        proxyPort = parsedPort,
                                        proxyUsername = userInput.trim(),
                                        proxyPassword = passInput
                                    )
                                }
                            }
                            onTestProxy()
                        },
                        enabled = proxyTestState !is ProxyTestUiState.Testing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("test_proxy_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = cs.surfaceVariant,
                            contentColor = cs.onSurface
                        )
                    ) {
                        if (proxyTestState is ProxyTestUiState.Testing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = ElectricCyan)
                            Spacer(Modifier.width(8.dp))
                            Text(strings.t("در حال تست اتصال واقعی...", "Testing live connection..."))
                        } else {
                            Icon(Icons.Rounded.NetworkCheck, contentDescription = null, tint = TurboEmerald)
                            Spacer(Modifier.width(8.dp))
                            Text(strings.t("تست اتصال و پینگ پروکسی", "Test Proxy Connection & Latency"))
                        }
                    }

                    if (proxyTestState is ProxyTestUiState.Finished) {
                        Spacer(Modifier.height(10.dp))
                        val res = proxyTestState.result
                        val color = if (res.success) TurboEmerald else SignalCrimson
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = color.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (res.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = color
                                )
                                Column {
                                    Text(
                                        text = if (res.success) {
                                            strings.t("اتصال موفق بود!", "Connection Succeeded!")
                                        } else {
                                            strings.t("اتصال برقرار نشد", "Connection Failed")
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = color
                                    )
                                    Text(
                                        text = res.message,
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        color = cs.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
