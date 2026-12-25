package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.notifications.UpdateNotificationTracker
import com.example.storage.ExamRepository
import com.example.storage.FirestoreExamParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateNotificationAndExamSyncTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        UpdateNotificationTracker.clearForTests(context)
        context.getSharedPreferences("tu_exam_prefs", Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun buildSampleExamFirestoreDoc(
        versionLabel: String = "Exam V1",
        updatedAtMillis: Long = 1798000000000L,
        classesContinue: Boolean = false
    ): Map<String, Any?> {
        return mapOf(
            "version" to versionLabel,
            "updatedAtMillis" to updatedAtMillis,
            "totalClasses" to 1L,
            "totalPapers" to 2L,
            "sourceFileName" to "Fall_2026_Final_Datesheet.pdf",
            "publishedBy" to "sameedjaved86@gmail.com",
            "classesContinueDuringExams" to classesContinue,
            "examData" to mapOf(
                "title" to "Final Term Date Sheet — Fall 2026",
                "version" to 2L,
                "classes" to listOf(
                    mapOf(
                        "program" to "BSCS",
                        "semester" to "1st",
                        "section" to "R",
                        "room" to "R112",
                        "papers" to listOf(
                            mapOf(
                                "date" to "2026-12-31",
                                "start" to "13:30",
                                "end" to "15:30",
                                "code" to "GENR-5101",
                                "title" to "Fehm-e-Quran-I",
                                "teacher" to "Dr. Hafiz Nasir Ali",
                                "starred" to false
                            ),
                            mapOf(
                                "date" to "2027-01-05",
                                "start" to "08:30",
                                "end" to "10:30",
                                "code" to "MATH-5121",
                                "title" to "Mathematics-I (Pre-Calculus I)",
                                "teacher" to "Mr. Aamir Hussain",
                                "starred" to true
                            )
                        )
                    )
                )
            )
        )
    }

    @Test
    fun tracker_suppressesFirstInstallAndNotifiesStrictlyOncePerNewVersion() {
        // First install baseline: must NOT notify
        val first = UpdateNotificationTracker.recordAndShouldNotifyTimetable(
            context = context,
            versionKey = "V1.18_1000",
            updatedAtMillis = 1000L
        )
        assertFalse(first)

        // Same version repeated (e.g. WorkManager after live listener): must NOT notify
        val repeatSame = UpdateNotificationTracker.recordAndShouldNotifyTimetable(
            context = context,
            versionKey = "V1.18_1000",
            updatedAtMillis = 1000L
        )
        assertFalse(repeatSame)

        // Genuinely newer published version: MUST notify once
        val second = UpdateNotificationTracker.recordAndShouldNotifyTimetable(
            context = context,
            versionKey = "V1.19_2000",
            updatedAtMillis = 2000L
        )
        assertTrue(second)

        // Repeat of V1.19 from the other sync path: must NOT notify again
        val repeatSecond = UpdateNotificationTracker.recordAndShouldNotifyTimetable(
            context = context,
            versionKey = "V1.19_2000",
            updatedAtMillis = 2000L
        )
        assertFalse(repeatSecond)

        // Stale older snapshot: must NOT notify
        val stale = UpdateNotificationTracker.recordAndShouldNotifyTimetable(
            context = context,
            versionKey = "V1.17_500",
            updatedAtMillis = 500L
        )
        assertFalse(stale)
    }

    @Test
    fun firestoreExamParser_parsesStructuredExamDataWithCustomTimesAndStarredPapers() {
        val payload = FirestoreExamParser.parseDocumentMap(
            buildSampleExamFirestoreDoc(
                versionLabel = "Exam V2",
                updatedAtMillis = 1798100000000L,
                classesContinue = true
            )
        )
        assertNotNull(payload)
        assertEquals("Exam V2", payload!!.versionLabel)
        assertEquals(true, payload.classesContinueDuringExams)
        assertEquals(1, payload.dateSheet.classes.size)
        val cls = payload.dateSheet.classes.first()
        assertEquals("BSCS", cls.program)
        assertEquals("1st", cls.semester)
        assertEquals("R", cls.section)
        assertEquals("R112", cls.room)
        assertEquals(2, cls.papers.size)
        assertEquals("13:30", cls.papers[0].start)
        assertEquals("15:30", cls.papers[0].end)
        assertFalse(cls.papers[0].starred)
        assertEquals("08:30", cls.papers[1].start)
        assertTrue(cls.papers[1].starred)
    }

    @Test
    fun examRepository_applyRemotePayload_notifiesOnlyAfterFirstBaselineAndPersistsOffline() {
        val repo = ExamRepository(context)
        repo.initialize()

        // First remote sync on a fresh install: applies data & classesContinue, does NOT notify
        val v1 = FirestoreExamParser.parseDocumentMap(
            buildSampleExamFirestoreDoc("Exam V1", 1000L, classesContinue = false)
        )!!
        val r1 = repo.applyRemoteExamPayload(v1, notifyIfNewVersion = true, updatesAlertEnabled = true)
        assertTrue(r1.changed)
        assertFalse(r1.notified)
        assertEquals(false, repo.classesContinueDuringExams.value)

        // Second remote sync with a newly published version: notifies once & updates classesContinue
        val v2 = FirestoreExamParser.parseDocumentMap(
            buildSampleExamFirestoreDoc("Exam V2", 2000L, classesContinue = true)
        )!!
        val r2 = repo.applyRemoteExamPayload(v2, notifyIfNewVersion = true, updatesAlertEnabled = true)
        assertTrue(r2.changed)
        assertTrue(r2.notified)
        assertEquals(true, repo.classesContinueDuringExams.value)

        // Re-applying V2 (e.g. from WorkManager): does NOT notify again
        val r2Dup = repo.applyRemoteExamPayload(v2, notifyIfNewVersion = true, updatesAlertEnabled = true)
        assertFalse(r2Dup.changed)
        assertFalse(r2Dup.notified)

        // Reloading a fresh ExamRepository offline preserves published sheet & setting
        val offlineRepo = ExamRepository(context)
        offlineRepo.initialize()
        assertEquals(1, offlineRepo.examDateSheet.value?.classes?.size)
        assertEquals(true, offlineRepo.classesContinueDuringExams.value)
    }

    @Test
    fun tracker_notifiesOnFirstUploadAfterEmptyTimetableConfirmed() {
        UpdateNotificationTracker.markTimetableEmptyConfirmed(context)

        val firstPublished = UpdateNotificationTracker.recordAndShouldNotifyTimetable(
            context = context,
            versionKey = "V1.0_1000",
            updatedAtMillis = 1000L
        )
        assertTrue(firstPublished)

        val repeatSame = UpdateNotificationTracker.recordAndShouldNotifyTimetable(
            context = context,
            versionKey = "V1.0_1000",
            updatedAtMillis = 1000L
        )
        assertFalse(repeatSame)
    }

    @Test
    fun tracker_notifiesOnFirstUploadAfterEmptyExamConfirmed() {
        UpdateNotificationTracker.markExamEmptyConfirmed(context)

        val firstPublished = UpdateNotificationTracker.recordAndShouldNotifyExam(
            context = context,
            versionKey = "ExamV1_1000",
            updatedAtMillis = 1000L
        )
        assertTrue(firstPublished)

        val repeatSame = UpdateNotificationTracker.recordAndShouldNotifyExam(
            context = context,
            versionKey = "ExamV1_1000",
            updatedAtMillis = 1000L
        )
        assertFalse(repeatSame)
    }

    @Test
    fun tracker_ignoresPartialMultiFacultyKeyWithSameTimestamp() {
        // Initial merged multi-faculty baseline recorded silently
        assertFalse(
            UpdateNotificationTracker.recordAndShouldNotifyTimetable(
                context = context,
                versionKey = "computing:V1.18 | sciences:V1.1_2000",
                updatedAtMillis = 2000L
            )
        )

        // A partial single-faculty snapshot with the same max timestamp must NOT trigger a new alert
        assertFalse(
            UpdateNotificationTracker.recordAndShouldNotifyTimetable(
                context = context,
                versionKey = "V1.1_2000",
                updatedAtMillis = 2000L
            )
        )

        // Re-receiving the full merged key with same timestamp must NOT trigger an alert
        assertFalse(
            UpdateNotificationTracker.recordAndShouldNotifyTimetable(
                context = context,
                versionKey = "computing:V1.18 | sciences:V1.1_2000",
                updatedAtMillis = 2000L
            )
        )

        // A genuinely newer publish (higher timestamp) MUST trigger once
        assertTrue(
            UpdateNotificationTracker.recordAndShouldNotifyTimetable(
                context = context,
                versionKey = "computing:V1.18 | sciences:V1.2_3000",
                updatedAtMillis = 3000L
            )
        )

        // Reopening with the same new version must NOT trigger again
        assertFalse(
            UpdateNotificationTracker.recordAndShouldNotifyTimetable(
                context = context,
                versionKey = "computing:V1.18 | sciences:V1.2_3000",
                updatedAtMillis = 3000L
            )
        )
    }

    @Test
    fun timetableParser_missingUpdatedAtMillisIsDeterministicZero() {
        val doc = mapOf(
            "version" to "V1.18",
            "timetableData" to mapOf(
                "meta" to mapOf("version" to "V1.18"),
                "days" to listOf("Monday"),
                "classes" to listOf(
                    mapOf(
                        "id" to "BSCS-1-R",
                        "label" to "BSCS 1ST R",
                        "programCode" to "BSCS",
                        "program" to "BS Computer Science",
                        "semester" to 1L,
                        "shift" to "regular"
                    )
                ),
                "timetable" to mapOf(
                    "BSCS-1-R" to mapOf("Monday" to emptyList<Any>())
                )
            )
        )
        val parsed = com.example.storage.FirestoreTimetableParser.parseDocumentMap(doc)
        assertNotNull(parsed)
        assertEquals(0L, parsed!!.updatedAtMillis)
    }
}


