package com.echomind.app.quickaccess

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.echomind.app.MainActivity
import com.echomind.app.R

/**
 * Minimal home screen widget offering 1-tap launch into 10 / 15 / 20 minute voice sessions.
 */
class EchoMindWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (id in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_echomind)
            views.setOnClickPendingIntent(R.id.btn_widget_5, launchIntent(context, 5, 4005))
            views.setOnClickPendingIntent(R.id.btn_widget_10, launchIntent(context, 10, 4010))
            views.setOnClickPendingIntent(R.id.btn_widget_15, launchIntent(context, 15, 4015))
            views.setOnClickPendingIntent(R.id.btn_widget_20, launchIntent(context, 20, 4020))
            appWidgetManager.updateAppWidget(id, views)
        }
    }

    private fun launchIntent(context: Context, minutes: Int, reqCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_AUTO_START_MINUTES, minutes)
        }
        return PendingIntent.getActivity(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
