package com.example.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Freely resizable Ordin Home Screen Widget provider (2x1 up to max phone size).
 * Passes live newOptions immediately on resize and uses goAsync() so storage reads
 * complete cleanly off the main thread.
 */
class OrdinWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        runWidgetUpdate(context, appWidgetIds, emptyMap())
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        runWidgetUpdate(context, intArrayOf(appWidgetId), mapOf(appWidgetId to newOptions))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH ||
            intent.action == Intent.ACTION_TIME_CHANGED ||
            intent.action == Intent.ACTION_TIMEZONE_CHANGED ||
            intent.action == Intent.ACTION_DATE_CHANGED
        ) {
            runWidgetUpdate(context, null, emptyMap())
        }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        OrdinWidgetUpdater.cancelScheduledRefresh(context)
    }

    private fun runWidgetUpdate(
        context: Context,
        widgetIds: IntArray?,
        optionsOverrides: Map<Int, Bundle>
    ) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                OrdinWidgetUpdater.updateAllSync(appContext, widgetIds, optionsOverrides)
            } catch (_: Exception) {
                // Keep widget resilient even if storage is initializing
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.example.ordin.widget.ACTION_REFRESH"
    }
}
