package com.example.storage

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import android.util.Log
import com.example.R
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.net.URI
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AppUpdateInfo(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val apkUrl: String,
    val fileSizeBytes: Long,
    val sha256: String,
    val notes: String
)

enum class AppUpdateFailureReason {
    NO_INTERNET,
    SERVER_ERROR,
    LOW_STORAGE,
    CHECKSUM_MISMATCH,
    DOWNLOAD_FAILED
}

sealed interface AppUpdateCheckResult {
    data class UpdateAvailable(val info: AppUpdateInfo) : AppUpdateCheckResult
    data object UpToDate : AppUpdateCheckResult
    data class OfflineOrFailed(val reason: AppUpdateFailureReason, val message: String) : AppUpdateCheckResult
}

sealed interface AppUpdateUiState {
    data object Idle : AppUpdateUiState
    data object Checking : AppUpdateUiState

    /**
     * An update is known. Nothing is downloaded unless [verifiedApkPath] is non-null
     * (meaning the user previously downloaded and verified the APK and dismissed the installer).
     */
    data class Available(
        val info: AppUpdateInfo,
        val verifiedApkPath: String?,
        val showDialog: Boolean
    ) : AppUpdateUiState

    data class Downloading(
        val info: AppUpdateInfo,
        val progressPercent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long = 0L,
        val verifying: Boolean = false,
        val showDialog: Boolean = true
    ) : AppUpdateUiState

    data class Failed(
        val info: AppUpdateInfo?,
        val reason: AppUpdateFailureReason,
        val message: String,
        val showDialog: Boolean
    ) : AppUpdateUiState
}

/**
 * Manages reading the admin-only release record from Firestore (`app_config/android`),
 * daily "Later" & notification throttling state, SHA-256 APK verification,
 * storage space checks, and cache cleanup after an update succeeds.
 */
class AppUpdateRepository {

    suspend fun checkLatestRelease(
        context: Context,
        firestore: FirebaseFirestore?,
        currentVersionCode: Int
    ): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        val db = firestore ?: resolveNamedFirestore(context)
        if (db == null || !isDeviceOnline(context)) {
            return@withContext AppUpdateCheckResult.OfflineOrFailed(
                reason = AppUpdateFailureReason.NO_INTERNET,
                message = "No internet connection. Connect and tap Retry to check for updates."
            )
        }

        try {
            val snapshot = db
                .collection(COLLECTION_APP_CONFIG)
                .document(DOC_ANDROID)
                .get(Source.SERVER)
                .await()

            if (!snapshot.exists()) {
                return@withContext AppUpdateCheckResult.UpToDate
            }

            val parsed = parseReleaseFields(
                versionCodeRaw = snapshot.get(FIELD_LATEST_VERSION_CODE),
                versionNameRaw = snapshot.get(FIELD_LATEST_VERSION_NAME),
                apkUrlRaw = snapshot.get(FIELD_APK_URL),
                fileSizeRaw = snapshot.get(FIELD_FILE_SIZE_BYTES),
                sha256Raw = snapshot.get(FIELD_SHA256),
                notesRaw = snapshot.get(FIELD_NOTES)
            ) ?: return@withContext AppUpdateCheckResult.UpToDate

            if (parsed.latestVersionCode > currentVersionCode) {
                AppUpdateCheckResult.UpdateAvailable(parsed)
            } else {
                AppUpdateCheckResult.UpToDate
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Firestore release check failed: ${e.message}")
            AppUpdateCheckResult.OfflineOrFailed(
                reason = AppUpdateFailureReason.DOWNLOAD_FAILED,
                message = "Unable to check for updates right now. Tap Retry to try again."
            )
        }
    }

    fun resolveNamedFirestore(context: Context): FirebaseFirestore? {
        return try {
            val dbId = context.getString(R.string.firestore_database_id)
            if (dbId.isNotBlank()) {
                FirebaseFirestore.getInstance(dbId)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun saveLatestRelease(context: Context, info: AppUpdateInfo) {
        val prefs = prefs(context)
        val previousVersion = prefs.getInt(KEY_LATEST_VERSION_CODE, 0)
        val previousSha = prefs.getString(KEY_SHA256, "").orEmpty()
        val isNewerRelease = info.latestVersionCode > previousVersion ||
            (info.latestVersionCode == previousVersion && !previousSha.equals(info.sha256, ignoreCase = true))

        if (isNewerRelease) {
            // A newer release (or refreshed checksum) arrived: remove stale APK files
            // and clear any verified marker for older versions so we always target the latest release.
            deleteAllUpdateFiles(context)
        }

        prefs.edit().apply {
            putInt(KEY_LATEST_VERSION_CODE, info.latestVersionCode)
            putString(KEY_LATEST_VERSION_NAME, info.latestVersionName)
            putString(KEY_APK_URL, info.apkUrl)
            putLong(KEY_FILE_SIZE_BYTES, info.fileSizeBytes)
            putString(KEY_SHA256, info.sha256.lowercase(Locale.US))
            putString(KEY_NOTES, info.notes)
            if (isNewerRelease) {
                remove(KEY_VERIFIED_VERSION_CODE)
                remove(KEY_VERIFIED_APK_PATH)
                remove(KEY_VERIFIED_SHA256)
                remove(KEY_DISMISSED_DATE)
                remove(KEY_DISMISSED_VERSION_CODE)
            }
            apply()
        }
    }

    fun loadSavedRelease(context: Context, currentVersionCode: Int): AppUpdateInfo? {
        val prefs = prefs(context)
        val latestCode = prefs.getInt(KEY_LATEST_VERSION_CODE, 0)
        if (latestCode <= 0) return null

        if (currentVersionCode >= latestCode) {
            clearAllUpdateStateAndFiles(context)
            return null
        }

        val info = parseReleaseFields(
            versionCodeRaw = latestCode,
            versionNameRaw = prefs.getString(KEY_LATEST_VERSION_NAME, null),
            apkUrlRaw = prefs.getString(KEY_APK_URL, null),
            fileSizeRaw = prefs.getLong(KEY_FILE_SIZE_BYTES, 0L),
            sha256Raw = prefs.getString(KEY_SHA256, null),
            notesRaw = prefs.getString(KEY_NOTES, "")
        )
        if (info == null) {
            clearAllUpdateStateAndFiles(context)
            return null
        }
        return info
    }

    fun shouldShowDialogToday(
        context: Context,
        releaseVersionCode: Int,
        todayKey: String = getLocalDateKey()
    ): Boolean {
        val prefs = prefs(context)
        val dismissedDate = prefs.getString(KEY_DISMISSED_DATE, null)
        val dismissedVersion = prefs.getInt(KEY_DISMISSED_VERSION_CODE, 0)
        return shouldShowUpdateDialogForDay(
            dismissedDateKey = dismissedDate,
            dismissedVersionCode = dismissedVersion,
            releaseVersionCode = releaseVersionCode,
            todayDateKey = todayKey
        )
    }

    fun markDismissedToday(
        context: Context,
        releaseVersionCode: Int,
        todayKey: String = getLocalDateKey()
    ) {
        prefs(context).edit()
            .putString(KEY_DISMISSED_DATE, todayKey)
            .putInt(KEY_DISMISSED_VERSION_CODE, releaseVersionCode)
            .apply()
    }

    fun shouldSendNotificationToday(
        context: Context,
        releaseVersionCode: Int,
        todayKey: String = getLocalDateKey()
    ): Boolean {
        val prefs = prefs(context)
        val lastNotifiedDate = prefs.getString(KEY_LAST_NOTIFIED_DATE, null)
        val lastNotifiedVersion = prefs.getInt(KEY_LAST_NOTIFIED_VERSION_CODE, 0)
        return shouldSendDailyNotification(
            lastNotifiedDateKey = lastNotifiedDate,
            lastNotifiedVersionCode = lastNotifiedVersion,
            releaseVersionCode = releaseVersionCode,
            todayDateKey = todayKey
        )
    }

    fun markNotifiedToday(
        context: Context,
        releaseVersionCode: Int,
        todayKey: String = getLocalDateKey()
    ) {
        prefs(context).edit()
            .putString(KEY_LAST_NOTIFIED_DATE, todayKey)
            .putInt(KEY_LAST_NOTIFIED_VERSION_CODE, releaseVersionCode)
            .apply()
    }

    fun hasRequestedNotificationPermissionForUpdates(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_ASKED_NOTIF_PERMISSION, false)
    }

    fun markRequestedNotificationPermissionForUpdates(context: Context) {
        prefs(context).edit().putBoolean(KEY_ASKED_NOTIF_PERMISSION, true).apply()
    }

    fun saveVerifiedApk(context: Context, info: AppUpdateInfo, apkFile: File) {
        prefs(context).edit()
            .putInt(KEY_VERIFIED_VERSION_CODE, info.latestVersionCode)
            .putString(KEY_VERIFIED_APK_PATH, apkFile.absolutePath)
            .putString(KEY_VERIFIED_SHA256, info.sha256.lowercase(Locale.US))
            .apply()
    }

    fun getVerifiedCachedApk(context: Context, info: AppUpdateInfo): File? {
        val prefs = prefs(context)
        val savedCode = prefs.getInt(KEY_VERIFIED_VERSION_CODE, 0)
        val savedSha = prefs.getString(KEY_VERIFIED_SHA256, "").orEmpty()
        val savedPath = prefs.getString(KEY_VERIFIED_APK_PATH, null)
        if (savedCode != info.latestVersionCode || !savedSha.equals(info.sha256, ignoreCase = true)) {
            return null
        }
        val safeFile = resolveSafeApkFile(context, savedPath) ?: return null
        if (!hasZipMagicHeader(safeFile)) {
            safeFile.delete()
            return null
        }
        return safeFile
    }

    fun resolveSafeApkFile(context: Context, rawPath: String?): File? {
        val path = rawPath?.trim().orEmpty()
        if (path.isBlank()) return null
        return try {
            val updatesDir = getUpdatesDirectory(context)
            val baseCanonical = updatesDir.canonicalPath
            val candidate = File(path)
            val candidateCanonical = candidate.canonicalPath
            if (!candidateCanonical.startsWith(baseCanonical + File.separator)) {
                return null
            }
            if (candidate.exists() && candidate.isFile && candidate.length() >= 1024L) {
                candidate
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun resolveTargetApkFile(context: Context, versionCode: Int): File? {
        if (versionCode <= 0) return null
        return try {
            val updatesDir = getUpdatesDirectory(context)
            if (!updatesDir.exists()) updatesDir.mkdirs()
            val candidate = File(updatesDir, "ordin-v$versionCode.apk")
            if (!candidate.canonicalPath.startsWith(updatesDir.canonicalPath + File.separator)) {
                null
            } else {
                candidate
            }
        } catch (_: Exception) {
            null
        }
    }

    fun hasEnoughStorageForApk(context: Context, fileSizeBytes: Long): Boolean {
        return try {
            val dir = getUpdatesDirectory(context)
            if (!dir.exists()) dir.mkdirs()
            val stat = StatFs(dir.path)
            val availableBytes = stat.availableBytes
            val requiredBytes = fileSizeBytes.coerceAtLeast(1024L) + STORAGE_HEADROOM_BYTES
            availableBytes >= requiredBytes
        } catch (_: Exception) {
            true
        }
    }

    fun verifyFileSha256(file: File, expectedSha256: String): Boolean {
        val expected = expectedSha256.trim().lowercase(Locale.US)
        if (!SHA256_HEX_REGEX.matches(expected)) return false
        if (!file.exists() || !file.isFile || !hasZipMagicHeader(file)) return false
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    digest.update(buffer, 0, read)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            actual == expected
        } catch (_: Exception) {
            false
        }
    }

    fun deletePartialDownloads(context: Context) {
        try {
            val dir = getUpdatesDirectory(context)
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".tmp")) {
                    file.delete()
                }
            }
        } catch (_: Exception) {
            // Ignore cleanup failure
        }
    }

    fun deleteAllUpdateFiles(context: Context) {
        try {
            val dir = getUpdatesDirectory(context)
            dir.listFiles()?.forEach { file ->
                if (file.isFile) {
                    file.delete()
                }
            }
        } catch (_: Exception) {
            // Ignore cleanup failure
        }
    }

    fun clearAllUpdateStateAndFiles(context: Context) {
        val askedNotif = hasRequestedNotificationPermissionForUpdates(context)
        prefs(context).edit()
            .clear()
            .putBoolean(KEY_ASKED_NOTIF_PERMISSION, askedNotif)
            .apply()
        deleteAllUpdateFiles(context)
    }

    fun isDeviceOnline(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
            val activeNetwork = cm.activeNetwork ?: return false
            val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    fun getUpdatesDirectory(context: Context): File = File(context.cacheDir, UPDATES_DIR_NAME)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val TAG = "AppUpdateRepository"
        const val COLLECTION_APP_CONFIG = "app_config"
        const val DOC_ANDROID = "android"

        const val FIELD_LATEST_VERSION_CODE = "latestVersionCode"
        const val FIELD_LATEST_VERSION_NAME = "latestVersionName"
        const val FIELD_APK_URL = "apkUrl"
        const val FIELD_FILE_SIZE_BYTES = "fileSizeBytes"
        const val FIELD_SHA256 = "sha256"
        const val FIELD_NOTES = "notes"

        const val MAX_APK_SIZE_BYTES = 250L * 1024L * 1024L
        private const val STORAGE_HEADROOM_BYTES = 20L * 1024L * 1024L
        private const val UPDATES_DIR_NAME = "updates"

        private const val PREFS_NAME = "ordin_app_update_state_v2"
        private const val KEY_LATEST_VERSION_CODE = "latest_version_code"
        private const val KEY_LATEST_VERSION_NAME = "latest_version_name"
        private const val KEY_APK_URL = "apk_url"
        private const val KEY_FILE_SIZE_BYTES = "file_size_bytes"
        private const val KEY_SHA256 = "sha256"
        private const val KEY_NOTES = "notes"
        private const val KEY_DISMISSED_DATE = "dismissed_date"
        private const val KEY_DISMISSED_VERSION_CODE = "dismissed_version_code"
        private const val KEY_LAST_NOTIFIED_DATE = "last_notified_date"
        private const val KEY_LAST_NOTIFIED_VERSION_CODE = "last_notified_version_code"
        private const val KEY_VERIFIED_VERSION_CODE = "verified_version_code"
        private const val KEY_VERIFIED_APK_PATH = "verified_apk_path"
        private const val KEY_VERIFIED_SHA256 = "verified_sha256"
        private const val KEY_ASKED_NOTIF_PERMISSION = "asked_notif_permission"

        private val SHA256_HEX_REGEX = Regex("^[a-fA-F0-9]{64}$")

        fun getLocalDateKey(nowMillis: Long = System.currentTimeMillis()): String {
            return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
        }

        fun formatMegabytes(bytes: Long): String {
            if (bytes <= 0L) return "0.0 MB"
            val mb = bytes.toDouble() / (1024.0 * 1024.0)
            return String.format(Locale.US, "%.1f MB", mb)
        }

        fun formatSpeed(bytesPerSec: Long): String {
            if (bytesPerSec <= 0L) return ""
            return if (bytesPerSec >= 1024L * 1024L) {
                val mbps = bytesPerSec.toDouble() / (1024.0 * 1024.0)
                String.format(Locale.US, "%.1f MB/s", mbps)
            } else {
                val kbps = (bytesPerSec.toDouble() / 1024.0).coerceAtLeast(1.0)
                String.format(Locale.US, "%.0f KB/s", kbps)
            }
        }

        fun hasZipMagicHeader(file: File): Boolean {
            if (!file.exists() || !file.isFile || file.length() < 1024L) return false
            return try {
                FileInputStream(file).use { fis ->
                    val header = ByteArray(4)
                    val read = fis.read(header)
                    read == 4 &&
                        header[0] == 0x50.toByte() &&
                        header[1] == 0x4B.toByte() &&
                        header[2] == 0x03.toByte() &&
                        header[3] == 0x04.toByte()
                }
            } catch (_: Exception) {
                false
            }
        }

        fun validateHttpsApkUrl(rawUrl: String?): String? {
            val trimmed = rawUrl?.trim().orEmpty()
            if (trimmed.length < 12 || trimmed.length > 1000) return null
            if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
            val uri = try {
                URI(trimmed)
            } catch (_: Exception) {
                return null
            }
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            val host = uri.host?.lowercase(Locale.US) ?: return null
            if (host.isBlank() || host == "localhost" || host == "127.0.0.1") return null
            return trimmed
        }

        fun validateSha256Hex(rawSha256: String?): String? {
            val trimmed = rawSha256?.trim().orEmpty()
            return if (SHA256_HEX_REGEX.matches(trimmed)) trimmed.lowercase(Locale.US) else null
        }

        fun parseReleaseFields(
            versionCodeRaw: Any?,
            versionNameRaw: Any?,
            apkUrlRaw: Any?,
            fileSizeRaw: Any?,
            sha256Raw: Any?,
            notesRaw: Any?
        ): AppUpdateInfo? {
            val versionCode = (versionCodeRaw as? Number)?.toInt() ?: return null
            if (versionCode < 1) return null

            val versionName = (versionNameRaw as? String)?.trim().orEmpty()
            if (versionName.isBlank() || versionName.length > 40) return null

            val apkUrl = validateHttpsApkUrl(apkUrlRaw as? String) ?: return null

            val fileSizeBytes = (fileSizeRaw as? Number)?.toLong() ?: return null
            if (fileSizeBytes < 1024L || fileSizeBytes > MAX_APK_SIZE_BYTES) return null

            val sha256 = validateSha256Hex(sha256Raw as? String) ?: return null
            val notes = (notesRaw as? String)?.trim().orEmpty().take(2000)

            return AppUpdateInfo(
                latestVersionCode = versionCode,
                latestVersionName = versionName,
                apkUrl = apkUrl,
                fileSizeBytes = fileSizeBytes,
                sha256 = sha256,
                notes = notes
            )
        }

        /**
         * Returns true if the dialog should auto-open today:
         * - Always true if not dismissed yet
         * - False if dismissed today for this same version
         * - True on the next calendar day (or if an even newer release appeared)
         */
        fun shouldShowUpdateDialogForDay(
            dismissedDateKey: String?,
            dismissedVersionCode: Int,
            releaseVersionCode: Int,
            todayDateKey: String
        ): Boolean {
            if (dismissedDateKey.isNullOrBlank()) return true
            if (releaseVersionCode > dismissedVersionCode) return true
            return dismissedDateKey != todayDateKey
        }

        /**
         * Returns true if a daily update notification should fire:
         * - At most once per calendar day for the same release
         * - Immediately if an even newer release appears
         */
        fun shouldSendDailyNotification(
            lastNotifiedDateKey: String?,
            lastNotifiedVersionCode: Int,
            releaseVersionCode: Int,
            todayDateKey: String
        ): Boolean {
            if (lastNotifiedDateKey.isNullOrBlank()) return true
            if (releaseVersionCode > lastNotifiedVersionCode) return true
            return lastNotifiedDateKey != todayDateKey
        }
    }
}
