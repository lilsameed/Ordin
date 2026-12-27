package com.example

import com.example.storage.AppUpdateRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppUpdateRepositoryTest {

    private val sampleSha256 = "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2"

    @Test
    fun parseReleaseFields_acceptsValidFirestoreReleaseRecord() {
        val info = AppUpdateRepository.parseReleaseFields(
            versionCodeRaw = 108L,
            versionNameRaw = "1.8.0",
            apkUrlRaw = "https://github.com/lilsameed/Ordin/releases/download/v108/app-release.apk",
            fileSizeRaw = 18_450_000L,
            sha256Raw = sampleSha256.uppercase(),
            notesRaw = "Faster timetable sync and smoother update flow."
        )

        assertNotNull(info)
        assertEquals(108, info!!.latestVersionCode)
        assertEquals("1.8.0", info.latestVersionName)
        assertEquals(18_450_000L, info.fileSizeBytes)
        assertEquals(sampleSha256, info.sha256)
        assertEquals("Faster timetable sync and smoother update flow.", info.notes)
    }

    @Test
    fun parseReleaseFields_rejectsInvalidUrlChecksumOrSize() {
        // HTTP instead of HTTPS
        assertNull(
            AppUpdateRepository.parseReleaseFields(
                versionCodeRaw = 108,
                versionNameRaw = "1.8.0",
                apkUrlRaw = "http://github.com/lilsameed/Ordin/releases/download/v108/app-release.apk",
                fileSizeRaw = 18_000_000L,
                sha256Raw = sampleSha256,
                notesRaw = "notes"
            )
        )

        // Bad SHA-256 length
        assertNull(
            AppUpdateRepository.parseReleaseFields(
                versionCodeRaw = 108,
                versionNameRaw = "1.8.0",
                apkUrlRaw = "https://github.com/lilsameed/Ordin/releases/download/v108/app-release.apk",
                fileSizeRaw = 18_000_000L,
                sha256Raw = "not-a-valid-sha256",
                notesRaw = "notes"
            )
        )

        // Zero size
        assertNull(
            AppUpdateRepository.parseReleaseFields(
                versionCodeRaw = 108,
                versionNameRaw = "1.8.0",
                apkUrlRaw = "https://github.com/lilsameed/Ordin/releases/download/v108/app-release.apk",
                fileSizeRaw = 0L,
                sha256Raw = sampleSha256,
                notesRaw = "notes"
            )
        )
    }

    @Test
    fun shouldShowUpdateDialogForDay_respectsLaterSameDayAndShowsNextDayOrNewerVersion() {
        // First time: always show
        assertTrue(
            AppUpdateRepository.shouldShowUpdateDialogForDay(
                dismissedDateKey = null,
                dismissedVersionCode = 0,
                releaseVersionCode = 108,
                todayDateKey = "2026-12-27"
            )
        )

        // Dismissed today for same version: do not show again today
        assertFalse(
            AppUpdateRepository.shouldShowUpdateDialogForDay(
                dismissedDateKey = "2026-12-27",
                dismissedVersionCode = 108,
                releaseVersionCode = 108,
                todayDateKey = "2026-12-27"
            )
        )

        // Next calendar day: show again on first open
        assertTrue(
            AppUpdateRepository.shouldShowUpdateDialogForDay(
                dismissedDateKey = "2026-12-27",
                dismissedVersionCode = 108,
                releaseVersionCode = 108,
                todayDateKey = "2026-12-28"
            )
        )

        // Even newer release published same day: always point to latest immediately
        assertTrue(
            AppUpdateRepository.shouldShowUpdateDialogForDay(
                dismissedDateKey = "2026-12-27",
                dismissedVersionCode = 108,
                releaseVersionCode = 109,
                todayDateKey = "2026-12-27"
            )
        )
    }

    @Test
    fun shouldSendDailyNotification_limitsToOncePerDayUnlessNewerReleaseArrives() {
        assertTrue(
            AppUpdateRepository.shouldSendDailyNotification(
                lastNotifiedDateKey = null,
                lastNotifiedVersionCode = 0,
                releaseVersionCode = 108,
                todayDateKey = "2026-12-27"
            )
        )
        assertFalse(
            AppUpdateRepository.shouldSendDailyNotification(
                lastNotifiedDateKey = "2026-12-27",
                lastNotifiedVersionCode = 108,
                releaseVersionCode = 108,
                todayDateKey = "2026-12-27"
            )
        )
        assertTrue(
            AppUpdateRepository.shouldSendDailyNotification(
                lastNotifiedDateKey = "2026-12-27",
                lastNotifiedVersionCode = 108,
                releaseVersionCode = 108,
                todayDateKey = "2026-12-28"
            )
        )
        assertTrue(
            AppUpdateRepository.shouldSendDailyNotification(
                lastNotifiedDateKey = "2026-12-27",
                lastNotifiedVersionCode = 108,
                releaseVersionCode = 109,
                todayDateKey = "2026-12-27"
            )
        )
    }

    @Test
    fun verifyFileSha256_validatesMatchingZipPayloadAndRejectsTamperedFile() {
        val repo = AppUpdateRepository()
        val tempFile = File.createTempFile("ordin-test-apk", ".apk")
        try {
            val payload = ByteArray(2048) { 0x42 }
            // Valid ZIP/APK magic header PK\x03\x04
            payload[0] = 0x50
            payload[1] = 0x4B
            payload[2] = 0x03
            payload[3] = 0x04
            tempFile.writeBytes(payload)

            val expectedHash = MessageDigest.getInstance("SHA-256")
                .digest(payload)
                .joinToString("") { "%02x".format(it) }

            assertTrue(repo.verifyFileSha256(tempFile, expectedHash))
            assertFalse(repo.verifyFileSha256(tempFile, sampleSha256))
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun formatMegabytes_formatsCleanOneDecimalLabel() {
        assertEquals("0.0 MB", AppUpdateRepository.formatMegabytes(0L))
        assertEquals("10.0 MB", AppUpdateRepository.formatMegabytes(10L * 1024L * 1024L))
        assertEquals("18.5 MB", AppUpdateRepository.formatMegabytes((18.5 * 1024.0 * 1024.0).toLong()))
    }

    @Test
    fun formatSpeed_formatsKilobytesAndMegabytesPerSecond() {
        assertEquals("", AppUpdateRepository.formatSpeed(0L))
        assertEquals("512 KB/s", AppUpdateRepository.formatSpeed(512L * 1024L))
        assertEquals("2.5 MB/s", AppUpdateRepository.formatSpeed((2.5 * 1024.0 * 1024.0).toLong()))
    }

    @Test
    fun parseTotalBytesFromContentRange_extractsTotalSizeOn206Resume() {
        assertEquals(
            24_500_000L,
            com.example.notifications.ApkDownloadWorker.parseTotalBytesFromContentRange(
                "bytes 1048576-24499999/24500000"
            )
        )
        assertNull(
            com.example.notifications.ApkDownloadWorker.parseTotalBytesFromContentRange("bytes 0-100/*")
        )
        assertNull(
            com.example.notifications.ApkDownloadWorker.parseTotalBytesFromContentRange(null)
        )
    }
}
