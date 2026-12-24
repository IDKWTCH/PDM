package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTaskEntity
import com.example.engine.FileExportHelper
import com.example.ui.i18n.Strings
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.TurboEmerald

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DownloadDetailsDialog(
    task: DownloadTaskEntity,
    strings: Strings,
    onDismiss: () -> Unit,
    onUpdateSpeedLimit: (Long) -> Unit,
    onRefreshUrl: (String) -> Unit,
    onRestart: () -> Unit,
    onComputeHash: () -> Unit,
    onOpenFile: () -> Unit,
    onShareFile: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val cs = MaterialTheme.colorScheme
    var speedLimitText by remember(task.id, task.speedLimitKbps) {
        mutableStateOf(if (task.speedLimitKbps > 0L) task.speedLimitKbps.toString() else "")
    }
    var limitAppliedMsg by remember(task.id) { mutableStateOf<String?>(null) }
    var newUrlText by remember(task.id) { mutableStateOf(task.url) }
    var showRefreshUrl by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = cs.surface,
        title = {
            Text(
                text = task.fileName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val pct = (task.progressFraction * 100).toInt()
                InfoRow(strings.t("وضعیت", "Status"), "${strings.statusLabel(task.statusEnum)} ($pct%)")
                if (task.statusEnum == DownloadStatus.DOWNLOADING || task.speedBytesPerSec > 0L) {
                    InfoRow(
                        strings.t("سرعت / زمان باقی‌مانده", "Speed / ETA"),
                        "${FileExportHelper.formatSpeed(task.speedBytesPerSec)} • ${FileExportHelper.formatEta(task.etaSeconds)}"
                    )
                }
                InfoRow(
                    strings.t("سقف سرعت این فایل", "Task Speed Cap"),
                    FileExportHelper.formatSpeedLimitKbps(
                        task.speedLimitKbps,
                        strings.t("سراسری / نامحدود", "Global / Unlimited")
                    )
                )
                InfoRow(strings.t("حجم", "Size"), "${FileExportHelper.formatBytes(task.downloadedBytes)} / ${FileExportHelper.formatBytes(task.totalBytes)}")
                InfoRow(strings.t("نوع فایل", "MIME"), task.mimeType)
                InfoRow(strings.t("تعداد پارت", "Threads"), "${task.threadCount}x (${if (task.supportsRanges) "Resume OK" else "Single Stream"})")
                InfoRow(strings.t("مسیر فایل", "Path"), task.localPath)
                InfoRow(strings.t("آدرس دانلود", "URL"), task.url)

                if (task.segments.isNotEmpty()) {
                    Text(
                        text = strings.t("وضعیت پارت‌های هم‌زمان:", "Parallel Segments Status:"),
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricCyan
                    )
                    MultiSegmentProgressBar(
                        segments = task.segments,
                        activeColor = ElectricCyan,
                        trackColor = cs.surfaceVariant
                    )
                }

                HorizontalDivider(color = cs.outline.copy(alpha = 0.3f))

                // Per-task live speed limit quick presets + custom input
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        0L to strings.unlimited,
                        256L to "256K",
                        512L to "512K",
                        1024L to "1M",
                        2048L to "2M",
                        5120L to "5M"
                    ).forEach { (kbps, label) ->
                        androidx.compose.material3.FilterChip(
                            selected = task.speedLimitKbps == kbps,
                            onClick = {
                                speedLimitText = if (kbps > 0L) kbps.toString() else ""
                                onUpdateSpeedLimit(kbps)
                                limitAppliedMsg = strings.t(
                                    "اعمال شد: ${FileExportHelper.formatSpeedLimitKbps(kbps, strings.unlimited)}",
                                    "Applied: ${FileExportHelper.formatSpeedLimitKbps(kbps, strings.unlimited)}"
                                )
                            },
                            label = { Text(label, fontFamily = JetBrainsMonoFamily, fontSize = 10.sp) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = speedLimitText,
                        onValueChange = {
                            speedLimitText = it.filter(Char::isDigit)
                            limitAppliedMsg = null
                        },
                        modifier = Modifier.weight(1f),
                        label = { Text(strings.t("محدودیت سرعت (KB/s)", "Speed Limit (KB/s)")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )
                    Button(
                        onClick = {
                            val parsed = speedLimitText.toLongOrNull() ?: 0L
                            onUpdateSpeedLimit(parsed)
                            limitAppliedMsg = strings.t(
                                "اعمال شد: ${FileExportHelper.formatSpeedLimitKbps(parsed, strings.unlimited)}",
                                "Applied: ${FileExportHelper.formatSpeedLimitKbps(parsed, strings.unlimited)}"
                            )
                        },
                        modifier = Modifier.height(56.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(strings.t("اعمال", "Set"))
                    }
                }
                if (!limitAppliedMsg.isNullOrBlank()) {
                    Text(
                        text = limitAppliedMsg!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = TurboEmerald
                    )
                }

                // Refresh Expired Download Link (classic ADM feature)
                OutlinedButton(
                    onClick = { showRefreshUrl = !showRefreshUrl },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Link, contentDescription = null)
                    Text("  " + strings.t("بروزرسانی لینک منقضی‌شده (ادامه بدون افت)", "Refresh Expired Link (Resume)"))
                }

                if (showRefreshUrl) {
                    OutlinedTextField(
                        value = newUrlText,
                        onValueChange = { newUrlText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(strings.t("لینک جایگزین جدید", "New Mirror / Fresh URL")) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )
                    Button(
                        onClick = {
                            if (newUrlText.isNotBlank()) {
                                onRefreshUrl(newUrlText)
                                onDismiss()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(strings.t("ذخیره و ادامه دانلود", "Save & Resume"))
                    }
                }

                // SHA-256 Checksum verification
                if (task.statusEnum == DownloadStatus.COMPLETED) {
                    if (!task.sha256.isNullOrBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(cs.surfaceVariant)
                                .padding(10.dp)
                        ) {
                            Text("SHA-256:", style = MaterialTheme.typography.labelSmall, color = TurboEmerald)
                            Text(
                                text = task.sha256,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = cs.onSurface
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = onComputeHash,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Fingerprint, contentDescription = null, tint = TurboEmerald)
                            Text("  " + strings.t("محاسبه هش SHA-256 فایل", "Verify SHA-256 Checksum"))
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { clipboard.setText(AnnotatedString(task.url)) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                        Text(" " + strings.t("کپی لینک", "Copy"))
                    }
                    OutlinedButton(
                        onClick = {
                            onRestart()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null)
                        Text(" " + strings.t("شروع مجدد", "Restart"))
                    }
                }
            }
        },
        confirmButton = {
            if (task.statusEnum == DownloadStatus.COMPLETED) {
                Button(
                    onClick = {
                        onOpenFile()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TurboEmerald, contentColor = cs.onSecondary)
                ) {
                    Text(strings.t("باز کردن فایل", "Open File"), fontWeight = FontWeight.Bold)
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text(strings.t("بستن", "Close"))
                }
            }
        },
        dismissButton = {
            if (task.statusEnum == DownloadStatus.COMPLETED) {
                TextButton(onClick = onShareFile) {
                    Text(strings.t("اشتراک‌گذاری", "Share"))
                }
            }
        }
    )
}

@Composable
fun DeleteConfirmDialog(
    fileName: String,
    strings: Strings,
    onDismiss: () -> Unit,
    onDeleteOnlyTask: () -> Unit,
    onDeleteWithFile: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.t("حذف دانلود", "Delete Download")) },
        text = {
            Text(
                strings.t(
                    "آیا می‌خواهید «$fileName» از لیست حذف شود یا فایل ذخیره شده روی حافظه هم پاک شود؟",
                    "Remove \"$fileName\" from queue only, or also delete the file from storage?"
                )
            )
        },
        confirmButton = {
            Button(
                onClick = onDeleteWithFile,
                colors = ButtonDefaults.buttonColors(containerColor = SignalCrimson)
            ) {
                Text(strings.t("حذف همراه فایل", "Delete + File"))
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDismiss) {
                    Text(strings.t("انصراف", "Cancel"))
                }
                TextButton(onClick = onDeleteOnlyTask) {
                    Text(strings.t("فقط از لیست", "List Only"))
                }
            }
        }
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = value,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(2.dp))
    }
}
