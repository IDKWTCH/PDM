package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.JetDmApplication
import com.example.MainActivity
import com.example.R
import com.example.data.model.DownloadStatus
import com.example.engine.FileExportHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? JetDmApplication ?: return START_NOT_STICKY
        when (intent?.action) {
            ACTION_PAUSE_ALL -> {
                app.downloadEngine.pauseAll()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESUME_ALL -> {
                app.downloadEngine.resumeAll()
            }
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val currentSpeed = app.downloadEngine.totalSpeedBytesPerSec.value
        val currentActive = app.downloadEngine.activeCount.value.coerceAtLeast(1)
        val initialNotification = buildNotification(
            activeCount = currentActive,
            speedText = FileExportHelper.formatSpeed(currentSpeed),
            progressPercent = -1,
            activeName = "JetDM"
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                initialNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }

        if (observerJob?.isActive != true) {
            observeDownloads(app)
        }
        return START_STICKY
    }

    private fun observeDownloads(app: JetDmApplication) {
        observerJob?.cancel()
        observerJob = serviceScope.launch {
            combine(
                app.database.downloadDao().observeAll(),
                app.downloadEngine.totalSpeedBytesPerSec
            ) { tasks, speed ->
                tasks to speed
            }.collect { (tasks, speed) ->
                val active = tasks.filter {
                    it.statusEnum in setOf(
                        DownloadStatus.DOWNLOADING,
                        DownloadStatus.ANALYZING,
                        DownloadStatus.MERGING
                    )
                }
                if (active.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collect
                }
                val knownProgressTasks = active.filter {
                    (it.isHlsStream && it.hlsTotalSegments > 0) || it.totalBytes > 0L
                }
                val avgProgress = if (knownProgressTasks.isNotEmpty()) {
                    (knownProgressTasks.map { it.progressFraction }.average() * 100).toInt().coerceIn(0, 100)
                } else {
                    -1
                }
                val firstTitle = active.first().fileName
                val notif = buildNotification(
                    activeCount = active.size,
                    speedText = FileExportHelper.formatSpeed(speed),
                    progressPercent = avgProgress,
                    activeName = firstTitle
                )
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIFICATION_ID, notif)
            }
        }
    }

    private fun buildNotification(
        activeCount: Int,
        speedText: String,
        progressPercent: Int,
        activeName: String
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DownloadForegroundService::class.java).setAction(ACTION_PAUSE_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("JetDM • $activeCount فعال • $speedText")
            .setContentText(activeName)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(
                android.R.drawable.ic_media_pause,
                getString(R.string.action_pause_all),
                pauseIntent
            )

        if (progressPercent in 0..100) {
            builder.setProgress(100, progressPercent, false)
        } else {
            builder.setProgress(100, 0, true)
        }
        return builder.build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "jetdm_downloads_channel"
        private const val NOTIFICATION_ID = 4401
        const val ACTION_START = "com.example.jetdm.START"
        const val ACTION_STOP = "com.example.jetdm.STOP"
        const val ACTION_PAUSE_ALL = "com.example.jetdm.PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.example.jetdm.RESUME_ALL"

        fun startOrUpdate(context: Context) {
            runCatching {
                val intent = Intent(context, DownloadForegroundService::class.java).setAction(ACTION_START)
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                val intent = Intent(context, DownloadForegroundService::class.java)
                context.stopService(intent)
            }
        }
    }
}
