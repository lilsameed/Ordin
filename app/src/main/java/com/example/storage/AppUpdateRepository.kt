package com.example.storage

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class AppUpdateInfo(
    val latestVersionCode: Long,
    val apkUrl: String,
    val notes: String
)

sealed interface AppUpdateCheckResult {
    data class UpdateAvailable(val info: AppUpdateInfo) : AppUpdateCheckResult
    data object UpToDate : AppUpdateCheckResult
    data object OfflineOrFailed : AppUpdateCheckResult
}

/**
 * Checks Firestore `app_config/android` in the same database used by the timetable
 * to determine whether a newer Android APK release is available.
 */
class AppUpdateRepository {

    suspend fun checkForUpdate(
        context: Context,
        firestore: FirebaseFirestore?,
        currentVersionCode: Int
    ): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        if (firestore == null || !isDeviceOnline(context)) {
            return@withContext AppUpdateCheckResult.OfflineOrFailed
        }

        try {
            val snapshot = firestore
                .collection(COLLECTION_APP_CONFIG)
                .document(DOC_ANDROID)
                .get(Source.SERVER)
                .await()

            if (!snapshot.exists()) {
                return@withContext AppUpdateCheckResult.UpToDate
            }

            val latestVersionCode = (snapshot.get(FIELD_LATEST_VERSION_CODE) as? Number)?.toLong()
                ?: return@withContext AppUpdateCheckResult.UpToDate

            if (latestVersionCode <= currentVersionCode.toLong()) {
                return@withContext AppUpdateCheckResult.UpToDate
            }

            val rawUrl = (snapshot.get(FIELD_APK_URL) as? String)?.trim().orEmpty()
            val safeUrl = validateHttpsUpdateUrl(rawUrl)
                ?: return@withContext AppUpdateCheckResult.UpToDate

            val notes = (snapshot.get(FIELD_NOTES) as? String)?.trim().orEmpty()

            AppUpdateCheckResult.UpdateAvailable(
                AppUpdateInfo(
                    latestVersionCode = latestVersionCode,
                    apkUrl = safeUrl,
                    notes = notes
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Skipping app update check: ${e.message}")
            AppUpdateCheckResult.OfflineOrFailed
        }
    }

    private fun isDeviceOnline(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
            val activeNetwork = cm.activeNetwork ?: return false
            val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        private const val TAG = "AppUpdateRepository"
        const val COLLECTION_APP_CONFIG = "app_config"
        const val DOC_ANDROID = "android"
        const val FIELD_LATEST_VERSION_CODE = "latestVersionCode"
        const val FIELD_APK_URL = "apkUrl"
        const val FIELD_NOTES = "notes"

        /**
         * Ensures the remote update link uses a valid https:// URL with a non-blank host
         * and no whitespace/control characters before opening it in the browser.
         */
        fun validateHttpsUpdateUrl(rawUrl: String?): String? {
            val trimmed = rawUrl?.trim().orEmpty()
            if (trimmed.length < 12 || trimmed.length > 1000) return null
            if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
            val parsed = try {
                Uri.parse(trimmed)
            } catch (_: Exception) {
                return null
            }
            if (!parsed.scheme.equals("https", ignoreCase = true)) return null
            if (parsed.host.isNullOrBlank()) return null
            return trimmed
        }
    }
}
