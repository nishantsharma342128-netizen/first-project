package com.friday.assistant.service

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.friday.assistant.FridayApplication
import com.friday.assistant.R
import com.friday.assistant.ui.dashboard.MainDashboardActivity
import com.friday.assistant.core.creator.TimelineClip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps MP4 export running when Creator Studio is closed. */
class BackgroundVideoExportService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val uri = intent?.getStringExtra(EXTRA_URI).orEmpty()
        if (uri.isBlank()) { stopSelf(startId); return START_NOT_STICKY }
        val clip = TimelineClip(
            id = "background-export",
            uriString = uri,
            displayName = intent?.getStringExtra(EXTRA_NAME).orEmpty(),
            startMs = intent?.getLongExtra(EXTRA_START, 0L) ?: 0L,
            endMs = intent?.getLongExtra(EXTRA_END, 0L) ?: 0L,
            totalDurationMs = intent?.getLongExtra(EXTRA_TOTAL, 0L) ?: 0L
        )
        startForeground(NOTIFICATION_ID, notification("Preparing MP4 export…", true))
        scope.launch {
            try {
                val result = FridayApplication.instance.locator.creatorStudio.exportTrimmedMp4(clip)
                result.fold(
                    onSuccess = { file -> notificationDone("Video export complete", file.absolutePath) },
                    onFailure = { error -> notificationDone("Video export failed", error.message ?: "Unknown error") }
                )
            } catch (t: Throwable) {
                notificationDone("Video export failed", t.message ?: "Unknown error")
            } finally {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(message: String, ongoing: Boolean) =
        NotificationCompat.Builder(this, FridayApplication.CHANNEL_TASKS)
            .setSmallIcon(R.drawable.ic_friday_orb)
            .setContentTitle("KAREN • Video Editor")
            .setContentText(message)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setContentIntent(PendingIntent.getActivity(this, 9301,
                Intent(this, MainDashboardActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build()

    private fun notificationDone(title: String, detail: String) {
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID,
            NotificationCompat.Builder(this, FridayApplication.CHANNEL_TASKS)
                .setSmallIcon(R.drawable.ic_friday_orb)
                .setContentTitle(title)
                .setContentText(detail.take(160))
                .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
                .setAutoCancel(true)
                .setOngoing(false)
                .build())
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        const val EXTRA_URI = "uri"
        const val EXTRA_NAME = "name"
        const val EXTRA_START = "start"
        const val EXTRA_END = "end"
        const val EXTRA_TOTAL = "total"
        const val NOTIFICATION_ID = 9302
    }
}
