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
@Config(sdk = [36])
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
                            subject = "Applications of Information & Communication Technologies",
                            code = "COMP-5102",
                            type = "Theory",
                            teacher = "Ms. Zunera Abdullah",
                            room = "CL"
                        ),
                        Lecture(
                            start = "12:00",
                            end = "12:50",
                            subject = "Mathematics-I (Pre-Calculus I)",
                            code = "MATH-5101",
                            type = "Theory",
                            teacher = "Mr. Aamir Hussain",
                            room = "R120"
                        ),
                        Lecture(
                            start = "13:10",
                            end = "15:00",
                            subject = "Discrete Structures",
                            code = "COMP-5103",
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
    fun runningNowLecture_showsHighlightedHeroProgressBarUpcomingRowsAndMinuteRefresh() {
        val tt = sampleTimetable()
        // Monday 2026-05-04 at 08:40 PKT (40/120 min = 33%)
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
        assertFalse(snap.isCenteredState)
        assertEquals("Programming Fundamentals", snap.heroTitle)
        assertEquals("R110", snap.heroRoom)
        assertEquals("08:00 - 10:00", snap.heroTime)
        assertNotNull(snap.progressPercent)
        assertTrue("Progress bar should reflect elapsed class time", snap.progressPercent!! in 30..36)
        assertEquals(3, snap.upcomingRows.size)
        assertEquals("10:30", snap.upcomingRows[0].startTime)
        assertEquals("12:00", snap.upcomingRows[0].endTime)
        assertEquals("CL · Ms. Zunera Abdullah", snap.upcomingRows[0].meta)
        // Automatic minute-level tick while a class is running
        assertTrue(snap.nextRefreshAtMillis > now)
        assertTrue(snap.nextRefreshAtMillis <= now + 65_000L)
    }

    @Test
    fun nextUpAllDoneAndWeekendStates_renderCenteredAndActiveSnapshots() {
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
        assertFalse(nextSnap.isCenteredState)
        assertEquals("Starts in 30 min", nextSnap.statusText)
        assertEquals("Programming Fundamentals", nextSnap.heroTitle)
        assertEquals(3, nextSnap.upcomingRows.size)

        // After last class: Monday 16:00 PKT -> neatly centred finished state
        val after = ExamScheduleEngine.toKarachiMillis("2026-05-04", "16:00")
        val doneSnap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = null,
            nowMillis = after
        )
        assertEquals("DONE", doneSnap.badge)
        assertTrue(doneSnap.isCenteredState)
        assertEquals("Classes finished for today", doneSnap.heroTitle)
        assertTrue(doneSnap.heroSubtitle.contains("Monday"))
        assertTrue(doneSnap.upcomingRows.isEmpty())

        // Saturday 2026-05-09 -> neatly centred "No classes today" with next class day
        val sat = ExamScheduleEngine.toKarachiMillis("2026-05-09", "10:00")
        val weekendSnap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = null,
            nowMillis = sat
        )
        assertEquals("WEEKEND", weekendSnap.badge)
        assertTrue(weekendSnap.isCenteredState)
        assertEquals("No classes today", weekendSnap.heroTitle)
        assertTrue(weekendSnap.heroSubtitle.contains("Monday"))
        assertTrue(weekendSnap.upcomingRows.isEmpty())
    }

    @Test
    fun saturdayBeforeMondayExams_showsNoClassesTodayAndFirstExamPaper_notRegularLectures() {
        val tt = sampleTimetable()
        val teacherIndex = TeacherNormalizer.buildTeacherIndex(tt, tt.meta.department)
        val aliKey = TeacherNormalizer.getTeacherKey("Mr. Ali Khan")!!
        val teacherProfile = UserProfile.Teacher(
            department = "Faculty of Computing",
            teacherName = "Mr. Ali Khan",
            teacherKey = aliKey
        )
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
                            date = "2026-05-11", // Monday
                            start = "09:00",
                            end = "11:00",
                            code = "COMP-5101",
                            title = "Programming Fundamentals",
                            teacher = "Mr. Ali Khan",
                            room = "Hall A"
                        )
                    )
                )
            )
        )

        // Saturday 2026-05-09 (2 days before Monday 2026-05-11 exam)
        val sat = ExamScheduleEngine.toKarachiMillis("2026-05-09", "10:00")

        val studentSnap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = exams,
            nowMillis = sat
        )
        assertTrue(studentSnap.isCenteredState)
        assertEquals("No classes today", studentSnap.heroTitle)
        assertTrue("Must preview first exam paper instead of regular class", studentSnap.heroSubtitle.contains("First exam"))
        assertTrue(studentSnap.heroSubtitle.contains("Programming Fundamentals"))
        assertTrue(studentSnap.centeredDetail.contains("09:00 - 11:00"))
        assertTrue(studentSnap.centeredDetail.contains("Hall A"))
        assertTrue(studentSnap.upcomingRows.isEmpty())

        val teacherSnap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = teacherIndex,
            profile = teacherProfile,
            examDateSheet = exams,
            nowMillis = sat
        )
        assertTrue(teacherSnap.isCenteredState)
        assertEquals("No classes today", teacherSnap.heroTitle)
        assertTrue(teacherSnap.heroSubtitle.contains("First exam"))
        assertTrue(teacherSnap.centeredDetail.contains("Hall A"))
    }

    @Test
    fun examDayTakesPrecedenceOverHolidayAndShowsRemainingPapersAndNoPaperGapDay() {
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
        assertFalse(snap.isCenteredState)
        assertEquals("Programming Fundamentals", snap.heroTitle)
        assertEquals("Hall A", snap.heroRoom)
        assertEquals("Remaining papers", snap.upcomingHeading)
        assertEquals(1, snap.upcomingRows.size)
        assertEquals("Discrete Structures", snap.upcomingRows[0].title)

        // Gap day inside exam period (Tue 2026-05-05) -> centred "No paper today" with next paper date
        val gapDay = ExamScheduleEngine.toKarachiMillis("2026-05-05", "09:00")
        val gapSnap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = exams,
            nowMillis = gapDay
        )
        assertEquals("EXAM", gapSnap.badge)
        assertTrue(gapSnap.isCenteredState)
        assertEquals("No paper today", gapSnap.heroTitle)
        assertTrue(gapSnap.heroSubtitle.contains("Discrete Structures"))
        assertTrue(gapSnap.centeredDetail.contains("Hall B"))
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
        assertTrue(snap.isCenteredState)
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
    fun finishedExamPaper_promotesNextUpcomingPaperToTopAndShowsCenteredWhenAllFinished() {
        val tt = sampleTimetable()
        val exams = ExamDateSheet(
            title = "Final Term",
            version = 1,
            classes = listOf(
                ExamClassSchedule(
                    program = "BSCS",
                    semester = "1st",
                    section = "R",
                    room = "R110",
                    faculty = "Computing",
                    papers = listOf(
                        ExamPaper(
                            date = "2026-05-04",
                            start = "09:00",
                            end = "11:00",
                            code = "GENR-5103",
                            title = "Functional English",
                            teacher = "Ms. Saman Ayesha",
                            room = "R110"
                        ),
                        ExamPaper(
                            date = "2026-05-05",
                            start = "08:30",
                            end = "10:30",
                            code = "MATH-5101",
                            title = "Mathematics-I (Pre-Calculus I)",
                            teacher = "Mr. Aamir Hussain",
                            room = "R110"
                        ),
                        ExamPaper(
                            date = "2026-05-07",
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

        // Monday 2026-05-04 at 12:00 PKT (after 09:00-11:00 Functional English has finished)
        val afterFirstPaper = ExamScheduleEngine.toKarachiMillis("2026-05-04", "12:00")
        val promotedSnap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = exams,
            nowMillis = afterFirstPaper
        )

        assertFalse(promotedSnap.isCenteredState)
        assertEquals("EXAM", promotedSnap.badge)
        assertEquals("Mathematics-I (Pre-Calculus I)", promotedSnap.heroTitle)
        assertFalse("Finished paper must never stay highlighted", promotedSnap.statusText.contains("Completed", ignoreCase = true))
        assertEquals("R110", promotedSnap.heroRoom)
        assertEquals("5 May", promotedSnap.heroStartTime)
        assertEquals("08:30", promotedSnap.heroEndTime)
        assertEquals(1, promotedSnap.upcomingRows.size)
        assertEquals("Discrete Structures", promotedSnap.upcomingRows[0].title)

        // Thursday 2026-05-07 at 12:00 PKT (after the very last paper has finished)
        val afterLastPaper = ExamScheduleEngine.toKarachiMillis("2026-05-07", "12:00")
        val allExamsDoneSnap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = exams,
            nowMillis = afterLastPaper
        )
        assertTrue("When all exams finish, widget must show centred state", allExamsDoneSnap.isCenteredState)
        assertEquals("DONE", allExamsDoneSnap.badge)
        assertEquals("Exams finished", allExamsDoneSnap.heroTitle)
        assertTrue("Must include resume date", allExamsDoneSnap.heroSubtitle.contains("Classes", ignoreCase = true))
        assertTrue(allExamsDoneSnap.upcomingRows.isEmpty())
    }

    @Test
    fun responsiveLayoutPlan_mapsAllSizesFrom2x1ToLargeAndTallNarrowWithZeroClipping() {
        val tt = sampleTimetable()
        val now = ExamScheduleEngine.toKarachiMillis("2026-05-04", "08:40")
        val activeSnap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = null,
            nowMillis = now
        )
        assertEquals(3, activeSnap.upcomingRows.size)

        // Very small (2x1): subject, time, room only
        val tinyPlan = OrdinWidgetUpdater.computeWidgetLayoutPlan(activeSnap, availWidthDp = 130, availHeightDp = 64)
        assertEquals(WidgetLayoutMode.TINY_2X1, tinyPlan.mode)
        assertEquals(0, tinyPlan.visibleRowCount)

        // Wide and short (4x1): time left, subject & teacher middle, room right
        val wideShortPlan = OrdinWidgetUpdater.computeWidgetLayoutPlan(activeSnap, availWidthDp = 300, availHeightDp = 64)
        assertEquals(WidgetLayoutMode.WIDE_SHORT_4X1, wideShortPlan.mode)
        assertEquals(0, wideShortPlan.visibleRowCount)

        // Medium (4x2): small header, current/next item, then 1 more row
        val mediumPlan = OrdinWidgetUpdater.computeWidgetLayoutPlan(activeSnap, availWidthDp = 300, availHeightDp = 180)
        assertEquals(WidgetLayoutMode.MEDIUM_4X2, mediumPlan.mode)
        assertEquals(1, mediumPlan.visibleRowCount)
        assertEquals(2, mediumPlan.overflowCount)

        // Tight 4x2 (e.g. 125dp tall): hides next row cleanly so nothing clips
        val tightMediumPlan = OrdinWidgetUpdater.computeWidgetLayoutPlan(activeSnap, availWidthDp = 300, availHeightDp = 125)
        assertEquals(WidgetLayoutMode.MEDIUM_4X2, tightMediumPlan.mode)
        assertEquals(0, tightMediumPlan.visibleRowCount)

        // Tall and narrow (2x3+): header + stacked list with time above each subject
        val tallNarrowPlan = OrdinWidgetUpdater.computeWidgetLayoutPlan(activeSnap, availWidthDp = 140, availHeightDp = 300)
        assertEquals(WidgetLayoutMode.TALL_NARROW, tallNarrowPlan.mode)
        assertTrue("Tall & narrow must fit at least 1 stacked row", tallNarrowPlan.visibleRowCount >= 1)
        assertEquals(3 - tallNarrowPlan.visibleRowCount, tallNarrowPlan.overflowCount)

        // Large (4x3 with partial fit -> shows "+X more")
        val large4x3Plan = OrdinWidgetUpdater.computeWidgetLayoutPlan(activeSnap, availWidthDp = 300, availHeightDp = 290)
        assertEquals(WidgetLayoutMode.LARGE, large4x3Plan.mode)
        assertTrue("4x3 should show 1..2 full rows with overflow", large4x3Plan.visibleRowCount in 1..2)
        assertEquals(3 - large4x3Plan.visibleRowCount, large4x3Plan.overflowCount)

        // Large (4x4+ -> fits all 3 remaining rows with 0 overflow)
        val large4x4Plan = OrdinWidgetUpdater.computeWidgetLayoutPlan(activeSnap, availWidthDp = 300, availHeightDp = 440)
        assertEquals(WidgetLayoutMode.LARGE, large4x4Plan.mode)
        assertEquals(3, large4x4Plan.visibleRowCount)
        assertEquals(0, large4x4Plan.overflowCount)

        // Centered state: standard vs 1-cell tall
        val doneSnap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = null,
            nowMillis = ExamScheduleEngine.toKarachiMillis("2026-05-04", "16:00")
        )
        assertEquals(
            WidgetLayoutMode.CENTERED,
            OrdinWidgetUpdater.computeWidgetLayoutPlan(doneSnap, availWidthDp = 300, availHeightDp = 220).mode
        )
        assertEquals(
            WidgetLayoutMode.CENTERED_TINY,
            OrdinWidgetUpdater.computeWidgetLayoutPlan(doneSnap, availWidthDp = 130, availHeightDp = 64).mode
        )
    }

    @Test
    fun buildRemoteViews_inflatesAll7ModesInDarkAndLightAndHidesRefreshOnlyOn2x1() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tt = sampleTimetable()
        val activeSnap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = null,
            nowMillis = ExamScheduleEngine.toKarachiMillis("2026-05-04", "08:40")
        )
        val doneSnap = WidgetStateBuilder.build(
            timetable = tt,
            teacherIndex = null,
            profile = bscsStudent,
            examDateSheet = null,
            nowMillis = ExamScheduleEngine.toKarachiMillis("2026-05-04", "16:00")
        )

        for (isDark in listOf(true, false)) {
            // 2x1: no refresh icon
            val tinyView = OrdinWidgetUpdater.buildRemoteViews(context, activeSnap, isDark, 130, 64).apply(context, null)
            assertNotNull(tinyView)
            assertNull("Refresh icon must be absent on 2x1", tinyView.findViewById(com.example.R.id.widget_refresh_btn))

            // 4x1: refresh icon visible
            val wideShortView = OrdinWidgetUpdater.buildRemoteViews(context, activeSnap, isDark, 300, 64).apply(context, null)
            assertNotNull(wideShortView)
            assertEquals(android.view.View.VISIBLE, wideShortView.findViewById<android.view.View>(com.example.R.id.widget_refresh_btn).visibility)

            // 4x2: refresh icon visible
            val mediumView = OrdinWidgetUpdater.buildRemoteViews(context, activeSnap, isDark, 300, 180).apply(context, null)
            assertNotNull(mediumView)
            assertEquals(android.view.View.VISIBLE, mediumView.findViewById<android.view.View>(com.example.R.id.widget_refresh_btn).visibility)

            // 2x3 tall & narrow: refresh icon visible
            val tallNarrowView = OrdinWidgetUpdater.buildRemoteViews(context, activeSnap, isDark, 140, 300).apply(context, null)
            assertNotNull(tallNarrowView)
            assertEquals(android.view.View.VISIBLE, tallNarrowView.findViewById<android.view.View>(com.example.R.id.widget_refresh_btn).visibility)

            // 4x4 large: refresh icon visible
            val largeView = OrdinWidgetUpdater.buildRemoteViews(context, activeSnap, isDark, 300, 440).apply(context, null)
            assertNotNull(largeView)
            assertEquals(android.view.View.VISIBLE, largeView.findViewById<android.view.View>(com.example.R.id.widget_refresh_btn).visibility)

            // Centered standard: refresh icon visible
            val centeredView = OrdinWidgetUpdater.buildRemoteViews(context, doneSnap, isDark, 300, 220).apply(context, null)
            assertNotNull(centeredView)
            assertEquals(android.view.View.VISIBLE, centeredView.findViewById<android.view.View>(com.example.R.id.widget_refresh_btn).visibility)

            // Centered 2x1: refresh icon hidden
            val centeredTiny2x1 = OrdinWidgetUpdater.buildRemoteViews(context, doneSnap, isDark, 130, 64).apply(context, null)
            assertNotNull(centeredTiny2x1)
            assertEquals(android.view.View.GONE, centeredTiny2x1.findViewById<android.view.View>(com.example.R.id.widget_refresh_btn).visibility)

            // Centered 4x1: refresh icon visible
            val centeredTiny4x1 = OrdinWidgetUpdater.buildRemoteViews(context, doneSnap, isDark, 300, 64).apply(context, null)
            assertNotNull(centeredTiny4x1)
            assertEquals(android.view.View.VISIBLE, centeredTiny4x1.findViewById<android.view.View>(com.example.R.id.widget_refresh_btn).visibility)
        }
    }

    @Test
    fun resolveWidgetSizeDp_usesPortraitAndLandscapeDimensionsAccurately() {
        val opts = android.os.Bundle().apply {
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 140)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 280)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 90)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 260)
        }
        assertEquals(Pair(140, 260), OrdinWidgetUpdater.resolveWidgetSizeDp(opts, isLandscape = false))
        assertEquals(Pair(280, 90), OrdinWidgetUpdater.resolveWidgetSizeDp(opts, isLandscape = true))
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
        assertTrue(snap.isCenteredState)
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
