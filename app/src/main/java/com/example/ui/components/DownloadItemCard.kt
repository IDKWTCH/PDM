package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VideoFile
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DownloadCategory
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTaskEntity
import com.example.data.model.SegmentState
import com.example.engine.FileExportHelper
import com.example.ui.i18n.Strings
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.ThrottleAmber
import com.example.ui.theme.TurboEmerald

@Composable
fun DownloadItemCard(
    task: DownloadTaskEntity,
    strings: Strings,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onOpenMediaStudio: () -> Unit,
    onInspect: () -> Unit,
    onDeleteRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val status = task.statusEnum
    val accent = when (status) {
        DownloadStatus.DOWNLOADING -> ElectricCyan
        DownloadStatus.COMPLETED -> TurboEmerald
        DownloadStatus.FAILED -> SignalCrimson
        DownloadStatus.PAUSED, DownloadStatus.SCHEDULED -> ThrottleAmber
        DownloadStatus.MERGING, DownloadStatus.ANALYZING -> CyberViolet
        DownloadStatus.QUEUED -> cs.onSurfaceVariant
    }

    GlassCard(
        modifier = modifier.testTag("download_card_${task.id}"),
        accentColor = if (status == DownloadStatus.DOWNLOADING) ElectricCyan else accent,
        shape = RoundedCornerShape(22.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp),
        onClick = onInspect
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Category emblem or Coil video thumbnail
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (!task.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = task.thumbnailUrl,
                            contentDescription = task.fileName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(48.dp)
                        )
                    } else {
                        Icon(
                            imageVector = categoryIcon(task.categoryEnum),
                            contentDescription = strings.categoryLabel(task.categoryEnum),
                            tint = accent,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.fileName,
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusTinyBadge(text = strings.statusLabel(status), color = accent)
                        if (task.isHlsStream) {
                            StatusTinyBadge(text = "HLS", color = CyberViolet)
                        } else if (task.supportsRanges && task.threadCount > 1) {
                            StatusTinyBadge(text = "${task.threadCount}x", color = ElectricCyan)
                        }
                        if (task.speedLimitKbps > 0L) {
                            StatusTinyBadge(
                                text = FileExportHelper.formatSpeedLimitBadge(task.speedLimitKbps),
                                color = ThrottleAmber
                            )
                        }
                        if (task.proxyOverrideMode != "INHERIT") {
                            StatusTinyBadge(text = task.proxyOverrideMode, color = TurboEmerald)
                        }
                    }
                }

                // Primary action button (Pause / Resume / Open)
                when (status) {
                    DownloadStatus.DOWNLOADING, DownloadStatus.ANALYZING, DownloadStatus.MERGING, DownloadStatus.QUEUED -> {
                        IconButton(
                            onClick = onPause,
                            modifier = Modifier.testTag("pause_task_${task.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Pause,
                                contentDescription = strings.t("توقف", "Pause"),
                                tint = ThrottleAmber
                            )
                        }
                    }
                    DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.SCHEDULED -> {
                        IconButton(
                            onClick = onResume,
                            modifier = Modifier.testTag("resume_task_${task.id}")
                        ) {
                            Icon(
                                imageVector = if (status == DownloadStatus.FAILED) Icons.Rounded.Refresh else Icons.Rounded.PlayArrow,
                                contentDescription = strings.t("ادامه", "Resume"),
                                tint = ElectricCyan
                            )
                        }
                    }
                    DownloadStatus.COMPLETED -> {
                        IconButton(
                            onClick = onOpen,
                            modifier = Modifier.testTag("open_task_${task.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = strings.t("باز کردن", "Open"),
                                tint = TurboEmerald
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Multi-segment ADM progress visualization bar
            val segments = task.segments
            if (segments.size > 1 && status != DownloadStatus.COMPLETED) {
                MultiSegmentProgressBar(
                    segments = segments,
                    activeColor = accent,
                    trackColor = cs.surfaceVariant
                )
            } else if (status == DownloadStatus.ANALYZING || status == DownloadStatus.MERGING) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(6.dp)),
                    color = accent,
                    trackColor = cs.surfaceVariant
                )
            } else {
                LinearProgressIndicator(
                    progress = { task.progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(6.dp)),
                    color = accent,
                    trackColor = cs.surfaceVariant
                )
            }

            Spacer(Modifier.height(8.dp))

            // Telemetry row: bytes (left, ellipsized if narrow) + speed/ETA/% (right, always visible)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val sizeText = if (task.isHlsStream && task.hlsTotalSegments > 0) {
                    "${task.hlsDoneSegments}/${task.hlsTotalSegments} seg • ${FileExportHelper.formatBytes(task.downloadedBytes)}"
                } else if (task.totalBytes > 0L) {
                    "${FileExportHelper.formatBytes(task.downloadedBytes)} / ${FileExportHelper.formatBytes(task.totalBytes)}"
                } else {
                    FileExportHelper.formatBytes(task.downloadedBytes)
                }

                Text(
                    text = sizeText,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = androidx.compose.ui.text.TextStyle(
                        textDirection = androidx.compose.ui.text.style.TextDirection.Ltr
                    ),
                    modifier = Modifier.weight(1f)
                )

                Spacer(Modifier.width(8.dp))

                val pct = (task.progressFraction * 100).toInt()
                val rightTelemetry = when (status) {
                    DownloadStatus.DOWNLOADING -> {
                        val eta = FileExportHelper.formatEta(task.etaSeconds)
                        val speedLabel = FileExportHelper.formatSpeed(task.speedBytesPerSec)
                        if (task.etaSeconds >= 0L) "$speedLabel • $eta • $pct%" else "$speedLabel • $pct%"
                    }
                    DownloadStatus.ANALYZING -> if (pct > 0) "${strings.t("اتصال", "Connecting")} • $pct%" else strings.t("اتصال...", "Connecting...")
                    DownloadStatus.MERGING -> "${strings.t("ادغام", "Merging")} • 100%"
                    DownloadStatus.COMPLETED -> "100%"
                    DownloadStatus.SCHEDULED -> strings.t("زمان‌بندی", "Scheduled")
                    else -> "$pct%"
                }

                Text(
                    text = rightTelemetry,
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = accent,
                    maxLines = 1,
                    softWrap = false,
                    style = androidx.compose.ui.text.TextStyle(
                        textDirection = androidx.compose.ui.text.style.TextDirection.Ltr
                    )
                )
            }

            if (!task.errorMessage.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = SignalCrimson,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = task.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = SignalCrimson,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Secondary quick action strip
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (task.categoryEnum == DownloadCategory.VIDEO || task.categoryEnum == DownloadCategory.AUDIO) {
                    IconButton(onClick = onPlay, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = strings.t("پخش", "Play"),
                            tint = com.example.ui.theme.PlasmaPink,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
                if (status == DownloadStatus.COMPLETED && (task.categoryEnum == DownloadCategory.VIDEO || task.categoryEnum == DownloadCategory.AUDIO)) {
                    IconButton(onClick = onOpenMediaStudio, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.MovieFilter,
                            contentDescription = strings.t("استودیو مدیا", "Media Studio"),
                            tint = CyberViolet,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
                if (status == DownloadStatus.COMPLETED) {
                    IconButton(onClick = onShare, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = strings.t("اشتراک‌گذاری", "Share"),
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(onClick = onInspect, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = strings.t("جزئیات", "Details"),
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onDeleteRequest, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = strings.t("حذف", "Delete"),
                        tint = SignalCrimson.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun MultiSegmentProgressBar(
    segments: List<SegmentState>,
    activeColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(trackColor)
    ) {
        if (segments.isEmpty()) return@Canvas
        val gap = 2.dp.toPx()
        val count = segments.size
        val segWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
        segments.forEachIndexed { idx, seg ->
            val left = idx * (segWidth + gap)
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(left, 0f),
                size = Size(segWidth, size.height),
                cornerRadius = CornerRadius(3f, 3f)
            )
            val fillW = segWidth * seg.progress
            if (fillW > 0.5f) {
                drawRoundRect(
                    color = if (seg.done) TurboEmerald else activeColor,
                    topLeft = Offset(left, 0f),
                    size = Size(fillW, size.height),
                    cornerRadius = CornerRadius(3f, 3f)
                )
            }
        }
    }
}

@Composable
private fun StatusTinyBadge(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}

fun categoryIcon(cat: DownloadCategory): ImageVector = when (cat) {
    DownloadCategory.VIDEO -> Icons.Rounded.VideoFile
    DownloadCategory.AUDIO -> Icons.Rounded.AudioFile
    DownloadCategory.ARCHIVE -> Icons.Rounded.Archive
    DownloadCategory.DOCUMENT -> Icons.Rounded.Description
    DownloadCategory.PROGRAM -> Icons.Rounded.Terminal
    DownloadCategory.IMAGE -> Icons.Rounded.Image
    DownloadCategory.OTHER -> Icons.Rounded.InsertDriveFile
}
