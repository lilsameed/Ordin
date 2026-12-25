package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.DepartmentsData
import com.example.model.ExamClassSchedule
import com.example.model.ExamDateSheet
import com.example.model.ExamPaper
import com.example.model.SelectedClassFilter
import com.example.model.UserProfile
import com.example.storage.FirestoreTimetableParser
import com.example.storage.MultiFacultyMerger
import com.example.storage.TimetableRepository
import com.example.storage.local.TimetableDatabase
import com.example.util.ExamScheduleEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MultiFacultySyncAndResolutionTest {

    private fun buildLegacyComputingDoc(): Map<String, Any?> {
        return mapOf(
            "version" to "V1.18",
            "updatedAtMillis" to 1798000000000L,
            "sourceFileName" to "TT_DCSIT_FALL_2026_V_1_18.xlsx",
            "timetableData" to mapOf(
                "meta" to mapOf(
                    "version" to "V1.18",
                    "sheetName" to "Timetable Fall 2026 (V1.18)",
                    "department" to "Department of Computer Science & IT"
                ),
                "timeSlots" to listOf(
                    mapOf("start" to "08:00", "end" to "09:30")
                ),
                "days" to listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday"),
                "classes" to listOf(
                    mapOf(
                        "id" to "BSCS-1-R",
                        "label" to "BSCS 1ST R",
                        "programCode" to "BSCS",
                        "program" to "BS Computer Science",
                        "semester" to 1L,
                        "shift" to "regular",
                        "section" to null
                    )
                ),
                "timetable" to mapOf(
                    "BSCS-1-R" to mapOf(
                        "Monday" to listOf(
                            mapOf(
                                "start" to "08:00",
                                "end" to "09:30",
                                "subject" to "Programming Fundamentals",
                                "code" to "COMP-5101",
                                "type" to "Theory",
                                "teacher" to "Mr. Jahanzaib Ali Khan",
                                "room" to "R110"
                            )
                        )
                    )
                )
            )
        )
    }

    private fun buildSciencesDoc(): Map<String, Any?> {
        return mapOf(
            "version" to "V1.1",
            "facultyId" to "sciences",
            "facultyName" to "Sciences",
            "updatedAtMillis" to 1798100000000L,
            "sourceFileName" to "Sciences_Timetable_Fall_2026.xlsx",
            "timetableData" to mapOf(
                "meta" to mapOf(
                    "version" to "V1.1",
                    "sheetName" to "Sciences Fall 2026",
                    "faculty" to "Sciences",
                    "department" to "Sciences"
                ),
                "timeSlots" to listOf(
                    mapOf("start" to "08:30", "end" to "10:00")
                ),
                "days" to listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday"),
                "classes" to listOf(
                    mapOf(
                        "id" to "BS_CHEMISTRY-1-A",
                        "label" to "BS Chemistry 1ST A",
                        "programCode" to "BS_CHEMISTRY",
                        "program" to "BS Chemistry",
                        "semester" to 1L,
                        "shift" to "regular",
                        "section" to "A",
                        "faculty" to "Sciences",
                        "department" to "Chemistry"
                    ),
                    mapOf(
                        "id" to "BS_PHYSICS-3-SS",
                        "label" to "BS Physics 3RD SS",
                        "programCode" to "BS_PHYSICS",
                        "program" to "BS Physics",
                        "semester" to 3L,
                        "shift" to "second",
                        "section" to "SS",
                        "faculty" to "Sciences",
                        "department" to "Physics"
                    )
                ),
                "timetable" to mapOf(
                    "BS_CHEMISTRY-1-A" to mapOf(
                        "Monday" to listOf(
                            mapOf(
                                "start" to "08:30",
                                "end" to "10:00",
                                "subject" to "Inorganic Chemistry",
                                "code" to "CHEM-5101",
                                "type" to "Theory",
                                "frequency" to "weekly",
                                "teacher" to "Dr. Ayesha Noor",
                                "room" to "S-102",
                                "note" to "Lab briefing"
                            )
                        )
                    ),
                    "BS_PHYSICS-3-SS" to mapOf(
                        "Tuesday" to listOf(
                            mapOf(
                                "start" to "14:00",
                                "end" to "15:30",
                                "subject" to "Electromagnetism",
                                "code" to "PHYS-5202",
                                "type" to "Theory",
                                "teacher" to "Mr. Bilal Tariq",
                                "room" to "S-204"
                            )
                        )
                    )
                )
            )
        )
    }

    @Test
    fun mergeTimetablePayloads_preservesLegacyComputingAndNewSciencesAndResolvesClasses() {
        val legacyComputing = FirestoreTimetableParser.parseDocumentMap(buildLegacyComputingDoc())!!
        val sciences = FirestoreTimetableParser.parseDocumentMap(buildSciencesDoc())!!

        val merged = MultiFacultyMerger.mergeTimetablePayloads(
            facultyPayloads = mapOf("sciences" to sciences),
            legacyComputing = legacyComputing
        )
        assertNotNull(merged)
        val data = merged!!.timetableData

        // Legacy CS & IT + both Sciences classes must coexist
        assertEquals(3, data.classes.size)
        assertNotNull(data.timetable["BSCS-1-R"]?.get("Monday")?.firstOrNull())
        assertNotNull(data.timetable["BS_CHEMISTRY-1-A"]?.get("Monday")?.firstOrNull())
        assertNotNull(data.timetable["BS_PHYSICS-3-SS"]?.get("Tuesday")?.firstOrNull())

        // Resolve legacy Computing profile saved as "Faculty of Computing"
        val legacyFilter = SelectedClassFilter(
            departmentName = "Faculty of Computing",
            programCode = "BSCS",
            programName = "BS Computer Science",
            semester = 1,
            shift = "regular",
            section = null
        )
        assertEquals("BSCS-1-R", data.resolveClassId(legacyFilter))

        // Resolve Sciences regular-shift sectioned class (BS_CHEMISTRY sem 1 section A)
        val chemFilter = SelectedClassFilter(
            departmentName = "Chemistry",
            programCode = "BS_CHEMISTRY",
            programName = "BS Chemistry",
            semester = 1,
            shift = "regular",
            section = "A"
        )
        val resolvedChem = data.resolveClassInfo(chemFilter)
        assertNotNull(resolvedChem)
        assertEquals("BS_CHEMISTRY-1-A", resolvedChem!!.id)
        assertEquals("Sciences", resolvedChem.faculty)
        assertEquals("Chemistry", resolvedChem.department)
        assertEquals("A", resolvedChem.section)
    }

    @Test
    fun applyFirestoreTimetable_repairsEmptyRoomAndStateEvenWhenHashMatchesPrefs() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, TimetableDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val legacyComputing = FirestoreTimetableParser.parseDocumentMap(buildLegacyComputingDoc())!!
            val sciences = FirestoreTimetableParser.parseDocumentMap(buildSciencesDoc())!!
            val merged = MultiFacultyMerger.mergeTimetablePayloads(
                facultyPayloads = mapOf("sciences" to sciences),
                legacyComputing = legacyComputing
            )!!

            val lectureCount = merged.timetableData.timetable.values.sumOf { d -> d.values.sumOf { it.size } }
            val matchingHash = "fs_${merged.version}_${merged.updatedAtMillis}_${merged.timetableData.classes.size}_$lectureCount"

            // Simulate post-destructive-migration state: prefs remember old hash & live flags,
            // while Room tables and in-memory state are empty.
            context.getSharedPreferences("tu_timetable_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("last_content_hash", matchingHash)
                .putBoolean("is_live_source", true)
                .putBoolean("has_firestore_timetable", true)
                .commit()

            val repo = TimetableRepository(context = context, database = db)
            repo.saveUserProfile(
                UserProfile.Student(
                    department = "Chemistry",
                    programCode = "BS_CHEMISTRY",
                    programName = "BS Chemistry",
                    semester = 1,
                    shift = "regular",
                    section = "A"
                )
            )

            val applied = repo.applyFirestoreTimetable(merged, isUserTriggered = false)
            assertTrue("Expected Room & state to repopulate even with matching hash", applied)
            assertEquals(3, repo.timetableState.value?.classes?.size)
            assertEquals("BS_CHEMISTRY-1-A", repo.selectedClass.value?.resolvedClassId)
            assertEquals("BS_CHEMISTRY-1-A", repo.selectedClass.value?.classId)

            // Verify Room v3 round-trip preserves faculty, department, frequency, and note
            val repoReloaded = TimetableRepository(context = context, database = db)
            repoReloaded.initialize(skipRemoteCheck = true)
            val reloadedData = repoReloaded.timetableState.value
            assertNotNull(reloadedData)
            assertEquals(3, reloadedData!!.classes.size)

            val chemClass = reloadedData.classes.firstOrNull { it.id == "BS_CHEMISTRY-1-A" }
            assertEquals("Sciences", chemClass?.faculty)
            assertEquals("Chemistry", chemClass?.department)

            val chemLec = reloadedData.timetable["BS_CHEMISTRY-1-A"]?.get("Monday")?.firstOrNull()
            assertEquals("weekly", chemLec?.frequency)
            assertEquals("Lab briefing", chemLec?.note)
        } finally {
            db.close()
        }
    }

    @Test
    fun examScheduleEngine_matchesRegularSectionAndUnderscoredProgramCode() {
        val sheet = ExamDateSheet(
            title = "Sciences Final Exams",
            classes = listOf(
                ExamClassSchedule(
                    program = "BS Chemistry",
                    semester = "1",
                    section = "A",
                    room = "S-102",
                    papers = listOf(
                        ExamPaper(
                            date = "2026-12-28",
                            start = "09:00",
                            end = "12:00",
                            code = "CHEM-5101",
                            title = "Inorganic Chemistry",
                            teacher = "Dr. Ayesha Noor"
                        )
                    )
                )
            )
        )
        val matched = ExamScheduleEngine.matchClassSchedule(
            dateSheet = sheet,
            programCode = "BS_CHEMISTRY",
            semester = 1,
            shift = "regular",
            section = "A"
        )
        assertNotNull(matched)
        assertEquals("BS Chemistry", matched!!.program)
        assertEquals("A", matched.section)
    }

    @Test
    fun departmentsData_recognizesAllFiveFaculties() {
        assertEquals(5, DepartmentsData.ALL_FACULTIES.size)
        assertEquals("Computing", DepartmentsData.normalizeFacultyName("Faculty of Computing"))
        assertEquals("Sciences", DepartmentsData.normalizeFacultyName("sciences"))
        assertEquals("Chemistry", DepartmentsData.normalizeDepartmentName("Sciences", "Department of Chemistry"))
    }
}
