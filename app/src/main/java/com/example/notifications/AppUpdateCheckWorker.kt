package com.example.notifications

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.BuildConfig
import com.example.storage.AppUpdateCheckResult
import com.example.storage.AppUpdateRepository
import java.util.concurrent.TimeUnit

/**
 * Periodic background worker (WorkManager) that checks Firebase (`app_config/android`)
 * for newer releases even when Ordin is closed, sends at most one "New update available"
 * notification per calendar day (or immediately when an even newer version arrives),
 * and cleans up old files & reminders as soon as the app is updated.
 *
 * Never downloads APKs automatically.
 */
class AppUpdateCheckWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val repo = AppUpdateRepository()
        val currentCode = BuildConfig.VERSION_CODE

        // If the app has already been updated since the last stored release, clean everything up.
        repo.loadSavedRelease(applicationContext, currentCode)

        val result = repo.checkLatestRelease(
            context = applicationContext,
            firestore = null,
            currentVersionCode = currentCode
        )

        return when (result) {
            is AppUpdateCheckResult.UpdateAvailable -> {
                val release = result.info
                repo.saveLatestRelease(applicationContext, release)

                val todayKey = AppUpdateRepository.getLocalDateKey()
                if (repo.shouldSendNotificationToday(applicationContext, release.latestVersionCode, todayKey)) {
                    NotificationHelper.showUpdateAvailableNotification(
                        context = applicationContext,
                        versionName = release.latestVersionName,
                        fileSizeBytes = release.fileSizeBytes
                    )
                    repo.markNotifiedToday(applicationContext, release.latestVersionCode, todayKey)
                }
                Result.success()
            }

            AppUpdateCheckResult.UpToDate -> {
                repo.clearAllUpdateStateAndFiles(applicationContext)
                NotificationHelper.cancelUpdateNotifications(applicationContext)
                Result.success()
            }

            is AppUpdateCheckResult.OfflineOrFailed -> {
                // If offline but we already know a newer release exists, honor the daily reminder
                // once a new calendar day starts (without downloading anything).
                val saved = repo.loadSavedRelease(applicationContext, currentCode)
                if (saved != null) {
                    val todayKey = AppUpdateRepository.getLocalDateKey()
                    if (repo.shouldSendNotificationToday(applicationContext, saved.latestVersionCode, todayKey)) {
                        NotificationHelper.showUpdateAvailableNotification(
                            context = applicationContext,
                            versionName = saved.latestVersionName,
                            fileSizeBytes = saved.fileSizeBytes
                        )
                        repo.markNotifiedToday(applicationContext, saved.latestVersionCode, todayKey)
                    }
                }
                Result.success()
            }
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "ordin_app_update_periodic_check"

        fun schedulePeriodicCheck(context: Context) {
            try {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()

                val request = PeriodicWorkRequestBuilder<AppUpdateCheckWorker>(
                    6,
                    TimeUnit.HOURS
                )
                    .setConstraints(constraints)
                    .build()

                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniquePeriodicWork(
                        UNIQUE_WORK_NAME,
                        ExistingPeriodicWorkPolicy.KEEP,
                        request
                    )
            } catch (_: Exception) {
                // Ignore in test environments without WorkManager initialized
            }
        }

        fun cancelPeriodicCheck(context: Context) {
            try {
                WorkManager.getInstance(context.applicationContext)
                    .cancelUniqueWork(UNIQUE_WORK_NAME)
            } catch (_: Exception) {
                // Ignore
            }
        }
    }
}
