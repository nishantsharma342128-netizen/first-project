package com.friday.assistant.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.friday.assistant.R
import com.friday.assistant.ui.chat.ChatVoiceActivity
import com.friday.assistant.ui.dashboard.MainDashboardActivity

class FridayWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_friday)

            val dashIntent = PendingIntent.getActivity(
                context, 1,
                Intent(context, MainDashboardActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val voiceIntent = PendingIntent.getActivity(
                context, 2,
                Intent(context, ChatVoiceActivity::class.java).putExtra(ChatVoiceActivity.EXTRA_START_LISTENING, true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            views.setOnClickPendingIntent(R.id.widgetOrbIcon, dashIntent)
            views.setOnClickPendingIntent(R.id.widgetMicBtn, voiceIntent)
            views.setOnClickPendingIntent(R.id.widgetSubtitle, voiceIntent)

            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }
}
