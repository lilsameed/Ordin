package com.example.notifications

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.BuildConfig
import com.example.storage.AppUpdateFailureReason
import com.example.storage.AppUpdateInfo
import com.example.storage.AppUpdateRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Unique foreground WorkManager worker that downloads the APK ONLY after the user taps
 * "Update Now" (or "Retry"). Continues cleanly in the background, updates both in-app
 * progress and a progress notification with Cancel, checks available storage, verifies
 * the SHA-256 checksum, and prevents duplicate downloads via ExistingWorkPolicy.KEEP.
 */
class ApkDownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val versionCode = inputData.getInt(KEY_VERSION_CODE, 0)
        val versionName = inputData.getString(KEY_VERSION_NAME).orEmpty().ifBlank { "update" }
        val expectedSize = inputData.getLong(KEY_FILE_SIZE_BYTES, 0L)
        return createForegroundInfo(
            versionName = versionName,
            versionCode = versionCode,
            percent = 0,
            downloadedBytes = 0L,
            totalBytes = expectedSize,
            verifying = false
        )
    }

    override suspend fun doWork(): Result {
        val repo = AppUpdateRepository()
        val versionCode = inputData.getInt(KEY_VERSION_CODE, 0)
        val versionName = inputData.getString(KEY_VERSION_NAME).orEmpty()
        val apkUrl = AppUpdateRepository.validateHttpsApkUrl(inputData.getString(KEY_APK_URL))
        val expectedSize = inputData.getLong(KEY_FILE_SIZE_BYTES, 0L)
        val expectedSha256 = AppUpdateRepository.validateSha256Hex(inputData.getString(KEY_SHA256))
        val notes = inputData.getString(KEY_NOTES).orEmpty()

        if (versionCode < 1 || versionName.isBlank() || apkUrl == null || expectedSha256 == null) {
            return failureResult(
                AppUpdateFailureReason.DOWNLOAD_FAILED,
                "Release information is incomplete. Tap Retry to check again."
            )
        }

        val info = AppUpdateInfo(
            latestVersionCode = versionCode,
            latestVersionName = versionName,
            apkUrl = apkUrl,
            fileSizeBytes = expectedSize,
            sha256 = expectedSha256,
            notes = notes
        )

        // Reuse an already verified file if present (e.g. installer was dismissed earlier).
        val existingVerified = repo.getVerifiedCachedApk(applicationContext, info)
        if (existingVerified != null && repo.verifyFileSha256(existingVerified, expectedSha256)) {
            NotificationHelper.cancelDownloadProgressNotification(applicationContext)
            return Result.success(
                workDataOf(
                    KEY_RESULT_APK_PATH to existingVerified.absolutePath,
                    KEY_VERSION_CODE to versionCode
                )
            )
        }

        if (!repo.isDeviceOnline(applicationContext)) {
            return failureResult(
                AppUpdateFailureReason.NO_INTERNET,
                "No internet connection. Connect to the internet and tap Retry."
            )
        }

        if (!repo.hasEnoughStorageForApk(applicationContext, expectedSize)) {
            val neededMb = AppUpdateRepository.formatMegabytes(expectedSize + 20L * 1024L * 1024L)
            return failureResult(
                AppUpdateFailureReason.LOW_STORAGE,
                "Not enough storage space to download this update (need at least $neededMb free)."
            )
        }

        val targetFile = repo.resolveTargetApkFile(applicationContext, versionCode)
            ?: return failureResult(
                AppUpdateFailureReason.DOWNLOAD_FAILED,
                "Unable to access update storage. Tap Retry to try again."
            )
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")

        try {
            // Replace any "New update available" alert with the live progress bar notification.
            NotificationManagerCompat.from(applicationContext)
                .cancel(NotificationHelper.NOTIFICATION_ID_APP_UPDATE)
            promoteToForeground(versionName, versionCode, 0, 0L, expectedSize, verifying = false)
            updateProgressNotification(versionName, versionCode, 0, 0L, expectedSize, verifying = false)
            setProgress(
                workDataOf(
                    KEY_PROGRESS_PERCENT to 0,
                    KEY_DOWNLOADED_BYTES to 0L,
                    KEY_TOTAL_BYTES to expectedSize,
                    KEY_VERIFYING to false
                )
            )

            if (tempFile.exists()) tempFile.delete()

            val request = Request.Builder()
                .url(apkUrl)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "Ordin-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            val digest = MessageDigest.getInstance("SHA-256")
            var downloadedBytes = 0L
            var totalBytes = expectedSize

            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return failureResult(
                        AppUpdateFailureReason.DOWNLOAD_FAILED,
                        "Download failed (HTTP ${response.code}). Tap Retry to try again."
                    )
                }

                val body = response.body
                    ?: return failureResult(
                        AppUpdateFailureReason.DOWNLOAD_FAILED,
                        "Download failed because the server returned an empty file. Tap Retry."
                    )

                val contentLength = body.contentLength()
                if (contentLength > 0L) {
                    totalBytes = contentLength
                }
                if (totalBytes > AppUpdateRepository.MAX_APK_SIZE_BYTES) {
                    return failureResult(
                        AppUpdateFailureReason.DOWNLOAD_FAILED,
                        "Update file exceeds the maximum supported size."
                    )
                }
                if (!repo.hasEnoughStorageForApk(applicationContext, totalBytes)) {
                    val neededMb = AppUpdateRepository.formatMegabytes(totalBytes + 20L * 1024L * 1024L)
                    return failureResult(
                        AppUpdateFailureReason.LOW_STORAGE,
                        "Not enough storage space to download this update (need at least $neededMb free)."
                    )
                }

                var lastReportedPercent = -1
                var lastProgressEmitMs = 0L
                var lastNotifEmitMs = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (isStopped) {
                                throw CancellationException("Download canceled")
                            }
                            val read = input.read(buffer)
                            if (read == -1) break

                            downloadedBytes += read
                            if (downloadedBytes > AppUpdateRepository.MAX_APK_SIZE_BYTES) {
                                return failureResult(
                                    AppUpdateFailureReason.DOWNLOAD_FAILED,
                                    "Update file exceeds the maximum supported size."
                                )
                            }

                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)

                            val pct = if (totalBytes > 0L) {
                                ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                            val now = System.currentTimeMillis()
                            if (pct != lastReportedPercent && (pct - lastReportedPercent >= 1 || pct == 100) &&
                                now - lastProgressEmitMs >= 180L ||
                                pct == 100 && lastReportedPercent != 100
                            ) {
                                lastReportedPercent = pct
                                lastProgressEmitMs = now
                                setProgress(
                                    workDataOf(
                                        KEY_PROGRESS_PERCENT to pct,
                                        KEY_DOWNLOADED_BYTES to downloadedBytes,
                                        KEY_TOTAL_BYTES to totalBytes,
                                        KEY_VERIFYING to false
                                    )
                                )
                            }
                            if (now - lastNotifEmitMs >= 450L || (pct == 100 && lastReportedPercent == 100 && now - lastNotifEmitMs >= 100L)) {
                                lastNotifEmitMs = now
                                updateProgressNotification(
                                    versionName = versionName,
                                    versionCode = versionCode,
                                    percent = pct,
                                    downloadedBytes = downloadedBytes,
                                    totalBytes = totalBytes,
                                    verifying = false
                                )
                            }
                        }
                        output.flush()
                    }
                }
            }

            // Verify checksum & ZIP/APK structure
            setProgress(
                workDataOf(
                    KEY_PROGRESS_PERCENT to 100,
                    KEY_DOWNLOADED_BYTES to downloadedBytes,
                    KEY_TOTAL_BYTES to totalBytes.coerceAtLeast(downloadedBytes),
                    KEY_VERIFYING to true
                )
            )
            updateProgressNotification(
                versionName = versionName,
                versionCode = versionCode,
                percent = 100,
                downloadedBytes = downloadedBytes,
                totalBytes = totalBytes.coerceAtLeast(downloadedBytes),
                verifying = true
            )

            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }.lowercase(Locale.US)
            if (actualSha256 != expectedSha256 || !AppUpdateRepository.hasZipMagicHeader(tempFile)) {
                tempFile.delete()
                NotificationHelper.cancelDownloadProgressNotification(applicationContext)
                return failureResult(
                    AppUpdateFailureReason.CHECKSUM_MISMATCH,
                    "Update verification failed because the downloaded file didn't match its checksum. Tap Retry to download again."
                )
            }

            // Remove any older APK files before promoting verified file into place.
            targetFile.parentFile?.listFiles()?.forEach { existing ->
                if (existing.isFile && existing.name != tempFile.name && existing.name.endsWith(".apk")) {
                    existing.delete()
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            repo.saveVerifiedApk(applicationContext, info, targetFile)
            NotificationHelper.cancelDownloadProgressNotification(applicationContext)
            NotificationHelper.showUpdateReadyNotification(applicationContext, versionName)

            return Result.success(
                workDataOf(
                    KEY_RESULT_APK_PATH to targetFile.absolutePath,
                    KEY_VERSION_CODE to versionCode
                )
            )
        } catch (e: CancellationException) {
            tempFile.delete()
            NotificationHelper.cancelDownloadProgressNotification(applicationContext)
            throw e
        } catch (e: Exception) {
            tempFile.delete()
            NotificationHelper.cancelDownloadProgressNotification(applicationContext)
            val reason = if (!repo.isDeviceOnline(applicationContext)) {
                AppUpdateFailureReason.NO_INTERNET
            } else {
                AppUpdateFailureReason.DOWNLOAD_FAILED
            }
            val msg = if (reason == AppUpdateFailureReason.NO_INTERNET) {
                "Download interrupted because internet connection was lost. Tap Retry to try again."
            } else {
                "Download failed or was interrupted. Tap Retry to try again."
            }
            return failureResult(reason, msg)
        }
    }

    private fun createForegroundInfo(
        versionName: String,
        versionCode: Int,
        percent: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        verifying: Boolean
    ): ForegroundInfo {
        val notification = NotificationHelper.buildDownloadProgressNotification(
            context = applicationContext,
            versionName = versionName,
            versionCode = versionCode,
            progressPercent = percent,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            verifying = verifying
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NotificationHelper.NOTIFICATION_ID_APP_UPDATE_PROGRESS,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(
                NotificationHelper.NOTIFICATION_ID_APP_UPDATE_PROGRESS,
                notification
            )
        }
    }

    private suspend fun promoteToForeground(
        versionName: String,
        versionCode: Int,
        percent: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        verifying: Boolean
    ) {
        try {
            setForeground(
                createForegroundInfo(
                    versionName = versionName,
                    versionCode = versionCode,
                    percent = percent,
                    downloadedBytes = downloadedBytes,
                    totalBytes = totalBytes,
                    verifying = verifying
                )
            )
        } catch (_: Exception) {
            // If foreground promotion is unavailable (e.g. OS restriction), still post notification and continue download
        }
    }

    private fun updateProgressNotification(
        versionName: String,
        versionCode: Int,
        percent: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        verifying: Boolean
    ) {
        NotificationHelper.showDownloadProgressNotification(
            context = applicationContext,
            versionName = versionName,
            versionCode = versionCode,
            progressPercent = percent,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            verifying = verifying
        )
    }

    private fun failureResult(reason: AppUpdateFailureReason, message: String): Result {
        return Result.failure(
            workDataOf(
                KEY_ERROR_REASON to reason.name,
                KEY_ERROR_MESSAGE to message
            )
        )
    }

    companion object {
        const val UNIQUE_WORK_NAME = "ordin_apk_download"

        const val KEY_VERSION_CODE = "version_code"
        const val KEY_VERSION_NAME = "version_name"
        const val KEY_APK_URL = "apk_url"
        const val KEY_FILE_SIZE_BYTES = "file_size_bytes"
        const val KEY_SHA256 = "sha256"
        const val KEY_NOTES = "notes"

        const val KEY_PROGRESS_PERCENT = "progress_percent"
        const val KEY_DOWNLOADED_BYTES = "downloaded_bytes"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_VERIFYING = "verifying"

        const val KEY_RESULT_APK_PATH = "result_apk_path"
        const val KEY_ERROR_REASON = "error_reason"
        const val KEY_ERROR_MESSAGE = "error_message"

        fun enqueueDownload(context: Context, info: AppUpdateInfo) {
            val input: Data = workDataOf(
                KEY_VERSION_CODE to info.latestVersionCode,
                KEY_VERSION_NAME to info.latestVersionName,
                KEY_APK_URL to info.apkUrl,
                KEY_FILE_SIZE_BYTES to info.fileSizeBytes,
                KEY_SHA256 to info.sha256,
                KEY_NOTES to info.notes
            )
            val request = OneTimeWorkRequestBuilder<ApkDownloadWorker>()
                .setInputData(input)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()

            // ExistingWorkPolicy.KEEP guarantees duplicate downloads are never started.
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(
                    UNIQUE_WORK_NAME,
                    ExistingWorkPolicy.KEEP,
                    request
                )
        }

        fun cancelDownload(context: Context) {
            try {
                WorkManager.getInstance(context.applicationContext)
                    .cancelUniqueWork(UNIQUE_WORK_NAME)
            } catch (_: Exception) {
                // Ignore
            }
        }
    }
}
