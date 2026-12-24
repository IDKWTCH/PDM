package com.example

import android.app.Application
import com.example.data.db.JetDmDatabase
import com.example.data.prefs.SettingsRepository
import com.example.engine.DownloadEngine
import com.example.engine.MediaCacheManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class JetDmApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: JetDmDatabase
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var downloadEngine: DownloadEngine
        private set
    lateinit var mediaCacheManager: MediaCacheManager
        private set

    override fun onCreate() {
        super.onCreate()
        database = JetDmDatabase.getInstance(this)
        settingsRepository = SettingsRepository(this)
        downloadEngine = DownloadEngine(
            context = this,
            dao = database.downloadDao(),
            settingsRepository = settingsRepository
        )
        mediaCacheManager = MediaCacheManager(this)

        // Initialize cache and prune expired entries based on user TTL on startup
        appScope.launch {
            val s = settingsRepository.settingsFlow.first()
            mediaCacheManager.pruneExpiredEntries(
                ttlDays = s.playerCacheTtlDays,
                maxMb = s.playerCacheMaxMb
            )
        }
    }
}
