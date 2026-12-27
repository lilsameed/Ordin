package com.example.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object NotificationHelper {

    const val CHANNEL_ID = "lecture_reminders"
    const val CHANNEL_NAME = "Lecture Reminders"

    const val UPDATE_CHANNEL_ID = "app_updates"
    const val UPDATE_CHANNEL_NAME = "App Updates"

    const val UPDATE_PROGRESS_CHANNEL_ID = "app_update_download_progress"
    const val UPDATE_PROGRESS_CHANNEL_NAME = "Update Downloads"

    const val EXTRA_OPEN_TARGET = "ordin_open_target"
    const val TARGET_TIMETABLE_UPDATED = "timetable_updated"
    const val TARGET_EXAM_UPDATED = "exam_updated"
    const val TARGET_APP_UPDATE = "app_update"
    const val TARGET_APP_UPDATE_INSTALL = "app_update_install"

    const val NOTIFICATION_ID_TIMETABLE_UPDATED = 888888
    const val NOTIFICATION_ID_EXAM_UPDATED = 888889
    const val NOTIFICATION_ID_APP_UPDATE = 888890
    const val NOTIFICATION_ID_APP_UPDATE_PROGRESS = 888891

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val lectureChannel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Reminders for upcoming lectures and timetable updates"
                enableVibration(true)
            }
            notificationManager.createNotificationChannel(lectureChannel)

            val updateChannel = NotificationChannel(
                UPDATE_CHANNEL_ID,
                UPDATE_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications when a new version of Ordin is available"
                enableVibration(true)
            }
            notificationManager.createNotificationChannel(updateChannel)

            val progressChannel = NotificationChannel(
                UPDATE_PROGRESS_CHANNEL_ID,
                UPDATE_PROGRESS_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Live progress bar while downloading an Ordin app update"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            notificationManager.createNotificationChannel(progressChannel)
        }
    }

    private const val ALARM_PREFS_NAME = "tu_alarm_registry"
    private const val KEY_SCHEDULED_IDS = "scheduled_alarm_ids"

    fun scheduleAll(context: Context, list: List<ScheduledNotification>) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        // Cancel EVERY previously scheduled alarm (including lecture alarms when entering exam mode)
        cancelAllPersisted(context)
        cancelAll(context, list)

        val newIds = mutableSetOf<String>()

        for (item in list) {
            val intent = Intent(context, AlarmReceiver::class.java).apply {
                putExtra("notification_id", item.id)
                putExtra("title", item.title)
                putExtra("body", item.body)
                putExtra("lecture_key", item.lectureKey)
            }

            val pendingIntent = PendingIntent.getBroadcast(
                context,
                item.id,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        item.fireAtMillis,
                        pendingIntent
                    )
                } else {
                    alarmManager.setExact(
                        AlarmManager.RTC_WAKEUP,
                        item.fireAtMillis,
                        pendingIntent
                    )
                }
            } catch (_: Exception) {
                // Fallback for missing exact alarm permission on Android 12+
                alarmManager.set(
                    AlarmManager.RTC_WAKEUP,
                    item.fireAtMillis,
                    pendingIntent
                )
            }
            newIds.add(item.id.toString())
        }

        context.getSharedPreferences(ALARM_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_SCHEDULED_IDS, newIds)
            .apply()
    }

    fun cancelAllPersisted(context: Context) {
        val prefs = context.getSharedPreferences(ALARM_PREFS_NAME, Context.MODE_PRIVATE)
        val storedIds = prefs.getStringSet(KEY_SCHEDULED_IDS, emptySet()).orEmpty()
        if (storedIds.isEmpty()) return

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (idStr in storedIds) {
            val id = idStr.toIntOrNull() ?: continue
            val intent = Intent(context, AlarmReceiver::class.java)
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                id,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pendingIntent != null) {
                alarmManager.cancel(pendingIntent)
                pendingIntent.cancel()
            }
        }
        prefs.edit().remove(KEY_SCHEDULED_IDS).apply()
    }

    fun getPersistedAlarmIds(context: Context): Set<Int> {
        val prefs = context.getSharedPreferences(ALARM_PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_SCHEDULED_IDS, emptySet())
            .orEmpty()
            .mapNotNull { it.toIntOrNull() }
            .toSet()
    }

    fun cancelAll(context: Context, list: List<ScheduledNotification>) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (item in list) {
            val intent = Intent(context, AlarmReceiver::class.java)
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                item.id,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pendingIntent != null) {
                alarmManager.cancel(pendingIntent)
                pendingIntent.cancel()
            }
        }
    }

    fun sendImmediateNotification(
        context: Context,
        title: String,
        body: String,
        notificationId: Int,
        lectureKey: String? = null,
        openTarget: String? = null
    ) {
        createNotificationChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (lectureKey != null) {
                putExtra("lecture_key", lectureKey)
            }
            if (openTarget != null) {
                putExtra(EXTRA_OPEN_TARGET, openTarget)
            }
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_logo)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        try {
            val notificationManager = NotificationManagerCompat.from(context)
            notificationManager.notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Permission missing
        }
    }

    fun scheduleTestNotification(context: Context, leadMinutes: Int) {
        val testFireAtMillis = System.currentTimeMillis() + 5000L // 5 seconds from now
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("notification_id", 999999)
            putExtra("title", "Next lecture in $leadMinutes min")
            putExtra("body", "Operating Systems (Lab) | Room Computer Lab (CL) | Mr. Najaf Ali Khan | 09:00 to 10:00")
            putExtra("lecture_key", "test_sample")
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            999999,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                testFireAtMillis,
                pendingIntent
            )
        } catch (_: Exception) {
            alarmManager.set(
                AlarmManager.RTC_WAKEUP,
                testFireAtMillis,
                pendingIntent
            )
        }
    }

    fun showUpdateAvailableNotification(
        context: Context,
        versionName: String,
        fileSizeBytes: Long
    ) {
        createNotificationChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_TARGET, TARGET_APP_UPDATE)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_APP_UPDATE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val sizeLabel = com.example.storage.AppUpdateRepository.formatMegabytes(fileSizeBytes)
        val body = "Ordin v$versionName ($sizeLabel) is available. Tap to view details and update."

        val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_logo)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle("New update available")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentPendingIntent)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_APP_UPDATE, notification)
        } catch (_: SecurityException) {
            // Notification permission denied; in-app dialog still works
        }
    }

    fun showUpdateReadyNotification(
        context: Context,
        versionName: String
    ) {
        createNotificationChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_TARGET, TARGET_APP_UPDATE_INSTALL)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_APP_UPDATE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = "Ordin v$versionName is verified and ready to install."
        val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_logo)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle("Download complete, tap to install")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentPendingIntent)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_APP_UPDATE, notification)
        } catch (_: SecurityException) {
            // Notification permission denied; in-app flow still works
        }
    }

    fun buildDownloadProgressNotification(
        context: Context,
        versionName: String,
        versionCode: Int,
        progressPercent: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long = 0L,
        verifying: Boolean = false
    ): android.app.Notification {
        createNotificationChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_TARGET, TARGET_APP_UPDATE)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_APP_UPDATE_PROGRESS,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(context, UpdateCancelReceiver::class.java).apply {
            action = UpdateCancelReceiver.ACTION_CANCEL_UPDATE_DOWNLOAD
            putExtra(UpdateCancelReceiver.EXTRA_VERSION_CODE, versionCode)
        }
        val cancelPendingIntent = PendingIntent.getBroadcast(
            context,
            NOTIFICATION_ID_APP_UPDATE_PROGRESS + 1,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val clampedPct = progressPercent.coerceIn(0, 100)
        val title = if (verifying) {
            "Verifying Ordin v$versionName…"
        } else {
            "Downloading Ordin v$versionName"
        }
        val downMb = com.example.storage.AppUpdateRepository.formatMegabytes(downloadedBytes)
        val totalMb = com.example.storage.AppUpdateRepository.formatMegabytes(totalBytes)
        val speedLabel = com.example.storage.AppUpdateRepository.formatSpeed(speedBytesPerSec)
        val detail = when {
            verifying -> "Checking download integrity"
            totalBytes > 0L && speedLabel.isNotBlank() -> "$downMb / $totalMb · $speedLabel"
            totalBytes > 0L -> "$downMb / $totalMb"
            else -> "Starting download…"
        }

        val smallIcon = if (verifying) {
            R.drawable.ic_stat_logo
        } else {
            android.R.drawable.stat_sys_download
        }

        val builder = NotificationCompat.Builder(context, UPDATE_PROGRESS_CHANNEL_ID)
            .setSmallIcon(smallIcon)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(title)
            .setContentText(detail)
            .setSubText(if (verifying) "Verifying" else "$clampedPct%")
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(contentPendingIntent)

        if (verifying) {
            builder.setProgress(0, 0, true)
        } else {
            builder.setProgress(100, clampedPct, totalBytes <= 0L)
            builder.addAction(
                0,
                context.getString(R.string.update_dialog_cancel),
                cancelPendingIntent
            )
        }

        return builder.build()
    }

    fun showDownloadProgressNotification(
        context: Context,
        versionName: String,
        versionCode: Int,
        progressPercent: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long = 0L,
        verifying: Boolean = false
    ) {
        try {
            val notification = buildDownloadProgressNotification(
                context = context,
                versionName = versionName,
                versionCode = versionCode,
                progressPercent = progressPercent,
                downloadedBytes = downloadedBytes,
                totalBytes = totalBytes,
                speedBytesPerSec = speedBytesPerSec,
                verifying = verifying
            )
            NotificationManagerCompat.from(context).notify(
                NOTIFICATION_ID_APP_UPDATE_PROGRESS,
                notification
            )
        } catch (_: SecurityException) {
            // Notification permission denied; in-app progress still works
        } catch (_: Exception) {
            // Ignore notification errors
        }
    }

    fun cancelDownloadProgressNotification(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_APP_UPDATE_PROGRESS)
        } catch (_: Exception) {
            // Ignore
        }
    }

    fun cancelUpdateNotifications(context: Context) {
        try {
            val nm = NotificationManagerCompat.from(context)
            nm.cancel(NOTIFICATION_ID_APP_UPDATE)
            nm.cancel(NOTIFICATION_ID_APP_UPDATE_PROGRESS)
        } catch (_: Exception) {
            // Ignore
        }
    }
}
