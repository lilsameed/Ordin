package com.example.notifications

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.storage.TimetableRepository
import com.google.firebase.firestore.FirebaseFirestore
import java.util.concurrent.TimeUnit

/**
 * Periodic background worker (100% Spark free plan, zero Cloud Functions) that checks
 * Firestore for newly published timetable or exam date sheet updates while Ordin is closed.
 * Uses UpdateNotificationTracker to ensure each new version notifies at most once and never
 * notifies on first install.
 */
class TimetableUpdateWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val firestore = resolveFirestore(applicationContext) ?: return Result.success()

        return try {
            val repository = TimetableRepository(applicationContext)
            repository.initialize(skipRemoteCheck = true)

            val alertsEnabled = repository.notificationSettings.value.timetableUpdatesAlert

            // 1. Check timetableVersions/latest
            val ttChanged = repository.checkFirestoreTimetableOnce(firestore)

            // 2. Check examDateSheets/latest
            val examChanged = repository.examRepository.syncFromRemoteIfAvailable(
                firestore = firestore,
                updatesAlertEnabled = alertsEnabled,
                notifyIfNewVersion = true
            )

            // 3. Check holidays
            val holidaysChanged = repository.holidayRepository.syncFromRemoteIfAvailable(firestore)

            // 4. Check campus notice
            val noticeChanged = repository.campusNoticeRepository.syncFromRemoteIfAvailable(firestore)

            if (ttChanged || examChanged || holidaysChanged) {
                repository.rescheduleNotifications()
            }
            if (ttChanged || examChanged || holidaysChanged || noticeChanged) {
                com.example.widget.OrdinWidgetUpdater.updateAllSync(applicationContext)
            }

            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun resolveFirestore(context: Context): FirebaseFirestore? {
        return try {
            val dbId = context.getString(R.string.firestore_database_id)
            if (dbId.isNotBlank()) {
                FirebaseFirestore.getInstance(dbId)
            } else {
                FirebaseFirestore.getInstance()
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "ordin_timetable_exam_update_check"

        fun schedulePeriodicCheck(context: Context) {
            try {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()

                val request = PeriodicWorkRequestBuilder<TimetableUpdateWorker>(
                    15,
                    TimeUnit.MINUTES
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
                // Ignore in non-WorkManager test environments
            }
        }
    }
}
