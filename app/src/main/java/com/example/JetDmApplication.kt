package com.example

import android.app.Application
import com.example.data.db.JetDmDatabase
import com.example.data.prefs.SettingsRepository
import com.example.engine.DownloadEngine

class JetDmApplication : Application() {
    lateinit var database: JetDmDatabase
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var downloadEngine: DownloadEngine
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
    }
}
