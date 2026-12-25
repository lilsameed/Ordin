package com.example.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.model.ClassInfo
import com.example.model.Lecture
import com.example.model.MetaData
import com.example.model.TimeSlot
import com.example.model.TimetableData
import com.example.storage.local.TimetableDatabase
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TimetableRoomCacheTest {

    private lateinit var context: Context
    private lateinit var database: TimetableDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("tu_timetable_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        database = Room.inMemoryDatabaseBuilder(context, TimetableDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun sampleTimetable(version: String, subjectName: String): TimetableData {
        val class1 = ClassInfo(
            id = "BSCS-1-R",
            label = "BSCS 1ST R",
            programCode = "BSCS",
            program = "BS Computer Science",
            semester = 1,
            shift = "regular",
            section = null
        )
        val class2 = ClassInfo(
            id = "BSIT-7-R",
            label = "BSIT 7TH R",
            programCode = "BSIT",
            program = "BS Information Technology",
            semester = 7,
            shift = "regular",
            section = null
        )
        val lec1 = Lecture(
            start = "08:00",
            end = "10:00",
            subject = subjectName,
            code = "COMP-5101",
            type = "Theory",
            teacher = "Mr. Jahanzaib Ali Khan",
            teacherKey = "jahanzaib ali khan",
            room = "R110",
            raw = "$subjectName (Mr. Jahanzaib Ali Khan) R110"
        )
        val lec2 = Lecture(
            start = "10:00",
            end = "12:00",
            subject = "IT Infrastructure",
            code = "ITCC-407",
            type = "Theory",
            teacher = "Ms. Seemal Niazi",
            teacherKey = "seemal niazi",
            room = "R221",
            raw = "IT Infrastructure (Ms. Seemal Niazi) R221"
        )
        return TimetableData(
            meta = MetaData(
                version = version,
                sheetName = "Timetable Fall 2026 ($version)",
                department = "Department of Computer Science & IT",
                source = "Remote University Sheet"
            ),
            timeSlots = listOf(
                TimeSlot("08:00", "10:00"),
                TimeSlot("10:00", "12:00")
            ),
            days = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday"),
            classes = listOf(class1, class2),
            timetable = mapOf(
                "BSCS-1-R" to mapOf("Monday" to listOf(lec1)),
                "BSIT-7-R" to mapOf("Monday" to listOf(lec2))
            )
        )
    }

    @Test
    fun downloadedTimetablePersistsInRoomAndReloadsOfflineForStudentsAndFaculty() = runBlocking {
        val onlineRepo = TimetableRepository(context, database)
        val downloaded = sampleTimetable(version = "V2.1", subjectName = "Programming Fundamentals")

        onlineRepo.cacheDownloadedTimetable(
            parsedData = downloaded,
            contentHash = "hash_v2_1",
            isLiveSource = true
        )

        // Simulate fresh offline launch using the same Room database with no network call
        val offlineRepo = TimetableRepository(context, database)
        offlineRepo.initialize(skipRemoteCheck = true)

        val reloaded = offlineRepo.timetableState.value
        assertNotNull(reloaded)
        assertEquals("V2.1", reloaded!!.meta.version)
        assertEquals(2, reloaded.classes.size)
        assertTrue(offlineRepo.isLiveSource.value)

        // Student schedule available offline
        val studentLectures = reloaded.timetable["BSCS-1-R"]?.get("Monday").orEmpty()
        assertEquals(1, studentLectures.size)
        assertEquals("Programming Fundamentals", studentLectures[0].subject)
        assertEquals("R110", studentLectures[0].room)

        // Faculty schedule available offline via TeacherIndex
        val teacherIdx = offlineRepo.teacherIndex.value
        assertNotNull(teacherIdx)
        val facultyLectures = teacherIdx!!.byTeacher["jahanzaib ali khan"]?.get("Monday").orEmpty()
        assertEquals(1, facultyLectures.size)
        assertEquals("Programming Fundamentals", facultyLectures[0].subject)
        assertEquals(listOf("BSCS 1ST R"), facultyLectures[0].classLabels)

        // Reactive Room Flow queries return exact student and faculty rows
        val cachedStudentFlow = offlineRepo.observeCachedLecturesForClass("BSCS-1-R").first()
        assertEquals(1, cachedStudentFlow.size)
        assertEquals("COMP-5101", cachedStudentFlow[0].code)

        val cachedFacultyFlow = offlineRepo.observeCachedLecturesForTeacher("seemal niazi").first()
        assertEquals(1, cachedFacultyFlow.size)
        assertEquals("IT Infrastructure", cachedFacultyFlow[0].subject)
        assertEquals("BSIT 7TH R", cachedFacultyFlow[0].classLabel)

        val cacheInfo = offlineRepo.offlineCacheInfo.first()
        assertTrue(cacheInfo.isAvailable)
        assertEquals("V2.1", cacheInfo.version)
        assertEquals(2, cacheInfo.classCount)
        assertEquals(2, cacheInfo.lectureCount)
        assertTrue(cacheInfo.isLiveSource)
    }

    @Test
    fun replacingSnapshotUpdatesRoomAtomicallyWithoutStaleRows() = runBlocking {
        val repo = TimetableRepository(context, database)

        repo.cacheDownloadedTimetable(
            parsedData = sampleTimetable(version = "V1.6", subjectName = "Old Course"),
            contentHash = "hash_v1_6",
            isLiveSource = true
        )
        repo.cacheDownloadedTimetable(
            parsedData = sampleTimetable(version = "V2.5", subjectName = "Updated Algorithms"),
            contentHash = "hash_v2_5",
            isLiveSource = true
        )

        val snapshot = repo.observeCachedTimetable().first()
        assertNotNull(snapshot)
        assertEquals("V2.5", snapshot!!.meta.version)
        val lectures = snapshot.timetable["BSCS-1-R"]?.get("Monday").orEmpty()
        assertEquals(1, lectures.size)
        assertEquals("Updated Algorithms", lectures[0].subject)

        val cacheInfo = repo.offlineCacheInfo.first()
        assertEquals(2, cacheInfo.lectureCount)
    }

    @Test
    fun legacySharedPreferencesCacheMigratesToRoomAndClearsPrefKey() = runBlocking {
        val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        val adapter = moshi.adapter(TimetableData::class.java)
        val legacyData = sampleTimetable(version = "V1.9", subjectName = "Data Structures")
        val prefs = context.getSharedPreferences("tu_timetable_prefs", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("cached_timetable_json", adapter.toJson(legacyData))
            .putString("last_content_hash", "legacy_hash")
            .putBoolean("is_live_source", true)
            .commit()

        val repo = TimetableRepository(context, database)
        repo.initialize(skipRemoteCheck = true)

        assertNull(prefs.getString("cached_timetable_json", null))
        val cacheInfo = repo.offlineCacheInfo.first()
        assertTrue(cacheInfo.isAvailable)
        assertEquals("V1.9", cacheInfo.version)
        assertEquals(2, cacheInfo.classCount)
        assertEquals(2, cacheInfo.lectureCount)
        assertEquals("Data Structures", repo.timetableState.value?.timetable?.get("BSCS-1-R")?.get("Monday")?.first()?.subject)
    }

    @Test
    fun emptyCacheInfoReportsUnavailableBeforeInitialization() = runBlocking {
        val repo = TimetableRepository(context, database)
        val info = repo.offlineCacheInfo.first()
        assertFalse(info.isAvailable)
        assertEquals(0, info.classCount)
        assertEquals(0, info.lectureCount)
    }
}
