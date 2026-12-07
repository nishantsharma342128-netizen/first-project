package com.friday.assistant.service

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.friday.assistant.FridayApplication
import com.friday.assistant.R
import com.friday.assistant.core.coding.EdithCodingAgent
import com.friday.assistant.core.webstudio.WebsiteStudioEngine
import com.friday.assistant.ui.dashboard.MainDashboardActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Foreground task runner for app and website generation. */
class BackgroundBuildService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) return START_NOT_STICKY
        val action = intent?.action ?: return START_NOT_STICKY
        running = true
        startForeground(NOTIFICATION_ID, buildNotification("Preparing project…", 5, true))
        scope.launch {
            try {
                val locator = FridayApplication.instance.locator
                if (action == ACTION_APP) {
                    val name = intent.getStringExtra(EXTRA_NAME).orEmpty().ifBlank { "KarenApp" }
                    val pkg = intent.getStringExtra(EXTRA_PACKAGE).orEmpty().ifBlank { "com.karen.generatedapp" }
                    val spec = intent.getStringExtra(EXTRA_SPEC).orEmpty()
                    val template = EdithCodingAgent.AppTemplate.values().getOrElse(intent.getIntExtra(EXTRA_TEMPLATE, 0)) {
                        EdithCodingAgent.AppTemplate.MATERIAL_UTILITY
                    }
                    notifyProgress("Creating Android project structure…", 20)
                    val report = locator.codingAgent.createAndroidAppProject(name, pkg, spec, template)
                    notifyProgress("AI generation and validation complete…", 90)
                    val details = "Files: " + report.filesCreated.size +
                        " • Errors: " + report.validationIssues.count { it.severity == "ERROR" } +
                        " • ZIP: " + (report.zipFile?.absolutePath ?: "not exported") +
                        " • CodeAssist ZIP: " + (report.codeAssistZipFile?.absolutePath ?: "not exported")
                    finishNotification("App project ready: " + name, details)
                } else if (action == ACTION_WEBSITE) {
                    val name = intent.getStringExtra(EXTRA_NAME).orEmpty().ifBlank { "KarenWebsite" }
                    val desc = intent.getStringExtra(EXTRA_DESC).orEmpty()
                    val seo = intent.getStringExtra(EXTRA_SEO).orEmpty()
                    val template = WebsiteStudioEngine.SiteTemplate.values().getOrElse(intent.getIntExtra(EXTRA_TEMPLATE, 0)) {
                        WebsiteStudioEngine.SiteTemplate.values().first()
                    }
                    notifyProgress("Generating website and SEO files…", 25)
                    val result = locator.websiteStudio.createWebsite(name, desc, seo, template)
                    result.fold(
                        onSuccess = { project -> finishNotification("Website ready: " + name, project.rootPath) },
                        onFailure = { throw it }
                    )
                } else {
                    finishNotification("Unknown KAREN task", "No supported build action was supplied.")
                }
            } catch (error: Throwable) {
                finishNotification("KAREN build failed", error.message ?: "Unknown error")
            } finally {
                running = false
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(message: String, progress: Int, ongoing: Boolean) =
        NotificationCompat.Builder(this, FridayApplication.CHANNEL_TASKS)
            .setSmallIcon(R.drawable.ic_friday_orb)
            .setContentTitle("KAREN • Background builder")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setProgress(100, progress, false)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setContentIntent(PendingIntent.getActivity(this, 8801,
                Intent(this, MainDashboardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build()

    private fun notifyProgress(message: String, progress: Int) {
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification(message, progress, true))
    }

    private fun finishNotification(title: String, details: String) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        val done = NotificationCompat.Builder(this, FridayApplication.CHANNEL_TASKS)
            .setSmallIcon(R.drawable.ic_friday_orb)
            .setContentTitle(title)
            .setContentText(details.take(160))
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(PendingIntent.getActivity(this, 8802,
                Intent(this, MainDashboardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build()
        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, done)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_APP = "com.friday.assistant.BUILD_APP_BACKGROUND"
        const val ACTION_WEBSITE = "com.friday.assistant.BUILD_WEBSITE_BACKGROUND"
        const val EXTRA_NAME = "name"
        const val EXTRA_PACKAGE = "package"
        const val EXTRA_SPEC = "spec"
        const val EXTRA_DESC = "description"
        const val EXTRA_SEO = "seo"
        const val EXTRA_TEMPLATE = "template"
        const val NOTIFICATION_ID = 8820
    }
}
