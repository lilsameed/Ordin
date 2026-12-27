package com.example.storage

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val latestVersionCode: Int,
    val tagName: String,
    val apkUrl: String,
    val notes: String
)

sealed interface AppUpdateCheckResult {
    data class UpdateAvailable(val info: AppUpdateInfo) : AppUpdateCheckResult
    data object UpToDate : AppUpdateCheckResult
    data class OfflineOrFailed(val message: String) : AppUpdateCheckResult
}

sealed interface AppUpdateDownloadResult {
    data class Success(val apkFile: File) : AppUpdateDownloadResult
    data class Failure(val message: String) : AppUpdateDownloadResult
}

sealed interface AppUpdateUiState {
    data object Idle : AppUpdateUiState
    data object Checking : AppUpdateUiState
    data class Downloading(
        val info: AppUpdateInfo,
        val progressPercent: Int?,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : AppUpdateUiState

    /**
     * Update is available and either ready to install immediately (apkFilePath != null)
     * or deferred from an earlier launch whose cached APK was cleaned up (apkFilePath == null).
     * When [showDialog] is true, the modal dialog ("Update now" / "Later") is shown.
     * When [showDialog] is false, the persistent Home screen "Update available" card is shown.
     */
    data class Ready(
        val info: AppUpdateInfo,
        val apkFilePath: String?,
        val showDialog: Boolean
    ) : AppUpdateUiState

    data class Failed(
        val info: AppUpdateInfo?,
        val message: String
    ) : AppUpdateUiState
}

/**
 * Checks GitHub Releases for newer Android APK builds, downloads APKs inside the app
 * into app-private cache with progress reporting, and persists deferred ("Later")
 * update reminders across app launches until the installed version catches up.
 */
class AppUpdateRepository {

    private val apiClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun checkLatestRelease(
        context: Context,
        currentVersionCode: Int
    ): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        if (!isDeviceOnline(context)) {
            return@withContext AppUpdateCheckResult.OfflineOrFailed(
                "No internet connection. Check your connection and try again."
            )
        }

        try {
            val request = Request.Builder()
                .url(GITHUB_LATEST_RELEASE_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Ordin-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            apiClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext AppUpdateCheckResult.OfflineOrFailed(
                        "Unable to check for updates right now (HTTP ${response.code})."
                    )
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return@withContext AppUpdateCheckResult.UpToDate
                }
                val parsed = parseGithubReleaseJson(body)
                    ?: return@withContext AppUpdateCheckResult.UpToDate

                if (parsed.latestVersionCode > currentVersionCode) {
                    AppUpdateCheckResult.UpdateAvailable(parsed)
                } else {
                    AppUpdateCheckResult.UpToDate
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "GitHub update check failed: ${e.message}")
            AppUpdateCheckResult.OfflineOrFailed(
                "Unable to check for updates right now. Please try again."
            )
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: AppUpdateInfo,
        onProgress: (progressPercent: Int?, bytesDownloaded: Long, totalBytes: Long) -> Unit
    ): AppUpdateDownloadResult = withContext(Dispatchers.IO) {
        val safeUrl = validateGithubDownloadUrl(info.apkUrl)
            ?: return@withContext AppUpdateDownloadResult.Failure("Invalid update download link.")

        if (!isDeviceOnline(context)) {
            return@withContext AppUpdateDownloadResult.Failure(
                "No internet connection. Connect and tap Retry to download."
            )
        }

        val updatesDir = getUpdatesDirectory(context)
        val targetFile = resolveApkFile(context, info.latestVersionCode)
            ?: return@withContext AppUpdateDownloadResult.Failure("Unable to prepare update storage.")

        if (isValidCachedApk(targetFile)) {
            onProgress(100, targetFile.length(), targetFile.length())
            return@withContext AppUpdateDownloadResult.Success(targetFile)
        }

        val tempFile = File(updatesDir, "${targetFile.name}.tmp")
        try {
            if (!updatesDir.exists()) {
                updatesDir.mkdirs()
            }
            if (tempFile.exists()) {
                tempFile.delete()
            }

            val request = Request.Builder()
                .url(safeUrl)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "Ordin-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext AppUpdateDownloadResult.Failure(
                        "Download failed (HTTP ${response.code}). Tap Retry to try again."
                    )
                }

                val responseBody = response.body
                    ?: return@withContext AppUpdateDownloadResult.Failure(
                        "Empty download response. Tap Retry to try again."
                    )

                val totalBytes = responseBody.contentLength()
                if (totalBytes > MAX_APK_SIZE_BYTES) {
                    return@withContext AppUpdateDownloadResult.Failure(
                        "Update file exceeds the maximum allowed size."
                    )
                }

                var bytesReadTotal = 0L
                var lastReportedPercent = -1
                var lastReportTimeMs = 0L
                onProgress(if (totalBytes > 0) 0 else null, 0L, totalBytes)

                responseBody.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            bytesReadTotal += read
                            if (bytesReadTotal > MAX_APK_SIZE_BYTES) {
                                return@withContext AppUpdateDownloadResult.Failure(
                                    "Update file exceeds the maximum allowed size."
                                )
                            }
                            output.write(buffer, 0, read)

                            val now = System.currentTimeMillis()
                            val percent = if (totalBytes > 0) {
                                ((bytesReadTotal * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                null
                            }
                            val shouldReport = (percent != null && percent != lastReportedPercent && (percent - lastReportedPercent >= 2 || percent == 100)) ||
                                (now - lastReportTimeMs >= 200L)
                            if (shouldReport) {
                                lastReportedPercent = percent ?: -1
                                lastReportTimeMs = now
                                onProgress(percent, bytesReadTotal, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (!isValidCachedApk(tempFile)) {
                tempFile.delete()
                return@withContext AppUpdateDownloadResult.Failure(
                    "Downloaded file is incomplete or corrupted. Tap Retry to try again."
                )
            }

            // Clean up older cached APKs before moving the verified download into place.
            updatesDir.listFiles()?.forEach { existing ->
                if (existing.isFile && existing.name != tempFile.name && existing.name.endsWith(".apk")) {
                    existing.delete()
                }
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            onProgress(100, targetFile.length(), targetFile.length())
            AppUpdateDownloadResult.Success(targetFile)
        } catch (e: CancellationException) {
            tempFile.delete()
            throw e
        } catch (e: Exception) {
            tempFile.delete()
            Log.d(TAG, "APK download failed: ${e.message}")
            AppUpdateDownloadResult.Failure(
                "Download failed. Check your connection and tap Retry."
            )
        }
    }

    fun getValidCachedApk(context: Context, versionCode: Int): File? {
        val file = resolveApkFile(context, versionCode) ?: return null
        return if (isValidCachedApk(file)) file else null
    }

    fun resolveSafeCachedApkFile(context: Context, rawPath: String?): File? {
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
            if (isValidCachedApk(candidate)) candidate else null
        } catch (_: Exception) {
            null
        }
    }

    fun saveDeferredUpdate(context: Context, info: AppUpdateInfo) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_DEFERRED_VERSION_CODE, info.latestVersionCode)
            .putString(KEY_DEFERRED_TAG_NAME, info.tagName)
            .putString(KEY_DEFERRED_APK_URL, info.apkUrl)
            .putString(KEY_DEFERRED_NOTES, info.notes)
            .apply()
    }

    fun loadDeferredUpdate(context: Context, currentVersionCode: Int): AppUpdateInfo? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val versionCode = prefs.getInt(KEY_DEFERRED_VERSION_CODE, 0)
        if (versionCode <= 0) return null

        if (currentVersionCode >= versionCode) {
            clearDeferredUpdateAndCleanup(context)
            return null
        }

        val apkUrl = validateGithubDownloadUrl(prefs.getString(KEY_DEFERRED_APK_URL, null))
            ?: run {
                clearDeferredUpdateAndCleanup(context)
                return null
            }
        val tagName = prefs.getString(KEY_DEFERRED_TAG_NAME, null)?.takeIf { it.isNotBlank() }
            ?: "v$versionCode"
        val notes = prefs.getString(KEY_DEFERRED_NOTES, "").orEmpty()

        return AppUpdateInfo(
            latestVersionCode = versionCode,
            tagName = tagName,
            apkUrl = apkUrl,
            notes = notes
        )
    }

    fun clearDeferredUpdateAndCleanup(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        try {
            val updatesDir = getUpdatesDirectory(context)
            updatesDir.listFiles()?.forEach { file ->
                if (file.isFile) {
                    file.delete()
                }
            }
        } catch (_: Exception) {
            // Ignore cache cleanup errors
        }
    }

    private fun getUpdatesDirectory(context: Context): File = File(context.cacheDir, UPDATES_DIR_NAME)

    private fun resolveApkFile(context: Context, versionCode: Int): File? {
        if (versionCode <= 0) return null
        return try {
            val updatesDir = getUpdatesDirectory(context)
            val candidate = File(updatesDir, "ordin-v$versionCode.apk")
            val baseCanonical = updatesDir.canonicalPath
            val candidateCanonical = candidate.canonicalPath
            if (!candidateCanonical.startsWith(baseCanonical + File.separator)) {
                null
            } else {
                candidate
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun isValidCachedApk(file: File): Boolean {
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
        const val GITHUB_LATEST_RELEASE_URL =
            "https://api.github.com/repos/lilsameed/Ordin/releases/latest"
        private const val UPDATES_DIR_NAME = "updates"
        private const val MAX_APK_SIZE_BYTES = 250L * 1024L * 1024L

        private const val PREFS_NAME = "ordin_app_update_prefs"
        private const val KEY_DEFERRED_VERSION_CODE = "deferred_version_code"
        private const val KEY_DEFERRED_TAG_NAME = "deferred_tag_name"
        private const val KEY_DEFERRED_APK_URL = "deferred_apk_url"
        private const val KEY_DEFERRED_NOTES = "deferred_notes"

        private val TAG_VERSION_REGEX = Regex("^[vV](\\d+)$")

        /**
         * Extracts the numeric version code from tags formatted like `v105`.
         */
        fun parseVersionCodeFromTag(tagName: String?): Int? {
            val trimmed = tagName?.trim().orEmpty()
            val match = TAG_VERSION_REGEX.matchEntire(trimmed) ?: return null
            val parsed = match.groupValues[1].toIntOrNull() ?: return null
            return if (parsed > 0) parsed else null
        }

        /**
         * Parses GitHub's `/releases/latest` JSON payload into [AppUpdateInfo].
         */
        fun parseGithubReleaseJson(rawJson: String): AppUpdateInfo? {
            return try {
                val root = JSONObject(rawJson)
                if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) {
                    return null
                }
                val tagName = root.optString("tag_name", "").trim()
                val versionCode = parseVersionCodeFromTag(tagName) ?: return null
                val notes = if (root.isNull("body")) "" else root.optString("body", "").trim()

                val assets = root.optJSONArray("assets") ?: return null
                var apkDownloadUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "").trim()
                    val contentType = asset.optString("content_type", "").trim()
                    val isApk = name.endsWith(".apk", ignoreCase = true) ||
                        contentType.equals("application/vnd.android.package-archive", ignoreCase = true)
                    if (!isApk) continue

                    val url = validateGithubDownloadUrl(asset.optString("browser_download_url", ""))
                    if (url != null) {
                        apkDownloadUrl = url
                        break
                    }
                }

                val safeUrl = apkDownloadUrl ?: return null
                AppUpdateInfo(
                    latestVersionCode = versionCode,
                    tagName = tagName,
                    apkUrl = safeUrl,
                    notes = notes
                )
            } catch (_: Exception) {
                null
            }
        }

        /**
         * Restricts APK downloads strictly to HTTPS URLs hosted on GitHub release domains.
         */
        fun validateGithubDownloadUrl(rawUrl: String?): String? {
            val trimmed = rawUrl?.trim().orEmpty()
            if (trimmed.length < 12 || trimmed.length > 1000) return null
            if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
            val uri = try {
                URI(trimmed)
            } catch (_: Exception) {
                return null
            }
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            val host = uri.host?.lowercase() ?: return null
            val allowedHost = host == "github.com" ||
                host.endsWith(".github.com") ||
                host.endsWith(".githubusercontent.com")
            if (!allowedHost) return null
            return trimmed
        }
    }
}
