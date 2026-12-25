package com.example

import com.example.model.ClassInfo
import com.example.model.Lecture
import com.example.model.MetaData
import com.example.model.TimetableData
import com.example.model.UserProfile
import com.example.parser.TeacherNormalizer
import com.example.ui.screens.WeekLectureItem
import com.example.ui.screens.computeMonthCalendarData
import com.example.ui.screens.filterWeekSchedule
import com.example.ui.screens.formatTeacherFacultyLabel
import com.example.ui.screens.resolveActiveStudentFaculty
import com.example.ui.screens.resolveFacultyForTeacher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TeachersFacultyAndWeekSearchTest {

    @Test
    fun buildTeacherIndex_populatesFacultiesAndFormatsFacultyLabels() {
        val csClass = ClassInfo(
            id = "BSCS-1-R",
            label = "BSCS 1st R",
            programCode = "BSCS",
            program = "BS Computer Science",
            semester = 1,
            shift = "regular",
            section = "R",
            faculty = "Computing",
            department = "Computer Science & Information Technology"
        )
        val chemClass = ClassInfo(
            id = "BS_CHEMISTRY-1-R",
            label = "BS Chemistry 1st R",
            programCode = "BS_CHEMISTRY",
            program = "BS Chemistry",
            semester = 1,
            shift = "regular",
            section = "R",
            faculty = "Sciences",
            department = "Chemistry"
        )
        val data = TimetableData(
            meta = MetaData(version = "V1.0", sheetName = "Test", department = "Computing"),
            timeSlots = emptyList(),
            days = listOf("Monday", "Tuesday"),
            classes = listOf(csClass, chemClass),
            timetable = mapOf(
                "BSCS-1-R" to mapOf(
                    "Monday" to listOf(
                        Lecture(start = "08:00", end = "09:00", subject = "Programming", teacher = "Mr. Ali Raza"),
                        Lecture(start = "09:00", end = "10:00", subject = "Discrete Math", teacher = "Dr. Shared")
                    )
                ),
                "BS_CHEMISTRY-1-R" to mapOf(
                    "Monday" to listOf(
                        Lecture(start = "08:00", end = "09:00", subject = "Organic Chemistry", teacher = "Miss Maheen"),
                        Lecture(start = "10:00", end = "11:00", subject = "Physical Chemistry", teacher = "Dr. Shared")
                    )
                )
            )
        )

        val teacherIndex = TeacherNormalizer.buildTeacherIndex(data)

        // All teachers across all faculties are present in the index
        assertEquals(setOf("Mr. Ali Raza", "Miss Maheen", "Dr. Shared"), teacherIndex.teachers.map { it.name }.toSet())

        val ali = teacherIndex.teachers.first { it.name == "Mr. Ali Raza" }
        val maheen = teacherIndex.teachers.first { it.name == "Miss Maheen" }
        val shared = teacherIndex.teachers.first { it.name == "Dr. Shared" }

        assertEquals("Computing", formatTeacherFacultyLabel(ali))
        assertEquals("Sciences", formatTeacherFacultyLabel(maheen))
        assertEquals("Computing, Sciences", formatTeacherFacultyLabel(shared))

        val csStudent = UserProfile.Student(
            department = "Computer Science & Information Technology",
            programCode = "BSCS",
            programName = "BS Computer Science",
            semester = 1,
            shift = "regular",
            section = "R"
        )
        val chemStudent = UserProfile.Student(
            department = "Chemistry",
            programCode = "BS_CHEMISTRY",
            programName = "BS Chemistry",
            semester = 1,
            shift = "regular",
            section = "R"
        )

        assertEquals("Computing", resolveActiveStudentFaculty(csStudent, null, data))
        assertEquals("Sciences", resolveActiveStudentFaculty(chemStudent, null, data))
        assertEquals(setOf("Computing"), resolveFacultyForTeacher(ali))
        assertEquals(setOf("Sciences"), resolveFacultyForTeacher(maheen))
    }

    @Test
    fun monthCalendar_filteredBySearch_updatesCalendarDotsAndCellsInPlace() {
        val scheduleByDay = mapOf(
            "Monday" to listOf(
                WeekLectureItem(
                    dayName = "Monday",
                    start = "08:00",
                    end = "09:00",
                    subject = "Organic Chemistry",
                    code = "CHEM-5103",
                    type = "lecture",
                    secondaryLabel = "Miss Maheen",
                    secondaryCaption = "Teacher",
                    room = "24"
                )
            ),
            "Tuesday" to listOf(
                WeekLectureItem(
                    dayName = "Tuesday",
                    start = "09:00",
                    end = "11:00",
                    subject = "Laboratory Safety Measures",
                    code = "CHEM-5102",
                    type = "lecture",
                    secondaryLabel = "Dr. Irfan Ullah",
                    secondaryCaption = "Teacher",
                    room = "24"
                )
            )
        )

        val filtered = filterWeekSchedule(scheduleByDay, "Miss Maheen")
        val calendarData = computeMonthCalendarData(scheduleByDay = filtered)
        val inMonthCells = calendarData.weeks.flatten().filter { it.inCurrentMonth }

        val mondayCells = inMonthCells.filter { it.dayName == "Monday" }
        val tuesdayCells = inMonthCells.filter { it.dayName == "Tuesday" }

        assertTrue(mondayCells.isNotEmpty())
        assertTrue(mondayCells.all { it.lectures.size == 1 && it.lectures.first().subject == "Organic Chemistry" })
        assertTrue(tuesdayCells.all { it.lectures.isEmpty() })
    }

    @Test
    fun formatProgramAndClassLabels_removesUnderscoresForChemistryAndPreservesShortCodes() {
        assertEquals("BS Chemistry", com.example.util.FormatUtils.formatCompactProgramLabel("BS_CHEMISTRY", "BS_CHEMISTRY"))
        assertEquals("MS Chemistry", com.example.util.FormatUtils.formatCompactProgramLabel("MS_CHEMISTRY", "MS_CHEMISTRY"))
        assertEquals("MS Chemistry", com.example.util.FormatUtils.formatCompactProgramLabel("MS_CHEMISTRY", null))
        assertEquals("BS Chemistry", com.example.util.FormatUtils.formatReadableProgramName("BS_CHEMISTRY", "BS_CHEMISTRY"))
        assertEquals("MS Chemistry", com.example.util.FormatUtils.formatReadableProgramName("MS_CHEMISTRY", "MS_CHEMISTRY"))
        assertEquals("BSCS", com.example.util.FormatUtils.formatCompactProgramLabel("BSCS", "BS Computer Science"))
        assertEquals("BS Computer Science", com.example.util.FormatUtils.formatReadableProgramName(null, "BSCS"))
        assertEquals("BS Chemistry 1st, First Time", com.example.util.FormatUtils.formatReadableClassLabel("BS_CHEMISTRY 1st, First Time"))
        assertEquals("MS Chemistry 1st R", com.example.util.FormatUtils.formatReadableClassLabel("MS_CHEMISTRY 1st R"))
        assertEquals("BSCS 1ST R", com.example.util.FormatUtils.formatReadableClassLabel("BSCS 1ST R"))
    }
}
