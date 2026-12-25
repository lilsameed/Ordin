package com.example.notifications

import android.content.Context
import com.example.R
import com.example.storage.TimetableRepository
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking

/**
 * Handles instant Firebase Cloud Messaging push messages for timetable and exam updates.
 * When the server/admin backend publishes a message to [TOPIC_TIMETABLE_UPDATES], this service
 * immediately syncs Firestore into Room, reschedules alarms, and shows a single notification
 * even when the app is closed.
 */
class OrdinMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val enabled = getSharedPreferences("tu_timetable_prefs", Context.MODE_PRIVATE)
            .getBoolean("notif_updates_alert", true)
        syncTopicSubscription(enabled)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val appCtx = applicationContext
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
            val type = remoteMessage.data["type"].orEmpty()
            val isExam = type.equals("exam_updated", ignoreCase = true)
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
