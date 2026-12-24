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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AppSettings
import com.example.data.model.ProxyMode
import com.example.engine.FileExportHelper
import com.example.ui.i18n.Strings
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ThrottleAmber
import com.example.ui.theme.TurboEmerald
import kotlin.math.max

@Composable
fun SpeedTelemetryCard(
    totalSpeedBytesPerSec: Long,
    speedHistory: List<Long>,
    activeCount: Int,
    settings: AppSettings,
    strings: Strings,
    onOpenNetworkTab: () -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val limitBytes = settings.globalSpeedLimitKbps * 1024L
    val proxyActive = settings.proxyMode == ProxyMode.HTTP || settings.proxyMode == ProxyMode.SOCKS5

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("speed_telemetry_card"),
        shape = RoundedCornerShape(22.dp),
        color = cs.surface,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    ElectricCyan.copy(alpha = 0.45f),
                    cs.outline.copy(alpha = 0.4f),
                    TurboEmerald.copy(alpha = 0.35f)
                )
            )
        ),
        tonalElevation = 4.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ElectricCyan.copy(alpha = 0.08f),
                            Color.Transparent
                        )
                    )
                )
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (activeCount > 0) TurboEmerald else cs.onSurfaceVariant)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "${strings.activeSpeed} • $activeCount ${strings.activeThreads}",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = FileExportHelper.formatSpeed(totalSpeedBytesPerSec),
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 26.sp,
                        color = if (activeCount > 0 || totalSpeedBytesPerSec > 0L) ElectricCyan else cs.onSurface,
                        style = androidx.compose.ui.text.TextStyle(
                            textDirection = androidx.compose.ui.text.style.TextDirection.Ltr
                        )
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = onPauseAll,
                        shape = RoundedCornerShape(12.dp),
                        color = cs.surfaceVariant,
                        border = BorderStroke(1.dp, cs.outline.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("pause_all_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Pause,
                                contentDescription = strings.pauseAll,
                                tint = ThrottleAmber
                            )
                        }
                    }
                    Surface(
                        onClick = onResumeAll,
                        shape = RoundedCornerShape(12.dp),
                        color = cs.primaryContainer,
                        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("resume_all_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = strings.resumeAll,
                                tint = ElectricCyan
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Real-time Canvas throughput sparkline with scale indicator
            val graphData = if (speedHistory.size < 2) listOf(0L, 0L) else speedHistory
            val graphMaxVal = max(
                max(graphData.maxOrNull() ?: 0L, limitBytes),
                128 * 1024L
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(cs.background.copy(alpha = 0.65f))
                    .padding(vertical = 4.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val data = graphData
                    val maxVal = graphMaxVal.toFloat()

                    val w = size.width
                    val h = size.height
                    val usableH = (h - 8f).coerceAtLeast(1f)
                    val stepX = w / (data.size - 1).coerceAtLeast(1)

                    // Subtle horizontal gridlines
                    for (g in 1..2) {
                        val gy = h * g / 3f
                        drawLine(
                            color = cs.outline.copy(alpha = 0.2f),
                            start = Offset(0f, gy),
                            end = Offset(w, gy),
                            strokeWidth = 1f
                        )
                    }

                    // Speed limit cap dashed line if active (aligned to same usableH scale)
                    if (limitBytes > 0L) {
                        val capY = (h - (limitBytes.toFloat() / maxVal) * usableH - 4f).coerceIn(2f, h - 2f)
                        drawLine(
                            color = ThrottleAmber.copy(alpha = 0.85f),
                            start = Offset(0f, capY),
                            end = Offset(w, capY),
                            strokeWidth = 2.2f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                        )
                    }

                    val linePath = Path()
                    val fillPath = Path()
                    data.forEachIndexed { idx, value ->
                        val x = idx * stepX
                        val y = (h - (value.toFloat() / maxVal) * usableH - 4f).coerceIn(2f, h - 2f)
                        if (idx == 0) {
                            linePath.moveTo(x, y)
                            fillPath.moveTo(x, h)
                            fillPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    fillPath.lineTo(w, h)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                ElectricCyan.copy(alpha = 0.35f),
                                ElectricCyan.copy(alpha = 0.02f)
                            )
                        )
                    )
                    drawPath(
                        path = linePath,
                        brush = Brush.horizontalGradient(listOf(ElectricCyan, TurboEmerald)),
                        style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                    )
                }

                // Scale label so the sparkline magnitude is always readable
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = FileExportHelper.formatSpeed(graphMaxVal),
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.sp,
                        color = cs.onSurfaceVariant.copy(alpha = 0.85f),
                        style = androidx.compose.ui.text.TextStyle(
                            textDirection = androidx.compose.ui.text.style.TextDirection.Ltr
                        )
                    )
                    if (settings.globalSpeedLimitKbps > 0L) {
                        Text(
                            text = "CAP ${FileExportHelper.formatSpeedLimitKbps(settings.globalSpeedLimitKbps)}",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 9.sp,
                            color = ThrottleAmber,
                            style = androidx.compose.ui.text.TextStyle(
                                textDirection = androidx.compose.ui.text.style.TextDirection.Ltr
                            )
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Quick status pills (Speed Limiter + Proxy 127.0.0.1)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val limitLabel = FileExportHelper.formatSpeedLimitKbps(
                    settings.globalSpeedLimitKbps,
                    strings.unlimited
                )
                StatusChipPill(
                    icon = Icons.Rounded.Speed,
                    text = "${strings.t("سقف", "Cap")}: $limitLabel",
                    accentColor = if (settings.globalSpeedLimitKbps > 0L) ThrottleAmber else TurboEmerald,
                    onClick = onOpenNetworkTab,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_speed_limit_pill")
                )

                val proxyLabel = when (settings.proxyMode) {
                    ProxyMode.DIRECT -> strings.proxyModeLabel(ProxyMode.DIRECT)
                    ProxyMode.SYSTEM -> strings.proxyModeLabel(ProxyMode.SYSTEM)
                    ProxyMode.HTTP -> "HTTP ${settings.proxyHost}:${settings.proxyPort}"
                    ProxyMode.SOCKS5 -> "SOCKS5 ${settings.proxyHost}:${settings.proxyPort}"
                }
                StatusChipPill(
                    icon = Icons.Rounded.VpnLock,
                    text = proxyLabel,
                    accentColor = if (proxyActive) ElectricCyan else cs.onSurfaceVariant,
                    onClick = onOpenNetworkTab,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_proxy_pill")
                )
            }
        }
    }
}

@Composable
private fun StatusChipPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(accentColor.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
