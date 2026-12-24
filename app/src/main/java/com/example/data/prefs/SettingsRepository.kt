package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppSettings
import com.example.data.model.ProxyMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "jetdm_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val GLOBAL_SPEED_LIMIT_KBPS = longPreferencesKey("global_speed_limit_kbps")
        val DEFAULT_THREADS = intPreferencesKey("default_threads")
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent")
        val PROXY_MODE = stringPreferencesKey("proxy_mode")
        val PROXY_HOST = stringPreferencesKey("proxy_host")
        val PROXY_PORT = intPreferencesKey("proxy_port")
        val PROXY_USER = stringPreferencesKey("proxy_user")
        val PROXY_PASS = stringPreferencesKey("proxy_pass")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val AUTO_RETRY = booleanPreferencesKey("auto_retry")
        val MAX_RETRIES = intPreferencesKey("max_retries")
        val AUTO_EXPORT_PUBLIC = booleanPreferencesKey("auto_export_public")
        val DEFAULT_USER_AGENT = stringPreferencesKey("default_user_agent")
        val SCHEDULER_ENABLED = booleanPreferencesKey("scheduler_enabled")
        val SCHEDULE_START_HOUR = intPreferencesKey("schedule_start_hour")
        val SCHEDULE_START_MINUTE = intPreferencesKey("schedule_start_minute")
        val SCHEDULE_END_HOUR = intPreferencesKey("schedule_end_hour")
        val SCHEDULE_END_MINUTE = intPreferencesKey("schedule_end_minute")
        val AUTO_PAUSE_OUTSIDE = booleanPreferencesKey("auto_pause_outside")
        val SMART_CLIPBOARD = booleanPreferencesKey("smart_clipboard")
        val KEEP_SCREEN_AWAKE = booleanPreferencesKey("keep_screen_awake")
        val YT_DLP_BRIDGE_URL = stringPreferencesKey("yt_dlp_bridge_url")
        val PLAYER_CACHE_MAX_MB = intPreferencesKey("player_cache_max_mb")
        val PLAYER_CACHE_TTL_DAYS = intPreferencesKey("player_cache_ttl_days")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val LANGUAGE_CODE = stringPreferencesKey("language_code")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val mode = prefs[Keys.PROXY_MODE]?.let {
            runCatching { ProxyMode.valueOf(it) }.getOrNull()
        } ?: ProxyMode.DIRECT

        AppSettings(
            globalSpeedLimitKbps = prefs[Keys.GLOBAL_SPEED_LIMIT_KBPS] ?: 0L,
            defaultThreads = (prefs[Keys.DEFAULT_THREADS] ?: 8).coerceIn(1, 16),
            maxConcurrentDownloads = (prefs[Keys.MAX_CONCURRENT] ?: 3).coerceIn(1, 8),
            proxyMode = mode,
            proxyHost = prefs[Keys.PROXY_HOST] ?: "127.0.0.1",
            proxyPort = prefs[Keys.PROXY_PORT] ?: 10808,
            proxyUsername = prefs[Keys.PROXY_USER] ?: "",
            proxyPassword = prefs[Keys.PROXY_PASS] ?: "",
            wifiOnly = prefs[Keys.WIFI_ONLY] ?: false,
            autoRetryEnabled = prefs[Keys.AUTO_RETRY] ?: true,
            maxRetries = (prefs[Keys.MAX_RETRIES] ?: 5).coerceIn(0, 20),
            autoExportToPublicDownloads = prefs[Keys.AUTO_EXPORT_PUBLIC] ?: true,
            defaultUserAgent = prefs[Keys.DEFAULT_USER_AGENT] ?: AppSettings.DEFAULT_MOBILE_UA,
            schedulerEnabled = prefs[Keys.SCHEDULER_ENABLED] ?: false,
            scheduleStartHour = prefs[Keys.SCHEDULE_START_HOUR] ?: 2,
            scheduleStartMinute = prefs[Keys.SCHEDULE_START_MINUTE] ?: 0,
            scheduleEndHour = prefs[Keys.SCHEDULE_END_HOUR] ?: 7,
            scheduleEndMinute = prefs[Keys.SCHEDULE_END_MINUTE] ?: 0,
            autoPauseOutsideSchedule = prefs[Keys.AUTO_PAUSE_OUTSIDE] ?: true,
            smartClipboardDetection = prefs[Keys.SMART_CLIPBOARD] ?: true,
            keepScreenAwake = prefs[Keys.KEEP_SCREEN_AWAKE] ?: false,
            ytDlpBridgeUrl = prefs[Keys.YT_DLP_BRIDGE_URL] ?: "",
            playerCacheMaxMb = (prefs[Keys.PLAYER_CACHE_MAX_MB] ?: 1024).coerceIn(128, 16384),
            playerCacheTtlDays = (prefs[Keys.PLAYER_CACHE_TTL_DAYS] ?: 7).coerceIn(0, 365),
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            languageCode = prefs[Keys.LANGUAGE_CODE] ?: "fa"
        )
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = AppSettings(
                globalSpeedLimitKbps = prefs[Keys.GLOBAL_SPEED_LIMIT_KBPS] ?: 0L,
                defaultThreads = prefs[Keys.DEFAULT_THREADS] ?: 8,
                maxConcurrentDownloads = prefs[Keys.MAX_CONCURRENT] ?: 3,
                proxyMode = prefs[Keys.PROXY_MODE]?.let { runCatching { ProxyMode.valueOf(it) }.getOrNull() } ?: ProxyMode.DIRECT,
                proxyHost = prefs[Keys.PROXY_HOST] ?: "127.0.0.1",
                proxyPort = prefs[Keys.PROXY_PORT] ?: 10808,
                proxyUsername = prefs[Keys.PROXY_USER] ?: "",
                proxyPassword = prefs[Keys.PROXY_PASS] ?: "",
                wifiOnly = prefs[Keys.WIFI_ONLY] ?: false,
                autoRetryEnabled = prefs[Keys.AUTO_RETRY] ?: true,
                maxRetries = prefs[Keys.MAX_RETRIES] ?: 5,
                autoExportToPublicDownloads = prefs[Keys.AUTO_EXPORT_PUBLIC] ?: true,
                defaultUserAgent = prefs[Keys.DEFAULT_USER_AGENT] ?: AppSettings.DEFAULT_MOBILE_UA,
                schedulerEnabled = prefs[Keys.SCHEDULER_ENABLED] ?: false,
                scheduleStartHour = prefs[Keys.SCHEDULE_START_HOUR] ?: 2,
                scheduleStartMinute = prefs[Keys.SCHEDULE_START_MINUTE] ?: 0,
                scheduleEndHour = prefs[Keys.SCHEDULE_END_HOUR] ?: 7,
                scheduleEndMinute = prefs[Keys.SCHEDULE_END_MINUTE] ?: 0,
                autoPauseOutsideSchedule = prefs[Keys.AUTO_PAUSE_OUTSIDE] ?: true,
                smartClipboardDetection = prefs[Keys.SMART_CLIPBOARD] ?: true,
                keepScreenAwake = prefs[Keys.KEEP_SCREEN_AWAKE] ?: false,
                ytDlpBridgeUrl = prefs[Keys.YT_DLP_BRIDGE_URL] ?: "",
                playerCacheMaxMb = (prefs[Keys.PLAYER_CACHE_MAX_MB] ?: 1024).coerceIn(128, 16384),
                playerCacheTtlDays = (prefs[Keys.PLAYER_CACHE_TTL_DAYS] ?: 7).coerceIn(0, 365),
                autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
                languageCode = prefs[Keys.LANGUAGE_CODE] ?: "fa"
            )
            val updated = transform(current)
            prefs[Keys.GLOBAL_SPEED_LIMIT_KBPS] = updated.globalSpeedLimitKbps.coerceAtLeast(0L)
            prefs[Keys.DEFAULT_THREADS] = updated.defaultThreads.coerceIn(1, 16)
            prefs[Keys.MAX_CONCURRENT] = updated.maxConcurrentDownloads.coerceIn(1, 8)
            prefs[Keys.PROXY_MODE] = updated.proxyMode.name
            prefs[Keys.PROXY_HOST] = updated.proxyHost.trim()
            prefs[Keys.PROXY_PORT] = updated.proxyPort.coerceIn(1, 65535)
            prefs[Keys.PROXY_USER] = updated.proxyUsername
            prefs[Keys.PROXY_PASS] = updated.proxyPassword
            prefs[Keys.WIFI_ONLY] = updated.wifiOnly
            prefs[Keys.AUTO_RETRY] = updated.autoRetryEnabled
            prefs[Keys.MAX_RETRIES] = updated.maxRetries.coerceIn(0, 20)
            prefs[Keys.AUTO_EXPORT_PUBLIC] = updated.autoExportToPublicDownloads
            prefs[Keys.DEFAULT_USER_AGENT] = updated.defaultUserAgent
            prefs[Keys.SCHEDULER_ENABLED] = updated.schedulerEnabled
            prefs[Keys.SCHEDULE_START_HOUR] = updated.scheduleStartHour.coerceIn(0, 23)
            prefs[Keys.SCHEDULE_START_MINUTE] = updated.scheduleStartMinute.coerceIn(0, 59)
            prefs[Keys.SCHEDULE_END_HOUR] = updated.scheduleEndHour.coerceIn(0, 23)
            prefs[Keys.SCHEDULE_END_MINUTE] = updated.scheduleEndMinute.coerceIn(0, 59)
            prefs[Keys.AUTO_PAUSE_OUTSIDE] = updated.autoPauseOutsideSchedule
            prefs[Keys.SMART_CLIPBOARD] = updated.smartClipboardDetection
            prefs[Keys.KEEP_SCREEN_AWAKE] = updated.keepScreenAwake
            prefs[Keys.YT_DLP_BRIDGE_URL] = updated.ytDlpBridgeUrl.trim()
            prefs[Keys.PLAYER_CACHE_MAX_MB] = updated.playerCacheMaxMb.coerceIn(128, 16384)
            prefs[Keys.PLAYER_CACHE_TTL_DAYS] = updated.playerCacheTtlDays.coerceIn(0, 365)
            prefs[Keys.AUTO_CHECK_UPDATES] = updated.autoCheckUpdates
            prefs[Keys.LANGUAGE_CODE] = updated.languageCode
        }
    }
}
