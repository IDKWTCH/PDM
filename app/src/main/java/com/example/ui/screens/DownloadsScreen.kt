package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AppSettings
import com.example.data.model.DownloadCategory
import com.example.data.model.DownloadTaskEntity
import com.example.engine.FileExportHelper
import com.example.ui.components.DeleteConfirmDialog
import com.example.ui.components.DownloadDetailsDialog
import com.example.ui.components.DownloadItemCard
import com.example.ui.components.SpeedTelemetryCard
import com.example.ui.i18n.Strings
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ThrottleAmber
import com.example.ui.theme.TurboEmerald
import com.example.viewmodel.QueueFilter

@Composable
fun DownloadsScreen(
    downloads: List<DownloadTaskEntity>,
    totalSpeed: Long,
    speedHistory: List<Long>,
    activeCount: Int,
    settings: AppSettings,
    selectedFilter: QueueFilter,
    selectedCategory: DownloadCategory?,
    searchQuery: String,
    clipboardUrl: String?,
    strings: Strings,
    onSelectFilter: (QueueFilter) -> Unit,
    onSelectCategory: (DownloadCategory?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onDismissClipboard: () -> Unit,
    onOpenAddWithUrl: (String) -> Unit,
    onOpenMediaStudio: (DownloadTaskEntity?) -> Unit,
    onOpenBrowserTab: () -> Unit,
    onOpenNetworkTab: () -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onPauseTask: (Long) -> Unit,
    onResumeTask: (Long) -> Unit,
    onRestartTask: (Long) -> Unit,
    onDeleteTask: (Long, Boolean) -> Unit,
    onUpdateTaskSpeed: (Long, Long) -> Unit,
    onRefreshTaskUrl: (Long, String) -> Unit,
    onComputeHash: (DownloadTaskEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var inspectedTaskId by remember { mutableStateOf<Long?>(null) }
    var deleteTarget by remember { mutableStateOf<DownloadTaskEntity?>(null) }

    val inspectedTask = remember(downloads, inspectedTaskId) {
        downloads.firstOrNull { it.id == inspectedTaskId }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("downloads_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "telemetry") {
            SpeedTelemetryCard(
                totalSpeedBytesPerSec = totalSpeed,
                speedHistory = speedHistory,
                activeCount = activeCount,
                settings = settings,
                strings = strings,
                onOpenNetworkTab = onOpenNetworkTab,
                onPauseAll = onPauseAll,
                onResumeAll = onResumeAll
            )
        }

        // Sleek 4-Tile Quick Action Strip
        item(key = "quick_power_strip") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickPowerTile(
                    icon = Icons.Rounded.AutoAwesome,
                    label = strings.t("استخراج مدیا", "Extractor"),
                    accent = ElectricCyan,
                    onClick = { onOpenAddWithUrl("") },
                    modifier = Modifier.weight(1f).testTag("quick_tile_extractor")
                )
                QuickPowerTile(
                    icon = Icons.Rounded.MovieFilter,
                    label = strings.t("استودیو مدیا", "Mux/Audio"),
                    accent = CyberViolet,
                    onClick = { onOpenMediaStudio(null) },
                    modifier = Modifier.weight(1f).testTag("quick_tile_studio")
                )
                QuickPowerTile(
                    icon = Icons.Rounded.Explore,
                    label = strings.t("شکارچی وب", "Sniffer"),
                    accent = TurboEmerald,
                    onClick = onOpenBrowserTab,
                    modifier = Modifier.weight(1f).testTag("quick_tile_sniffer")
                )
                QuickPowerTile(
                    icon = Icons.Rounded.VpnLock,
                    label = strings.t("پروکسی 127", "Proxy 127"),
                    accent = ThrottleAmber,
                    onClick = onOpenNetworkTab,
                    modifier = Modifier.weight(1f).testTag("quick_tile_proxy")
                )
            }
        }

        // Smart Clipboard Banner
        if (!clipboardUrl.isNullOrBlank()) {
            item(key = "clipboard_banner") {
                AnimatedVisibility(visible = true) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = TurboEmerald.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, TurboEmerald.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenAddWithUrl(clipboardUrl) }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = null, tint = TurboEmerald)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = strings.clipboardDetected,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TurboEmerald
                                )
                                Text(
                                    text = clipboardUrl,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = onDismissClipboard) {
                                Icon(Icons.Rounded.Clear, contentDescription = strings.t("بستن", "Dismiss"))
                            }
                        }
                    }
                }
            }
        }

        // Search + Status Filters + Category Chips
        item(key = "filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_downloads_input"),
                    placeholder = { Text(strings.searchHint) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = cs.onSurfaceVariant) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(Icons.Rounded.Clear, contentDescription = strings.t("پاک کردن", "Clear"))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(QueueFilter.entries) { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { onSelectFilter(filter) },
                            label = { Text(strings.filterLabel(filter)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricCyan.copy(alpha = 0.2f),
                                selectedLabelColor = ElectricCyan
                            )
                        )
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { onSelectCategory(null) },
                            label = { Text(strings.t("همه دسته‌ها", "All Types")) }
                        )
                    }
                    items(DownloadCategory.entries) { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { onSelectCategory(if (selectedCategory == cat) null else cat) },
                            label = { Text(strings.categoryLabel(cat)) }
                        )
                    }
                }
            }
        }

        if (downloads.isEmpty()) {
            item(key = "empty") {
                EmptyQueueState(
                    strings = strings,
                    onAddLink = { onOpenAddWithUrl("") },
                    onOpenBrowser = onOpenBrowserTab,
                    onOpenProxy = onOpenNetworkTab
                )
            }
        } else {
            items(downloads, key = { it.id }) { task ->
                DownloadItemCard(
                    task = task,
                    strings = strings,
                    onPause = { onPauseTask(task.id) },
                    onResume = { onResumeTask(task.id) },
                    onOpen = {
                        FileExportHelper.openDownloadedFile(context, task.localPath, task.publicUri, task.mimeType)
                    },
                    onShare = {
                        FileExportHelper.shareDownloadedFile(context, task.localPath, task.publicUri, task.mimeType)
                    },
                    onOpenMediaStudio = { onOpenMediaStudio(task) },
                    onInspect = { inspectedTaskId = task.id },
                    onDeleteRequest = { deleteTarget = task }
                )
            }
        }
    }

    inspectedTask?.let { task ->
        DownloadDetailsDialog(
            task = task,
            strings = strings,
            onDismiss = { inspectedTaskId = null },
            onUpdateSpeedLimit = { limit -> onUpdateTaskSpeed(task.id, limit) },
            onRefreshUrl = { freshUrl -> onRefreshTaskUrl(task.id, freshUrl) },
            onRestart = { onRestartTask(task.id) },
            onComputeHash = { onComputeHash(task) },
            onOpenFile = {
                FileExportHelper.openDownloadedFile(context, task.localPath, task.publicUri, task.mimeType)
            },
            onShareFile = {
                FileExportHelper.shareDownloadedFile(context, task.localPath, task.publicUri, task.mimeType)
            }
        )
    }

    deleteTarget?.let { task ->
        DeleteConfirmDialog(
            fileName = task.fileName,
            strings = strings,
            onDismiss = { deleteTarget = null },
            onDeleteOnlyTask = {
                onDeleteTask(task.id, false)
                deleteTarget = null
            },
            onDeleteWithFile = {
                onDeleteTask(task.id, true)
                deleteTarget = null
            }
        )
    }
}

@Composable
private fun EmptyQueueState(
    strings: Strings,
    onAddLink: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenProxy: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outline.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(ElectricCyan.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudDownload,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(36.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = strings.t("موتور دانلود JetDM آماده است", "JetDM Engine Ready"),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = strings.t(
                    "لینک مستقیم، استریم HLS (.m3u8)، یا صفحه ویدیو را وارد کنید تا با حداکثر ۱۶ پارت هم‌زمان، محدودکننده سرعت زنده و پروکسی 127.0.0.1 دانلود شود.",
                    "Paste any direct file, HLS (.m3u8) stream, or media page to download with up to 16 parallel threads, live speed limiter, and 127.0.0.1 HTTP/SOCKS5 proxy."
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = onAddLink,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("empty_add_link_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = cs.onPrimary)
            ) {
                Icon(Icons.Rounded.AddLink, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(strings.t("افزودن لینک یا استخراج مدیا", "Add Link or Extract Media"), fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenBrowser,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Explore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.t("مرورگر شکارچی", "Sniffer"), maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenProxy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.VpnLock, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.t("پروکسی 127", "Proxy 127"), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun QuickPowerTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accent: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = cs.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        tonalElevation = 2.dp,
        modifier = modifier.height(74.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(accent.copy(alpha = 0.08f))
                .padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

