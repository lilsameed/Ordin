package com.example.holiday

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.model.ClassInfo
import com.example.model.ExamClassSchedule
import com.example.model.ExamDateSheet
import com.example.model.ExamPaper
import com.example.model.ExamPhase
import com.example.model.HolidayItem
import com.example.model.HolidayScopeType
import com.example.model.Lecture
import com.example.model.MetaData
import com.example.model.TeacherIndex
import com.example.model.TeacherInfo
import com.example.model.TeacherLecture
import com.example.model.TimetableData
import com.example.model.UserProfile
import com.example.notifications.NotificationScheduler
import com.example.notifications.NotificationSettings
import com.example.notifications.NotificationType
import com.example.storage.HolidayRepository
import com.example.ui.screens.computeMonthCalendarData
import com.example.ui.screens.computeWeekDateInfo
import com.example.ui.screens.toWeekItem
import com.example.util.ExamScheduleEngine
import com.example.util.HolidayEngine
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
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HolidayModeTest {

    private lateinit var context: Context

    private val bsaiClass = ClassInfo(
        id = "BSAI-1st-R",
        label = "BSAI 1st R",
        faculty = "Faculty of Computing",
        department = "Computer Science & Information Technology",
        program = "BS Artificial Intelligence",
        programCode = "BSAI",
        semester = 1,
        shift = "regular"
    )

    private val bscsClass = ClassInfo(
        id = "BSCS-1st-R",
        label = "BSCS 1st R",
        faculty = "Faculty of Computing",
        department = "Computer Science & Information Technology",
        program = "BS Computer Science",
        programCode = "BSCS",
        semester = 1,
        shift = "regular"
    )

    private val chemClass = ClassInfo(
        id = "BSCHEM-1st-R",
        label = "BS Chemistry 1st R",
        faculty = "Faculty of Sciences",
        department = "Chemistry",
        program = "BS Chemistry",
        programCode = "BS Chemistry",
        semester = 1,
        shift = "regular"
    )

    private val physicsClass = ClassInfo(
        id = "BSPHY-1st-R",
        label = "BS Physics 1st R",
        faculty = "Faculty of Sciences",
        department = "Physics",
        program = "BS Physics",
        programCode = "BS Physics",
        semester = 1,
        shift = "regular"
    )

    private val allClasses = listOf(bsaiClass, bscsClass, chemClass, physicsClass)

    private val bsaiStudent = UserProfile.Student(
        department = "Faculty of Computing",
        programCode = "BSAI",
        programName = "BS Artificial Intelligence",
        semester = 1,
        shift = "regular"
    )

    private val bscsStudent = UserProfile.Student(
        department = "Faculty of Computing",
        programCode = "BSCS",
        programName = "BS Computer Science",
        semester = 1,
        shift = "regular"
    )

    private val chemStudent = UserProfile.Student(
        department = "Faculty of Sciences",
        programCode = "BS Chemistry",
        programName = "BS Chemistry",
        semester = 1,
        shift = "regular"
    )

    private val physicsStudent = UserProfile.Student(
        department = "Faculty of Sciences",
        programCode = "BS Physics",
        programName = "BS Physics",
        semester = 1,
        shift = "regular"
    )

    private val sampleLecture = Lecture(
        start = "09:00",
        end = "10:30",
        subject = "Programming Fundamentals",
        code = "COMP-5101",
        type = "Lecture",
        teacher = "Dr. Asma Rana",
        teacherKey = "asma_rana",
        room = "R110"
    )

    private fun buildTimetable(): TimetableData {
        val weekMap = mapOf(
            "Monday" to listOf(sampleLecture),
            "Tuesday" to listOf(sampleLecture),
            "Wednesday" to listOf(sampleLecture),
            "Thursday" to listOf(sampleLecture),
            "Friday" to listOf(sampleLecture)
        )
        return TimetableData(
            meta = MetaData(version = "v1"),
            timeSlots = emptyList(),
            days = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday"),
            classes = allClasses,
            timetable = mapOf(
                bsaiClass.id to weekMap,
                bscsClass.id to weekMap,
                chemClass.id to weekMap,
                physicsClass.id to weekMap
            )
        )
    }

    private fun karachiCal(date: String, time: String): Calendar {
        return Calendar.getInstance(TimeZone.getTimeZone("Asia/Karachi")).apply {
            timeInMillis = ExamScheduleEngine.toKarachiMillis(date, time)
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("tu_holiday_prefs", Context.MODE_PRIVATE).edit().clear().apply()
        ExamScheduleEngine.setDebugNowMillis(null)
    }

    @After
    fun tearDown() {
        ExamScheduleEngine.setDebugNowMillis(null)
    }

    @Test
    fun oneDayHoliday_pausesStudentRemindersOnHolidayAndResumesNextDay() {
        val holiday = HolidayItem(
            id = "h_iqbal",
            title = "Iqbal Day",
            startDate = "2026-11-09", // Monday
            endDate = "2026-11-09",
            scopeType = HolidayScopeType.UNIVERSITY.wireValue
        )

        assertTrue(HolidayEngine.isDateInHoliday("2026-11-09", holiday))
        assertFalse(HolidayEngine.isDateInHoliday("2026-11-08", holiday))
        assertFalse(HolidayEngine.isDateInHoliday("2026-11-10", holiday))

        val matchesMon = HolidayEngine.findHolidaysForStudentOnDate(
            holidays = listOf(holiday),
            student = bsaiStudent,
            classInfo = bsaiClass,
            dateKey = "2026-11-09"
        )
        assertEquals(1, matchesMon.size)
        assertEquals("Iqbal Day", matchesMon.first().title)
        assertEquals("Mon, 9 Nov 2026", HolidayEngine.formatHolidayDateRange(holiday))

        val matchesTue = HolidayEngine.findHolidaysForStudentOnDate(
            holidays = listOf(holiday),
            student = bsaiStudent,
            classInfo = bsaiClass,
            dateKey = "2026-11-10"
        )
        assertTrue(matchesTue.isEmpty())

        // Schedule starting Monday 06:00 across 3 days (Mon, Tue, Wed)
        val schedule = NotificationScheduler.buildSchedule(
            data = buildTimetable(),
            classId = bsaiClass.id,
            settings = NotificationSettings(
                enabled = true,
                leadMinutes = 15,
                morningSummaryEnabled = true,
                morningSummaryTime = "07:00"
            ),
            nowCalendar = karachiCal("2026-11-09", "06:00"),
            horizonDays = 3,
            holidays = listOf(holiday),
            studentProfile = bsaiStudent
        )

        // Zero lecture reminders or morning summaries on Monday 2026-11-09
        assertTrue(schedule.none { it.lectureKey.startsWith("2026-11-09|") })
        // Classes and reminders resume automatically on Tuesday 2026-11-10
        assertTrue(
            schedule.any {
                it.lectureKey.startsWith("2026-11-10|") && it.type == NotificationType.LECTURE_REMINDER
            }
        )
        assertTrue(
            schedule.any {
                it.lectureKey.startsWith("2026-11-10|") && it.type == NotificationType.MORNING_SUMMARY
            }
        )
    }

    @Test
    fun dateRangeHoliday_isInclusiveAndResumesAutomaticallyAfterLastDay() {
        val winterBreak = HolidayItem(
            id = "h_winter",
            title = "Winter Break",
            startDate = "2026-12-21", // Monday
            endDate = "2026-12-23",   // Wednesday
            scopeType = HolidayScopeType.UNIVERSITY.wireValue
        )

        // Inclusive bounds: Mon, Tue, Wed are holidays; Sun before and Thu after are not
        assertFalse(HolidayEngine.isDateInHoliday("2026-12-20", winterBreak))
        assertTrue(HolidayEngine.isDateInHoliday("2026-12-21", winterBreak))
        assertTrue(HolidayEngine.isDateInHoliday("2026-12-22", winterBreak))
        assertTrue(HolidayEngine.isDateInHoliday("2026-12-23", winterBreak))
        assertFalse(HolidayEngine.isDateInHoliday("2026-12-24", winterBreak))

        // Invalid range (endDate < startDate) must never match
        val invalidRange = winterBreak.copy(startDate = "2026-12-25", endDate = "2026-12-21")
        assertFalse(HolidayEngine.isDateInHoliday("2026-12-23", invalidRange))

        // Resume date helper computes Thursday 2026-12-24
        assertEquals(
            "2026-12-24",
            HolidayEngine.latestHolidayResumeDateWithinWindow(listOf(winterBreak), "2026-12-21")
        )

        // Notifications suppressed Mon-Wed, resume automatically on Thursday 2026-12-24
        val schedule = NotificationScheduler.buildSchedule(
            data = buildTimetable(),
            classId = bsaiClass.id,
            settings = NotificationSettings(
                enabled = true,
                leadMinutes = 15,
                morningSummaryEnabled = true,
                morningSummaryTime = "07:00"
            ),
            nowCalendar = karachiCal("2026-12-21", "06:00"),
            horizonDays = 5,
            holidays = listOf(winterBreak),
            studentProfile = bsaiStudent
        )

        assertTrue(schedule.none { it.lectureKey.startsWith("2026-12-21|") })
        assertTrue(schedule.none { it.lectureKey.startsWith("2026-12-22|") })
        assertTrue(schedule.none { it.lectureKey.startsWith("2026-12-23|") })
        assertTrue(schedule.any { it.lectureKey.startsWith("2026-12-24|") && it.type == NotificationType.LECTURE_REMINDER })
        assertTrue(schedule.any { it.lectureKey.startsWith("2026-12-25|") && it.type == NotificationType.LECTURE_REMINDER })
    }

    @Test
    fun allFourScopes_matchOnlyIntendedStudentsAndClasses() {
        val date = "2026-11-16"

        // 1. Whole university
        val uniHoliday = HolidayItem(
            id = "h_uni",
            title = "Founders Day",
            startDate = date,
            endDate = date,
            scopeType = HolidayScopeType.UNIVERSITY.wireValue
        )
        assertTrue(HolidayEngine.matchesStudent(uniHoliday, bsaiStudent, bsaiClass))
        assertTrue(HolidayEngine.matchesStudent(uniHoliday, bscsStudent, bscsClass))
        assertTrue(HolidayEngine.matchesStudent(uniHoliday, chemStudent, chemClass))
        assertTrue(HolidayEngine.matchesStudent(uniHoliday, physicsStudent, physicsClass))

        // 2. One faculty (Computing)
        val facHoliday = HolidayItem(
            id = "h_fac",
            title = "Computing Tech Fest",
            startDate = date,
            endDate = date,
            scopeType = HolidayScopeType.FACULTY.wireValue,
            facultyId = "computing",
            facultyName = "Computing"
        )
        assertTrue(HolidayEngine.matchesStudent(facHoliday, bsaiStudent, bsaiClass))
        assertTrue(HolidayEngine.matchesStudent(facHoliday, bscsStudent, bscsClass))
        assertFalse(HolidayEngine.matchesStudent(facHoliday, chemStudent, chemClass))
        assertFalse(HolidayEngine.matchesStudent(facHoliday, physicsStudent, physicsClass))

        // 3. One department (Sciences -> Chemistry)
        val deptHoliday = HolidayItem(
            id = "h_dept",
            title = "Chemistry Symposium",
            startDate = date,
            endDate = date,
            scopeType = HolidayScopeType.DEPARTMENT.wireValue,
            facultyId = "sciences",
            facultyName = "Sciences",
            department = "Chemistry"
        )
        assertTrue(HolidayEngine.matchesStudent(deptHoliday, chemStudent, chemClass))
        assertFalse(HolidayEngine.matchesStudent(deptHoliday, physicsStudent, physicsClass))
        assertFalse(HolidayEngine.matchesStudent(deptHoliday, bsaiStudent, bsaiClass))

        // 4. One program (Computing -> BSAI)
        val progHoliday = HolidayItem(
            id = "h_prog",
            title = "AI Research Workshop",
            startDate = date,
            endDate = date,
            scopeType = HolidayScopeType.PROGRAM.wireValue,
            facultyId = "computing",
            facultyName = "Computing",
            program = "BSAI"
        )
        assertTrue(HolidayEngine.matchesStudent(progHoliday, bsaiStudent, bsaiClass))
        assertFalse(HolidayEngine.matchesStudent(progHoliday, bscsStudent, bscsClass))
        assertFalse(HolidayEngine.matchesStudent(progHoliday, chemStudent, chemClass))
    }

    @Test
    fun teacherPartialHoliday_hidesCoveredClassesKeepsOtherClassesAndFiltersReminders() {
        val date = "2026-11-16" // Monday
        val bsaiOnlyHoliday = HolidayItem(
            id = "h_bsai",
            title = "BSAI Industrial Visit",
            startDate = date,
            endDate = date,
            scopeType = HolidayScopeType.PROGRAM.wireValue,
            facultyId = "computing",
            facultyName = "Computing",
            program = "BSAI"
        )

        val bsaiLecture = TeacherLecture(
            start = "08:00",
            end = "09:30",
            subject = "Intro to AI",
            code = "COMP-5105",
            room = "R101",
            classLabels = listOf("BSAI 1st R")
        )
        val bscsLecture = TeacherLecture(
            start = "10:00",
            end = "11:30",
            subject = "Data Structures",
            code = "COMP-5102",
            room = "R102",
            classLabels = listOf("BSCS 1st R")
        )
        val combinedLecture = TeacherLecture(
            start = "11:30",
            end = "12:50",
            subject = "Discrete Math",
            code = "MATH-5101",
            room = "R105",
            classLabels = listOf("BSAI 1st R", "BSCS 1st R")
        )

        val dayLectures = listOf(bsaiLecture, bscsLecture, combinedLecture)

        // Filter teacher lectures for BSAI-only holiday
        val partialResult = HolidayEngine.filterTeacherLecturesForDate(
            holidays = listOf(bsaiOnlyHoliday),
            lectures = dayLectures,
            allClasses = allClasses,
            dateKey = date
        )
        assertFalse("Teacher still has non-holiday lectures", partialResult.allHiddenByHoliday)
        assertEquals(1, partialResult.hiddenLectureCount)
        assertEquals(2, partialResult.visibleLectures.size)
        assertEquals("Data Structures", partialResult.visibleLectures[0].subject)
        assertEquals("Discrete Math", partialResult.visibleLectures[1].subject)
        assertEquals(
            "Combined lecture must drop BSAI and keep BSCS",
            listOf("BSCS 1st R"),
            partialResult.visibleLectures[1].classLabels
        )

        // Notification scheduler for teacher must skip 08:00 BSAI and keep 10:00 BSCS + 11:30 combined
        val teacherIndex = TeacherIndex(
            teachers = listOf(
                TeacherInfo(
                    key = "asma_rana",
                    name = "Dr. Asma Rana",
                    department = "Computer Science & Information Technology",
                    lectureCount = 3,
                    faculties = setOf("Computing")
                )
            ),
            byTeacher = mapOf("asma_rana" to mapOf("Monday" to dayLectures))
        )
        val teacherSchedule = NotificationScheduler.buildSchedule(
            data = buildTimetable(),
            classId = "teacher:asma_rana",
            settings = NotificationSettings(
                enabled = true,
                leadMinutes = 15,
                morningSummaryEnabled = true,
                morningSummaryTime = "07:00"
            ),
            nowCalendar = karachiCal(date, "06:00"),
            horizonDays = 1,
            teacherIndex = teacherIndex,
            holidays = listOf(bsaiOnlyHoliday)
        )

        val lectureNotifs = teacherSchedule.filter { it.type == NotificationType.LECTURE_REMINDER }
        assertEquals(2, lectureNotifs.size)
        assertTrue(lectureNotifs.none { it.body.contains("Intro to AI") })
        assertTrue(lectureNotifs.any { it.body.contains("Data Structures") })
        assertTrue(lectureNotifs.any { it.body.contains("Discrete Math") })

        // On a whole-faculty Computing holiday, ALL Computing lectures are hidden and ZERO reminders fire
        val computingHoliday = HolidayItem(
            id = "h_comp",
            title = "Computing Closure",
            startDate = date,
            endDate = date,
            scopeType = HolidayScopeType.FACULTY.wireValue,
            facultyId = "computing",
            facultyName = "Computing"
        )
        val fullResult = HolidayEngine.filterTeacherLecturesForDate(
            holidays = listOf(computingHoliday),
            lectures = dayLectures,
            allClasses = allClasses,
            dateKey = date
        )
        assertTrue(fullResult.allHiddenByHoliday)
        assertTrue(fullResult.visibleLectures.isEmpty())
        assertEquals(3, fullResult.hiddenLectureCount)

        val suppressedSchedule = NotificationScheduler.buildSchedule(
            data = buildTimetable(),
            classId = "teacher:asma_rana",
            settings = NotificationSettings(
                enabled = true,
                leadMinutes = 15,
                morningSummaryEnabled = true,
                morningSummaryTime = "07:00"
            ),
            nowCalendar = karachiCal(date, "06:00"),
            horizonDays = 1,
            teacherIndex = teacherIndex,
            holidays = listOf(computingHoliday)
        )
        assertTrue(
            "No lecture reminders or morning summaries when all teacher classes are on holiday",
            suppressedSchedule.isEmpty()
        )
    }

    @Test
    fun examPrecedence_examPapersAndExamRemindersStayActiveOnHoliday() {
        val examDate = "2026-12-28"
        val holidayOnExamDay = HolidayItem(
            id = "h_exam_overlap",
            title = "University Holiday",
            startDate = examDate,
            endDate = examDate,
            scopeType = HolidayScopeType.UNIVERSITY.wireValue
        )

        val examPaper = ExamPaper(
            date = examDate,
            start = "09:00",
            end = "11:00",
            code = "COMP-5101",
            title = "Programming Fundamentals",
            teacher = "Dr. Asma Rana"
        )
        val examClassSchedule = ExamClassSchedule(
            faculty = "Computing",
            program = "BSAI",
            semester = "1st",
            section = "R",
            room = "R110",
            papers = listOf(examPaper)
        )
        val dateSheet = ExamDateSheet(
            title = "Fall 2026 Final Exams",
            classes = listOf(examClassSchedule)
        )

        // Student exam evaluation still shows ACTIVE with paper on the holiday date
        val nowMillis = ExamScheduleEngine.toKarachiMillis(examDate, "07:00")
        val studentExamState = ExamScheduleEngine.evaluate(
            dateSheet = dateSheet,
            student = bsaiStudent,
            nowMillis = nowMillis
        )
        assertEquals(ExamPhase.ACTIVE, studentExamState.phase)
        assertNotNull(studentExamState.nextPaper)
        assertEquals("Programming Fundamentals", studentExamState.nextPaper!!.paper.title)

        // Teacher exam evaluation also stays active on the holiday date
        val teacherExamState = ExamScheduleEngine.evaluateForTeacher(
            dateSheet = dateSheet,
            teacherName = "Dr Asma Rana",
            teacherFaculties = setOf("Computing"),
            nowMillis = nowMillis
        )
        assertEquals(ExamPhase.ACTIVE, teacherExamState.phase)
        assertEquals(1, teacherExamState.allTeacherPapers.size)
        assertEquals("Programming Fundamentals", teacherExamState.allTeacherPapers.first().paper.title)

        // NotificationScheduler suppresses lectures on holiday, but KEEPS exam reminders active!
        val notifications = NotificationScheduler.buildSchedule(
            data = buildTimetable(),
            classId = bsaiClass.id,
            settings = NotificationSettings(
                enabled = true,
                leadMinutes = 15,
                morningSummaryEnabled = true,
                morningSummaryTime = "07:00"
            ),
            nowCalendar = karachiCal("2026-12-27", "12:00"),
            horizonDays = 3,
            examSchedule = examClassSchedule,
            classesContinueDuringExams = true, // Even if classesContinue=true, holiday cancels lectures
            holidays = listOf(holidayOnExamDay),
            studentProfile = bsaiStudent
        )

        assertTrue(
            "Lecture reminders must NOT fire on the holiday date",
            notifications.none {
                it.lectureKey.startsWith("$examDate|") &&
                    (it.type == NotificationType.LECTURE_REMINDER || it.type == NotificationType.MORNING_SUMMARY)
            }
        )
        assertTrue(
            "Exam day-before reminder must stay scheduled even when paper falls on a holiday",
            notifications.any { it.type == NotificationType.EXAM_DAY_BEFORE }
        )
        assertTrue(
            "Exam 1-hour reminder must stay scheduled even when paper falls on a holiday",
            notifications.any { it.type == NotificationType.EXAM_ONE_HOUR_BEFORE }
        )
    }

    @Test
    fun weekAndMonthViews_markHolidayDatesClearly() {
        val holiday = HolidayItem(
            id = "h_week",
            title = "Kashmir Day",
            startDate = "2026-11-18", // Wednesday
            endDate = "2026-11-18",
            scopeType = HolidayScopeType.UNIVERSITY.wireValue
        )
        val nowMillis = ExamScheduleEngine.toKarachiMillis("2026-11-16", "09:00") // Monday

        val weekInfo = computeWeekDateInfo(
            days = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday"),
            nowMillis = nowMillis,
            weekOffset = 0,
            holidayTitleForDate = { dateKey ->
                HolidayEngine.findHolidaysForStudentOnDate(
                    listOf(holiday),
                    bsaiStudent,
                    bsaiClass,
                    dateKey
                ).firstOrNull()?.title
            }
        )
        val wedHeader = weekInfo.days.first { it.dayName == "Wednesday" }
        val thuHeader = weekInfo.days.first { it.dayName == "Thursday" }
        assertTrue(wedHeader.isHoliday)
        assertEquals("Kashmir Day", wedHeader.holidayTitle)
        assertFalse(thuHeader.isHoliday)
        assertNull(thuHeader.holidayTitle)

        val scheduleByDay = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday")
            .associateWith { day -> listOf(sampleLecture.toWeekItem(day)) }
        val monthData = computeMonthCalendarData(
            scheduleByDay = scheduleByDay,
            monthOffset = 0,
            nowMillis = nowMillis,
            holidayTitleForDate = { dateKey ->
                HolidayEngine.findHolidaysForStudentOnDate(
                    listOf(holiday),
                    bsaiStudent,
                    bsaiClass,
                    dateKey
                ).firstOrNull()?.title
            }
        )
        val wedCell = monthData.weeks.flatten().firstOrNull { it.dateKey == "2026-11-18" }
        val thuCell = monthData.weeks.flatten().firstOrNull { it.dateKey == "2026-11-19" }
        assertNotNull(wedCell)
        assertNotNull(thuCell)
        assertTrue(wedCell!!.isHoliday)
        assertEquals("Kashmir Day", wedCell.holidayTitle)
        assertTrue("Holiday cell must have zero lectures", wedCell.lectures.isEmpty())
        assertFalse(thuCell!!.isHoliday)
        assertNull(thuCell.holidayTitle)
        assertEquals(1, thuCell.lectures.size)
    }

    @Test
    fun holidayRepository_persistsOfflineAndUpdatesOnEditAndDelete() {
        val repo1 = HolidayRepository(context)
        repo1.initialize()
        assertTrue(repo1.holidays.value.isEmpty())

        val original = HolidayItem(
            id = "h_1",
            title = "Spring Break",
            startDate = "2026-03-23",
            endDate = "2026-03-25",
            scopeType = HolidayScopeType.UNIVERSITY.wireValue,
            createdByName = "Sameed"
        )
        assertTrue(repo1.applyHolidaysLocally(listOf(original)))

        // Fresh repository instance reads offline cache immediately without network
        val repoOffline = HolidayRepository(context)
        repoOffline.initialize()
        assertEquals(1, repoOffline.holidays.value.size)
        assertEquals("Spring Break", repoOffline.holidays.value.first().title)

        // Next sync edits the holiday
        val edited = original.copy(title = "Pakistan Day Break", endDate = "2026-03-24")
        assertTrue(repoOffline.applyHolidaysLocally(listOf(edited)))
        val repoAfterEdit = HolidayRepository(context)
        repoAfterEdit.initialize()
        assertEquals("Pakistan Day Break", repoAfterEdit.holidays.value.first().title)
        assertEquals("2026-03-24", repoAfterEdit.holidays.value.first().endDate)

        // Next sync deletes the holiday
        assertTrue(repoAfterEdit.applyHolidaysLocally(emptyList()))
        val repoAfterDelete = HolidayRepository(context)
        repoAfterDelete.initialize()
        assertTrue(repoAfterDelete.holidays.value.isEmpty())
    }
}
