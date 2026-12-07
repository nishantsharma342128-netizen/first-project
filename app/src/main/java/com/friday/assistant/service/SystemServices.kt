package com.friday.assistant.service

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.friday.assistant.FridayApplication
import com.friday.assistant.R
import com.friday.assistant.data.local.entity.TaskLogEntity
import com.friday.assistant.ui.chat.ChatVoiceActivity
import com.friday.assistant.ui.dashboard.MainDashboardActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class FridayQuickTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            label = "FRIDAY AI"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, ChatVoiceActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(ChatVoiceActivity.EXTRA_START_LISTENING, true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(this, 10, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

class MusicPlaybackService : android.app.Service() {
    private var player: MediaPlayer? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_PLAY
        when (action) {
            ACTION_STOP -> {
                player?.stop()
                player?.release()
                player = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_PAUSE -> {
                if (player?.isPlaying == true) player?.pause() else player?.start()
            }
            ACTION_PLAY -> {
                val path = intent?.getStringExtra(EXTRA_TRACK_PATH).orEmpty()
                val title = intent?.getStringExtra(EXTRA_TRACK_TITLE) ?: "Audio Track"
                if (path.isNotBlank()) {
                    startForeground(
                        2001,
                        NotificationCompat.Builder(this, FridayApplication.CHANNEL_MEDIA)
                            .setContentTitle("FRIDAY Music")
                            .setContentText("Playing: $title")
                            .setSmallIcon(R.drawable.ic_friday_orb)
                            .build()
                    )
                    runCatching {
                        player?.release()
                        player = MediaPlayer().apply {
                            setDataSource(path)
                            prepare()
                            start()
                            setOnCompletionListener { stopSelf() }
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_PLAY = "com.friday.assistant.MEDIA_PLAY"
        const val ACTION_PAUSE = "com.friday.assistant.MEDIA_PAUSE"
        const val ACTION_STOP = "com.friday.assistant.MEDIA_STOP"
        const val EXTRA_TRACK_PATH = "track_path"
        const val EXTRA_TRACK_TITLE = "track_title"
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            CoroutineScope(Dispatchers.IO).launch {
                val settings = FridayApplication.instance.locator.preferences.current()
                if (settings.wakeWordEnabled) {
                    val svcIntent = Intent(context, FridayAssistantService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(svcIntent)
                    } else {
                        context.startService(svcIntent)
                    }
                }
            }
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title") ?: "FRIDAY Reminder"
        val body = intent.getStringExtra("body") ?: "Scheduled reminder triggered."
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainDashboardActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, FridayApplication.CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_friday_orb)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify((System.currentTimeMillis() % 10000).toInt(), notif)
        }
    }
}

class AutomationWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val locator = FridayApplication.instance.locator
        val rules = locator.database.automationDao().getEnabled()
        val now = System.currentTimeMillis()
        for (rule in rules) {
            val due = now - rule.lastRunAt >= rule.intervalMinutes * 60_000L
            if (!due) continue

            if (rule.requiresApproval) {
                locator.database.taskDao().insertLog(
                    TaskLogEntity(
                        taskId = "automation_${rule.id}",
                        stepName = rule.name,
                        level = "APPROVAL",
                        detail = "Scheduled automation '${rule.name}' is due and awaiting approval."
                    )
                )
                locator.database.automationDao().update(rule.copy(lastRunAt = now, lastStatus = "AWAITING_APPROVAL"))
            } else {
                val res = locator.aiBrain.completeTaskPrompt(
                    "You are FRIDAY Background Automation Runner.",
                    rule.actionPrompt,
                    taskCategory = "FAST_CHAT"
                )
                val status = if (res.isSuccess) "COMPLETED" else "FAILED"
                locator.database.automationDao().update(rule.copy(lastRunAt = now, lastStatus = status))
                locator.database.taskDao().insertLog(
                    TaskLogEntity(
                        taskId = "automation_${rule.id}",
                        stepName = rule.name,
                        level = if (res.isSuccess) "SUCCESS" else "ERROR",
                        detail = res.fold({ it.content.take(300) }, { it.message ?: "Error" })
                    )
                )
            }
        }
        return Result.success()
    }
}
