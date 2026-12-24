package com.example.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.model.AppSettings
import com.example.data.model.DownloadCategory
import com.example.data.model.DownloadTaskEntity
import com.example.engine.CachedRangeInfo
import com.example.engine.FileExportHelper
import com.example.engine.MediaCacheManager
import com.example.engine.ProxyOkHttpFactory
import com.example.engine.UniversalMediaExtractor
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassGradientButton
import com.example.ui.components.GlassIconBadge
import com.example.ui.components.GlassPill
import com.example.ui.i18n.Strings
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassFillSoft
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PlasmaPink
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.ThrottleAmber
import com.example.ui.theme.TurboEmerald
import com.example.viewmodel.PlayerMediaRequest
import com.example.viewmodel.SniffedMediaItem
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    settings: AppSettings,
    mediaCacheManager: MediaCacheManager,
    cacheUsedBytes: Long,
    incomingRequest: PlayerMediaRequest?,
    onRequestConsumed: () -> Unit,
    recentDownloads: List<DownloadTaskEntity>,
    sniffedItems: List<SniffedMediaItem>,
    strings: Strings,
    isFullscreen: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    onUpdateCacheSettings: (maxMb: Int, ttlDays: Int) -> Unit,
    onClearAllCache: () -> Unit,
    onSaveStreamToDownloads: (
        url: String,
        title: String,
        mimeType: String,
        totalBytes: Long,
        referer: String,
        cookies: String,
        userAgent: String
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val cs = MaterialTheme.colorScheme
    val activity = context as? Activity

    var urlInput by remember { mutableStateOf("") }
    var activeRequest by remember { mutableStateOf<PlayerMediaRequest?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }
    var zoomMode by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var bufferedMs by remember { mutableLongStateOf(0L) }
    var showControls by remember { mutableStateOf(true) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var showCacheSettings by remember { mutableStateOf(false) }
    var cachedInfo by remember { mutableStateOf(CachedRangeInfo(-1L, 0L, emptyList())) }

    // Create optimized ExoPlayer with aggressive seek-friendly buffering
    val exoPlayer = remember {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 90_000,
                /* bufferForPlaybackMs = */ 1_500,
                /* bufferForPlaybackAfterRebufferMs = */ 3_000
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .build()
            .apply {
                playWhenReady = true
            }
    }

    // Handle fullscreen orientation + immersive system bars cleanly
    DisposableEffect(isFullscreen) {
        val window = activity?.window
        if (window != null) {
            val ctrl = WindowCompat.getInsetsController(window, window.decorView)
            if (isFullscreen) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                ctrl.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                ctrl.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (isFullscreen && window != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    BackHandler(enabled = isFullscreen) {
        onFullscreenChange(false)
    }

    // Attach listener and release player on dispose
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    playerError = null
                    if (exoPlayer.duration > 0L) durationMs = exoPlayer.duration
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                playerError = error.localizedMessage ?: error.errorCodeName
                isBuffering = false
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            onFullscreenChange(false)
        }
    }

    fun startStream(request: PlayerMediaRequest) {
        val cleanUrl = if (request.isLocalFile) request.url else UniversalMediaExtractor.normalizeUrl(request.url)
        if (cleanUrl.isBlank()) return
        val normalized = request.copy(url = cleanUrl)
        activeRequest = normalized
        urlInput = cleanUrl
        playerError = null
        showControls = true
        positionMs = 0L
        durationMs = 0L
        bufferedMs = 0L

        val proxyConfig = ProxyOkHttpFactory.resolveProxyConfig(settings, null)
        val dsFactory = mediaCacheManager.buildDataSourceFactory(
            proxyConfig = proxyConfig,
            settings = settings,
            userAgent = normalized.userAgent,
            referer = normalized.referer,
            cookies = normalized.cookies
        )
        if (!normalized.isLocalFile) {
            mediaCacheManager.recordAccess(cleanUrl)
        }
        val mediaUri = if (normalized.isLocalFile && !cleanUrl.startsWith("content://") && !cleanUrl.startsWith("file://")) {
            Uri.fromFile(File(cleanUrl))
        } else {
            Uri.parse(cleanUrl)
        }
        val mediaItem = MediaItem.Builder()
            .setUri(mediaUri)
            .setCustomCacheKey(if (!normalized.isLocalFile) cleanUrl else null)
            .build()
        val mediaSource = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(dsFactory)
            .createMediaSource(mediaItem)

        exoPlayer.setMediaSource(mediaSource)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    LaunchedEffect(incomingRequest) {
        if (incomingRequest != null) {
            startStream(incomingRequest)
            onRequestConsumed()
        }
    }

    // Periodically poll position, buffer, and exact disk cache ranges
    LaunchedEffect(activeRequest, exoPlayer) {
        while (true) {
            if (activeRequest != null) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                bufferedMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
                if (exoPlayer.duration > 0L && exoPlayer.duration != C.TIME_UNSET) {
                    durationMs = exoPlayer.duration
                }
                val req = activeRequest
                if (req != null && !req.isLocalFile) {
                    cachedInfo = mediaCacheManager.getCachedRangeInfo(req.url)
                    mediaCacheManager.refreshUsedBytes()
                }
            }
            delay(500L)
        }
    }

    // Auto-hide controls while playing
    LaunchedEffect(showControls, isPlaying) {
        if (showControls && isPlaying && activeRequest != null) {
            delay(3500L)
            showControls = false
        }
    }

    val videoSurface: @Composable (Modifier) -> Unit = { boxModifier ->
        Box(
            modifier = boxModifier
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { showControls = !showControls },
                        onDoubleTap = { offset ->
                            val delta = if (offset.x < size.width / 2f) -10_000L else 10_000L
                            val target = (exoPlayer.currentPosition + delta).coerceIn(0L, durationMs.coerceAtLeast(0L))
                            exoPlayer.seekTo(target)
                            showControls = true
                        }
                    )
                }
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        player = exoPlayer
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { view ->
                    view.resizeMode = if (zoomMode) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                }
            )

            // Placeholder when no stream loaded yet
            if (activeRequest == null) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    GlassIconBadge(
                        icon = Icons.Rounded.PlayArrow,
                        accentColor = ElectricCyan,
                        size = 58.dp,
                        iconSize = 30.dp
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = strings.t("پلیر آنلاین با کش هوشمند", "Smart Cached Online Player"),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    Text(
                        text = strings.t(
                            "لینک ویدیو یا استریم HLS را وارد کنید؛ بدون دانلود تماشا کنید",
                            "Paste a video or HLS URL to stream instantly with seek cache"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                }
            }

            if (isBuffering && activeRequest != null) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center).size(42.dp),
                    color = ElectricCyan,
                    strokeWidth = 3.dp
                )
            }

            if (!playerError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SignalCrimson.copy(alpha = 0.25f),
                    border = BorderStroke(1.dp, SignalCrimson.copy(alpha = 0.6f)),
                    modifier = Modifier.align(Alignment.Center).padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = SignalCrimson)
                        Text(
                            text = playerError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Glass Overlay Controls
            AnimatedVisibility(
                visible = showControls && activeRequest != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.55f),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.78f)
                                )
                            )
                        )
                ) {
                    // Top quick overlay row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = activeRequest?.title?.ifBlank {
                                activeRequest?.url?.substringAfterLast('/')?.substringBefore('?').orEmpty()
                            }.orEmpty(),
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (cachedInfo.cachedBytes > 0L && activeRequest?.isLocalFile == false) {
                            Spacer(Modifier.width(8.dp))
                            GlassPill(
                                text = "${FileExportHelper.formatBytes(cachedInfo.cachedBytes)} ${strings.t("کش", "cached")}",
                                accentColor = TurboEmerald,
                                icon = Icons.Rounded.Cached
                            )
                        }
                    }

                    // Center transport controls
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                            },
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Replay10, contentDescription = "-10s", tint = Color.White)
                            }
                        }

                        Surface(
                            onClick = {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            },
                            shape = CircleShape,
                            color = ElectricCyan.copy(alpha = 0.28f),
                            border = BorderStroke(1.5.dp, ElectricCyan.copy(alpha = 0.85f)),
                            modifier = Modifier.size(62.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = Color.White,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                val target = (exoPlayer.currentPosition + 10_000L)
                                    .let { if (durationMs > 0L) it.coerceAtMost(durationMs) else it }
                                exoPlayer.seekTo(target)
                            },
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Forward10, contentDescription = "+10s", tint = Color.White)
                            }
                        }
                    }

                    // Bottom smart seekbar + utility strip
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        SmartCachedSeekBar(
                            positionMs = positionMs,
                            bufferedMs = bufferedMs,
                            durationMs = durationMs,
                            cachedInfo = cachedInfo,
                            onSeekTo = { targetMs ->
                                exoPlayer.seekTo(targetMs)
                                positionMs = targetMs
                            }
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${formatTimeMs(positionMs)} / ${if (durationMs > 0L) formatTimeMs(durationMs) else "LIVE"}",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = Color.White,
                                style = TextStyle(textDirection = TextDirection.Ltr)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                // Speed cycler
                                val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                                Surface(
                                    onClick = {
                                        val nextIdx = (speeds.indexOf(playbackSpeed) + 1) % speeds.size
                                        playbackSpeed = speeds[nextIdx]
                                        exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color.White.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = "${playbackSpeed}x",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = ElectricCyan,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        isMuted = !isMuted
                                        exoPlayer.volume = if (isMuted) 0f else 1f
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                                        contentDescription = "Mute",
                                        tint = Color.White,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { zoomMode = !zoomMode },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AspectRatio,
                                        contentDescription = "Aspect",
                                        tint = if (zoomMode) ElectricCyan else Color.White,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onFullscreenChange(!isFullscreen) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                        contentDescription = "Fullscreen",
                                        tint = Color.White,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (isFullscreen) {
        videoSurface(Modifier.fillMaxSize())
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Stream URL Input Bar
        item(key = "player_url_bar") {
            GlassCard(accentColor = ElectricCyan, contentPadding = PaddingValues(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("player_url_input"),
                        placeholder = { Text(strings.t("لینک ویدیو، MP4 یا M3U8...", "Paste video / HLS URL...")) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        trailingIcon = {
                            IconButton(onClick = {
                                val pasted = clipboard.getText()?.text?.trim().orEmpty()
                                if (pasted.isNotBlank()) urlInput = pasted
                            }) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste", tint = ElectricCyan)
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = {
                            if (urlInput.isNotBlank()) startStream(PlayerMediaRequest(url = urlInput))
                        })
                    )
                    GlassGradientButton(
                        text = strings.t("پخش", "Play"),
                        icon = Icons.Rounded.PlayArrow,
                        enabled = urlInput.isNotBlank(),
                        height = 54.dp,
                        gradientColors = listOf(ElectricCyan, CyberViolet),
                        contentColor = Color(0xFF031520),
                        onClick = {
                            startStream(PlayerMediaRequest(url = urlInput))
                        }
                    )
                }
            }
        }

        // Video Player Viewport
        item(key = "video_viewport") {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color.Black,
                border = BorderStroke(
                    1.2.dp,
                    Brush.linearGradient(
                        listOf(ElectricCyan.copy(alpha = 0.65f), CyberViolet.copy(alpha = 0.55f), PlasmaPink.copy(alpha = 0.45f))
                    )
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(24.dp))
            ) {
                videoSurface(Modifier.fillMaxSize())
            }
        }

        // Cache Telemetry + Mid-Stream "Download Remaining" Action
        item(key = "cache_actions") {
            val maxCacheBytes = settings.playerCacheMaxMb.toLong() * 1024L * 1024L
            val curCached = cachedInfo.cachedBytes
            val curTotal = cachedInfo.totalLengthBytes
            val pctCached = (cachedInfo.cachedFraction * 100).toInt()
            GlassCard(accentColor = TurboEmerald, contentPadding = PaddingValues(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlassIconBadge(icon = Icons.Rounded.Cached, accentColor = TurboEmerald, size = 38.dp, iconSize = 19.dp)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = strings.t("وضعیت کش هوشمند پلیر", "Smart Stream Cache"),
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface
                            )
                            val videoCacheLabel = if (activeRequest != null && !activeRequest!!.isLocalFile) {
                                if (curTotal > 0L) {
                                    "${FileExportHelper.formatBytes(curCached)} / ${FileExportHelper.formatBytes(curTotal)} ($pctCached%)"
                                } else {
                                    "${FileExportHelper.formatBytes(curCached)} ${strings.t("کش شده", "cached")}"
                                }
                            } else {
                                strings.t("کل کش: ", "Total: ") +
                                    "${FileExportHelper.formatBytes(cacheUsedBytes)} / ${FileExportHelper.formatBytes(maxCacheBytes)}"
                            }
                            Text(
                                text = videoCacheLabel,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = TurboEmerald,
                                style = TextStyle(textDirection = TextDirection.Ltr)
                            )
                        }
                    }

                    if (activeRequest != null && !activeRequest!!.isLocalFile && curCached > 0L) {
                        IconButton(onClick = {
                            activeRequest?.let { mediaCacheManager.removeUrlCache(it.url) }
                            cachedInfo = CachedRangeInfo(-1L, 0L, emptyList())
                        }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear this cache", tint = SignalCrimson)
                        }
                    }
                }

                // Visual legend for Smart Seek Bar
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CacheLegendDot(TurboEmerald, strings.t("کش شده (بدون مصرف دوباره)", "Cached on disk"))
                    CacheLegendDot(ElectricCyan, strings.t("پخش شده", "Played"))
                }

                if (activeRequest != null && !activeRequest!!.isLocalFile) {
                    Spacer(Modifier.height(12.dp))
                    val saveLabel = if (curCached > 0L) {
                        strings.t(
                            "دانلود کامل (${FileExportHelper.formatBytes(curCached)} از کش استفاده می‌شود)",
                            "Download Full (Reuse ${FileExportHelper.formatBytes(curCached)} cached)"
                        )
                    } else {
                        strings.t("دانلود کامل این ویدیو در صف", "Download Full Video")
                    }
                    GlassGradientButton(
                        text = saveLabel,
                        icon = Icons.Rounded.Download,
                        gradientColors = listOf(TurboEmerald, ElectricCyan, CyberViolet),
                        contentColor = Color(0xFF021F18),
                        modifier = Modifier.fillMaxWidth().testTag("player_download_from_cache_button"),
                        onClick = {
                            val req = activeRequest!!
                            onSaveStreamToDownloads(
                                req.url,
                                req.title,
                                req.mimeType,
                                curTotal,
                                req.referer,
                                req.cookies,
                                req.userAgent
                            )
                        }
                    )
                }
            }
        }

        // Collapsible Cache Limit & TTL Configuration
        item(key = "cache_settings") {
            GlassCard(accentColor = CyberViolet, contentPadding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showCacheSettings = !showCacheSettings },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Speed, contentDescription = null, tint = CyberViolet, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings.t(
                                "تنظیمات کش (${settings.playerCacheMaxMb} MB • ${if (settings.playerCacheTtlDays == 0) "دائمی" else "${settings.playerCacheTtlDays} روز"})",
                                "Cache Settings (${settings.playerCacheMaxMb} MB • ${if (settings.playerCacheTtlDays == 0) "Manual" else "${settings.playerCacheTtlDays}d TTL"})"
                            ),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Icon(
                        imageVector = if (showCacheSettings) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null
                    )
                }

                AnimatedVisibility(visible = showCacheSettings) {
                    Column(modifier = Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = strings.t("حداکثر حجم کش پخش آنلاین:", "Max Streaming Cache Size:"),
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(256 to "256 MB", 512 to "512 MB", 1024 to "1 GB", 2048 to "2 GB", 4096 to "4 GB", 8192 to "8 GB").forEach { (mb, label) ->
                                FilterChip(
                                    selected = settings.playerCacheMaxMb == mb,
                                    onClick = { onUpdateCacheSettings(mb, settings.playerCacheTtlDays) },
                                    label = { Text(label, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ElectricCyan.copy(alpha = 0.22f),
                                        selectedLabelColor = ElectricCyan
                                    )
                                )
                            }
                        }

                        Text(
                            text = strings.t("مدت نگهداری کش قبل از پاکسازی خودکار:", "Auto-Delete Cache After:"),
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                1 to strings.t("۱ روز", "1 day"),
                                3 to strings.t("۳ روز", "3 days"),
                                7 to strings.t("۷ روز", "7 days"),
                                14 to strings.t("۱۴ روز", "14 days"),
                                30 to strings.t("۳۰ روز", "30 days"),
                                0 to strings.t("هرگز (دستی)", "Manual")
                            ).forEach { (days, label) ->
                                FilterChip(
                                    selected = settings.playerCacheTtlDays == days,
                                    onClick = { onUpdateCacheSettings(settings.playerCacheMaxMb, days) },
                                    label = { Text(label, fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = CyberViolet.copy(alpha = 0.26f),
                                        selectedLabelColor = CyberViolet
                                    )
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                onClearAllCache()
                                cachedInfo = CachedRangeInfo(-1L, 0L, emptyList())
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, SignalCrimson.copy(alpha = 0.55f))
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = SignalCrimson, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                strings.t(
                                    "پاکسازی کل کش (${FileExportHelper.formatBytes(cacheUsedBytes)})",
                                    "Clear All Cache (${FileExportHelper.formatBytes(cacheUsedBytes)})"
                                ),
                                color = SignalCrimson
                            )
                        }
                    }
                }
            }
        }

        // Quick pick from Sniffed Streams or Recent Media Downloads
        val mediaDownloads = recentDownloads.filter {
            it.categoryEnum == DownloadCategory.VIDEO || it.categoryEnum == DownloadCategory.AUDIO
        }.take(6)

        if (sniffedItems.isNotEmpty() || mediaDownloads.isNotEmpty()) {
            item(key = "quick_media_library") {
                GlassCard(accentColor = PlasmaPink, contentPadding = PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlassIconBadge(icon = Icons.Rounded.VideoLibrary, accentColor = PlasmaPink, size = 34.dp, iconSize = 17.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings.t("پخش سریع از شکارچی و دانلودها", "Quick Stream Library"),
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    sniffedItems.take(4).forEach { item ->
                        QuickMediaRow(
                            title = item.fileName,
                            subtitle = if (item.isHls) "HLS • Sniffed" else "Stream • Sniffed",
                            accent = PlasmaPink,
                            onClick = {
                                startStream(
                                    PlayerMediaRequest(
                                        url = item.url,
                                        title = item.fileName,
                                        mimeType = item.mimeType,
                                        referer = item.pageUrl,
                                        cookies = item.cookies,
                                        userAgent = item.userAgent,
                                        isLocalFile = false
                                    )
                                )
                            }
                        )
                    }
                    mediaDownloads.forEach { task ->
                        val localExists = File(task.localPath).let { it.exists() && it.length() > 0L }
                        val playUrl = if (localExists && task.statusEnum == com.example.data.model.DownloadStatus.COMPLETED) {
                            task.localPath
                        } else {
                            task.url
                        }
                        QuickMediaRow(
                            title = task.fileName,
                            subtitle = if (localExists && task.statusEnum == com.example.data.model.DownloadStatus.COMPLETED) {
                                strings.t("فایل محلی • آماده پخش", "Local File")
                            } else {
                                strings.t("استریم آنلاین", "Online Stream")
                            },
                            accent = ElectricCyan,
                            onClick = {
                                startStream(
                                    PlayerMediaRequest(
                                        url = playUrl,
                                        title = task.fileName,
                                        mimeType = task.mimeType,
                                        referer = task.referer,
                                        cookies = task.cookies,
                                        userAgent = task.userAgent,
                                        isLocalFile = localExists && task.statusEnum == com.example.data.model.DownloadStatus.COMPLETED
                                    )
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartCachedSeekBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    cachedInfo: CachedRangeInfo,
    onSeekTo: (Long) -> Unit
) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val safeDuration = durationMs.coerceAtLeast(1L).toFloat()
    val progressFrac = dragFraction ?: (positionMs / safeDuration).coerceIn(0f, 1f)
    val bufferedFrac = (bufferedMs / safeDuration).coerceIn(0f, 1f)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .pointerInput(durationMs) {
                if (durationMs <= 0L) return@pointerInput
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width).coerceIn(0f, 1f)
                    onSeekTo((frac * durationMs).toLong())
                }
            }
            .pointerInput(durationMs) {
                if (durationMs <= 0L) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragFraction = (offset.x / size.width).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        dragFraction?.let { onSeekTo((it * durationMs).toLong()) }
                        dragFraction = null
                    },
                    onDragCancel = { dragFraction = null }
                )
            }
    ) {
        val trackH = 6.dp.toPx()
        val cy = size.height / 2f
        val topY = cy - trackH / 2f
        val radius = CornerRadius(trackH / 2f, trackH / 2f)

        // Base glass track
        drawRoundRect(
            color = Color.White.copy(alpha = 0.18f),
            topLeft = Offset(0f, topY),
            size = Size(size.width, trackH),
            cornerRadius = radius
        )

        // Exact cached byte ranges on disk (emerald segments!)
        if (cachedInfo.totalLengthBytes > 0L && cachedInfo.ranges.isNotEmpty()) {
            val totalB = cachedInfo.totalLengthBytes.toFloat()
            cachedInfo.ranges.forEach { range ->
                val startX = (range.first / totalB).coerceIn(0f, 1f) * size.width
                val endX = ((range.last + 1L) / totalB).coerceIn(0f, 1f) * size.width
                val segW = (endX - startX).coerceAtLeast(3f)
                drawRoundRect(
                    color = TurboEmerald.copy(alpha = 0.85f),
                    topLeft = Offset(startX, topY),
                    size = Size(segW, trackH),
                    cornerRadius = radius
                )
            }
        }

        // Buffered ahead segment
        if (bufferedFrac > 0f) {
            drawRoundRect(
                color = ElectricCyan.copy(alpha = 0.42f),
                topLeft = Offset(0f, topY),
                size = Size(size.width * bufferedFrac, trackH),
                cornerRadius = radius
            )
        }

        // Played progress gradient bar
        val playedW = (size.width * progressFrac).coerceAtLeast(0f)
        if (playedW > 0f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(listOf(ElectricCyan, CyberViolet, PlasmaPink)),
                topLeft = Offset(0f, topY),
                size = Size(playedW, trackH),
                cornerRadius = radius
            )
        }

        // Glowing seek thumb
        val thumbX = playedW.coerceIn(6.dp.toPx(), size.width - 6.dp.toPx())
        drawCircle(
            color = ElectricCyan.copy(alpha = 0.35f),
            radius = 11.dp.toPx(),
            center = Offset(thumbX, cy)
        )
        drawCircle(
            color = Color.White,
            radius = 6.dp.toPx(),
            center = Offset(thumbX, cy)
        )
    }
}

@Composable
private fun CacheLegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun QuickMediaRow(
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = GlassFillSoft,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = accent)
            }
        }
    }
}

private fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}
