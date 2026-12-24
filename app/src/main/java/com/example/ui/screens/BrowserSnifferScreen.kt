package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.AppSettings
import com.example.engine.FileExportHelper
import com.example.engine.UniversalMediaExtractor
import com.example.ui.i18n.Strings
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.TurboEmerald
import com.example.viewmodel.SniffedMediaItem

private val SNIFF_EXTENSIONS = setOf(
    "mp4", "mkv", "webm", "m3u8", "mpd", "mov", "avi", "flv",
    "mp3", "m4a", "aac", "ogg", "flac", "wav",
    "zip", "rar", "7z", "tar", "gz", "pdf", "apk", "iso"
)

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserSnifferScreen(
    settings: AppSettings,
    sniffedItems: List<SniffedMediaItem>,
    strings: Strings,
    onSniffedMedia: (SniffedMediaItem) -> Unit,
    onClearSniffed: () -> Unit,
    onDownloadSniffed: (SniffedMediaItem) -> Unit,
    onStreamSniffed: (SniffedMediaItem) -> Unit,
    onAnalyzeCurrentPage: (url: String, cookies: String, ua: String) -> Unit,
    externalUrlToLoad: String? = null,
    onExternalUrlConsumed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val initialAddr = externalUrlToLoad?.takeIf { it.isNotBlank() } ?: "https://duckduckgo.com"
    var addressText by remember { mutableStateOf(initialAddr) }
    var currentUrl by remember { mutableStateOf(initialAddr) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var desktopMode by remember { mutableStateOf(false) }
    var showSniffedSheet by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val activeUa = if (desktopMode) AppSettings.DESKTOP_CHROME_UA else settings.defaultUserAgent

    fun navigateTo(raw: String) {
        val trimmed = raw.trim()
        val target = when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.contains('.') && !trimmed.contains(' ') -> "https://$trimmed"
            else -> "https://duckduckgo.com/?q=${java.net.URLEncoder.encode(trimmed, "UTF-8")}"
        }
        addressText = target
        currentUrl = target
        webViewRef?.loadUrl(target)
    }

    LaunchedEffect(externalUrlToLoad, webViewRef) {
        if (!externalUrlToLoad.isNullOrBlank()) {
            navigateTo(externalUrlToLoad)
            onExternalUrlConsumed()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Browser Top Control Bar
        Surface(
            color = cs.surface,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = { webViewRef?.goBack() },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = strings.t("عقب", "Back"))
                    }
                    IconButton(
                        onClick = { webViewRef?.goForward() },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = strings.t("جلو", "Forward"))
                    }
                    OutlinedTextField(
                        value = addressText,
                        onValueChange = { addressText = it },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("browser_url_input"),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        placeholder = { Text(strings.t("آدرس سایت یا جستجو...", "URL or search...")) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { navigateTo(addressText) })
                    )
                    IconButton(
                        onClick = { webViewRef?.reload() },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = strings.t("بارگذاری مجدد", "Reload"))
                    }
                    IconButton(
                        onClick = {
                            desktopMode = !desktopMode
                            webViewRef?.settings?.userAgentString =
                                if (desktopMode) AppSettings.DESKTOP_CHROME_UA else settings.defaultUserAgent
                            webViewRef?.reload()
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = if (desktopMode) Icons.Rounded.DesktopWindows else Icons.Rounded.PhoneAndroid,
                            contentDescription = strings.t("حالت دسکتاپ/موبایل", "Desktop/Mobile Mode"),
                            tint = if (desktopMode) ElectricCyan else cs.onSurfaceVariant
                        )
                    }
                }

                if (loadProgress in 1..99) {
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { loadProgress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                        color = ElectricCyan
                    )
                }
            }
        }

        // WebView + Floating Sniffer Pill
        Box(modifier = Modifier.weight(1f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        this.settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            userAgentString = activeUa
                        }
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url
                                    addressText = url
                                }
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString() ?: return null
                                if (UniversalMediaExtractor.isGarbageOrNonMediaUrl(reqUrl)) return null
                                val cleanPath = reqUrl.substringBefore('?').substringBefore('#')
                                val ext = cleanPath.substringAfterLast('.', "").lowercase()
                                val isMediaLike = ext in SNIFF_EXTENSIONS ||
                                    reqUrl.contains(".m3u8", ignoreCase = true) ||
                                    reqUrl.contains(".mpd", ignoreCase = true) ||
                                    reqUrl.contains("mime=video", ignoreCase = true) ||
                                    reqUrl.contains("mime=audio", ignoreCase = true)
                                if (isMediaLike) {
                                    val isHls = ext == "m3u8" || reqUrl.contains(".m3u8", ignoreCase = true)
                                    val fileName = UniversalMediaExtractor.extractFileName(reqUrl, null, null)
                                    val mime = if (isHls) "video/mp2t" else FileExportHelper.guessMimeType(fileName)
                                    val cookies = runCatching {
                                        CookieManager.getInstance().getCookie(currentUrl).orEmpty()
                                    }.getOrDefault("")
                                    onSniffedMedia(
                                        SniffedMediaItem(
                                            url = reqUrl,
                                            fileName = fileName,
                                            mimeType = mime,
                                            pageUrl = currentUrl,
                                            cookies = cookies,
                                            userAgent = activeUa,
                                            isHls = isHls
                                        )
                                    )
                                }
                                return super.shouldInterceptRequest(view, request)
                            }
                        }

                        setDownloadListener { dlUrl, ua, contentDisposition, mimeType, _ ->
                            val fileName = UniversalMediaExtractor.extractFileName(dlUrl, contentDisposition, mimeType)
                            val cookies = runCatching {
                                CookieManager.getInstance().getCookie(dlUrl).orEmpty()
                            }.getOrDefault("")
                            val item = SniffedMediaItem(
                                url = dlUrl,
                                fileName = fileName,
                                mimeType = mimeType.ifBlank { FileExportHelper.guessMimeType(fileName) },
                                pageUrl = currentUrl,
                                cookies = cookies,
                                userAgent = ua.ifBlank { activeUa },
                                isHls = dlUrl.contains(".m3u8", ignoreCase = true)
                            )
                            onDownloadSniffed(item)
                        }

                        loadUrl(currentUrl)
                        webViewRef = this
                    }
                }
            )

            // Floating Action Strip: Extract Page + Sniffed Streams Counter
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        val cookies = runCatching { CookieManager.getInstance().getCookie(currentUrl).orEmpty() }.getOrDefault("")
                        onAnalyzeCurrentPage(currentUrl, cookies, activeUa)
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CyberViolet, contentColor = cs.onPrimary),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("extract_current_page_button")
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.t("استخراج صفحه", "Extract Page"), fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = { showSniffedSheet = true },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (sniffedItems.isNotEmpty()) TurboEmerald else cs.surfaceVariant,
                        contentColor = if (sniffedItems.isNotEmpty()) cs.onSecondary else cs.onSurface
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("sniffed_media_badge_button")
                ) {
                    Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings.t("شکار شده (${sniffedItems.size})", "Sniffed (${sniffedItems.size})"),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    if (showSniffedSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSniffedSheet = false },
            containerColor = cs.surface,
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.t("مدیاها و استریم‌های شکارشده", "Sniffed Media & Streams"),
                        style = MaterialTheme.typography.titleLarge
                    )
                    if (sniffedItems.isNotEmpty()) {
                        TextButton(onClick = onClearSniffed) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.t("پاکسازی", "Clear"))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))

                if (sniffedItems.isEmpty()) {
                    Text(
                        text = strings.t(
                            "هنوز ویدیو، صوت یا لینک M3U8 در این صفحه پخش نشده است. ویدیویی را در صفحه پخش کنید تا خودکار شکار شود.",
                            "No video, audio, or M3U8 streams detected yet. Play a video on the page to automatically sniff its stream."
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.height(340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(sniffedItems, key = { it.url }) { item ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = cs.surfaceVariant,
                                border = BorderStroke(1.dp, cs.outline.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.fileName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${if (item.isHls) "HLS Stream • " else ""}${item.mimeType}",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 11.sp,
                                            color = ElectricCyan
                                        )
                                        Text(
                                            text = item.url,
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 10.sp,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    if (item.isHls) {
                                        IconButton(
                                            onClick = {
                                                showSniffedSheet = false
                                                onAnalyzeCurrentPage(item.url, item.cookies, item.userAgent)
                                            },
                                            modifier = Modifier
                                                .size(44.dp)
                                                .background(CyberViolet.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                                        ) {
                                            Icon(
                                                Icons.Rounded.AutoAwesome,
                                                contentDescription = strings.t("انتخاب کیفیت", "Qualities"),
                                                tint = CyberViolet
                                            )
                                        }
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    IconButton(
                                        onClick = {
                                            onStreamSniffed(item)
                                            showSniffedSheet = false
                                        },
                                        modifier = Modifier
                                            .size(44.dp)
                                            .background(com.example.ui.theme.PlasmaPink.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
                                    ) {
                                        Icon(
                                            androidx.compose.material.icons.Icons.Rounded.PlayArrow,
                                            contentDescription = strings.t("پخش آنلاین", "Stream"),
                                            tint = com.example.ui.theme.PlasmaPink
                                        )
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    IconButton(
                                        onClick = {
                                            onDownloadSniffed(item)
                                            showSniffedSheet = false
                                        },
                                        modifier = Modifier
                                            .size(44.dp)
                                            .background(ElectricCyan.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                                    ) {
                                        Icon(
                                            Icons.Rounded.Download,
                                            contentDescription = strings.downloadNow,
                                            tint = ElectricCyan
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
