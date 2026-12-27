package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.BuildConfig
import com.example.storage.AppUpdateRepository
import com.example.widget.OrdinWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            val pendingResult = goAsync()
            val appContext = context.applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    NotificationHelper.createNotificationChannel(appContext)
                    if (action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                        val updateRepo = AppUpdateRepository()
                        val remaining = updateRepo.loadSavedRelease(appContext, BuildConfig.VERSION_CODE)
                        if (remaining == null) {
                            NotificationHelper.cancelUpdateNotifications(appContext)
                        }
                    }
                    AppUpdateCheckWorker.schedulePeriodicCheck(appContext)
                    OrdinWidgetUpdater.updateAllSync(appContext)
                } catch (_: Exception) {
                    // Keep boot receiver resilient even before first unlock
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}
