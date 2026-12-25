package com.example.notifications

import android.content.Context

/**
 * Tracks the last seen published versions for timetable and exam date sheet updates so that:
 * 1. First install / first sync records a silent baseline without firing a notification.
 * 2. Every genuinely new published (or restored) version fires at most ONE notification,
 *    even when both the foreground Firestore listener and periodic WorkManager check see it.
 */
object UpdateNotificationTracker {

    private const val PREFS_NAME = "tu_update_notif_tracker"
    private const val KEY_TIMETABLE_VERSION_KEY = "last_seen_timetable_version_key"
    private const val KEY_TIMETABLE_UPDATED_AT = "last_seen_timetable_updated_at"
    private const val KEY_EXAM_VERSION_KEY = "last_seen_exam_version_key"
    private const val KEY_EXAM_UPDATED_AT = "last_seen_exam_updated_at"
    private const val EMPTY_CONFIRMED_KEY = "__EMPTY_CONFIRMED__"

    @Synchronized
    fun markTimetableEmptyConfirmed(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TIMETABLE_VERSION_KEY, EMPTY_CONFIRMED_KEY)
            .remove(KEY_TIMETABLE_UPDATED_AT)
            .apply()
    }

    @Synchronized
    fun markExamEmptyConfirmed(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_EXAM_VERSION_KEY, EMPTY_CONFIRMED_KEY)
            .remove(KEY_EXAM_UPDATED_AT)
            .apply()
    }

    @Synchronized
    fun recordAndShouldNotifyTimetable(
        context: Context,
        versionKey: String,
        updatedAtMillis: Long,
        existingBaselineUpdatedAtMillis: Long = 0L
    ): Boolean {
        return recordAndShouldNotify(
            context = context,
            keyPref = KEY_TIMETABLE_VERSION_KEY,
            timePref = KEY_TIMETABLE_UPDATED_AT,
            versionKey = versionKey,
            updatedAtMillis = updatedAtMillis,
            existingBaselineUpdatedAtMillis = existingBaselineUpdatedAtMillis
        )
    }

    @Synchronized
    fun recordAndShouldNotifyExam(
        context: Context,
        versionKey: String,
        updatedAtMillis: Long,
        existingBaselineUpdatedAtMillis: Long = 0L
    ): Boolean {
        return recordAndShouldNotify(
            context = context,
            keyPref = KEY_EXAM_VERSION_KEY,
            timePref = KEY_EXAM_UPDATED_AT,
            versionKey = versionKey,
            updatedAtMillis = updatedAtMillis,
            existingBaselineUpdatedAtMillis = existingBaselineUpdatedAtMillis
        )
    }

    private fun recordAndShouldNotify(
        context: Context,
        keyPref: String,
        timePref: String,
        versionKey: String,
        updatedAtMillis: Long,
        existingBaselineUpdatedAtMillis: Long
    ): Boolean {
        val cleanKey = versionKey.trim()
        if (cleanKey.isBlank()) return false

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val previousKey = prefs.getString(keyPref, null)
        val previousUpdatedAt = prefs.getLong(timePref, 0L)

        // First install / first sync on this device: establish baseline silently unless
        // the device already had a previously synced live timestamp strictly older than this one.
        if (previousKey == null) {
            prefs.edit()
                .putString(keyPref, cleanKey)
                .putLong(timePref, updatedAtMillis)
                .apply()

            return existingBaselineUpdatedAtMillis > 0L && updatedAtMillis > existingBaselineUpdatedAtMillis
        }

        // If the app already confirmed Firestore was empty, the next published timetable IS a new upload.
        if (previousKey == EMPTY_CONFIRMED_KEY) {
            prefs.edit()
                .putString(keyPref, cleanKey)
                .putLong(timePref, updatedAtMillis)
                .apply()
            return true
        }

        if (previousKey == cleanKey) {
            return false
        }

        // Ignore stale or partial snapshots whose timestamp is not strictly newer than the last seen publish
        if (previousUpdatedAt > 0L && updatedAtMillis > 0L && updatedAtMillis <= previousUpdatedAt) {
            return false
        }

        prefs.edit()
            .putString(keyPref, cleanKey)
            .putLong(timePref, maxOf(previousUpdatedAt, updatedAtMillis))
            .apply()
        return true
    }

    @Synchronized
    fun clearForTests(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
