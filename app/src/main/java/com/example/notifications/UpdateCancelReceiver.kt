package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager
import com.example.storage.AppUpdateRepository

/**
 * Handles tapping "Cancel" directly from the ongoing update download notification:
 * immediately stops the WorkManager download, deletes partial files, dismisses the
 * notification, and counts the cancellation as "Later" for today.
 */
class UpdateCancelReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CANCEL_UPDATE_DOWNLOAD) return
        val appContext = context.applicationContext
        val versionCode = intent.getIntExtra(EXTRA_VERSION_CODE, 0)

        try {
            WorkManager.getInstance(appContext)
                .cancelUniqueWork(ApkDownloadWorker.UNIQUE_WORK_NAME)
        } catch (_: Exception) {
            // Ignore
        }

        val repo = AppUpdateRepository()
        repo.deletePartialDownloads(appContext)
        if (versionCode > 0) {
            repo.markDismissedToday(appContext, versionCode)
        }
        NotificationHelper.cancelDownloadProgressNotification(appContext)
    }

    companion object {
        const val ACTION_CANCEL_UPDATE_DOWNLOAD = "com.example.ordin.ACTION_CANCEL_UPDATE_DOWNLOAD"
        const val EXTRA_VERSION_CODE = "extra_update_version_code"
    }
}
