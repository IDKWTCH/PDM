package com.example.engine

import com.example.data.model.AppSettings
import com.example.data.model.DownloadCategory
import com.example.data.model.ProxyConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale

data class ExtractedMediaItem(
    val url: String,
    val title: String,
    val fileName: String,
    val qualityLabel: String,
    val formatBadge: String = "FILE",
    val resolutionHeight: Int = 0,
    val bitrateKbps: Int = 0,
    val isAudioOnly: Boolean = false,
    val isVideoOnly: Boolean = false,
    val mimeType: String,
    val contentLength: Long = -1L,
    val supportsRanges: Boolean = false,
    val isHlsStream: Boolean = false,
    val category: DownloadCategory = DownloadCategory.OTHER,
    val thumbnailUrl: String? = null,
    val referer: String = "",
    val cookies: String = "",
    val userAgent: String = ""
)

data class MediaExtractionResult(
    val sourceUrl: String,
    val pageTitle: String? = null,
    val thumbnailUrl: String? = null,
    val items: List<ExtractedMediaItem> = emptyList(),
    val error: String? = null,
    val isSingleMediaQualities: Boolean = false
)

object UniversalMediaExtractor {

    private val DIRECT_FILE_EXTENSIONS = setOf(
        "mp4", "mkv", "webm", "mov", "avi", "flv", "m4v", "3gp",
        "mp3", "m4a", "aac", "flac", "ogg", "opus", "wav",
        "zip", "rar", "7z", "tar", "gz", "iso", "apk", "xapk", "pdf", "exe", "dmg", "deb"
    )

    private val MEDIA_STREAM_EXTENSIONS = setOf(
        "mp4", "mkv", "webm", "m3u8", "mpd", "mov", "avi", "flv", "m4v",
        "mp3", "m4a", "aac", "flac", "ogg", "opus", "wav"
    )

    private val BLOCKED_EXTENSIONS = setOf(
        "js", "mjs", "cjs", "css", "map", "png", "jpg", "jpeg", "gif", "webp",
        "svg", "ico", "bmp", "avif", "woff", "woff2", "ttf", "otf", "eot",
        "vtt", "srt", "ass", "ssa", "ttml", "dfxp", "html", "htm", "xhtml",
        "php", "asp", "aspx", "jsp", "swf", "xml", "json", "txt", "ts", "m4s", "cmfv", "cmfa"
    )

    private val GARBAGE_URL_SUBSTRINGS = listOf(
        "doubleclick.net", "googlesyndication", "google-analytics", "googletagmanager",
        "googleadservices", "adservice", "adsystem", "adserver", "imasdk.googleapis",
        "facebook.com/tr", "connect.facebook.net", "analytics", "telemetry",
        "pixel.", "/pixel", "beacon", "tracking", "preroll", "vast.xml", "vmap",
        "storyboard", "sprite", "thumbs/", "thumb_", "_thumb", "thumbnail",
        "poster", "avatar", "favicon", "blank.mp4", "empty.mp4", "placeholder",
        "1x1", "/embed/", "player.html", "/ads/", "ad_break", "static/preview"
    )

    private val DIRECT_MEDIA_REGEX = Regex(
        """(https?://[^\s"'<>\\`]+\.(?:mp4|mkv|webm|m3u8|mpd|mp3|m4a|aac|flac|ogg|wav|mov)(?:\?[^\s"'<>\\`]*)?)""",
        RegexOption.IGNORE_CASE
    )
    private val SOURCE_TAG_REGEX = Regex(
        """<(?:source|video|audio)\b([^>]+)>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val ATTR_REGEX = Regex(
        """([a-zA-Z0-9_-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')"""
    )
    private val OG_VIDEO_REGEX = Regex(
        """<meta[^>]+(?:property|name)\s*=\s*["'](?:og:video(?::secure_url|:url)?|twitter:player:stream|og:audio)["'][^>]+content\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val OG_TITLE_REGEX = Regex(
        """<meta[^>]+(?:property|name)\s*=\s*["'](?:og:title|twitter:title)["'][^>]+content\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val OG_IMAGE_REGEX = Regex(
        """<meta[^>]+(?:property|name)\s*=\s*["'](?:og:image|twitter:image)["'][^>]+content\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val TITLE_REGEX = Regex(
        """<title[^>]*>(.*?)</title>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val JSON_LD_REGEX = Regex(
        """<script[^>]+type\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val PLAYER_SOURCE_OBJ_REGEX = Regex(
        """\{[^{}]{10,600}"(?:file|src|url|contentUrl|streamUrl|videoUrl|hlsUrl)"\s*:\s*"(https?:[^"\\]*(?:\\.[^"\\]*)*)"[^{}]{0,600}\}""",
        RegexOption.IGNORE_CASE
    )
    private val STRICT_MEDIA_JSON_KEY_REGEX = Regex(
        """"(?:hlsUrl|hls_url|m3u8Url|m3u8_url|m3u8|playAddr|play_url|videoUrl|video_url|mp4Url|mp4_url|streamUrl|stream_url|downloadUrl|download_url|audioUrl|audio_url|contentUrl)"\s*:\s*"(https?:[^"\\]*(?:\\.[^"\\]*)*)"""",
        RegexOption.IGNORE_CASE
    )
    private val RANGE_PATTERN_REGEX = Regex("""\[(\d+)-(\d+)]""")
    private val HEIGHT_FROM_TEXT_REGEX = Regex("""(?:^|[^0-9])(2160|1440|1080|720|540|480|360|240|144)p?(?:[^0-9]|$)""", RegexOption.IGNORE_CASE)
    private val DIMENSION_REGEX = Regex("""(\d{3,4})\s*[xX×]\s*(\d{3,4})""")
    private val BITRATE_REGEX = Regex("""(?:^|[^0-9])(320|256|192|160|128|96|64)\s*k(?:bps)?(?:[^a-zA-Z0-9]|$)""", RegexOption.IGNORE_CASE)

    private data class CandidateMedia(
        val url: String,
        val explicitQuality: String = "",
        val explicitHeight: Int = 0,
        val explicitBitrateKbps: Int = 0,
        val priority: Int = 50,
        val mimeHint: String = "",
        val isAudioHint: Boolean = false
    )

    private data class ProbeInfo(
        val ok: Boolean,
        val finalUrl: String,
        val contentType: String,
        val contentLength: Long,
        val supportsRanges: Boolean,
        val disposition: String?,
        val isHls: Boolean,
        val isHtml: Boolean
    )

    /**
     * Expands ADM/IDM batch patterns like https://example.com/ep_[01-12].mp4 or newline-separated URLs.
     */
    fun expandBatchUrls(rawInput: String): List<String> {
        val result = LinkedHashSet<String>()
        rawInput.lines().map { it.trim() }
            .filter { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .forEach { line ->
                val match = RANGE_PATTERN_REGEX.find(line)
                if (match != null) {
                    val startStr = match.groupValues[1]
                    val endStr = match.groupValues[2]
                    val start = startStr.toIntOrNull()
                    val end = endStr.toIntOrNull()
                    if (start != null && end != null && end >= start && (end - start) <= 200) {
                        val padLen = if (startStr.startsWith("0")) startStr.length else 0
                        for (i in start..end) {
                            val num = if (padLen > 0) i.toString().padStart(padLen, '0') else i.toString()
                            result.add(line.replaceRange(match.range, num))
                        }
                    } else {
                        result.add(line)
                    }
                } else {
                    result.add(line)
                }
            }
        return result.toList()
    }

    suspend fun analyzeUrl(
        rawUrl: String,
        proxyConfig: ProxyConfig,
        userAgent: String = AppSettings.DEFAULT_MOBILE_UA,
        referer: String = "",
        cookies: String = "",
        ytDlpBridgeUrl: String = ""
    ): MediaExtractionResult = withContext(Dispatchers.IO) {
        val normalizedUrl = normalizeUrl(rawUrl)
        val parsed = normalizedUrl.toHttpUrlOrNull()
            ?: return@withContext MediaExtractionResult(
                sourceUrl = rawUrl,
                error = "فرمت لینک نامعتبر است (Invalid URL format)"
            )

        val cookieJar = InMemoryCookieJar()
        val client = ProxyOkHttpFactory.createClient(
            proxyConfig = proxyConfig,
            connectTimeoutSec = 15L,
            readTimeoutSec = 25L,
            cookieJar = cookieJar
        )
        val effectiveUa = userAgent.ifBlank { AppSettings.DEFAULT_MOBILE_UA }

        // 1. Optional external/local yt-dlp JSON API bridge
        if (ytDlpBridgeUrl.isNotBlank()) {
            tryQueryYtDlpBridge(ytDlpBridgeUrl, normalizedUrl, client, effectiveUa)?.let { bridged ->
                if (bridged.items.isNotEmpty()) return@withContext bridged
            }
        }

        val host = parsed.host.lowercase(Locale.US)

        // 2. Native YouTube extractor
        if (host.contains("youtube.com") || host == "youtu.be") {
            extractYouTubeVideoId(parsed)?.let { videoId ->
                extractYouTube(videoId, normalizedUrl, client, effectiveUa)?.let { ytRes ->
                    if (ytRes.items.isNotEmpty()) return@withContext ytRes
                }
            }
        }

        // 3. Native Aparat extractor (supports /v/UID, /videohash/UID, /embed/videohash/UID)
        if (host.contains("aparat.com")) {
            val uid = Regex("""(?:/v/|/videohash/)([A-Za-z0-9_-]+)""").find(parsed.encodedPath)?.groupValues?.get(1)
            if (!uid.isNullOrBlank()) {
                extractAparatVideo(uid, normalizedUrl, client, effectiveUa)?.let { aparatRes ->
                    if (aparatRes.items.isNotEmpty()) return@withContext aparatRes
                }
            }
        }

        // 4. Native Vimeo extractor
        if (host.contains("vimeo.com")) {
            val vimeoId = Regex("""/(?:video/)?(\d{5,12})""").find(parsed.encodedPath)?.groupValues?.get(1)
            if (!vimeoId.isNullOrBlank()) {
                extractVimeoVideo(vimeoId, normalizedUrl, client, effectiveUa)?.let { vimeoRes ->
                    if (vimeoRes.items.isNotEmpty()) return@withContext vimeoRes
                }
            }
        }

        // 5. Native Dailymotion extractor
        if (host.contains("dailymotion.com") || host == "dai.ly") {
            val dmId = Regex("""(?:/video/|/)([a-zA-Z0-9]{5,12})(?:_|$)""").find(parsed.encodedPath)?.groupValues?.get(1)
            if (!dmId.isNullOrBlank()) {
                extractDailymotionVideo(dmId, normalizedUrl, client, effectiveUa)?.let { dmRes ->
                    if (dmRes.items.isNotEmpty()) return@withContext dmRes
                }
            }
        }

        // 6. Native Reddit video extractor
        if (host.contains("reddit.com") && parsed.encodedPath.contains("/comments/")) {
            extractRedditVideo(normalizedUrl, client, effectiveUa)?.let { redditRes ->
                if (redditRes.items.isNotEmpty()) return@withContext redditRes
            }
        }

        // 7. Generic URL inspection: direct file, HLS, DASH, or smart HTML extraction
        val pathExt = parsed.encodedPath.substringAfterLast('/', "").substringAfterLast('.', "").lowercase(Locale.US)
        val looksLikeDirectBinary = pathExt in DIRECT_FILE_EXTENSIONS && pathExt != "m3u8" && pathExt != "mpd"

        try {
            if (looksLikeDirectBinary) {
                val probe = probeMediaUrl(normalizedUrl, client, effectiveUa, referer, cookies)
                if (probe.ok && !probe.isHtml && !probe.isHls) {
                    val fileName = extractFileName(probe.finalUrl, probe.disposition, probe.contentType)
                    val mime = probe.contentType.ifBlank { FileExportHelper.guessMimeType(fileName) }
                    val category = DownloadCategory.fromFileNameAndMime(fileName, mime)
                    val extBadge = fileName.substringAfterLast('.', "FILE").uppercase(Locale.US).take(5)
                    val item = ExtractedMediaItem(
                        url = probe.finalUrl,
                        title = fileName,
                        fileName = fileName,
                        qualityLabel = if (probe.supportsRanges) "لینک مستقیم • چندتردی" else "لینک مستقیم",
                        formatBadge = extBadge,
                        mimeType = mime,
                        contentLength = probe.contentLength,
                        supportsRanges = probe.supportsRanges,
                        isHlsStream = false,
                        category = category,
                        referer = referer,
                        cookies = cookies,
                        userAgent = effectiveUa
                    )
                    return@withContext MediaExtractionResult(
                        sourceUrl = probe.finalUrl,
                        pageTitle = fileName,
                        items = listOf(item),
                        isSingleMediaQualities = false
                    )
                }
            }

            // Standard browser-like GET (NEVER sends Range: bytes=0-0 to webpages!)
            val reqBuilder = buildBrowserRequest(parsed.toString(), effectiveUa, referer, cookies)
            client.newCall(reqBuilder.get().build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext MediaExtractionResult(
                        sourceUrl = normalizedUrl,
                        error = "خطای سرور: HTTP ${response.code} ${response.message}"
                    )
                }

                val finalUrl = response.request.url.toString()
                val contentType = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase(Locale.US) ?: ""
                val disposition = response.header("Content-Disposition")
                val acceptRanges = response.header("Accept-Ranges")?.lowercase(Locale.US)
                val supportsRanges = acceptRanges?.contains("bytes") == true
                val contentLength = response.header("Content-Length")?.trim()?.toLongOrNull() ?: -1L
                val mergedCookies = mergeCookies(cookies, cookieJar.exportHeaderFor(response.request.url))

                val isM3u8 = finalUrl.contains(".m3u8", ignoreCase = true) ||
                    contentType.contains("mpegurl") || contentType.contains("vnd.apple")
                val isMpd = finalUrl.contains(".mpd", ignoreCase = true) || contentType.contains("dash+xml")
                val isHtml = contentType.contains("text/html") || contentType.contains("application/xhtml")

                when {
                    isM3u8 -> {
                        val bodyText = readLimitedUtf8(response.body?.byteStream(), 512 * 1024)
                        parseHlsPlaylistText(
                            playlistUrl = finalUrl,
                            bodyText = bodyText,
                            pageTitle = null,
                            thumb = null,
                            referer = referer.ifBlank { finalUrl },
                            cookies = mergedCookies,
                            userAgent = effectiveUa
                        )
                    }
                    isMpd -> {
                        val bodyText = readLimitedUtf8(response.body?.byteStream(), 512 * 1024)
                        parseDashManifestText(
                            mpdUrl = finalUrl,
                            xml = bodyText,
                            referer = referer.ifBlank { finalUrl },
                            cookies = mergedCookies,
                            userAgent = effectiveUa
                        )
                    }
                    isHtml -> {
                        val html = readLimitedUtf8(response.body?.byteStream(), 1536 * 1024)
                        parseHtmlPageContent(
                            pageUrl = finalUrl,
                            html = html,
                            client = client,
                            userAgent = effectiveUa,
                            cookies = mergedCookies
                        )
                    }
                    else -> {
                        // Direct downloadable file (MP4, ZIP, APK, PDF, MP3, etc.)
                        val fileName = extractFileName(finalUrl, disposition, contentType)
                        val mime = contentType.ifBlank { FileExportHelper.guessMimeType(fileName) }
                        val category = DownloadCategory.fromFileNameAndMime(fileName, mime)
                        val extBadge = fileName.substringAfterLast('.', "FILE").uppercase(Locale.US).take(5)
                        val inferredHeight = inferHeightFromText(fileName)
                        val item = ExtractedMediaItem(
                            url = finalUrl,
                            title = fileName,
                            fileName = fileName,
                            qualityLabel = buildString {
                                if (inferredHeight > 0) append("${inferredHeight}p • ")
                                append(if (supportsRanges) "لینک مستقیم • چندتردی" else "لینک مستقیم")
                            },
                            formatBadge = if (inferredHeight > 0) "${inferredHeight}p" else extBadge,
                            resolutionHeight = inferredHeight,
                            mimeType = mime,
                            contentLength = contentLength,
                            supportsRanges = supportsRanges,
                            isHlsStream = false,
                            category = category,
                            referer = referer,
                            cookies = mergedCookies,
                            userAgent = effectiveUa
                        )
                        MediaExtractionResult(
                            sourceUrl = finalUrl,
                            pageTitle = fileName,
                            items = listOf(item),
                            isSingleMediaQualities = false
                        )
                    }
                }
            }
        } catch (e: Exception) {
            MediaExtractionResult(
                sourceUrl = normalizedUrl,
                error = e.localizedMessage ?: e.javaClass.simpleName
            )
        }
    }

    // ==================== YOUTUBE NATIVE EXTRACTOR ====================

    private fun extractYouTubeVideoId(url: HttpUrl): String? {
        val host = url.host.lowercase(Locale.US)
        if (host == "youtu.be") {
            return url.pathSegments.firstOrNull()?.takeIf { it.length == 11 }
        }
        url.queryParameter("v")?.takeIf { it.length == 11 }?.let { return it }
        val segs = url.pathSegments
        if (segs.size >= 2 && segs[0] in setOf("shorts", "embed", "live", "v")) {
            return segs[1].takeIf { it.length == 11 }
        }
        return null
    }

    private suspend fun extractYouTube(
        videoId: String,
        sourceUrl: String,
        client: OkHttpClient,
        fallbackUa: String
    ): MediaExtractionResult? {
        val clients = listOf(
            Triple(
                "IOS",
                "19.45.4",
                "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)"
            ),
            Triple(
                "ANDROID_VR",
                "1.60.19",
                "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
            )
        )

        for ((clientName, clientVersion, clientUa) in clients) {
            try {
                val payload = JSONObject().apply {
                    put("videoId", videoId)
                    put("contentCheckOk", true)
                    put("racyCheckOk", true)
                    put("context", JSONObject().apply {
                        put("client", JSONObject().apply {
                            put("clientName", clientName)
                            put("clientVersion", clientVersion)
                            put("hl", "en")
                            put("gl", "US")
                            if (clientName == "IOS") {
                                put("deviceModel", "iPhone16,2")
                                put("osName", "iOS")
                                put("osVersion", "18.1.0.22B83")
                            }
                        })
                    })
                }
                val req = Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                    .header("User-Agent", clientUa)
                    .header("Content-Type", "application/json")
                    .header("Origin", "https://www.youtube.com")
                    .header("Referer", "https://www.youtube.com/")
                    .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                val root = client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string() ?: return@use null
                    JSONObject(body)
                } ?: continue

                val parsed = parseYouTubePlayerJson(root, videoId, sourceUrl, client, clientUa)
                if (parsed != null && parsed.items.isNotEmpty()) {
                    return parsed
                }
            } catch (_: Exception) {
                // Try next InnerTube client
            }
        }
        return null
    }

    private fun parseYouTubePlayerJson(
        root: JSONObject,
        videoId: String,
        sourceUrl: String,
        client: OkHttpClient,
        clientUa: String
    ): MediaExtractionResult? {
        val status = root.optJSONObject("playabilityStatus")?.optString("status") ?: ""
        if (status != "OK") return null

        val details = root.optJSONObject("videoDetails")
        val title = details?.optString("title")?.ifBlank { "youtube_$videoId" } ?: "youtube_$videoId"
        val thumb = details?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?.let { arr -> if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null }
            ?.ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }

        val streamingData = root.optJSONObject("streamingData") ?: return null
        val items = mutableListOf<ExtractedMediaItem>()

        // 1. Direct muxed progressive MP4s (Video + Audio together!)
        val formats = streamingData.optJSONArray("formats")
        if (formats != null) {
            for (i in 0 until formats.length()) {
                val f = formats.optJSONObject(i) ?: continue
                val url = f.optString("url").takeIf { it.startsWith("http") } ?: continue
                val mimeRaw = f.optString("mimeType", "video/mp4")
                val mime = mimeRaw.substringBefore(';').trim()
                val ext = if (mime.contains("webm")) "webm" else "mp4"
                val height = f.optInt("height", 0)
                val qLabel = f.optString("qualityLabel").ifBlank { if (height > 0) "${height}p" else "MP4" }
                val size = f.optString("contentLength").toLongOrNull() ?: -1L
                val kbps = (f.optLong("bitrate", 0L) / 1000L).toInt()
                val fileName = FileExportHelper.sanitizeFileName("${title}_${qLabel}.$ext", ext)
                items.add(
                    ExtractedMediaItem(
                        url = url,
                        title = "$title ($qLabel)",
                        fileName = fileName,
                        qualityLabel = "${ext.uppercase(Locale.US)} • صدا و تصویر کامل",
                        formatBadge = qLabel,
                        resolutionHeight = height,
                        bitrateKbps = kbps,
                        mimeType = mime,
                        contentLength = size,
                        supportsRanges = true,
                        isHlsStream = false,
                        category = DownloadCategory.VIDEO,
                        thumbnailUrl = thumb,
                        referer = "https://www.youtube.com/",
                        userAgent = clientUa
                    )
                )
            }
        }

        // 2. HLS Master Playlist (gives 1080p, 720p, 480p, 360p, 240p!)
        val hlsUrl = streamingData.optString("hlsManifestUrl").takeIf { it.startsWith("http") }
        if (hlsUrl != null) {
            val hlsText = fetchSmallText(client, hlsUrl, clientUa, "https://www.youtube.com/", "", 512 * 1024)
            if (!hlsText.isNullOrBlank()) {
                val hlsRes = parseHlsPlaylistText(
                    playlistUrl = hlsUrl,
                    bodyText = hlsText,
                    pageTitle = title,
                    thumb = thumb,
                    referer = "https://www.youtube.com/",
                    cookies = "",
                    userAgent = clientUa
                )
                val existingHeights = items.map { it.resolutionHeight }.toSet()
                hlsRes.items.forEach { hlsItem ->
                    if (hlsItem.resolutionHeight == 0 || hlsItem.resolutionHeight !in existingHeights) {
                        items.add(hlsItem)
                    }
                }
            }
        }

        // 3. Best Audio-Only track (M4A)
        val adaptive = streamingData.optJSONArray("adaptiveFormats")
        if (adaptive != null) {
            var bestAudio: ExtractedMediaItem? = null
            for (i in 0 until adaptive.length()) {
                val f = adaptive.optJSONObject(i) ?: continue
                val url = f.optString("url").takeIf { it.startsWith("http") } ?: continue
                val mimeRaw = f.optString("mimeType", "")
                if (!mimeRaw.startsWith("audio/mp4")) continue
                val kbps = (f.optLong("bitrate", 0L) / 1000L).toInt()
                val size = f.optString("contentLength").toLongOrNull() ?: -1L
                val candidate = ExtractedMediaItem(
                    url = url,
                    title = "$title (صوت M4A)",
                    fileName = FileExportHelper.sanitizeFileName("${title}_audio.m4a", "m4a"),
                    qualityLabel = if (kbps > 0) "M4A صوتی • $kbps kbps" else "M4A فقط صدا",
                    formatBadge = "M4A",
                    bitrateKbps = kbps,
                    isAudioOnly = true,
                    mimeType = "audio/mp4",
                    contentLength = size,
                    supportsRanges = true,
                    category = DownloadCategory.AUDIO,
                    thumbnailUrl = thumb,
                    referer = "https://www.youtube.com/",
                    userAgent = clientUa
                )
                if (bestAudio == null || candidate.bitrateKbps > bestAudio.bitrateKbps) {
                    bestAudio = candidate
                }
            }
            if (bestAudio != null) items.add(bestAudio)
        }

        val sorted = sortAndDedupeItems(items)
        return MediaExtractionResult(
            sourceUrl = sourceUrl,
            pageTitle = title,
            thumbnailUrl = thumb,
            items = sorted,
            isSingleMediaQualities = true
        )
    }

    // ==================== APARAT NATIVE EXTRACTOR ====================

    private suspend fun extractAparatVideo(
        uid: String,
        sourceUrl: String,
        client: OkHttpClient,
        userAgent: String
    ): MediaExtractionResult? = coroutineScope {
        try {
            val apiUrl = "https://www.aparat.com/api/fa/v1/video/video/show/videohash/$uid"
            val json = fetchSmallText(client, apiUrl, userAgent, "https://www.aparat.com/", "", 512 * 1024)
                ?: return@coroutineScope null
            val root = JSONObject(json)
            val attrs = root.optJSONObject("data")?.optJSONObject("attributes") ?: return@coroutineScope null
            val title = attrs.optString("title").ifBlank { "aparat_$uid" }
            val thumb = attrs.optString("big_poster").ifBlank { attrs.optString("small_poster") }.ifBlank { null }
            val linksArr = attrs.optJSONArray("file_link_all") ?: return@coroutineScope null

            val rawItems = mutableListOf<ExtractedMediaItem>()
            for (i in 0 until linksArr.length()) {
                val obj = linksArr.optJSONObject(i) ?: continue
                val profile = obj.optString("profile", "MP4").trim()
                val urls = obj.optJSONArray("urls")
                val firstUrl = urls?.optString(0)?.takeIf { it.startsWith("http") } ?: continue
                val height = inferHeightFromText(profile)
                val badge = if (height > 0) "${height}p" else profile
                val fileName = FileExportHelper.sanitizeFileName("${title}_$badge.mp4", "mp4")
                rawItems.add(
                    ExtractedMediaItem(
                        url = firstUrl,
                        title = "$title ($badge)",
                        fileName = fileName,
                        qualityLabel = "Aparat • MP4",
                        formatBadge = badge,
                        resolutionHeight = height,
                        mimeType = "video/mp4",
                        supportsRanges = true,
                        category = DownloadCategory.VIDEO,
                        thumbnailUrl = thumb,
                        referer = "https://www.aparat.com/",
                        userAgent = userAgent
                    )
                )
            }

            // Probe actual sizes in parallel so the user sees exact MB per quality!
            val sem = Semaphore(4)
            val enriched = rawItems.map { item ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val probe = probeMediaUrl(item.url, client, userAgent, "https://www.aparat.com/", "")
                        if (probe.ok && !probe.isHtml) {
                            item.copy(
                                contentLength = probe.contentLength,
                                supportsRanges = probe.supportsRanges
                            )
                        } else {
                            item
                        }
                    }
                }
            }.awaitAll()

            MediaExtractionResult(
                sourceUrl = sourceUrl,
                pageTitle = title,
                thumbnailUrl = thumb,
                items = sortAndDedupeItems(enriched),
                isSingleMediaQualities = true
            )
        } catch (_: Exception) {
            null
        }
    }

    // ==================== VIMEO NATIVE EXTRACTOR ====================

    private suspend fun extractVimeoVideo(
        vimeoId: String,
        sourceUrl: String,
        client: OkHttpClient,
        userAgent: String
    ): MediaExtractionResult? = coroutineScope {
        try {
            val cfgUrl = "https://player.vimeo.com/video/$vimeoId/config"
            val json = fetchSmallText(client, cfgUrl, userAgent, "https://vimeo.com/", "", 512 * 1024)
                ?: return@coroutineScope null
            val root = JSONObject(json)
            val videoObj = root.optJSONObject("video")
            val title = videoObj?.optString("title")?.ifBlank { "vimeo_$vimeoId" } ?: "vimeo_$vimeoId"
            val thumb = videoObj?.optJSONObject("thumbs")?.let { t ->
                t.optString("1280").ifBlank { t.optString("640") }.ifBlank { t.optString("base") }
            }?.ifBlank { null }

            val files = root.optJSONObject("request")?.optJSONObject("files") ?: return@coroutineScope null
            val items = mutableListOf<ExtractedMediaItem>()

            val progressive = files.optJSONArray("progressive")
            if (progressive != null) {
                for (i in 0 until progressive.length()) {
                    val f = progressive.optJSONObject(i) ?: continue
                    val url = f.optString("url").takeIf { it.startsWith("http") } ?: continue
                    val height = f.optInt("height", 0)
                    val q = f.optString("quality").ifBlank { if (height > 0) "${height}p" else "MP4" }
                    val fps = f.optInt("fps", 0)
                    val badge = if (height > 0) "${height}p" else q
                    items.add(
                        ExtractedMediaItem(
                            url = url,
                            title = "$title ($badge)",
                            fileName = FileExportHelper.sanitizeFileName("${title}_$badge.mp4", "mp4"),
                            qualityLabel = if (fps > 0) "Vimeo MP4 • ${fps}fps" else "Vimeo • MP4",
                            formatBadge = badge,
                            resolutionHeight = height,
                            mimeType = "video/mp4",
                            supportsRanges = true,
                            category = DownloadCategory.VIDEO,
                            thumbnailUrl = thumb,
                            referer = "https://vimeo.com/",
                            userAgent = userAgent
                        )
                    )
                }
            }

            // Fallback to HLS if progressive list is empty
            if (items.isEmpty()) {
                val hlsCdns = files.optJSONObject("hls")?.optJSONObject("cdns")
                val defaultCdn = files.optJSONObject("hls")?.optString("default_cdn")
                val hlsUrl = (defaultCdn?.let { hlsCdns?.optJSONObject(it)?.optString("url") }
                    ?: hlsCdns?.keys()?.asSequence()?.firstNotNullOfOrNull { hlsCdns.optJSONObject(it)?.optString("url") })
                    ?.takeIf { it.startsWith("http") }
                if (hlsUrl != null) {
                    val hlsText = fetchSmallText(client, hlsUrl, userAgent, "https://vimeo.com/", "", 512 * 1024)
                    if (!hlsText.isNullOrBlank()) {
                        items.addAll(
                            parseHlsPlaylistText(hlsUrl, hlsText, title, thumb, "https://vimeo.com/", "", userAgent).items
                        )
                    }
                }
            }

            if (items.isEmpty()) return@coroutineScope null
            MediaExtractionResult(
                sourceUrl = sourceUrl,
                pageTitle = title,
                thumbnailUrl = thumb,
                items = sortAndDedupeItems(items),
                isSingleMediaQualities = true
            )
        } catch (_: Exception) {
            null
        }
    }

    // ==================== DAILYMOTION NATIVE EXTRACTOR ====================

    private fun extractDailymotionVideo(
        videoId: String,
        sourceUrl: String,
        client: OkHttpClient,
        userAgent: String
    ): MediaExtractionResult? {
        return try {
            val metaUrl = "https://www.dailymotion.com/player/metadata/video/$videoId"
            val json = fetchSmallText(client, metaUrl, userAgent, "https://www.dailymotion.com/", "", 512 * 1024)
                ?: return null
            val root = JSONObject(json)
            val title = root.optString("title").ifBlank { "dailymotion_$videoId" }
            val thumb = root.optJSONObject("posters")?.optString("720")?.ifBlank { null }
            val qualities = root.optJSONObject("qualities") ?: return null
            val autoArr = qualities.optJSONArray("auto") ?: return null
            for (i in 0 until autoArr.length()) {
                val entry = autoArr.optJSONObject(i) ?: continue
                val url = entry.optString("url").takeIf { it.startsWith("http") } ?: continue
                val hlsText = fetchSmallText(client, url, userAgent, "https://www.dailymotion.com/", "", 512 * 1024)
                if (!hlsText.isNullOrBlank()) {
                    val res = parseHlsPlaylistText(url, hlsText, title, thumb, "https://www.dailymotion.com/", "", userAgent)
                    if (res.items.isNotEmpty()) {
                        return res.copy(sourceUrl = sourceUrl, isSingleMediaQualities = true)
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    // ==================== REDDIT NATIVE EXTRACTOR ====================

    private fun extractRedditVideo(
        sourceUrl: String,
        client: OkHttpClient,
        userAgent: String
    ): MediaExtractionResult? {
        return try {
            val clean = sourceUrl.substringBefore('?').trimEnd('/') + ".json?raw_json=1"
            val json = fetchSmallText(client, clean, userAgent, "https://www.reddit.com/", "", 512 * 1024)
                ?: return null
            val arr = JSONArray(json)
            val postData = arr.optJSONObject(0)
                ?.optJSONObject("data")
                ?.optJSONArray("children")
                ?.optJSONObject(0)
                ?.optJSONObject("data") ?: return null
            val title = postData.optString("title").ifBlank { "reddit_video" }
            val thumb = postData.optString("thumbnail").takeIf { it.startsWith("http") }
            val rv = postData.optJSONObject("secure_media")?.optJSONObject("reddit_video")
                ?: postData.optJSONObject("media")?.optJSONObject("reddit_video")
                ?: return null

            val items = mutableListOf<ExtractedMediaItem>()
            val hlsUrl = rv.optString("hls_url").takeIf { it.startsWith("http") }
            if (hlsUrl != null) {
                val hlsText = fetchSmallText(client, hlsUrl, userAgent, "https://www.reddit.com/", "", 512 * 1024)
                if (!hlsText.isNullOrBlank()) {
                    items.addAll(
                        parseHlsPlaylistText(hlsUrl, hlsText, title, thumb, "https://www.reddit.com/", "", userAgent).items
                    )
                }
            }
            val fallback = rv.optString("fallback_url").takeIf { it.startsWith("http") }
            if (fallback != null) {
                val h = rv.optInt("height", 0)
                val badge = if (h > 0) "${h}p" else "MP4"
                items.add(
                    ExtractedMediaItem(
                        url = fallback,
                        title = "$title ($badge MP4)",
                        fileName = FileExportHelper.sanitizeFileName("${title}_$badge.mp4", "mp4"),
                        qualityLabel = "Reddit Direct MP4",
                        formatBadge = badge,
                        resolutionHeight = h,
                        mimeType = "video/mp4",
                        supportsRanges = true,
                        category = DownloadCategory.VIDEO,
                        thumbnailUrl = thumb,
                        referer = "https://www.reddit.com/",
                        userAgent = userAgent
                    )
                )
            }
            if (items.isEmpty()) return null
            MediaExtractionResult(
                sourceUrl = sourceUrl,
                pageTitle = title,
                thumbnailUrl = thumb,
                items = sortAndDedupeItems(items),
                isSingleMediaQualities = true
            )
        } catch (_: Exception) {
            null
        }
    }

    // ==================== YT-DLP BRIDGE EXTRACTOR ====================

    private fun tryQueryYtDlpBridge(
        bridgeBase: String,
        targetUrl: String,
        client: OkHttpClient,
        userAgent: String
    ): MediaExtractionResult? {
        return try {
            val cleanBase = bridgeBase.trim().trimEnd('/')
            val endpoint = if (cleanBase.contains("{url}")) {
                cleanBase.replace("{url}", java.net.URLEncoder.encode(targetUrl, "UTF-8"))
            } else {
                "$cleanBase/extract?url=${java.net.URLEncoder.encode(targetUrl, "UTF-8")}"
            }
            val body = fetchSmallText(client, endpoint, userAgent, "", "", maxBytes = 2 * 1024 * 1024) ?: return null
            val root = JSONObject(body)
            val title = root.optString("title").ifBlank { "media" }
            val thumb = root.optString("thumbnail").ifBlank { null }
            val formats = root.optJSONArray("formats")
            val items = mutableListOf<ExtractedMediaItem>()
            if (formats != null) {
                for (i in 0 until formats.length()) {
                    val f = formats.optJSONObject(i) ?: continue
                    val mediaUrl = f.optString("url").takeIf { it.startsWith("http") } ?: continue
                    val ext = f.optString("ext", "mp4").ifBlank { "mp4" }
                    val vcodec = f.optString("vcodec", "")
                    val acodec = f.optString("acodec", "")
                    val isAudioOnly = vcodec == "none" && acodec != "none"
                    val isVideoOnly = acodec == "none" && vcodec != "none"
                    val height = f.optInt("height", 0)
                    val abr = f.optInt("abr", 0)
                    val tbr = f.optInt("tbr", 0)
                    val size = f.optLong("filesize", f.optLong("filesize_approx", -1L))
                    val isHls = mediaUrl.contains(".m3u8", true) || f.optString("protocol").contains("m3u8", true)
                    val badge = when {
                        isAudioOnly -> if (abr > 0) "${ext.uppercase()} ${abr}k" else ext.uppercase()
                        height > 0 -> "${height}p"
                        else -> ext.uppercase()
                    }
                    val note = buildString {
                        append(ext.uppercase(Locale.US))
                        if (isHls) append(" • HLS")
                        if (isAudioOnly) append(" • فقط صدا")
                        else if (isVideoOnly) append(" • فقط تصویر")
                        if (tbr > 0) append(" • $tbr kbps")
                    }
                    val fname = FileExportHelper.sanitizeFileName("${title}_$badge.$ext", ext)
                    val mime = if (isHls) "video/mp2t" else FileExportHelper.guessMimeType(fname)
                    items.add(
                        ExtractedMediaItem(
                            url = mediaUrl,
                            title = "$title ($badge)",
                            fileName = fname,
                            qualityLabel = note,
                            formatBadge = badge,
                            resolutionHeight = height,
                            bitrateKbps = if (isAudioOnly) abr else tbr,
                            isAudioOnly = isAudioOnly,
                            isVideoOnly = isVideoOnly,
                            mimeType = mime,
                            contentLength = size,
                            supportsRanges = !isHls,
                            isHlsStream = isHls,
                            category = if (isAudioOnly) DownloadCategory.AUDIO else DownloadCategory.fromFileNameAndMime(fname, mime),
                            thumbnailUrl = thumb,
                            referer = targetUrl,
                            userAgent = userAgent
                        )
                    )
                }
            }
            if (items.isEmpty()) {
                val singleUrl = root.optString("url").takeIf { it.startsWith("http") }
                if (singleUrl != null) {
                    val ext = root.optString("ext", "mp4").ifBlank { "mp4" }
                    val fname = FileExportHelper.sanitizeFileName("$title.$ext", ext)
                    items.add(
                        ExtractedMediaItem(
                            url = singleUrl,
                            title = title,
                            fileName = fname,
                            qualityLabel = "yt-dlp • ${ext.uppercase()}",
                            formatBadge = ext.uppercase(),
                            mimeType = FileExportHelper.guessMimeType(fname),
                            supportsRanges = true,
                            category = DownloadCategory.fromFileNameAndMime(fname, FileExportHelper.guessMimeType(fname)),
                            thumbnailUrl = thumb,
                            referer = targetUrl,
                            userAgent = userAgent
                        )
                    )
                }
            }
            MediaExtractionResult(
                sourceUrl = targetUrl,
                pageTitle = title,
                thumbnailUrl = thumb,
                items = sortAndDedupeItems(items),
                isSingleMediaQualities = items.size > 1
            )
        } catch (_: Exception) {
            null
        }
    }

    // ==================== HLS & DASH PARSERS ====================

    fun parseHlsPlaylistText(
        playlistUrl: String,
        bodyText: String,
        pageTitle: String?,
        thumb: String?,
        referer: String,
        cookies: String,
        userAgent: String
    ): MediaExtractionResult {
        val baseUrl = playlistUrl.toHttpUrlOrNull()
        val lines = bodyText.lines().map { it.trim() }
        val items = mutableListOf<ExtractedMediaItem>()
        val cleanBaseTitle = cleanTitle(pageTitle)
            ?: playlistUrl.substringAfterLast('/').substringBefore('?').substringBeforeLast('.')
                .takeIf { it.isNotBlank() && it.lowercase() !in setOf("master", "index", "playlist", "manifest") }
            ?: "video_${System.currentTimeMillis() % 10000}"

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrs = line.substringAfter("#EXT-X-STREAM-INF:")
                val resolution = Regex("""RESOLUTION=(\d+)x(\d+)""").find(attrs)
                val height = resolution?.groupValues?.get(2)?.toIntOrNull() ?: 0
                val bandwidth = Regex("""BANDWIDTH=(\d+)""").find(attrs)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val kbps = (bandwidth / 1000L).toInt()
                val nextUrlLine = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                if (nextUrlLine != null && baseUrl != null) {
                    val resolved = baseUrl.resolve(nextUrlLine)?.toString() ?: nextUrlLine
                    val badge = when {
                        height >= 2160 -> "4K"
                        height > 0 -> "${height}p"
                        kbps > 0 -> "${kbps}k"
                        else -> "HLS"
                    }
                    val detail = buildString {
                        append("HLS")
                        if (height > 0) append(" • ${height}p")
                        if (kbps > 0) append(" • $kbps kbps")
                    }
                    val fileName = FileExportHelper.sanitizeFileName("${cleanBaseTitle}_$badge.ts", "ts")
                    items.add(
                        ExtractedMediaItem(
                            url = resolved,
                            title = "$cleanBaseTitle ($badge)",
                            fileName = fileName,
                            qualityLabel = detail,
                            formatBadge = badge,
                            resolutionHeight = height,
                            bitrateKbps = kbps,
                            mimeType = "video/mp2t",
                            supportsRanges = false,
                            isHlsStream = true,
                            category = DownloadCategory.VIDEO,
                            thumbnailUrl = thumb,
                            referer = referer,
                            cookies = cookies,
                            userAgent = userAgent
                        )
                    )
                }
            }
            i++
        }

        // Media playlist directly containing segments
        if (items.isEmpty() && bodyText.contains("#EXTINF:")) {
            val segCount = lines.count { it.startsWith("#EXTINF:") }
            val inferredH = inferHeightFromText(playlistUrl)
            val badge = if (inferredH > 0) "${inferredH}p" else "HLS"
            val fileName = FileExportHelper.sanitizeFileName("${cleanBaseTitle}_$badge.ts", "ts")
            items.add(
                ExtractedMediaItem(
                    url = playlistUrl,
                    title = "$cleanBaseTitle ($badge)",
                    fileName = fileName,
                    qualityLabel = "HLS استریم ($segCount پارت)",
                    formatBadge = badge,
                    resolutionHeight = inferredH,
                    mimeType = "video/mp2t",
                    supportsRanges = false,
                    isHlsStream = true,
                    category = DownloadCategory.VIDEO,
                    thumbnailUrl = thumb,
                    referer = referer,
                    cookies = cookies,
                    userAgent = userAgent
                )
            )
        }

        return MediaExtractionResult(
            sourceUrl = playlistUrl,
            pageTitle = cleanBaseTitle,
            thumbnailUrl = thumb,
            items = sortAndDedupeItems(items),
            isSingleMediaQualities = items.size > 1
        )
    }

    private fun parseDashManifestText(
        mpdUrl: String,
        xml: String,
        referer: String,
        cookies: String,
        userAgent: String
    ): MediaExtractionResult {
        val baseUrl = mpdUrl.toHttpUrlOrNull()
        val items = mutableListOf<ExtractedMediaItem>()
        val repRegex = Regex("""<Representation\b([^>]*)>(.*?)</Representation>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val baseUrlRegex = Regex("""<BaseURL[^>]*>([^<]+)</BaseURL>""", RegexOption.IGNORE_CASE)

        repRegex.findAll(xml).forEachIndexed { idx, match ->
            val attrs = match.groupValues[1]
            val body = match.groupValues[2]
            val raw = baseUrlRegex.find(body)?.groupValues?.get(1)?.trim() ?: return@forEachIndexed
            val resolved = baseUrl?.resolve(raw)?.toString() ?: raw
            val height = Regex("""height\s*=\s*["'](\d+)["']""").find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val mime = Regex("""mimeType\s*=\s*["']([^"']+)["']""").find(attrs)?.groupValues?.get(1) ?: "video/mp4"
            val bw = Regex("""bandwidth\s*=\s*["'](\d+)["']""").find(attrs)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val kbps = (bw / 1000L).toInt()
            val isAudio = mime.startsWith("audio/")
            val badge = when {
                isAudio -> "AUDIO"
                height > 0 -> "${height}p"
                else -> "DASH"
            }
            val ext = if (isAudio) "m4a" else "mp4"
            val fileName = FileExportHelper.sanitizeFileName("dash_${badge}_${idx + 1}.$ext", ext)
            items.add(
                ExtractedMediaItem(
                    url = resolved,
                    title = if (isAudio) "صوت DASH ($kbps kbps)" else "ویدیو DASH ($badge)",
                    fileName = fileName,
                    qualityLabel = "DASH • ${if (kbps > 0) "$kbps kbps" else mime}",
                    formatBadge = badge,
                    resolutionHeight = height,
                    bitrateKbps = kbps,
                    isAudioOnly = isAudio,
                    mimeType = mime,
                    supportsRanges = true,
                    category = if (isAudio) DownloadCategory.AUDIO else DownloadCategory.VIDEO,
                    referer = referer,
                    cookies = cookies,
                    userAgent = userAgent
                )
            )
        }

        return MediaExtractionResult(
            sourceUrl = mpdUrl,
            items = sortAndDedupeItems(items),
            error = if (items.isEmpty()) "فایل DASH رمزنگاری یا سگمنتی است و لینک مستقیم ندارد." else null,
            isSingleMediaQualities = items.size > 1
        )
    }

    // ==================== SMART ZERO-GARBAGE HTML EXTRACTOR ====================

    private suspend fun parseHtmlPageContent(
        pageUrl: String,
        html: String,
        client: OkHttpClient,
        userAgent: String,
        cookies: String
    ): MediaExtractionResult = coroutineScope {
        val baseHttpUrl = pageUrl.toHttpUrlOrNull()
        val pageTitle = cleanTitle(
            OG_TITLE_REGEX.find(html)?.groupValues?.get(1)
                ?: TITLE_REGEX.find(html)?.groupValues?.get(1)
        )
        val thumb = OG_IMAGE_REGEX.find(html)?.groupValues?.get(1)?.let {
            baseHttpUrl?.resolve(decodeHtmlEntities(it))?.toString() ?: it
        }

        val candidates = LinkedHashMap<String, CandidateMedia>()

        fun addCandidate(
            rawUrl: String,
            explicitQuality: String = "",
            explicitHeight: Int = 0,
            explicitBitrate: Int = 0,
            priority: Int = 50,
            mimeHint: String = "",
            isAudioHint: Boolean = false
        ) {
            val cleaned = unescapeMediaUrl(rawUrl)
            if (cleaned.isBlank()) return
            val resolved = baseHttpUrl?.resolve(cleaned)?.toString() ?: cleaned
            if (!resolved.startsWith("http://") && !resolved.startsWith("https://")) return
            if (isGarbageOrNonMediaUrl(resolved)) return

            val h = if (explicitHeight > 0) explicitHeight else inferHeightFromText("$explicitQuality $resolved")
            val kbps = if (explicitBitrate > 0) explicitBitrate else inferBitrateFromText("$explicitQuality $resolved")
            val existing = candidates[resolved]
            if (existing == null || priority < existing.priority || (h > existing.explicitHeight)) {
                candidates[resolved] = CandidateMedia(
                    url = resolved,
                    explicitQuality = explicitQuality.ifBlank { existing?.explicitQuality.orEmpty() },
                    explicitHeight = maxOf(h, existing?.explicitHeight ?: 0),
                    explicitBitrateKbps = maxOf(kbps, existing?.explicitBitrateKbps ?: 0),
                    priority = minOf(priority, existing?.priority ?: priority),
                    mimeHint = mimeHint.ifBlank { existing?.mimeHint.orEmpty() },
                    isAudioHint = isAudioHint || (existing?.isAudioHint == true)
                )
            }
        }

        // Priority 1: HTML5 <source>, <video>, <audio> tags with quality attributes
        SOURCE_TAG_REGEX.findAll(html).forEach { m ->
            val attrsStr = m.groupValues[1]
            val attrs = mutableMapOf<String, String>()
            ATTR_REGEX.findAll(attrsStr).forEach { am ->
                val k = am.groupValues[1].lowercase(Locale.US)
                val v = am.groupValues[2].ifEmpty { am.groupValues[3] }
                attrs[k] = v
            }
            val src = attrs["src"] ?: attrs["data-src"] ?: return@forEach
            val qLabel = attrs["label"] ?: attrs["data-quality"] ?: attrs["size"] ?: attrs["res"] ?: attrs["data-res"] ?: attrs["title"] ?: ""
            val type = attrs["type"] ?: ""
            val isAudio = type.startsWith("audio/", true)
            addCandidate(src, explicitQuality = qLabel, priority = 10, mimeHint = type, isAudioHint = isAudio)
        }

        // Priority 2: Structured JSON-LD VideoObject / AudioObject
        JSON_LD_REGEX.findAll(html).forEach { m ->
            val rawJson = m.groupValues[1].trim()
            runCatching {
                extractJsonLdMedia(rawJson) { url, q, isAudio ->
                    addCandidate(url, explicitQuality = q, priority = 15, isAudioHint = isAudio)
                }
            }
        }

        // Priority 3: Player config JSON source objects (JWPlayer, VideoJS, Plyr, Clappr, Persian video sites)
        PLAYER_SOURCE_OBJ_REGEX.findAll(html).forEach { m ->
            val objText = m.value
            val url = m.groupValues[1]
            if (!looksLikePlayableMediaUrl(unescapeMediaUrl(url))) return@forEach
            val label = Regex(""""(?:label|quality|res|resolution|size|name)"\s*:\s*"?([A-Za-z0-9_. -]{2,20})"?""", RegexOption.IGNORE_CASE)
                .find(objText)?.groupValues?.get(1)?.trim().orEmpty()
            val heightVal = Regex(""""height"\s*:\s*(\d{3,4})""", RegexOption.IGNORE_CASE)
                .find(objText)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            addCandidate(url, explicitQuality = label, explicitHeight = heightVal, priority = 20)
        }

        // Priority 4: Media-specific JSON keys (ONLY if URL looks like actual media!)
        STRICT_MEDIA_JSON_KEY_REGEX.findAll(html).forEach { m ->
            val url = unescapeMediaUrl(m.groupValues[1])
            if (looksLikePlayableMediaUrl(url)) {
                addCandidate(url, priority = 30)
            }
        }

        // Priority 5: OpenGraph / Twitter direct stream meta tags (NEVER embed HTML players!)
        OG_VIDEO_REGEX.findAll(html).forEach { m ->
            val url = unescapeMediaUrl(m.groupValues[1])
            if (looksLikePlayableMediaUrl(url)) {
                addCandidate(url, priority = 35)
            }
        }

        // Priority 6: Direct media URL regex ONLY if structured extractors found fewer than 2 items
        if (candidates.size < 2) {
            DIRECT_MEDIA_REGEX.findAll(html).forEach { m ->
                val url = unescapeMediaUrl(m.groupValues[1])
                addCandidate(url, priority = 50)
            }
        }

        if (candidates.isEmpty()) {
            return@coroutineScope MediaExtractionResult(
                sourceUrl = pageUrl,
                pageTitle = pageTitle,
                thumbnailUrl = thumb,
                items = emptyList(),
                error = "لینک ویدیو یا مدیای مستقیمی در کد این صفحه پیدا نشد. برای سایت‌های محافظت‌شده یا پخش‌کننده‌های جاوااسکریپت، از «مرورگر شکارچی» استفاده کنید."
            )
        }

        // Sort candidates by priority and inspect top 14 LIVE in parallel!
        val topCandidates = candidates.values
            .sortedWith(compareBy<CandidateMedia> { it.priority }.thenByDescending { it.explicitHeight })
            .take(14)

        val sem = Semaphore(5)
        val verifiedItems = mutableListOf<ExtractedMediaItem>()
        val hlsPlaylistsToExpand = mutableListOf<String>()

        val probeResults = topCandidates.map { cand ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    val isObviouslyHls = cand.url.contains(".m3u8", ignoreCase = true)
                    if (isObviouslyHls) {
                        cand to ProbeInfo(
                            ok = true,
                            finalUrl = cand.url,
                            contentType = "application/vnd.apple.mpegurl",
                            contentLength = -1L,
                            supportsRanges = false,
                            disposition = null,
                            isHls = true,
                            isHtml = false
                        )
                    } else {
                        cand to probeMediaUrl(cand.url, client, userAgent, pageUrl, cookies)
                    }
                }
            }
        }.awaitAll()

        for ((cand, probe) in probeResults) {
            if (!probe.ok) continue
            // Reject HTML pages, images, scripts, stylesheets!
            if (probe.isHtml) continue
            if (probe.contentType.startsWith("image/") ||
                probe.contentType.startsWith("text/css") ||
                probe.contentType.contains("javascript") ||
                probe.contentType.contains("json")
            ) continue

            if (probe.isHls) {
                if (hlsPlaylistsToExpand.size < 2) {
                    hlsPlaylistsToExpand.add(probe.finalUrl)
                }
                continue
            }

            // Skip tiny dummy video/audio files (< 16 KB) that are tracking pixels or error stubs
            val isMediaMime = probe.contentType.startsWith("video/") || probe.contentType.startsWith("audio/")
            if (isMediaMime && probe.contentLength in 1L..16_384L) continue

            val ext = guessExtFromUrlAndMime(probe.finalUrl, probe.contentType)
            val isAudio = cand.isAudioHint || probe.contentType.startsWith("audio/") || ext in setOf("mp3", "m4a", "aac", "ogg", "flac", "wav", "opus")
            val height = if (isAudio) 0 else cand.explicitHeight
            val badge = when {
                isAudio && cand.explicitBitrateKbps > 0 -> "${ext.uppercase(Locale.US)} ${cand.explicitBitrateKbps}k"
                isAudio -> ext.uppercase(Locale.US)
                height >= 2160 -> "4K"
                height > 0 -> "${height}p"
                cand.explicitQuality.isNotBlank() -> cand.explicitQuality.take(10)
                else -> ext.uppercase(Locale.US)
            }
            val cleanBase = pageTitle ?: probe.finalUrl.substringAfterLast('/').substringBefore('?').substringBeforeLast('.')
                .ifBlank { "media" }
            val fileName = FileExportHelper.sanitizeFileName(
                if (badge.isNotBlank() && !cleanBase.contains(badge, ignoreCase = true)) "${cleanBase}_$badge.$ext" else "$cleanBase.$ext",
                ext
            )
            val mime = probe.contentType.ifBlank { FileExportHelper.guessMimeType(fileName) }
            val category = if (isAudio) DownloadCategory.AUDIO else DownloadCategory.fromFileNameAndMime(fileName, mime)
            val qualityDesc = buildString {
                append(ext.uppercase(Locale.US))
                if (isAudio && cand.explicitBitrateKbps > 0) append(" • ${cand.explicitBitrateKbps} kbps")
                else if (isAudio) append(" • صوت")
                else if (height > 0) append(" • ${height}p")
                if (probe.supportsRanges) append(" • پرسرعت")
            }

            verifiedItems.add(
                ExtractedMediaItem(
                    url = probe.finalUrl,
                    title = if (badge.isNotBlank()) "$cleanBase ($badge)" else cleanBase,
                    fileName = fileName,
                    qualityLabel = qualityDesc,
                    formatBadge = badge,
                    resolutionHeight = height,
                    bitrateKbps = cand.explicitBitrateKbps,
                    isAudioOnly = isAudio,
                    mimeType = mime,
                    contentLength = probe.contentLength,
                    supportsRanges = probe.supportsRanges,
                    isHlsStream = false,
                    category = category,
                    thumbnailUrl = thumb,
                    referer = pageUrl,
                    cookies = cookies,
                    userAgent = userAgent
                )
            )
        }

        // ALWAYS expand discovered HLS playlists into clean individual qualities (1080p, 720p, 480p...)
        for (hlsUrl in hlsPlaylistsToExpand) {
            val hlsText = fetchSmallText(client, hlsUrl, userAgent, pageUrl, cookies, maxBytes = 512 * 1024)
            if (!hlsText.isNullOrBlank() && hlsText.contains("#EXTM3U")) {
                val expanded = parseHlsPlaylistText(
                    playlistUrl = hlsUrl,
                    bodyText = hlsText,
                    pageTitle = pageTitle,
                    thumb = thumb,
                    referer = pageUrl,
                    cookies = cookies,
                    userAgent = userAgent
                )
                verifiedItems.addAll(expanded.items)
            }
        }

        val finalItems = sortAndDedupeItems(verifiedItems)
        val sameTitleCount = finalItems.count { it.category == DownloadCategory.VIDEO }
        MediaExtractionResult(
            sourceUrl = pageUrl,
            pageTitle = pageTitle,
            thumbnailUrl = thumb,
            items = finalItems,
            isSingleMediaQualities = sameTitleCount >= 2,
            error = if (finalItems.isEmpty()) {
                "هیچ لینک مدیای سالم و قابل دانلودی روی این صفحه پیدا نشد (لینک‌ها منقضی یا محافظت‌شده هستند). روی دکمه «باز کردن در مرورگر شکارچی» بزنید تا هنگام پخش ویدیو، لینک اصلی شکار شود."
            } else null
        )
    }

    // ==================== HELPERS ====================

    private fun sortAndDedupeItems(items: List<ExtractedMediaItem>): List<ExtractedMediaItem> {
        if (items.isEmpty()) return emptyList()
        // 1. Exact URL deduplication
        val byUrl = items.distinctBy { it.url }

        // 2. Sort: Video (highest resolution -> direct MP4 before HLS -> larger size) -> Audio (highest bitrate) -> Other
        val sorted = byUrl.sortedWith(
            compareBy<ExtractedMediaItem> {
                when {
                    it.category == DownloadCategory.VIDEO && !it.isVideoOnly -> 0
                    it.category == DownloadCategory.VIDEO -> 1
                    it.isAudioOnly || it.category == DownloadCategory.AUDIO -> 2
                    else -> 3
                }
            }
                .thenByDescending { it.resolutionHeight }
                .thenBy { if (it.isHlsStream) 1 else 0 }
                .thenByDescending { it.bitrateKbps }
                .thenByDescending { it.contentLength }
        )

        // 3. Remove redundant duplicate entries of the exact same (height, isHls, isAudio)
        val seenKeys = HashSet<String>()
        val cleaned = mutableListOf<ExtractedMediaItem>()
        for (item in sorted) {
            val dedupKey = if (item.resolutionHeight > 0) {
                "v:${item.resolutionHeight}:${item.isHlsStream}:${item.isVideoOnly}"
            } else if (item.isAudioOnly && item.bitrateKbps > 0) {
                "a:${item.bitrateKbps}:${item.mimeType}"
            } else {
                "u:${item.url}"
            }
            if (seenKeys.add(dedupKey)) {
                cleaned.add(item)
            }
        }
        return cleaned.take(12)
    }

    private fun extractJsonLdMedia(
        rawJson: String,
        onFound: (url: String, quality: String, isAudio: Boolean) -> Unit
    ) {
        val trimmed = rawJson.trim()
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { inspectJsonLdObject(it, onFound) }
            }
        } else if (trimmed.startsWith("{")) {
            inspectJsonLdObject(JSONObject(trimmed), onFound)
        }
    }

    private fun inspectJsonLdObject(
        obj: JSONObject,
        onFound: (url: String, quality: String, isAudio: Boolean) -> Unit
    ) {
        val graph = obj.optJSONArray("@graph")
        if (graph != null) {
            for (i in 0 until graph.length()) {
                graph.optJSONObject(i)?.let { inspectJsonLdObject(it, onFound) }
            }
        }
        val type = obj.optString("@type").lowercase(Locale.US)
        if (type.contains("video") || type.contains("audio")) {
            val contentUrl = obj.optString("contentUrl")
            if (contentUrl.startsWith("http") && looksLikePlayableMediaUrl(contentUrl)) {
                val h = obj.optString("height").filter { it.isDigit() }
                onFound(contentUrl, if (h.isNotBlank()) "${h}p" else "", type.contains("audio"))
            }
        }
    }

    private fun probeMediaUrl(
        url: String,
        client: OkHttpClient,
        userAgent: String,
        referer: String,
        cookies: String
    ): ProbeInfo {
        val probeClient = client.newBuilder()
            .connectTimeout(6L, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(6L, java.util.concurrent.TimeUnit.SECONDS)
            .build()

        // Try HEAD first (lightweight, never wastes bandwidth or burns one-time GET streams)
        runCatching {
            val headReq = buildBrowserRequest(url, userAgent, referer, cookies)
                .header("Accept", "*/*")
                .head()
                .build()
            probeClient.newCall(headReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val ct = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase(Locale.US) ?: ""
                    val len = resp.header("Content-Length")?.trim()?.toLongOrNull() ?: -1L
                    val ranges = resp.header("Accept-Ranges")?.contains("bytes", true) == true
                    val finalUrl = resp.request.url.toString()
                    val isHls = finalUrl.contains(".m3u8", true) || ct.contains("mpegurl") || ct.contains("vnd.apple")
                    val isHtml = ct.contains("text/html") || ct.contains("application/xhtml")
                    return ProbeInfo(true, finalUrl, ct, len, ranges, resp.header("Content-Disposition"), isHls, isHtml)
                }
            }
        }

        // Fallback: GET with Range: bytes=0-0
        runCatching {
            val rangeReq = buildBrowserRequest(url, userAgent, referer, cookies)
                .header("Accept", "*/*")
                .header("Range", "bytes=0-0")
                .get()
                .build()
            probeClient.newCall(rangeReq).execute().use { resp ->
                if (resp.isSuccessful || resp.code == 206) {
                    val ct = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase(Locale.US) ?: ""
                    val len = parseTotalLengthSafe(resp.code, resp.header("Content-Range"), resp.header("Content-Length"))
                    val ranges = resp.code == 206 || resp.header("Accept-Ranges")?.contains("bytes", true) == true
                    val finalUrl = resp.request.url.toString()
                    val isHls = finalUrl.contains(".m3u8", true) || ct.contains("mpegurl") || ct.contains("vnd.apple")
                    val isHtml = ct.contains("text/html") || ct.contains("application/xhtml")
                    return ProbeInfo(true, finalUrl, ct, len, ranges, resp.header("Content-Disposition"), isHls, isHtml)
                }
                // If Range was rejected (416/400/501), try plain GET just for headers
                if (resp.code in setOf(400, 405, 416, 501)) {
                    val plainReq = buildBrowserRequest(url, userAgent, referer, cookies)
                        .header("Accept", "*/*")
                        .get()
                        .build()
                    probeClient.newCall(plainReq).execute().use { r2 ->
                        if (r2.isSuccessful) {
                            val ct = r2.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase(Locale.US) ?: ""
                            val len = r2.header("Content-Length")?.trim()?.toLongOrNull() ?: -1L
                            val finalUrl = r2.request.url.toString()
                            val isHls = finalUrl.contains(".m3u8", true) || ct.contains("mpegurl") || ct.contains("vnd.apple")
                            val isHtml = ct.contains("text/html") || ct.contains("application/xhtml")
                            return ProbeInfo(true, finalUrl, ct, len, false, r2.header("Content-Disposition"), isHls, isHtml)
                        }
                    }
                }
            }
        }

        return ProbeInfo(false, url, "", -1L, false, null, false, false)
    }

    fun isGarbageOrNonMediaUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        if (lower.startsWith("blob:") || lower.startsWith("data:") || lower.startsWith("javascript:")) return true
        if (GARBAGE_URL_SUBSTRINGS.any { lower.contains(it) }) return true
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        val ext = pathOnly.substringAfterLast('/', "").substringAfterLast('.', "")
        if (ext.isNotBlank() && ext in BLOCKED_EXTENSIONS) return true
        return false
    }

    private fun looksLikePlayableMediaUrl(url: String): Boolean {
        if (isGarbageOrNonMediaUrl(url)) return false
        val lower = url.lowercase(Locale.US)
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        val ext = pathOnly.substringAfterLast('/', "").substringAfterLast('.', "")
        if (ext in MEDIA_STREAM_EXTENSIONS) return true
        if (lower.contains(".m3u8") || lower.contains(".mp4") || lower.contains(".mp3") || lower.contains(".m4a")) return true
        if (lower.contains("mime=video") || lower.contains("mime=audio") || lower.contains("/manifest") || lower.contains("playlist")) return true
        return false
    }

    private fun unescapeMediaUrl(raw: String): String {
        return raw.trim()
            .replace("\\/", "/")
            .replace("\\u0026", "&")
            .replace("\\u003d", "=")
            .replace("\\u003F", "?")
            .replace("\\u003f", "?")
            .replace("&amp;", "&")
            .trim('"', '\'', ' ')
    }

    private fun decodeHtmlEntities(raw: String): String {
        return raw.replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }

    private fun cleanTitle(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return decodeHtmlEntities(raw)
            .replace(Regex("<[^>]+>"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(80)
            .ifBlank { null }
    }

    fun inferHeightFromText(text: String): Int {
        if (text.contains("4k", ignoreCase = true) || text.contains("uhd", ignoreCase = true)) return 2160
        DIMENSION_REGEX.find(text)?.let { m ->
            val w = m.groupValues[1].toIntOrNull() ?: 0
            val h = m.groupValues[2].toIntOrNull() ?: 0
            if (h in 144..4320 && w in 144..7680) return h
        }
        HEIGHT_FROM_TEXT_REGEX.find(text)?.let { m ->
            return m.groupValues[1].toIntOrNull() ?: 0
        }
        return 0
    }

    private fun inferBitrateFromText(text: String): Int {
        return BITRATE_REGEX.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    private fun guessExtFromUrlAndMime(url: String, contentType: String): String {
        val pathExt = url.substringBefore('?').substringBefore('#').substringAfterLast('/', "")
            .substringAfterLast('.', "").lowercase(Locale.US)
        if (pathExt in DIRECT_FILE_EXTENSIONS || pathExt in MEDIA_STREAM_EXTENSIONS) return pathExt
        return when {
            contentType.contains("mp4") -> "mp4"
            contentType.contains("webm") -> "webm"
            contentType.contains("x-matroska") || contentType.contains("mkv") -> "mkv"
            contentType.contains("mpeg") && contentType.startsWith("audio/") -> "mp3"
            contentType.contains("aac") || contentType.contains("mp4a") -> "m4a"
            contentType.contains("ogg") -> "ogg"
            contentType.contains("quicktime") -> "mov"
            else -> "mp4"
        }
    }

    private fun buildBrowserRequest(
        url: String,
        userAgent: String,
        referer: String,
        cookies: String
    ): Request.Builder {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent.ifBlank { AppSettings.DEFAULT_MOBILE_UA })
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "fa,en-US;q=0.9,en;q=0.8")
        if (referer.isNotBlank()) {
            builder.header("Referer", referer)
            referer.toHttpUrlOrNull()?.let { refUrl ->
                builder.header("Origin", "${refUrl.scheme}://${refUrl.host}${if (refUrl.port != 80 && refUrl.port != 443) ":${refUrl.port}" else ""}")
            }
        }
        if (cookies.isNotBlank()) {
            builder.header("Cookie", cookies)
        }
        return builder
    }

    private fun mergeCookies(existing: String, fromJar: String): String {
        if (existing.isBlank()) return fromJar
        if (fromJar.isBlank()) return existing
        return "$existing; $fromJar"
    }

    private fun readLimitedUtf8(stream: java.io.InputStream?, maxBytes: Int): String {
        if (stream == null) return ""
        val buffer = ByteArray(16 * 1024)
        val out = ByteArrayOutputStream()
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buffer)
            if (read <= 0) break
            val toWrite = minOf(read, maxBytes - total)
            out.write(buffer, 0, toWrite)
            total += toWrite
        }
        return out.toString("UTF-8")
    }

    private fun fetchSmallText(
        client: OkHttpClient,
        url: String,
        userAgent: String,
        referer: String,
        cookies: String,
        maxBytes: Int
    ): String? {
        return try {
            val req = buildBrowserRequest(url, userAgent, referer, cookies)
                .header("Accept", "*/*")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                readLimitedUtf8(resp.body?.byteStream(), maxBytes)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    /**
     * Safely parses total length without falling into the classic 206 + Content-Length: 1 trap!
     */
    fun parseTotalLengthSafe(httpCode: Int, contentRange: String?, contentLengthHeader: String?): Long {
        if (!contentRange.isNullOrBlank()) {
            // Example: bytes 0-0/104857600
            val slash = contentRange.substringAfter('/', "").trim()
            val total = slash.toLongOrNull()
            if (total != null && total > 0L) return total
        }
        // CRITICAL: On HTTP 206 without a valid total in Content-Range (e.g. "bytes 0-0/*"),
        // Content-Length is only the range chunk length (e.g. 1 byte), NOT the file size!
        if (httpCode == 206) return -1L
        val len = contentLengthHeader?.trim()?.toLongOrNull()
        return if (len != null && len > 0L) len else -1L
    }

    fun parseTotalLength(contentRange: String?, contentLengthHeader: String?): Long {
        return parseTotalLengthSafe(200, contentRange, contentLengthHeader)
    }

    fun extractFileName(url: String, contentDisposition: String?, contentType: String?): String {
        if (!contentDisposition.isNullOrBlank()) {
            val utf8Match = Regex("""filename\*\s*=\s*UTF-8''([^;]+)""", RegexOption.IGNORE_CASE)
                .find(contentDisposition)
            if (utf8Match != null) {
                return FileExportHelper.sanitizeFileName(utf8Match.groupValues[1].trim('"'))
            }
            val stdMatch = Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE)
                .find(contentDisposition)
            if (stdMatch != null) {
                return FileExportHelper.sanitizeFileName(stdMatch.groupValues[1].trim())
            }
        }
        val pathPart = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
        val extFromMime = contentType
            ?.substringBefore(';')
            ?.trim()
            ?.let { android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            ?: "bin"
        return if (pathPart.isNotBlank() && pathPart.contains('.')) {
            FileExportHelper.sanitizeFileName(pathPart, extFromMime)
        } else {
            FileExportHelper.sanitizeFileName(pathPart.ifBlank { "file_${System.currentTimeMillis()}" }, extFromMime)
        }
    }
}
