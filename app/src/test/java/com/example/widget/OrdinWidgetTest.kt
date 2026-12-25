package com.example.widget

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.model.CampusNotice
import com.example.model.ClassInfo
import com.example.model.ExamClassSchedule
import com.example.model.ExamDateSheet
import com.example.model.ExamPaper
import com.example.model.HolidayItem
import com.example.model.Lecture
import com.example.model.MetaData
import com.example.model.TimetableData
import com.example.model.UserProfile
import com.example.parser.TeacherNormalizer
import com.example.storage.CampusNoticeRepository
import com.example.util.ExamScheduleEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OrdinWidgetTest {

    private fun sampleTimetable(): TimetableData {
        val bscs = ClassInfo(
            id = "BSCS-1-R",
            label = "BSCS 1ST R",
            program = "BS Computer Science",
            programCode = "BSCS",
            semester = 1,
            shift = "regular",
            section = "R",
            faculty = "Computing",
            department = "Computer Science & Information Technology"
        )
        val bsai = ClassInfo(
            id = "BSAI-1-R",
            label = "BSAI 1ST R",
            program = "BS Artificial Intelligence",
            programCode = "BSAI",
            semester = 1,
            shift = "regular",
            section = "R",
            faculty = "Computing",
            department = "Computer Science & Information Technology"
        )
        return TimetableData(
            meta = MetaData(version = "V1.0", department = "Computer Science & Information Technology"),
            timeSlots = emptyList(),
            days = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday"),
            classes = listOf(bscs, bsai),
            timetable = mapOf(
                "BSCS-1-R" to mapOf(
                    "Monday" to listOf(
                        Lecture(
                            start = "08:00",
                            end = "10:00",
                            subject = "Programming Fundamentals",
                            code = "COMP-5101",
                            type = "Theory",
                            teacher = "Mr. Ali Khan",
                            room = "R110"
                        ),
                        Lecture(
                            start = "10:30",
                            end = "12:00",
                            subject = "Discrete Structures",
                            code = "COMP-5102",
                            type = "Theory",
                            teacher = "Dr. Sara Malik",
                            room = "R112"
                        )
                    )
                ),
                "BSAI-1-R" to mapOf(
                    "Monday" to listOf(
                        Lecture(
                            start = "10:30",
                            end = "12:00",
                            subject = "Intro to AI",
                            code = "AI-101",
                            type = "Theory",
                            teacher = "Mr. Ali Khan",
                            room = "R201"
                        )
                    )
                )
            )
        )
    }

    private val bscsStudent = UserProfile.Student(
        department = "Faculty of Computing",
        programCode = "BSCS",
        programName = "BS Computer Science",
        semester = 1,
        shift = "regular",
        section = "R"
    )

    @Test
    fun runningNowLecture_showsHighlightedHeroAndRemainingRowsAndBoundaryRefresh() {
        val tt = sampleTimetable()
        // Monday 2026-05-04 at 08:40 PKT
        val now = ExamScheduleEngine.toKarachiMillis("2026-05-04", "08:40")
        val snap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = null,
            nowMillis = now
        )

        assertEquals("NOW", snap.badge)
        assertTrue(snap.isHeroHighlighted)
        assertEquals("Programming Fundamentals", snap.heroTitle)
        assertEquals("R110", snap.heroRoom)
        assertEquals("08:00 - 10:00", snap.heroTime)
        assertEquals(1, snap.upcomingRows.size)
        assertEquals("Discrete Structures", snap.upcomingRows[0].title)
        assertTrue(snap.nextRefreshAtMillis > now)
    }

    @Test
    fun nextUpAndAllDoneAndWeekendResumeMonday_renderCorrectSnapshots() {
        val tt = sampleTimetable()

        // Before first class: Monday 07:30 PKT
        val before = ExamScheduleEngine.toKarachiMillis("2026-05-04", "07:30")
        val nextSnap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = null,
            nowMillis = before
        )
        assertEquals("NEXT", nextSnap.badge)
        assertFalse(nextSnap.isHeroHighlighted)
        assertEquals("Programming Fundamentals", nextSnap.heroTitle)
        assertEquals(1, nextSnap.upcomingRows.size)

        // After last class: Monday 14:00 PKT
        val after = ExamScheduleEngine.toKarachiMillis("2026-05-04", "14:00")
        val doneSnap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = null,
            nowMillis = after
        )
        assertEquals("DONE", doneSnap.badge)
        assertEquals("All done for today", doneSnap.heroTitle)

        // Saturday 2026-05-09 -> Weekend resume Monday
        val sat = ExamScheduleEngine.toKarachiMillis("2026-05-09", "10:00")
        val weekendSnap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = null,
            nowMillis = sat
        )
        assertEquals("WEEKEND", weekendSnap.badge)
        assertEquals("Classes resume Monday", weekendSnap.statusText)
        assertEquals("Programming Fundamentals", weekendSnap.heroTitle)
        assertEquals(1, weekendSnap.upcomingRows.size)
    }

    @Test
    fun examDayTakesPrecedenceOverHolidayAndShowsRemainingPapers() {
        val tt = sampleTimetable()
        val exams = ExamDateSheet(
            title = "Final Term",
            version = 1,
            classes = listOf(
                ExamClassSchedule(
                    program = "BSCS",
                    semester = "1st",
                    section = "R",
                    room = "Hall A",
                    faculty = "Computing",
                    papers = listOf(
                        ExamPaper(
                            date = "2026-05-04",
                            start = "09:00",
                            end = "11:00",
                            code = "COMP-5101",
                            title = "Programming Fundamentals",
                            teacher = "Mr. Ali Khan",
                            room = "Hall A"
                        ),
                        ExamPaper(
                            date = "2026-05-06",
                            start = "09:00",
                            end = "11:00",
                            code = "COMP-5102",
                            title = "Discrete Structures",
                            teacher = "Dr. Sara Malik",
                            room = "Hall B"
                        )
                    )
                )
            )
        )
        val holiday = HolidayItem(
            id = "h1",
            title = "University Holiday",
            startDate = "2026-05-04",
            endDate = "2026-05-04",
            scopeType = "university"
        )

        val now = ExamScheduleEngine.toKarachiMillis("2026-05-04", "08:30")
        val snap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = exams,
            holidays = listOf(holiday),
            nowMillis = now
        )

        assertEquals("EXAM", snap.badge)
        assertTrue(snap.isHeroHighlighted)
        assertEquals("Programming Fundamentals", snap.heroTitle)
        assertEquals("Hall A", snap.heroRoom)
        assertEquals("Remaining papers (1)", snap.upcomingHeading)
        assertEquals(1, snap.upcomingRows.size)
        assertEquals("Discrete Structures", snap.upcomingRows[0].title)
    }

    @Test
    fun studentHolidayCardSuppressesNowCardAndLectures() {
        val tt = sampleTimetable()
        val holiday = HolidayItem(
            id = "h_comp",
            title = "Computing Tech Day",
            startDate = "2026-05-04",
            endDate = "2026-05-05",
            scopeType = "faculty",
            facultyId = "computing",
            facultyName = "Computing"
        )
        val now = ExamScheduleEngine.toKarachiMillis("2026-05-04", "08:40")
        val snap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = null,
            holidays = listOf(holiday),
            nowMillis = now
        )

        assertEquals("HOLIDAY", snap.badge)
        assertFalse(snap.isHeroHighlighted)
        assertEquals("Computing Tech Day", snap.heroTitle)
        assertTrue(snap.upcomingRows.isEmpty())
    }

    @Test
    fun teacherPartialHolidayHidesCoveredClassAndKeepsOtherClass() {
        val tt = sampleTimetable()
        val teacherIndex = TeacherNormalizer.buildTeacherIndex(tt, tt.meta.department)
        val aliKey = TeacherNormalizer.getTeacherKey("Mr. Ali Khan")!!
        val teacherProfile = UserProfile.Teacher(
            department = "Faculty of Computing",
            teacherName = "Mr. Ali Khan",
            teacherKey = aliKey
        )
        // Only BSCS is on holiday; BSAI at 10:30 must stay visible
        val bscsHoliday = HolidayItem(
            id = "h_bscs",
            title = "BSCS Seminar",
            startDate = "2026-05-04",
            endDate = "2026-05-04",
            scopeType = "program",
            facultyId = "computing",
            program = "BSCS"
        )
        val now = ExamScheduleEngine.toKarachiMillis("2026-05-04", "08:40")
        val snap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = teacherIndex,
            profile = teacherProfile,
            examDateSheet = null,
            holidays = listOf(bscsHoliday),
            nowMillis = now
        )

        assertEquals("NEXT", snap.badge)
        assertEquals("Intro to AI", snap.heroTitle)
        assertEquals("R201", snap.heroRoom)
    }

    @Test
    fun campusNoticeRespectsFacultyScopeAndInclusiveExpiryDate() {
        val tt = sampleTimetable()
        val computingNotice = CampusNotice(
            active = true,
            text = "Computing labs shifted to Block B",
            scopeType = "faculty",
            facultyId = "computing",
            facultyName = "Computing",
            expiresOn = "2026-05-04"
        )
        val onExpiry = ExamScheduleEngine.toKarachiMillis("2026-05-04", "09:00")
        val snapOnExpiry = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = null,
            campusNotice = computingNotice,
            nowMillis = onExpiry
        )
        assertEquals("Computing labs shifted to Block B", snapOnExpiry.campusNoticeText)

        // Day after expiry -> hidden
        val afterExpiry = ExamScheduleEngine.toKarachiMillis("2026-05-05", "09:00")
        val snapAfterExpiry = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = null,
            campusNotice = computingNotice,
            nowMillis = afterExpiry
        )
        assertNull(snapAfterExpiry.campusNoticeText)

        // Sciences notice does not show for Computing student
        val sciencesNotice = computingNotice.copy(facultyId = "sciences", facultyName = "Sciences")
        val snapWrongFac = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = null,
            campusNotice = sciencesNotice,
            nowMillis = onExpiry
        )
        assertNull(snapWrongFac.campusNoticeText)
    }

    @Test
    fun deletedSelectedClassShowsTimetableNotAvailable() {
        val tt = sampleTimetable()
        val deletedStudent = UserProfile.Student(
            department = "Faculty of Computing",
            programCode = "BSSE",
            programName = "BS Software Engineering",
            semester = 5,
            shift = "regular",
            section = "R"
        )
        val now = ExamScheduleEngine.toKarachiMillis("2026-05-04", "09:00")
        val snap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = deletedStudent,
            examDateSheet = null,
            nowMillis = now
        )
        assertEquals("Timetable not available", snap.heroTitle)
        assertTrue(snap.upcomingRows.isEmpty())
    }

    @Test
    fun campusNoticeRepositoryPersistsAndClearsOfflineCache() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = CampusNoticeRepository(context)
        repo1.applyNoticeLocally(
            CampusNotice(
                active = true,
                text = "Friday classes end at 12:30 PM",
                scopeType = "university",
                updatedAtMillis = 123456L
            )
        )

        val repo2 = CampusNoticeRepository(context)
        repo2.initialize()
        assertNotNull(repo2.notice.value)
        assertEquals("Friday classes end at 12:30 PM", repo2.notice.value?.text)

        repo2.applyNoticeLocally(null)
        val repo3 = CampusNoticeRepository(context)
        repo3.initialize()
        assertNull(repo3.notice.value)
    }
}
