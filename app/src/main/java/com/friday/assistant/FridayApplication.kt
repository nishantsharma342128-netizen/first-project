package com.friday.assistant

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.friday.assistant.service.AutomationWorker
import java.util.concurrent.TimeUnit

class FridayApplication : Application() {

    lateinit var locator: ServiceLocator
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        locator = ServiceLocator(this)
        createNotificationChannels()
        scheduleBackgroundAutomationCheck()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channels = listOf(
                NotificationChannel(CHANNEL_ASSISTANT, "FRIDAY Core Service", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CHANNEL_REMINDERS, "FRIDAY Reminders & Alarms", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CHANNEL_TASKS, "Autonomous Task Updates", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CHANNEL_MEDIA, "FRIDAY Music Playback", NotificationManager.IMPORTANCE_LOW)
            )
            channels.forEach { nm.createNotificationChannel(it) }
        }
    }

    private fun scheduleBackgroundAutomationCheck() {
        val work = PeriodicWorkRequestBuilder<AutomationWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "friday_automation_tick",
            ExistingPeriodicWorkPolicy.KEEP,
            work
        )
    }

    companion object {
        const val CHANNEL_ASSISTANT = "friday_assistant"
        const val CHANNEL_REMINDERS = "friday_reminders"
        const val CHANNEL_TASKS = "friday_tasks"
        const val CHANNEL_MEDIA = "friday_media"

        lateinit var instance: FridayApplication
            private set
    }
}
