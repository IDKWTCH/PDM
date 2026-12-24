package com.example.data.model

data class AppSettings(
    val globalSpeedLimitKbps: Long = 0L, // 0 = unlimited
    val defaultThreads: Int = 8,
    val maxConcurrentDownloads: Int = 3,
    val proxyMode: ProxyMode = ProxyMode.DIRECT,
    val proxyHost: String = "127.0.0.1",
    val proxyPort: Int = 10808,
    val proxyUsername: String = "",
    val proxyPassword: String = "",
    val wifiOnly: Boolean = false,
    val autoRetryEnabled: Boolean = true,
    val maxRetries: Int = 5,
    val autoExportToPublicDownloads: Boolean = true,
    val defaultUserAgent: String = DEFAULT_MOBILE_UA,
    val schedulerEnabled: Boolean = false,
    val scheduleStartHour: Int = 2,
    val scheduleStartMinute: Int = 0,
    val scheduleEndHour: Int = 7,
    val scheduleEndMinute: Int = 0,
    val autoPauseOutsideSchedule: Boolean = true,
    val smartClipboardDetection: Boolean = true,
    val keepScreenAwake: Boolean = false,
    val ytDlpBridgeUrl: String = "",
    val playerCacheMaxMb: Int = 1024, // 1 GB default streaming disk cache
    val playerCacheTtlDays: Int = 7, // 0 = never auto-expire
    val autoCheckUpdates: Boolean = true,
    val languageCode: String = "fa" // "fa" (Persian RTL) or "en" (English LTR)
) {
    val isPersian: Boolean get() = languageCode == "fa"

    companion object {
        const val DEFAULT_MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        const val DESKTOP_CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val FIREFOX_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:132.0) Gecko/20100101 Firefox/132.0"
        const val CURL_UA = "curl/8.10.1"
    }
}

data class ProxyConfig(
    val mode: ProxyMode,
    val host: String,
    val port: Int,
    val username: String = "",
    val password: String = ""
) {
    val displayLabel: String
        get() = when (mode) {
            ProxyMode.DIRECT -> "Direct"
            ProxyMode.SYSTEM -> "System"
            ProxyMode.HTTP -> "HTTP $host:$port"
            ProxyMode.SOCKS5 -> "SOCKS5 $host:$port"
        }
}

data class ProxyPreset(
    val nameFa: String,
    val nameEn: String,
    val mode: ProxyMode,
    val host: String,
    val port: Int
) {
    companion object {
        val ALL = listOf(
            ProxyPreset("V2Ray / Xray (SOCKS5)", "V2Ray / Xray (SOCKS5)", ProxyMode.SOCKS5, "127.0.0.1", 10808),
            ProxyPreset("V2Ray / Xray (HTTP)", "V2Ray / Xray (HTTP)", ProxyMode.HTTP, "127.0.0.1", 10809),
            ProxyPreset("NekoBox / Matsuri", "NekoBox / Matsuri", ProxyMode.SOCKS5, "127.0.0.1", 2080),
            ProxyPreset("Clash / Mihomo", "Clash / Mihomo", ProxyMode.HTTP, "127.0.0.1", 7890),
            ProxyPreset("Orbot / Tor (SOCKS5)", "Orbot / Tor (SOCKS5)", ProxyMode.SOCKS5, "127.0.0.1", 9050),
            ProxyPreset("Hiddify (Mixed)", "Hiddify (Mixed)", ProxyMode.HTTP, "127.0.0.1", 12334)
        )
    }
}
