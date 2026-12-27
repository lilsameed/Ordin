package com.example.notifications

import android.content.Context
import com.example.BuildConfig
import com.example.R
import com.example.storage.AppUpdateCheckResult
import com.example.storage.AppUpdateRepository
import com.example.storage.TimetableRepository
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking

/**
 * Handles instant Firebase Cloud Messaging push messages for:
 * 1. App update releases ([TOPIC_APP_UPDATES]): validates versionCode > BuildConfig.VERSION_CODE,
 *    stores release metadata, and shows a "New update available" notification even when Ordin
 *    is closed. Never auto-downloads APKs.
 * 2. Timetable and exam updates ([TOPIC_TIMETABLE_UPDATES]): syncs Firestore into Room,
 *    reschedules alarms, and shows a single schedule update notification.
 */
class OrdinMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        subscribeToAppUpdatesTopic()
        val enabled = getSharedPreferences("tu_timetable_prefs", Context.MODE_PRIVATE)
            .getBoolean("notif_updates_alert", true)
        syncTopicSubscription(enabled)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val appCtx = applicationContext
        val messageType = remoteMessage.data["type"].orEmpty()

        // 1. Handle app update push notification (independent of lecture alert toggle)
        if (messageType.equals("app_update", ignoreCase = true)) {
            handleAppUpdatePush(appCtx, remoteMessage.data)
            return
        }

        // 2. Handle timetable / exam schedule updates
        val repository = TimetableRepository(appCtx)
        val alertsEnabled = repository.notificationSettings.value.timetableUpdatesAlert

        val firestore = resolveFirestore(appCtx)
        var handledViaFirestore = false

        if (firestore != null) {
            handledViaFirestore = try {
                runBlocking {
                    repository.initialize(skipRemoteCheck = true)
                    val ttChanged = repository.checkFirestoreTimetableOnce(firestore)
                    val examChanged = repository.examRepository.syncFromRemoteIfAvailable(
                        firestore = firestore,
                        updatesAlertEnabled = alertsEnabled,
                        notifyIfNewVersion = true
                    )
                    if (ttChanged || examChanged) {
                        repository.rescheduleNotifications()
                    }
                    ttChanged || examChanged
                }
            } catch (_: Exception) {
                false
            }
        }

        // Fallback: if the push carried explicit display fields and Firestore sync did not
        // already post a notification, show the push notification directly.
        if (!handledViaFirestore && alertsEnabled) {
            val title = remoteMessage.data["title"]
                ?: remoteMessage.notification?.title
                ?: return
            val body = remoteMessage.data["body"]
                ?: remoteMessage.notification?.body
                ?: "A new schedule update is available. Tap to view."
            val isExam = messageType.equals("exam_updated", ignoreCase = true)
            val notificationId = if (isExam) {
                NotificationHelper.NOTIFICATION_ID_EXAM_UPDATED
            } else {
                NotificationHelper.NOTIFICATION_ID_TIMETABLE_UPDATED
            }
            val openTarget = if (isExam) {
                NotificationHelper.TARGET_EXAM_UPDATED
            } else {
                NotificationHelper.TARGET_TIMETABLE_UPDATED
            }
            NotificationHelper.sendImmediateNotification(
                context = appCtx,
                title = title,
                body = body,
                notificationId = notificationId,
                openTarget = openTarget
            )
        }
    }

    private fun handleAppUpdatePush(context: Context, data: Map<String, String>) {
        val repo = AppUpdateRepository()
        val currentVersionCode = BuildConfig.VERSION_CODE
        val firestore = resolveFirestore(context)

        // Prefer authoritative Firestore `app_config/android`, falling back to validated FCM data payload.
        val release = try {
            runBlocking {
                when (
                    val res = repo.checkLatestRelease(
                        context = context,
                        firestore = firestore,
                        currentVersionCode = currentVersionCode
                    )
                ) {
                    is AppUpdateCheckResult.UpdateAvailable -> res.info
                    AppUpdateCheckResult.UpToDate -> {
                        repo.clearAllUpdateStateAndFiles(context)
                        NotificationHelper.cancelUpdateNotifications(context)
                        null
                    }
                    is AppUpdateCheckResult.OfflineOrFailed -> parsePushReleaseFallback(data, currentVersionCode)
                }
            }
        } catch (_: Exception) {
            parsePushReleaseFallback(data, currentVersionCode)
        } ?: return

        if (release.latestVersionCode <= currentVersionCode) return

        // Save metadata only — never auto-download the APK!
        repo.saveLatestRelease(context, release)

        val todayKey = AppUpdateRepository.getLocalDateKey()
        if (repo.shouldSendNotificationToday(context, release.latestVersionCode, todayKey)) {
            NotificationHelper.showUpdateAvailableNotification(
                context = context,
                versionName = release.latestVersionName,
                fileSizeBytes = release.fileSizeBytes
            )
            repo.markNotifiedToday(context, release.latestVersionCode, todayKey)
        }
    }

    private fun parsePushReleaseFallback(
        data: Map<String, String>,
        currentVersionCode: Int
    ) = AppUpdateRepository.parseReleaseFields(
        versionCodeRaw = data["latestVersionCode"]?.toIntOrNull(),
        versionNameRaw = data["latestVersionName"],
        apkUrlRaw = data["apkUrl"],
        fileSizeRaw = data["fileSizeBytes"]?.toLongOrNull(),
        sha256Raw = data["sha256"],
        notesRaw = data["notes"].orEmpty()
    )?.takeIf { it.latestVersionCode > currentVersionCode }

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
        const val TOPIC_TIMETABLE_UPDATES = "timetable_updates"
        const val TOPIC_APP_UPDATES = "app_updates"

        fun subscribeToAppUpdatesTopic() {
            try {
                FirebaseMessaging.getInstance().subscribeToTopic(TOPIC_APP_UPDATES)
            } catch (_: Exception) {
                // Safely ignore in environments without Play Services / Robolectric
            }
        }

        fun syncTopicSubscription(enabled: Boolean) {
            try {
                val messaging = FirebaseMessaging.getInstance()
                if (enabled) {
                    messaging.subscribeToTopic(TOPIC_TIMETABLE_UPDATES)
                } else {
                    messaging.unsubscribeFromTopic(TOPIC_TIMETABLE_UPDATES)
                }
            } catch (_: Exception) {
                // Safely ignore in environments without Play Services / Robolectric
            }
        }
    }
}
