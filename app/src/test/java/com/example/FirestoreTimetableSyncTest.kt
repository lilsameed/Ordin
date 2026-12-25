package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.model.UserProfile
import com.example.storage.FirestoreTimetableParser
import com.example.storage.TimetableRepository
import com.example.storage.local.TimetableDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FirestoreTimetableSyncTest {

    private fun buildSampleFirestoreDoc(
        version: String = "V2.1",
        updatedAtMillis: Long = 1798000000000L
    ): Map<String, Any?> {
        return mapOf(
            "version" to version,
            "updatedAtMillis" to updatedAtMillis,
            "totalClasses" to 1L,
            "totalLectures" to 1L,
            "sourceFileName" to "TT_DCSIT_FALL_2026_V_2_1.xlsx",
            "publishedBy" to "sameedjaved86@gmail.com",
            "timetableData" to mapOf(
                "meta" to mapOf(
                    "version" to version,
                    "sheetName" to "Timetable Fall 2026 ($version)",
                    "department" to "Department of Computer Science & IT",
                    "source" to "TT_DCSIT_FALL_2026_V_2_1.xlsx",
                    "note" to null
                ),
                "timeSlots" to listOf(
                    mapOf("start" to "08:00", "end" to "10:00")
                ),
                "days" to listOf("Monday", "Tuesday"),
                "classes" to listOf(
                    mapOf(
                        "id" to "BSCS-1-R",
                        "label" to "BSCS 1ST R",
                        "programCode" to "BSCS",
                        "program" to "BS Computer Science",
                        "semester" to 1L, // Firestore returns Long for integers
                        "shift" to "regular",
                        "section" to null
                    )
                ),
                "timetable" to mapOf(
                    "BSCS-1-R" to mapOf(
                        "Monday" to listOf(
                            mapOf(
                                "start" to "08:00",
                                "end" to "10:00",
                                "subject" to "Programming Fundamentals",
                                "code" to "COMP-5101",
                                "type" to "Theory",
                                "teacher" to "Mr. Jahanzaib Ali Khan",
                                "teacherKey" to "mr jahanzaib ali khan",
                                "room" to "R110",
                                "raw" to "Programming Fundamentals\nCOMP-5101 (T) Mr. Jahanzaib Ali Khan R110"
                            )
                        ),
                        "Tuesday" to emptyList<Any>()
                    )
                )
            )
        )
    }

    @Test
    fun parseDocumentMap_mapsFirestorePayloadWithLongNumbersIntoTimetableData() {
        val payload = FirestoreTimetableParser.parseDocumentMap(buildSampleFirestoreDoc())
        assertNotNull(payload)
        assertEquals("V2.1", payload!!.version)
        assertEquals(1, payload.timetableData.classes.size)
        val cls = payload.timetableData.classes.first()
        assertEquals("BSCS-1-R", cls.id)
        assertEquals("BS Computer Science", cls.program)
        assertEquals(1, cls.semester)
        val lec = payload.timetableData.timetable["BSCS-1-R"]?.get("Monday")?.firstOrNull()
        assertNotNull(lec)
        assertEquals("Programming Fundamentals", lec!!.subject)
        assertEquals("R110", lec.room)
        assertEquals("mr jahanzaib ali khan", lec.teacherKey)
    }

    @Test
    fun parseDocumentMap_returnsNullOnMalformedOrEmptyClasses() {
        assertNull(FirestoreTimetableParser.parseDocumentMap(emptyMap()))
        val emptyClasses = mapOf(
            "version" to "V1.0",
            "updatedAtMillis" to 1000L,
            "timetableData" to mapOf(
                "meta" to mapOf("version" to "V1.0"),
                "timeSlots" to emptyList<Any>(),
                "days" to listOf("Monday"),
                "classes" to emptyList<Any>(),
                "timetable" to emptyMap<String, Any>()
            )
        )
        assertNull(FirestoreTimetableParser.parseDocumentMap(emptyClasses))
    }

    @Test
    fun applyFirestoreTimetable_savesToRoomPreservesSelectedClassAndUpdatesTimestamp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, TimetableDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = TimetableRepository(context = context, database = db)
            repo.saveUserProfile(
                UserProfile.Student(
                    department = "Faculty of Computing",
                    programCode = "BSCS",
                    programName = "BS Computer Science",
                    semester = 1,
                    shift = "regular",
                    section = null
                )
            )

            val payload = FirestoreTimetableParser.parseDocumentMap(buildSampleFirestoreDoc("V2.2"))!!
            val applied = repo.applyFirestoreTimetable(payload, isUserTriggered = false)

            assertTrue(applied)
            assertEquals("V2.2", repo.timetableState.value?.meta?.version)
            assertEquals("BSCS-1-R", repo.selectedClass.value?.classId)
            assertTrue(repo.isLiveSource.value)
            assertTrue(repo.lastCheckedTime.value.isNotBlank())
            assertEquals(1, db.timetableCacheDao().getClasses().size)
            assertEquals(1, db.timetableCacheDao().getAllLectures().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun initialize_clearsLegacyBundledCacheAndStartsEmpty() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, TimetableDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            db.timetableCacheDao().insertMeta(
                com.example.storage.local.TimetableMetaEntity(
                    version = "V1.6",
                    sheetName = "Bundled Fall 2026 V1.6",
                    department = "Department of Computer Science & IT",
                    source = "Bundled",
                    note = null,
                    daysCsv = "Monday,Tuesday,Wednesday,Thursday,Friday",
                    contentHash = "bundled_V1.6",
                    isLiveSource = false,
                    cachedAtMillis = 1000L
                )
            )
            db.timetableCacheDao().insertClasses(
                listOf(
                    com.example.storage.local.ClassEntity(
                        id = "BSCS-1-R",
                        label = "BSCS 1ST R",
                        programCode = "BSCS",
                        program = "BS Computer Science",
                        semester = 1,
                        shift = "regular",
                        section = null,
                        sortOrder = 0
                    )
                )
            )
            val repo = TimetableRepository(context = context, database = db)
            repo.initialize(skipRemoteCheck = true)

            assertEquals(0, repo.timetableState.value?.classes?.size ?: -1)
            assertEquals(0, db.timetableCacheDao().getClasses().size)
            assertNull(db.timetableCacheDao().getMeta())
            assertNull(repo.examRepository.examDateSheet.value)
        } finally {
            db.close()
        }
    }
}
