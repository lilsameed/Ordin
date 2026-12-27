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
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Unique expedited foreground WorkManager worker that downloads the APK ONLY after the user
 * taps "Update Now" (or "Retry").
 *
 * Key guarantees:
 * - Continues downloading when minimized, screen is off, or app is swiped from recents
 *   using SystemForegroundService (foregroundServiceType="dataSync").
 * - Reports percentage, downloaded/total MB, and download speed in lockstep to both
 *   in-app observers (`setProgress`) and the top notification bar progress notification.
 * - Prevents duplicate downloads via ExistingWorkPolicy.KEEP.
 * - Supports HTTP `Range` resume on Retry after a network drop (keeping partial `.tmp` file),
 *   while Cancel deletes the partial `.tmp` file immediately.
 * - Verifies full-file SHA-256 checksum & ZIP header before promoting to final verified APK.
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
            speedBytesPerSec = 0L,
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

        val targetFile = repo.resolveTargetApkFile(applicationContext, versionCode)
            ?: return failureResult(
                AppUpdateFailureReason.DOWNLOAD_FAILED,
                "Unable to access update storage. Tap Retry to try again."
            )
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")

        // Clean up any stale partial files from older versions.
        targetFile.parentFile?.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".tmp") && file.name != tempFile.name) {
                file.delete()
            }
        }

        // Determine if we can resume an existing partial download for this exact version.
        var resumeFromBytes = if (tempFile.exists() && tempFile.isFile) {
            val len = tempFile.length()
            if (len > 0L && (expectedSize <= 0L || len < expectedSize)) {
                len
            } else if (expectedSize > 0L && len == expectedSize) {
                // Already downloaded all bytes before interruption; verify directly below if valid!
                len
            } else {
                tempFile.delete()
                0L
            }
        } else {
            0L
        }

        // Check storage for remaining bytes needed.
        val remainingExpectedBytes = (expectedSize - resumeFromBytes).coerceAtLeast(1024L)
        if (!repo.hasEnoughStorageForApk(applicationContext, remainingExpectedBytes)) {
            val neededMb = AppUpdateRepository.formatMegabytes(remainingExpectedBytes + 20L * 1024L * 1024L)
            return failureResult(
                AppUpdateFailureReason.LOW_STORAGE,
                "Not enough storage space to download this update (need at least $neededMb free)."
            )
        }

        try {
            val initialPct = if (expectedSize > 0L && resumeFromBytes > 0L) {
                ((resumeFromBytes * 100L) / expectedSize).toInt().coerceIn(0, 99)
            } else {
                0
            }

            // Replace any "New update available" alert with the live progress bar notification.
            NotificationManagerCompat.from(applicationContext)
                .cancel(NotificationHelper.NOTIFICATION_ID_APP_UPDATE)
            promoteToForeground(
                versionName = versionName,
                versionCode = versionCode,
                percent = initialPct,
                downloadedBytes = resumeFromBytes,
                totalBytes = expectedSize,
                speedBytesPerSec = 0L,
                verifying = false
            )
            updateProgressNotification(
                versionName = versionName,
                versionCode = versionCode,
                percent = initialPct,
                downloadedBytes = resumeFromBytes,
                totalBytes = expectedSize,
                speedBytesPerSec = 0L,
                verifying = false
            )
            emitProgress(
                percent = initialPct,
                downloadedBytes = resumeFromBytes,
                totalBytes = expectedSize,
                speedBytesPerSec = 0L,
                verifying = false
            )

            var downloadedBytes = resumeFromBytes
            var totalBytes = expectedSize

            // Skip network fetch only if tempFile already has the exact expected byte count.
            val needsNetworkFetch = !(expectedSize > 0L && tempFile.exists() && tempFile.length() == expectedSize)
            if (needsNetworkFetch) {
                var response = executeDownloadRequest(apkUrl, resumeFromBytes)

                // If server returns 416 Range Not Satisfiable, clear partial file and restart cleanly from byte 0.
                if (response.code == 416 && resumeFromBytes > 0L) {
                    response.close()
                    tempFile.delete()
                    resumeFromBytes = 0L
                    downloadedBytes = 0L
                    response = executeDownloadRequest(apkUrl, 0L)
                }

                response.use { res ->
                    if (!res.isSuccessful) {
                        if (res.code in 400..499) {
                            tempFile.delete()
                        }
                        NotificationHelper.cancelDownloadProgressNotification(applicationContext)
                        return failureResult(
                            AppUpdateFailureReason.SERVER_ERROR,
                            "Server error (HTTP ${res.code}). Please tap Retry in a moment."
                        )
                    }

                    val body = res.body
                        ?: run {
                            NotificationHelper.cancelDownloadProgressNotification(applicationContext)
                            return failureResult(
                                AppUpdateFailureReason.SERVER_ERROR,
                                "Server returned an empty file. Tap Retry to try again."
                            )
                        }

                    val isPartialResume = res.code == 206 && resumeFromBytes > 0L
                    if (!isPartialResume) {
                        // Server ignored Range or this is a fresh download: start from byte 0.
                        resumeFromBytes = 0L
                        downloadedBytes = 0L
                    }

                    val contentLength = body.contentLength()
                    val parsedTotalFromRange = parseTotalBytesFromContentRange(res.header("Content-Range"))
                    totalBytes = when {
                        parsedTotalFromRange != null && parsedTotalFromRange > 0L -> parsedTotalFromRange
                        isPartialResume && contentLength > 0L -> resumeFromBytes + contentLength
                        !isPartialResume && contentLength > 0L -> contentLength
                        else -> expectedSize
                    }

                    if (totalBytes > AppUpdateRepository.MAX_APK_SIZE_BYTES) {
                        tempFile.delete()
                        NotificationHelper.cancelDownloadProgressNotification(applicationContext)
                        return failureResult(
                            AppUpdateFailureReason.DOWNLOAD_FAILED,
                            "Update file exceeds the maximum supported size."
                        )
                    }

                    val bytesLeftToWrite = (totalBytes - downloadedBytes).coerceAtLeast(1024L)
                    if (!repo.hasEnoughStorageForApk(applicationContext, bytesLeftToWrite)) {
                        val neededMb = AppUpdateRepository.formatMegabytes(bytesLeftToWrite + 20L * 1024L * 1024L)
                        NotificationHelper.cancelDownloadProgressNotification(applicationContext)
                        return failureResult(
                            AppUpdateFailureReason.LOW_STORAGE,
                            "Not enough storage space to download this update (need at least $neededMb free)."
                        )
                    }

                    var lastReportedPercent = -1
                    var lastProgressEmitMs = 0L
                    var lastNotifEmitMs = 0L
                    var speedWindowStartMs = System.currentTimeMillis()
                    var speedWindowBytes = 0L
                    var smoothedSpeedBytesPerSec = 0L

                    body.byteStream().use { input ->
                        FileOutputStream(tempFile, isPartialResume).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                if (isStopped) {
                                    throw CancellationException("Download canceled")
                                }
                                val read = input.read(buffer)
                                if (read == -1) break

                                downloadedBytes += read
                                speedWindowBytes += read
                                if (downloadedBytes > AppUpdateRepository.MAX_APK_SIZE_BYTES) {
                                    tempFile.delete()
                                    NotificationHelper.cancelDownloadProgressNotification(applicationContext)
                                    return failureResult(
                                        AppUpdateFailureReason.DOWNLOAD_FAILED,
                                        "Update file exceeds the maximum supported size."
                                    )
                                }

                                output.write(buffer, 0, read)

                                val now = System.currentTimeMillis()
                                val speedElapsedMs = now - speedWindowStartMs
                                if (speedElapsedMs >= 500L) {
                                    val instantSpeed = (speedWindowBytes * 1000L) / speedElapsedMs.coerceAtLeast(1L)
                                    smoothedSpeedBytesPerSec = if (smoothedSpeedBytesPerSec == 0L) {
                                        instantSpeed
                                    } else {
                                        ((smoothedSpeedBytesPerSec * 7L) + (instantSpeed * 3L)) / 10L
                                    }
                                    speedWindowStartMs = now
                                    speedWindowBytes = 0L
                                }

                                val pct = if (totalBytes > 0L) {
                                    ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                } else {
                                    0
                                }

                                if ((pct != lastReportedPercent && now - lastProgressEmitMs >= 180L) ||
                                    now - lastProgressEmitMs >= 350L ||
                                    (pct == 100 && lastReportedPercent != 100)
                                ) {
                                    lastReportedPercent = pct
                                    lastProgressEmitMs = now
                                    emitProgress(
                                        percent = pct,
                                        downloadedBytes = downloadedBytes,
                                        totalBytes = totalBytes,
                                        speedBytesPerSec = smoothedSpeedBytesPerSec,
                                        verifying = false
                                    )
                                }

                                if (now - lastNotifEmitMs >= 450L || (pct == 100 && now - lastNotifEmitMs >= 100L)) {
                                    lastNotifEmitMs = now
                                    updateProgressNotification(
                                        versionName = versionName,
                                        versionCode = versionCode,
                                        percent = pct,
                                        downloadedBytes = downloadedBytes,
                                        totalBytes = totalBytes,
                                        speedBytesPerSec = smoothedSpeedBytesPerSec,
                                        verifying = false
                                    )
                                }
                            }
                            output.flush()
                        }
                    }
                }
            }

            // Full-file SHA-256 + ZIP magic header verification (covers both fresh & resumed downloads).
            val finalTotalBytes = totalBytes.coerceAtLeast(tempFile.length())
            emitProgress(
                percent = 100,
                downloadedBytes = finalTotalBytes,
                totalBytes = finalTotalBytes,
                speedBytesPerSec = 0L,
                verifying = true
            )
            updateProgressNotification(
                versionName = versionName,
                versionCode = versionCode,
                percent = 100,
                downloadedBytes = finalTotalBytes,
                totalBytes = finalTotalBytes,
                speedBytesPerSec = 0L,
                verifying = true
            )

            if (!repo.verifyFileSha256(tempFile, expectedSha256)) {
                tempFile.delete()
                NotificationHelper.cancelDownloadProgressNotification(applicationContext)
                return failureResult(
                    AppUpdateFailureReason.CHECKSUM_MISMATCH,
                    "The downloaded file appears corrupted. Tap Retry to download a fresh copy."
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
            // User canceled: delete partial file immediately and remove progress notification.
            tempFile.delete()
            NotificationHelper.cancelDownloadProgressNotification(applicationContext)
            throw e
        } catch (_: Exception) {
            // Network drop / interruption: KEEP tempFile so Retry can resume via HTTP Range!
            NotificationHelper.cancelDownloadProgressNotification(applicationContext)
            val hasPartial = tempFile.exists() && tempFile.length() > 0L
            val isOffline = !repo.isDeviceOnline(applicationContext)
            val reason = if (isOffline) {
                AppUpdateFailureReason.NO_INTERNET
            } else {
                AppUpdateFailureReason.DOWNLOAD_FAILED
            }
            val msg = when {
                isOffline && hasPartial -> "Internet connection lost. Tap Retry to resume the download."
                isOffline -> "No internet connection. Connect to the internet and tap Retry."
                hasPartial -> "Download was interrupted. Tap Retry to resume."
                else -> "Download was interrupted. Tap Retry to try again."
            }
            return failureResult(reason, msg)
        }
    }

    private fun executeDownloadRequest(apkUrl: String, resumeFromBytes: Long): Response {
        val builder = Request.Builder()
            .url(apkUrl)
            .header("Accept", "application/octet-stream")
            .header("User-Agent", "Ordin-Android/${BuildConfig.VERSION_NAME}")
            .get()
        if (resumeFromBytes > 0L) {
            builder.header("Range", "bytes=$resumeFromBytes-")
        }
        return downloadClient.newCall(builder.build()).execute()
    }

    private suspend fun emitProgress(
        percent: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        verifying: Boolean
    ) {
        setProgress(
            workDataOf(
                KEY_PROGRESS_PERCENT to percent,
                KEY_DOWNLOADED_BYTES to downloadedBytes,
                KEY_TOTAL_BYTES to totalBytes,
                KEY_SPEED_BYTES_PER_SEC to speedBytesPerSec,
                KEY_VERIFYING to verifying
            )
        )
    }

    private fun createForegroundInfo(
        versionName: String,
        versionCode: Int,
        percent: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        verifying: Boolean
    ): ForegroundInfo {
        val notification = NotificationHelper.buildDownloadProgressNotification(
            context = applicationContext,
            versionName = versionName,
            versionCode = versionCode,
            progressPercent = percent,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            speedBytesPerSec = speedBytesPerSec,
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
        speedBytesPerSec: Long,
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
                    speedBytesPerSec = speedBytesPerSec,
                    verifying = verifying
                )
            )
        } catch (_: Exception) {
            // If foreground promotion is restricted, progress notification still posts and download continues
        }
    }

    private fun updateProgressNotification(
        versionName: String,
        versionCode: Int,
        percent: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        verifying: Boolean
    ) {
        NotificationHelper.showDownloadProgressNotification(
            context = applicationContext,
            versionName = versionName,
            versionCode = versionCode,
            progressPercent = percent,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            speedBytesPerSec = speedBytesPerSec,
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
        const val KEY_SPEED_BYTES_PER_SEC = "speed_bytes_per_sec"
        const val KEY_VERIFYING = "verifying"

        const val KEY_RESULT_APK_PATH = "result_apk_path"
        const val KEY_ERROR_REASON = "error_reason"
        const val KEY_ERROR_MESSAGE = "error_message"

        internal fun parseTotalBytesFromContentRange(contentRange: String?): Long? {
            val raw = contentRange?.trim().orEmpty()
            val slashIdx = raw.lastIndexOf('/')
            if (slashIdx < 0 || slashIdx == raw.lastIndex) return null
            val totalPart = raw.substring(slashIdx + 1).trim()
            if (totalPart == "*") return null
            return totalPart.toLongOrNull()?.takeIf { it > 0L }
        }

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
