package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DownloadCategory
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTaskEntity
import com.example.engine.FileExportHelper
import com.example.engine.MediaProbeInfo
import com.example.engine.MediaProcessResult
import com.example.engine.NativeMediaProcessor
import com.example.ui.i18n.Strings
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.ThrottleAmber
import com.example.ui.theme.TurboEmerald
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaStudioSheet(
    completedDownloads: List<DownloadTaskEntity>,
    initialTask: DownloadTaskEntity?,
    strings: Strings,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val mediaTasks = remember(completedDownloads) {
        completedDownloads.filter {
            it.statusEnum == DownloadStatus.COMPLETED &&
                (it.categoryEnum == DownloadCategory.VIDEO || it.categoryEnum == DownloadCategory.AUDIO) &&
                File(it.localPath).exists()
        }
    }

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Extract Audio & Inspect, 1 = Mux Video+Audio, 2 = Trim
    var selectedTask by remember { mutableStateOf(initialTask ?: mediaTasks.firstOrNull()) }
    var probeInfo by remember { mutableStateOf<MediaProbeInfo?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<MediaProcessResult?>(null) }

    var startSecInput by remember { mutableStateOf("0") }
    var endSecInput by remember { mutableStateOf("30") }

    var pickedVideoUri by remember { mutableStateOf<Uri?>(null) }
    var pickedAudioUri by remember { mutableStateOf<Uri?>(null) }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pickedVideoUri = uri
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pickedAudioUri = uri
    }

    LaunchedEffect(selectedTask) {
        probeInfo = selectedTask?.let { NativeMediaProcessor.inspectMedia(context, it.localPath) }
        probeInfo?.let { info ->
            val durSec = (info.durationMs / 1000L).coerceAtLeast(1L)
            endSecInput = durSec.toString()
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CyberViolet.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.MovieFilter, contentDescription = null, tint = CyberViolet)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = strings.t("استودیو مدیا (موتور بومی FFmpeg / Muxer)", "Media Studio (Native Muxer Engine)"),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = strings.t("استخراج صدا، ادغام ویدیو و صدا، برش بدون افت کیفیت و آنالیز کدک", "Extract audio, mux video+audio, lossless trim & codec probe"),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = cs.surfaceVariant,
                modifier = Modifier.clip(RoundedCornerShape(14.dp))
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0; result = null },
                    text = { Text(strings.t("استخراج صدا", "Audio")) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1; result = null },
                    text = { Text(strings.t("ادغام V+A", "Mux V+A")) }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2; result = null },
                    text = { Text(strings.t("برش سریع", "Trim")) }
                )
            }

            Spacer(Modifier.height(14.dp))

            if (selectedTab == 0 || selectedTab == 2) {
                if (mediaTasks.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = strings.t(
                                "هنوز فایل ویدیو یا صوتی تکمیل‌شده در JetDM وجود ندارد. ابتدا یک ویدیو دانلود کنید یا از تب «ادغام V+A» فایل‌های گوشی را انتخاب کنید.",
                                "No completed video/audio downloads in JetDM yet. Download a video first, or pick device files in the Mux V+A tab."
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    Text(
                        text = strings.t("انتخاب فایل دانلودشده:", "Select Downloaded Media:"),
                        style = MaterialTheme.typography.labelLarge,
                        color = ElectricCyan
                    )
                    Spacer(Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        mediaTasks.take(6).forEach { item ->
                            val isSel = selectedTask?.id == item.id
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSel) ElectricCyan.copy(alpha = 0.16f) else cs.surfaceVariant,
                                border = BorderStroke(1.dp, if (isSel) ElectricCyan else cs.outline.copy(alpha = 0.3f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedTask = item; result = null }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = categoryIcon(item.categoryEnum),
                                        contentDescription = null,
                                        tint = if (isSel) ElectricCyan else cs.onSurfaceVariant
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            FileExportHelper.formatBytes(item.downloadedBytes),
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 11.sp,
                                            color = cs.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // ffprobe-style Technical Specs Card
                    probeInfo?.let { info ->
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = cs.background.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, cs.outline.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Info, contentDescription = null, tint = TurboEmerald, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = strings.t("مشخصات فنی (Media Probe)", "Media Probe Specs"),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TurboEmerald
                                    )
                                }
                                Text(
                                    text = "Resolution: ${info.width}x${info.height}  •  Duration: ${FileExportHelper.formatEta(info.durationMs / 1000L)}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    color = cs.onSurface
                                )
                                Text(
                                    text = "Video: ${info.videoCodec ?: "—"}  •  Audio: ${info.audioCodec ?: "—"} (${info.audioSampleRate ?: 0}Hz / ${info.audioChannels ?: 0}ch)",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    if (selectedTab == 0) {
                        Button(
                            onClick = {
                                val target = selectedTask ?: return@Button
                                scope.launch {
                                    isProcessing = true
                                    result = NativeMediaProcessor.extractAudioToM4a(context, target.localPath)
                                    isProcessing = false
                                }
                            },
                            enabled = selectedTask != null && !isProcessing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("extract_audio_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = cs.onPrimary)
                        ) {
                            if (isProcessing) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = cs.onPrimary)
                            } else {
                                Icon(Icons.Rounded.AudioFile, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(strings.t("استخراج صدای بدون افت کیفیت (M4A)", "Extract Lossless Audio (M4A)"), fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = startSecInput,
                                onValueChange = { startSecInput = it.filter(Char::isDigit) },
                                modifier = Modifier.weight(1f),
                                label = { Text(strings.t("شروع (ثانیه)", "Start (sec)")) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                            OutlinedTextField(
                                value = endSecInput,
                                onValueChange = { endSecInput = it.filter(Char::isDigit) },
                                modifier = Modifier.weight(1f),
                                label = { Text(strings.t("پایان (ثانیه)", "End (sec)")) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                val target = selectedTask ?: return@Button
                                val s = startSecInput.toLongOrNull() ?: 0L
                                val e = endSecInput.toLongOrNull() ?: 30L
                                scope.launch {
                                    isProcessing = true
                                    result = NativeMediaProcessor.trimMediaLossless(context, target.localPath, s, e)
                                    isProcessing = false
                                }
                            },
                            enabled = selectedTask != null && !isProcessing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("trim_media_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ThrottleAmber, contentColor = cs.onTertiary)
                        ) {
                            if (isProcessing) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.ContentCut, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(strings.t("برش فوری بدون افت کیفیت (MP4)", "Lossless Cut (MP4)"), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else {
                // TAB 1: Mux separate Video + Audio streams -> single MP4 (yt-dlp + FFmpeg core job!)
                Text(
                    text = strings.t(
                        "دقیقاً مشابه FFmpeg در yt-dlp: فایل ویدیوی بی‌صدا (مثلاً 1080p DASH) و فایل صدای جداگانه (M4A/AAC) را بدون افت کیفیت در یک MP4 ادغام کنید.",
                        "Just like FFmpeg in yt-dlp: combine a separate video-only stream (e.g. 1080p DASH) and audio stream (M4A/AAC) losslessly into a single MP4."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { videoPicker.launch(arrayOf("video/*")) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        if (pickedVideoUri != null) {
                            strings.t("ویدیو انتخاب شد ✓", "Video Track Selected ✓")
                        } else {
                            strings.t("۱. انتخاب فایل ویدیو (MP4 / WebM)", "1. Pick Video File")
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { audioPicker.launch(arrayOf("audio/*")) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        if (pickedAudioUri != null) {
                            strings.t("صدا انتخاب شد ✓", "Audio Track Selected ✓")
                        } else {
                            strings.t("۲. انتخاب فایل صدا (M4A / AAC)", "2. Pick Audio File")
                        }
                    )
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        val v = pickedVideoUri ?: return@Button
                        val a = pickedAudioUri ?: return@Button
                        scope.launch {
                            isProcessing = true
                            result = NativeMediaProcessor.muxVideoAndAudio(context, v, a)
                            isProcessing = false
                        }
                    },
                    enabled = pickedVideoUri != null && pickedAudioUri != null && !isProcessing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("mux_video_audio_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TurboEmerald, contentColor = cs.onSecondary)
                ) {
                    if (isProcessing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.MergeType, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.t("ادغام ویدیو + صدا در MP4", "Mux Video + Audio to MP4"), fontWeight = FontWeight.Bold)
                    }
                }
            }

            result?.let { res ->
                Spacer(Modifier.height(12.dp))
                val color = if (res.success) TurboEmerald else SignalCrimson
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = color.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, color.copy(alpha = 0.5f)),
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(res.message, style = MaterialTheme.typography.bodySmall, color = cs.onSurface)
                            if (res.success && res.outputFile != null) {
                                Spacer(Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = {
                                        FileExportHelper.openDownloadedFile(
                                            context,
                                            res.outputFile.absolutePath,
                                            res.publicUri,
                                            FileExportHelper.guessMimeType(res.outputFile.name)
                                        )
                                    },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(strings.t("پخش / باز کردن خروجی", "Play / Open Output"))
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
        }
    }
}
