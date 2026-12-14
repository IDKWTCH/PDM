package com.example.engine

import com.example.data.model.AppSettings
import com.example.data.model.DownloadCategory
import com.example.data.model.ProxyConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.util.Locale

data class ExtractedMediaItem(
    val url: String,
    val title: String,
    val fileName: String,
    val qualityLabel: String,
    val mimeType: String,
    val contentLength: Long = -1L,
    val supportsRanges: Boolean = false,
    val isHlsStream: Boolean = false,
    val category: DownloadCategory = DownloadCategory.OTHER,
    val thumbnailUrl: String? = null
)

data class MediaExtractionResult(
    val sourceUrl: String,
    val pageTitle: String? = null,
    val thumbnailUrl: String? = null,
    val items: List<ExtractedMediaItem> = emptyList(),
    val error: String? = null
)

object UniversalMediaExtractor {

    private val DIRECT_MEDIA_REGEX = Regex(
        """(https?://[^\s"'<>\\]+\.(?:mp4|mkv|webm|m3u8|mpd|mp3|m4a|aac|flac|ogg|wav|zip|rar|7z|pdf|apk|iso|mov|avi)(?:\?[^\s"'<>\\]*)?)""",
        RegexOption.IGNORE_CASE
    )
    private val SRC_ATTR_REGEX = Regex(
        """<(?:video|audio|source)[^>]+src\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val OG_VIDEO_REGEX = Regex(
        """<meta[^>]+(?:property|name)\s*=\s*["'](?:og:video(?::secure_url|:url)?|twitter:player:stream|og:audio)["'][^>]+content\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val OG_IMAGE_REGEX = Regex(
        """<meta[^>]+(?:property|name)\s*=\s*["'](?:og:image|twitter:image)["'][^>]+content\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val TITLE_REGEX = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val JSON_CONTENT_URL_REGEX = Regex(
        """"(?:contentUrl|playAddr|downloadUrl|videoUrl|streamUrl|file|hlsUrl)"\s*:\s*"(https?:[^"]+)"""",
        RegexOption.IGNORE_CASE
    )
    private val RANGE_PATTERN_REGEX = Regex("""\[(\d+)-(\d+)]""")

    /**
     * Expands ADM/IDM batch patterns like https://example.com/ep_[01-12].mp4 or newline-separated URLs.
     */
    fun expandBatchUrls(rawInput: String): List<String> {
        val result = LinkedHashSet<String>()
        rawInput.lines().map { it.trim() }.filter { it.startsWith("http://", true) || it.startsWith("https://", true) }.forEach { line ->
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
                error = "Invalid URL format"
            )

        val client = ProxyOkHttpFactory.createClient(proxyConfig, connectTimeoutSec = 15L, readTimeoutSec = 25L)

        // 1. Optional external/local yt-dlp JSON API bridge (e.g., user's own PC/Termux server at http://127.0.0.1:8080)
        if (ytDlpBridgeUrl.isNotBlank()) {
            tryQueryYtDlpBridge(ytDlpBridgeUrl, normalizedUrl, client, userAgent)?.let { bridged ->
                if (bridged.items.isNotEmpty()) return@withContext bridged
            }
        }

        // 2. Native Aparat public video metadata API extractor (very popular for Persian users)
        if (parsed.host.contains("aparat.com", ignoreCase = true)) {
            val uid = Regex("""/v/([A-Za-z0-9_-]+)""").find(parsed.encodedPath)?.groupValues?.get(1)
            if (!uid.isNullOrBlank()) {
                extractAparatVideo(uid, normalizedUrl, client, userAgent)?.let { aparatRes ->
                    if (aparatRes.items.isNotEmpty()) return@withContext aparatRes
                }
            }
        }

        try {
            val reqBuilder = Request.Builder()
                .url(parsed)
                .header("User-Agent", userAgent.ifBlank { AppSettings.DEFAULT_MOBILE_UA })
                .header("Accept", "*/*")
            if (referer.isNotBlank()) reqBuilder.header("Referer", referer)
            if (cookies.isNotBlank()) reqBuilder.header("Cookie", cookies)

            // Probe with GET + Range: bytes=0-0 first (many servers reject HEAD or return wrong size)
            val probeReq = reqBuilder.header("Range", "bytes=0-0").get().build()
            client.newCall(probeReq).execute().use { response ->
                if (!response.isSuccessful && response.code != 206) {
                    return@withContext MediaExtractionResult(
                        sourceUrl = normalizedUrl,
                        error = "HTTP ${response.code} ${response.message}"
                    )
                }

                val finalUrl = response.request.url.toString()
                val contentType = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase(Locale.US) ?: ""
                val disposition = response.header("Content-Disposition")
                val acceptRanges = response.header("Accept-Ranges")?.lowercase(Locale.US)
                val contentRange = response.header("Content-Range")
                val supportsRanges = response.code == 206 || acceptRanges?.contains("bytes") == true

                val totalLength = parseTotalLength(contentRange, response.header("Content-Length"))

                val isM3u8 = finalUrl.contains(".m3u8", ignoreCase = true) ||
                    contentType.contains("mpegurl") || contentType.contains("vnd.apple")
                val isHtml = contentType.contains("text/html") || contentType.contains("application/xhtml")
                val isMpd = finalUrl.contains(".mpd", ignoreCase = true) || contentType.contains("dash+xml")

                when {
                    isM3u8 -> parseHlsPlaylist(finalUrl, client, userAgent, referer, cookies)
                    isMpd -> parseDashManifest(finalUrl, client, userAgent, referer, cookies)
                    isHtml -> parseHtmlPage(finalUrl, client, userAgent, referer, cookies)
                    else -> {
                        val fileName = extractFileName(finalUrl, disposition, contentType)
                        val category = DownloadCategory.fromFileNameAndMime(fileName, contentType)
                        val mime = contentType.ifBlank { FileExportHelper.guessMimeType(fileName) }
                        val item = ExtractedMediaItem(
                            url = finalUrl,
                            title = fileName,
                            fileName = fileName,
                            qualityLabel = if (supportsRanges) "Direct • Multi-Thread" else "Direct Stream",
                            mimeType = mime,
                            contentLength = totalLength,
                            supportsRanges = supportsRanges,
                            isHlsStream = false,
                            category = category
                        )
                        MediaExtractionResult(
                            sourceUrl = finalUrl,
                            pageTitle = fileName,
                            items = listOf(item)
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

    private fun extractAparatVideo(
        uid: String,
        sourceUrl: String,
        client: okhttp3.OkHttpClient,
        userAgent: String
    ): MediaExtractionResult? {
        return try {
            val apiUrl = "https://www.aparat.com/api/fa/v1/video/video/show/videohash/$uid"
            val json = fetchSmallText(client, apiUrl, userAgent, sourceUrl, "", maxBytes = 512 * 1024) ?: return null
            val root = org.json.JSONObject(json)
            val attrs = root.optJSONObject("data")?.optJSONObject("attributes") ?: return null
            val title = attrs.optString("title").ifBlank { "aparat_$uid" }
            val thumb = attrs.optString("big_poster").ifBlank { attrs.optString("small_poster") }.ifBlank { null }
            val items = mutableListOf<ExtractedMediaItem>()
            val linksArr = attrs.optJSONArray("file_link_all")
            if (linksArr != null) {
                for (i in 0 until linksArr.length()) {
                    val obj = linksArr.optJSONObject(i) ?: continue
                    val profile = obj.optString("profile", "MP4")
                    val urls = obj.optJSONArray("urls")
                    val firstUrl = urls?.optString(0)?.takeIf { it.startsWith("http") } ?: continue
                    val fileName = FileExportHelper.sanitizeFileName("${title}_$profile.mp4", "mp4")
                    items.add(
                        ExtractedMediaItem(
                            url = firstUrl,
                            title = "$title ($profile)",
                            fileName = fileName,
                            qualityLabel = "Aparat $profile • MP4",
                            mimeType = "video/mp4",
                            supportsRanges = true,
                            category = DownloadCategory.VIDEO,
                            thumbnailUrl = thumb
                        )
                    )
                }
            }
            MediaExtractionResult(sourceUrl = sourceUrl, pageTitle = title, thumbnailUrl = thumb, items = items.reversed())
        } catch (_: Exception) {
            null
        }
    }

    private fun tryQueryYtDlpBridge(
        bridgeBase: String,
        targetUrl: String,
        client: okhttp3.OkHttpClient,
        userAgent: String
    ): MediaExtractionResult? {
        return try {
            val encoded = java.net.URLEncoder.encode(targetUrl, "UTF-8")
            val endpoint = if (bridgeBase.contains("{url}")) {
                bridgeBase.replace("{url}", encoded)
            } else if (bridgeBase.contains("?")) {
                "$bridgeBase&url=$encoded"
            } else {
                "$bridgeBase?url=$encoded"
            }
            val jsonText = fetchSmallText(client, endpoint, userAgent, "", "", maxBytes = 1024 * 1024) ?: return null
            val root = org.json.JSONObject(jsonText)
            val title = root.optString("title").ifBlank { "video" }
            val thumb = root.optString("thumbnail").ifBlank { null }
            val items = mutableListOf<ExtractedMediaItem>()

            val formats = root.optJSONArray("formats")
            if (formats != null) {
                for (i in 0 until formats.length()) {
                    val f = formats.optJSONObject(i) ?: continue
                    val u = f.optString("url").takeIf { it.startsWith("http") } ?: continue
                    val ext = f.optString("ext", "mp4").ifBlank { "mp4" }
                    val note = f.optString("format_note").ifBlank { f.optString("resolution", ext.uppercase()) }
                    val size = f.optLong("filesize", f.optLong("filesize_approx", -1L))
                    val isHls = u.contains(".m3u8", ignoreCase = true) || f.optString("protocol").contains("m3u8")
                    val fname = FileExportHelper.sanitizeFileName("${title}_$note.$ext", ext)
                    val mime = FileExportHelper.guessMimeType(fname, "video/mp4")
                    items.add(
                        ExtractedMediaItem(
                            url = u,
                            title = "$title ($note)",
                            fileName = fname,
                            qualityLabel = "yt-dlp • $note • ${ext.uppercase()}",
                            mimeType = mime,
                            contentLength = size,
                            supportsRanges = !isHls,
                            isHlsStream = isHls,
                            category = DownloadCategory.fromFileNameAndMime(fname, mime),
                            thumbnailUrl = thumb
                        )
                    )
                }
            } else {
                val singleUrl = root.optString("url").takeIf { it.startsWith("http") }
                if (singleUrl != null) {
                    val ext = root.optString("ext", "mp4").ifBlank { "mp4" }
                    val fname = FileExportHelper.sanitizeFileName("$title.$ext", ext)
                    items.add(
                        ExtractedMediaItem(
                            url = singleUrl,
                            title = title,
                            fileName = fname,
                            qualityLabel = "yt-dlp Bridge • ${ext.uppercase()}",
                            mimeType = FileExportHelper.guessMimeType(fname),
                            supportsRanges = true,
                            category = DownloadCategory.fromFileNameAndMime(fname, FileExportHelper.guessMimeType(fname)),
                            thumbnailUrl = thumb
                        )
                    )
                }
            }
            MediaExtractionResult(sourceUrl = targetUrl, pageTitle = title, thumbnailUrl = thumb, items = items.take(25))
        } catch (_: Exception) {
            null
        }
    }

    private fun parseHlsPlaylist(
        playlistUrl: String,
        client: okhttp3.OkHttpClient,
        userAgent: String,
        referer: String,
        cookies: String
    ): MediaExtractionResult {
        val bodyText = fetchSmallText(client, playlistUrl, userAgent, referer, cookies, maxBytes = 512 * 1024)
            ?: return MediaExtractionResult(playlistUrl, error = "Unable to read HLS playlist")

        val baseUrl = playlistUrl.toHttpUrlOrNull()
        val lines = bodyText.lines().map { it.trim() }
        val items = mutableListOf<ExtractedMediaItem>()
        val baseTitle = FileExportHelper.sanitizeFileName(
            playlistUrl.substringAfterLast('/').substringBefore('?').substringBeforeLast('.'),
            fallbackExt = ""
        ).ifBlank { "hls_video_${System.currentTimeMillis()}" }

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrs = line.substringAfter("#EXT-X-STREAM-INF:")
                val resolution = Regex("""RESOLUTION=(\d+x\d+)""").find(attrs)?.groupValues?.get(1)
                val bandwidth = Regex("""BANDWIDTH=(\d+)""").find(attrs)?.groupValues?.get(1)?.toLongOrNull()
                val nextUrlLine = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                if (nextUrlLine != null && baseUrl != null) {
                    val resolved = baseUrl.resolve(nextUrlLine)?.toString() ?: nextUrlLine
                    val heightLabel = resolution?.substringAfter('x')?.let { "${it}p" }
                        ?: bandwidth?.let { "${it / 1000} kbps" }
                        ?: "HLS Stream"
                    val bitrateInfo = bandwidth?.let { " • ${it / 1000} kbps" } ?: ""
                    val fileName = FileExportHelper.sanitizeFileName("${baseTitle}_${heightLabel}.ts", "ts")
                    items.add(
                        ExtractedMediaItem(
                            url = resolved,
                            title = "$baseTitle ($heightLabel)",
                            fileName = fileName,
                            qualityLabel = "HLS $heightLabel$bitrateInfo",
                            mimeType = "video/mp2t",
                            supportsRanges = false,
                            isHlsStream = true,
                            category = DownloadCategory.VIDEO
                        )
                    )
                }
            }
            i++
        }

        // If it's a media playlist (directly contains .ts / #EXTINF segments)
        if (items.isEmpty()) {
            val segCount = lines.count { it.startsWith("#EXTINF:") }
            val fileName = FileExportHelper.sanitizeFileName("$baseTitle.ts", "ts")
            items.add(
                ExtractedMediaItem(
                    url = playlistUrl,
                    title = baseTitle,
                    fileName = fileName,
                    qualityLabel = "HLS Stream ($segCount segments)",
                    mimeType = "video/mp2t",
                    isHlsStream = true,
                    category = DownloadCategory.VIDEO
                )
            )
        }

        return MediaExtractionResult(
            sourceUrl = playlistUrl,
            pageTitle = baseTitle,
            items = items.distinctBy { it.url }
        )
    }

    private fun parseDashManifest(
        mpdUrl: String,
        client: okhttp3.OkHttpClient,
        userAgent: String,
        referer: String,
        cookies: String
    ): MediaExtractionResult {
        val xml = fetchSmallText(client, mpdUrl, userAgent, referer, cookies, maxBytes = 512 * 1024)
            ?: return MediaExtractionResult(mpdUrl, error = "Unable to read DASH manifest")
        val baseUrl = mpdUrl.toHttpUrlOrNull()
        val items = mutableListOf<ExtractedMediaItem>()
        val baseUrlRegex = Regex("""<BaseURL[^>]*>([^<]+)</BaseURL>""", RegexOption.IGNORE_CASE)
        baseUrlRegex.findAll(xml).forEachIndexed { idx, match ->
            val raw = match.groupValues[1].trim()
            val resolved = baseUrl?.resolve(raw)?.toString() ?: raw
            val fileName = FileExportHelper.sanitizeFileName(resolved.substringAfterLast('/'), "mp4")
            val mime = FileExportHelper.guessMimeType(fileName, "video/mp4")
            items.add(
                ExtractedMediaItem(
                    url = resolved,
                    title = "DASH Track #${idx + 1}",
                    fileName = fileName,
                    qualityLabel = "DASH Stream",
                    mimeType = mime,
                    supportsRanges = true,
                    category = DownloadCategory.fromFileNameAndMime(fileName, mime)
                )
            )
        }
        if (items.isEmpty()) {
            val fileName = FileExportHelper.sanitizeFileName(mpdUrl.substringAfterLast('/'), "mpd")
            items.add(
                ExtractedMediaItem(
                    url = mpdUrl,
                    title = fileName,
                    fileName = fileName,
                    qualityLabel = "DASH Manifest",
                    mimeType = "application/dash+xml",
                    category = DownloadCategory.VIDEO
                )
            )
        }
        return MediaExtractionResult(sourceUrl = mpdUrl, items = items.distinctBy { it.url })
    }

    private fun parseHtmlPage(
        pageUrl: String,
        client: okhttp3.OkHttpClient,
        userAgent: String,
        referer: String,
        cookies: String
    ): MediaExtractionResult {
        val html = fetchSmallText(client, pageUrl, userAgent, referer, cookies, maxBytes = 1024 * 1024)
            ?: return MediaExtractionResult(pageUrl, error = "Failed to load webpage")
        val baseHttpUrl = pageUrl.toHttpUrlOrNull()
        val rawTitle = TITLE_REGEX.find(html)?.groupValues?.get(1)
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(80)
        val thumb = OG_IMAGE_REGEX.find(html)?.groupValues?.get(1)?.let {
            baseHttpUrl?.resolve(it)?.toString() ?: it
        }

        val discovered = LinkedHashMap<String, String>() // url -> label hint

        OG_VIDEO_REGEX.findAll(html).forEach { m ->
            resolveAndPut(baseHttpUrl, m.groupValues[1], "OG Media", discovered)
        }
        SRC_ATTR_REGEX.findAll(html).forEach { m ->
            resolveAndPut(baseHttpUrl, m.groupValues[1], "Embedded Media", discovered)
        }
        JSON_CONTENT_URL_REGEX.findAll(html).forEach { m ->
            val unescaped = m.groupValues[1].replace("\\/", "/").replace("\\u0026", "&")
            resolveAndPut(baseHttpUrl, unescaped, "Stream Media", discovered)
        }
        DIRECT_MEDIA_REGEX.findAll(html).forEach { m ->
            val unescaped = m.groupValues[1].replace("\\/", "/").replace("\\u0026", "&")
            resolveAndPut(baseHttpUrl, unescaped, "Detected File", discovered)
        }

        val items = discovered.entries.take(30).mapIndexed { index, (mediaUrl, hint) ->
            val isHls = mediaUrl.contains(".m3u8", ignoreCase = true)
            val ext = mediaUrl.substringBefore('?').substringAfterLast('.', "").lowercase(Locale.US)
                .takeIf { it.length in 2..5 } ?: if (isHls) "ts" else "mp4"
            val preferredBase = if (!rawTitle.isNullOrBlank() && discovered.size <= 4) {
                "${rawTitle}_${index + 1}.$ext"
            } else {
                mediaUrl.substringAfterLast('/').substringBefore('?').ifBlank { "${rawTitle ?: "media"}_${index + 1}.$ext" }
            }
            val fileName = FileExportHelper.sanitizeFileName(preferredBase, ext)
            val mime = if (isHls) "video/mp2t" else FileExportHelper.guessMimeType(fileName)
            val category = DownloadCategory.fromFileNameAndMime(fileName, mime)
            ExtractedMediaItem(
                url = mediaUrl,
                title = fileName,
                fileName = fileName,
                qualityLabel = if (isHls) "HLS • $hint" else "${ext.uppercase(Locale.US)} • $hint",
                mimeType = mime,
                supportsRanges = !isHls,
                isHlsStream = isHls,
                category = category,
                thumbnailUrl = thumb
            )
        }

        // If an HLS master playlist was detected inside the webpage, also expand its qualities if there's only 1-2 items
        val expandedItems = if (items.size == 1 && items.first().isHlsStream) {
            val hlsExpanded = parseHlsPlaylist(items.first().url, client, userAgent, pageUrl, cookies)
            if (hlsExpanded.items.isNotEmpty()) hlsExpanded.items.map { it.copy(thumbnailUrl = thumb) } else items
        } else {
            items
        }

        return MediaExtractionResult(
            sourceUrl = pageUrl,
            pageTitle = rawTitle,
            thumbnailUrl = thumb,
            items = expandedItems,
            error = if (expandedItems.isEmpty()) "No direct downloadable media found on page. Try opening it in the built-in Sniffer Browser tab." else null
        )
    }

    private fun resolveAndPut(
        base: okhttp3.HttpUrl?,
        raw: String,
        hint: String,
        target: LinkedHashMap<String, String>
    ) {
        val clean = raw.trim().replace("&amp;", "&")
        if (clean.isBlank() || clean.startsWith("blob:") || clean.startsWith("data:") || clean.startsWith("javascript:")) return
        val resolved = base?.resolve(clean)?.toString() ?: clean
        if ((resolved.startsWith("http://") || resolved.startsWith("https://")) && !target.containsKey(resolved)) {
            target[resolved] = hint
        }
    }

    private fun fetchSmallText(
        client: okhttp3.OkHttpClient,
        url: String,
        userAgent: String,
        referer: String,
        cookies: String,
        maxBytes: Int
    ): String? {
        return try {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent.ifBlank { AppSettings.DEFAULT_MOBILE_UA })
            if (referer.isNotBlank()) builder.header("Referer", referer)
            if (cookies.isNotBlank()) builder.header("Cookie", cookies)
            client.newCall(builder.get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val stream = resp.body?.byteStream() ?: return null
                val buffer = ByteArray(16 * 1024)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (total < maxBytes) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    val toWrite = minOf(read, maxBytes - total)
                    out.write(buffer, 0, toWrite)
                    total += toWrite
                }
                out.toString("UTF-8")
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

    fun parseTotalLength(contentRange: String?, contentLengthHeader: String?): Long {
        if (!contentRange.isNullOrBlank()) {
            // Example: bytes 0-0/104857600
            val slash = contentRange.substringAfter('/', "").trim()
            val total = slash.toLongOrNull()
            if (total != null && total > 0L) return total
        }
        val len = contentLengthHeader?.trim()?.toLongOrNull()
        return if (len != null && len > 0L) len else -1L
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
