package com.friday.assistant.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.friday.assistant.FridayApplication
import com.friday.assistant.R
import com.friday.assistant.core.voice.VoiceEngine
import com.friday.assistant.ui.chat.ChatVoiceActivity
import com.friday.assistant.ui.dashboard.MainDashboardActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground Assistant Service supporting optional wake-word standby ("Hey FRIDAY")
 * and background task continuity.
 */
class FridayAssistantService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification("FRIDAY Core Online • Listening standby"))

        val locator = FridayApplication.instance.locator
        scope.launch {
            val settings = locator.preferences.current()
            if (settings.wakeWordEnabled) {
                locator.voiceEngine.setCallback(object : VoiceEngine.VoiceCallback {
                    override fun onTranscript(text: String, isFinal: Boolean) {}

                    override fun onWakeWordDetected(phrase: String) {
                        val chatIntent = Intent(this@FridayAssistantService, ChatVoiceActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            putExtra(ChatVoiceActivity.EXTRA_START_LISTENING, true)
                        }
                        startActivity(chatIntent)
                    }

                    override fun onVoiceError(message: String) {}
                })
                locator.voiceEngine.startListening(wakeStandby = true)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainDashboardActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, FridayApplication.CHANNEL_ASSISTANT)
            .setContentTitle("FRIDAY OS")
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_friday_orb)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 1001
    }
}
