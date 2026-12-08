package com.salman.rcxggbot

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/**
 * Home-screen widget (v2 feature 18): total glory, bots online/total and
 * engine state at a glance. RemoteViews styling is the baked-in neon look
 * (widget_bg.xml). EngineService pushes fresh values on every stats tick
 * and on start/stop via [updateAll]; tapping the widget opens the app.
 */
class RcxWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val s = EngineState.stats
        ids.forEach { id ->
            manager.updateAppWidget(id, buildViews(context, s.glory, s.totalOnline, s.totalAccounts, s.running))
        }
    }

    companion object {
        private fun buildViews(
            context: Context, glory: Int, online: Int, total: Int, running: Boolean
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_rcx)
            views.setTextViewText(R.id.widget_glory, "Glory $glory")
            views.setTextViewText(
                R.id.widget_status,
                (if (running) "Engine running" else "Engine stopped") + " · Bots $online/$total"
            )
            val openIntent = PendingIntent.getActivity(
                context, 7,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_title, openIntent)
            views.setOnClickPendingIntent(R.id.widget_glory, openIntent)
            views.setOnClickPendingIntent(R.id.widget_status, openIntent)
            return views
        }

        /** Push the latest stats to every placed widget instance. Safe to
         *  call when no widget is placed (no-op). Never throws. */
        fun updateAll(context: Context, stats: StatsSnapshot) {
            try {
                val manager = AppWidgetManager.getInstance(context) ?: return
                val ids = manager.getAppWidgetIds(
                    ComponentName(context, RcxWidgetProvider::class.java)
                )
                if (ids.isEmpty()) return
                val views = buildViews(
                    context, stats.glory, stats.totalOnline, stats.totalAccounts, stats.running
                )
                ids.forEach { manager.updateAppWidget(it, views) }
            } catch (t: Throwable) {
                // Widget refresh must never take the engine service down.
            }
        }
    }
}
