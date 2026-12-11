package com.botova.browser

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/**
 * Privacy-first native Android Home Screen Search Widget:
 * - Zero background telemetry, zero polling (updatePeriodMillis = 0).
 * - Direct Search, Voice (Microphone), and Lens-like Visual Search triggers.
 * - Dynamically displays "Search with <Engine>" whenever default search engine changes.
 */
class BotovaSearchWidgetProvider : AppWidgetProvider() {

    companion object {
        const val EXTRA_WIDGET_ACTION = "com.botova.browser.EXTRA_WIDGET_ACTION"
        const val ACTION_SEARCH = "search"
        const val ACTION_VOICE = "voice"
        const val ACTION_VISUAL_SEARCH = "visual_search"

        fun updateAll(context: Context) {
            try {
                val appCtx = context.applicationContext
                val manager = AppWidgetManager.getInstance(appCtx) ?: return
                val ids = manager.getAppWidgetIds(ComponentName(appCtx, BotovaSearchWidgetProvider::class.java))
                if (ids != null && ids.isNotEmpty()) {
                    for (id in ids) {
                        updateWidget(appCtx, manager, id)
                    }
                }
            } catch (_: Exception) {
            }
        }

        fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_botova_search)

            val prefs = try { PrefsManager(context.applicationContext) } catch (_: Exception) { null }
            val engineName = prefs?.activeSearchProvider?.displayName ?: "Privately"
            views.setTextViewText(R.id.widget_search_hint, "Search with $engineName")

            views.setOnClickPendingIntent(
                R.id.widget_search_area,
                buildLaunchIntent(context, ACTION_SEARCH, 1001 + widgetId)
            )
            views.setOnClickPendingIntent(
                R.id.widget_mic_btn,
                buildLaunchIntent(context, ACTION_VOICE, 2001 + widgetId)
            )
            views.setOnClickPendingIntent(
                R.id.widget_lens_btn,
                buildLaunchIntent(context, ACTION_VISUAL_SEARCH, 3001 + widgetId)
            )

            manager.updateAppWidget(widgetId, views)
        }

        private fun buildLaunchIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WIDGET_ACTION, action)
            }
            return PendingIntent.getActivity(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id)
        }
    }
}
