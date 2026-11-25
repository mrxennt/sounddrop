package com.sounddrop.app.imports

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.sounddrop.app.MainActivity
import com.sounddrop.app.SoundDropApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Keeps the process alive while an import is running and shows its progress.
 * Without this, Android may kill the app the moment the user switches back to
 * TikTok after sharing.
 */
class ImportService : Service() {

    private var collector: Job? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification("Preparing import…", 0f, true))

        val app = application as SoundDropApp
        if (collector == null) {
            collector = app.appScope.launch {
                app.imports.jobs.collectLatest { jobs -> onJobsChanged(jobs) }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        collector?.cancel()
        collector = null
        super.onDestroy()
    }

    private fun onJobsChanged(jobs: List<ImportManager.Job>) {
        val running = jobs.filter { it.isRunning }
        if (running.isEmpty()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        val primary = running.first()
        val text = when (primary.stage) {
            ImportManager.Stage.RESOLVING -> "Looking up the video…"
            ImportManager.Stage.DOWNLOADING -> "Downloading…"
            ImportManager.Stage.EXTRACTING -> "Saving the sound…"
            ImportManager.Stage.SAVING -> "Finishing up…"
            else -> "Working…"
        }
        val extra = if (running.size > 1) " (+${running.size - 1} more)" else ""
        val notification = buildNotification(
            "${primary.title ?: "New sound"} — $text$extra",
            primary.progress,
            primary.stage == ImportManager.Stage.RESOLVING
        )
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, notification)
    }

    private fun buildNotification(text: String, progress: Float, indeterminate: Boolean): Notification {
        val launch = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            this,
            1,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Saving a sound")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pending)
            .setProgress(100, (progress * 100).toInt().coerceIn(0, 100), indeterminate)
            .build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Imports",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Progress while a shared video is turned into a sound"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "sounddrop_imports"
        private const val NOTIFICATION_ID = 42

        /** Best effort: failure only costs the foreground protection, not the import. */
        fun start(context: Context) {
            runCatching {
                context.startService(Intent(context, ImportService::class.java))
            }
        }
    }
}
