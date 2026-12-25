package com.example.exam

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.model.DisplayDateScheduleMode
import com.example.model.ExamClassSchedule
import com.example.model.ExamDateSheet
import com.example.model.ExamDateViewContent
import com.example.model.ExamPaper
import com.example.model.ExamPhase
import com.example.model.NextSchedulePreview
import com.example.model.Lecture
import com.example.model.MetaData
import com.example.model.TeacherIndex
import com.example.model.TeacherInfo
import com.example.model.TeacherLecture
import com.example.model.TimetableData
import com.example.model.UserProfile
import com.example.notifications.NotificationHelper
import com.example.notifications.NotificationScheduler
import com.example.notifications.NotificationSettings
import com.example.notifications.NotificationType
import com.example.storage.ExamRepository
import com.example.util.ExamScheduleEngine
import com.example.util.ScheduleClock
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
class ExamModeTest {

    private lateinit var context: Context
    private lateinit var examRepository: ExamRepository
    private lateinit var dateSheet: ExamDateSheet

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("tu_exam_prefs", Context.MODE_PRIVATE).edit().clear().apply()
        ExamScheduleEngine.setDebugNowMillis(null)
        examRepository = ExamRepository(context)
        examRepository.initialize()
        assertNull("App must not ship a bundled exam date sheet", examRepository.examDateSheet.value)
        val rawSeed = java.io.File("src/test/resources/exam_seed.json").readText()
        val parsed = ExamScheduleEngine.parseAndValidateJson(rawSeed)
        assertNotNull("Test fixture exam_seed.json must parse cleanly", parsed.dateSheet)
        examRepository.savePublishedLocally(rawSeed, parsed.dateSheet!!)
        dateSheet = parsed.dateSheet!!
    }

    @After
    fun tearDown() {
        ExamScheduleEngine.setDebugNowMillis(null)
        NotificationHelper.cancelAllPersisted(context)
    }

    private fun student(
        programCode: String,
        semester: Int,
        shift: String = "regular",
        section: String? = null
    ) = UserProfile.Student(
        department = "Faculty of Computing",
        programCode = programCode,
        programName = programCode,
        semester = semester,
        shift = shift,
        section = section
    )

    private fun karachiCal(date: String, time: String): Calendar {
        return Calendar.getInstance(TimeZone.getTimeZone("Asia/Karachi")).apply {
            timeInMillis = ExamScheduleEngine.toKarachiMillis(date, time)
        }
    }

    @Test
    fun bundledSeedHas18ClassesAnd136Papers() {
        assertEquals(18, dateSheet.classes.size)
        val totalPapers = dateSheet.classes.sumOf { it.papers.size }
        assertEquals(136, totalPapers)
    }

    @Test
    fun test1_bsai1stR_on22Dec2026_showsLecturesAndExamsStartIn6Days() {
        val now = ExamScheduleEngine.toKarachiMillis("2026-12-22", "09:00")
        ExamScheduleEngine.setDebugNowMillis(now)

        val state = ExamScheduleEngine.evaluate(
            dateSheet = dateSheet,
            student = student("BSAI", 1, "regular"),
            nowMillis = ExamScheduleEngine.nowMillis()
        )

        assertEquals(ExamPhase.COUNTDOWN, state.phase)
        assertEquals(6, state.daysUntilStart)
        assertEquals("Exams start in 6 days", state.countdownLabel)
        assertFalse("Week paused line should NOT show before exams start", state.showWeekPausedBanner)
        assertTrue("Full date sheet should be available to open", state.allClassPapers.isNotEmpty())
        println("TEST 1 PASS: phase=${state.phase}, label='${state.countdownLabel}', papers=${state.allClassPapers.size}")
    }

    @Test
    fun test2_bsai1stR_on28Dec_programmingFundamentals0900_R110_noLectures() {
        val now = ExamScheduleEngine.toKarachiMillis("2026-12-28", "08:00")
        ExamScheduleEngine.setDebugNowMillis(now)

        val state = ExamScheduleEngine.evaluate(
            dateSheet = dateSheet,
            student = student("BSAI", 1, "regular"),
            nowMillis = ExamScheduleEngine.nowMillis(),
            classesContinueDuringExams = false
        )

        assertEquals(ExamPhase.ACTIVE, state.phase)
        val next = state.nextPaper
        assertNotNull(next)
        assertEquals("Programming Fundamentals", next!!.paper.title)
        assertEquals("2026-12-28", next.paper.date)
        assertEquals("09:00", next.paper.start)
        assertEquals("R110", next.room)
        assertFalse("Lectures must be hidden when Classes continue is off", state.classesContinueDuringExams)
        assertTrue("Week tab must show paused line during active exams", state.showWeekPausedBanner)

        // Date selector shows one week at a time (Mon 28 Dec .. Fri 1 Jan) with no hidden Sat/Sun
        assertEquals(
            listOf("2026-12-28", "2026-12-29", "2026-12-30", "2026-12-31", "2027-01-01"),
            state.dayStripItems.map { it.dateKey }
        )
        assertTrue(
            "Exam day strip must mark 2026-12-28 with exam flag and today",
            state.dayStripItems.any { it.dateKey == "2026-12-28" && it.hasExam && it.isToday }
        )
        println("TEST 2 PASS: next='${next.paper.title}', start=${next.paper.start}, room=${next.room}, weekPaused=${state.showWeekPausedBanner}, stripDays=${state.dayStripItems.size}")
    }

    @Test
    fun test3_bsai1stR_on31DecAt1200_fehmEQuranI_at1330_isNext() {
        val now = ExamScheduleEngine.toKarachiMillis("2026-12-31", "12:00")
        ExamScheduleEngine.setDebugNowMillis(now)

        val state = ExamScheduleEngine.evaluate(
            dateSheet = dateSheet,
            student = student("BSAI", 1, "regular"),
            nowMillis = ExamScheduleEngine.nowMillis()
        )

        assertEquals(ExamPhase.ACTIVE, state.phase)
        val next = state.nextPaper
        assertNotNull(next)
        assertEquals("2026-12-31", next!!.paper.date)
        assertTrue(
            "Next paper should be Fehm-e-Quran-I, was '${next.paper.title}'",
            next.paper.title.contains("Fehm-e-Quran-I", ignoreCase = true)
        )
        assertEquals("13:30", next.paper.start)
        assertEquals("R110", next.room)
        // Morning paper (09:00-11:00) on 31 Dec must have left the upcoming list
        assertFalse(
            "Finished morning paper on 31 Dec must not appear in upcoming list",
            state.allUpcomingPapers.any { it.paper.date == "2026-12-31" && it.paper.start == "09:00" }
        )
        println("TEST 3 PASS: next='${next.paper.title}', start=${next.paper.start}-${next.paper.end}, room=${next.room}")
    }

    @Test
    fun test4_bsai1stR_on5Jan_mathIAt0830_andBackToNormalOn6Jan() {
        // 08:00 PKT on 5 Jan -> Mathematics-I at 08:30 is next
        val at0800 = ExamScheduleEngine.toKarachiMillis("2027-01-05", "08:00")
        ExamScheduleEngine.setDebugNowMillis(at0800)

        val stateMorning = ExamScheduleEngine.evaluate(
            dateSheet = dateSheet,
            student = student("BSAI", 1, "regular"),
            nowMillis = ExamScheduleEngine.nowMillis()
        )
        assertEquals(ExamPhase.ACTIVE, stateMorning.phase)
        val next = stateMorning.nextPaper
        assertNotNull(next)
        assertTrue(
            "Expected Mathematics-I on 5 Jan, got '${next!!.paper.title}'",
            next.paper.title.contains("Mathematics-I", ignoreCase = true)
        )
        assertEquals("08:30", next.paper.start)
        assertEquals("R110", next.room)
        assertTrue("Mathematics-I is starred on the date sheet", next.paper.starred)

        // Still on 5 Jan (last exam day) at 11:00 -> remains in active exam mode through the last exam day
        val at1100 = ExamScheduleEngine.toKarachiMillis("2027-01-05", "11:00")
        val stateLastDayAfternoon = ExamScheduleEngine.evaluate(
            dateSheet = dateSheet,
            student = student("BSAI", 1, "regular"),
            nowMillis = at1100
        )
        assertEquals(ExamPhase.ACTIVE, stateLastDayAfternoon.phase)

        // 00:01 PKT on 6 Jan (day after last paper) -> app switches to normal class mode automatically
        val on6Jan = ExamScheduleEngine.toKarachiMillis("2027-01-06", "00:01")
        ExamScheduleEngine.setDebugNowMillis(on6Jan)

        val stateAfter = ExamScheduleEngine.evaluate(
            dateSheet = dateSheet,
            student = student("BSAI", 1, "regular"),
            nowMillis = ExamScheduleEngine.nowMillis()
        )
        assertEquals(ExamPhase.NORMAL, stateAfter.phase)
        assertNull(stateAfter.nextPaper)
        assertNull(stateAfter.classesResumeLabel)
        assertFalse(stateAfter.showWeekPausedBanner)
        println("TEST 4 PASS: 08:00='${next.paper.title}' (${next.paper.start}-${next.paper.end}, starred=${next.paper.starred}), 6Jan=phase:${stateAfter.phase}")
    }

    @Test
    fun test5_bscs3rdR_no1330PaperOn31Dec_lastPaperArtsAndHumanitiesOn5Jan() {
        val schedule = ExamScheduleEngine.matchClassSchedule(
            dateSheet = dateSheet,
            programCode = "BSCS",
            semester = 3,
            shift = "regular",
            section = null
        )
        assertNotNull("BSCS 3rd R must exist in exam_seed.json", schedule)
        val papers31Dec = schedule!!.papers.filter { it.date == "2026-12-31" }
        assertFalse(
            "BSCS 3rd R must have no 13:30 paper on 31 Dec",
            papers31Dec.any { it.start == "13:30" }
        )

        val lastPaper = schedule.papers.last()
        assertEquals("2027-01-05", lastPaper.date)
        assertTrue(
            "Last paper for BSCS 3rd R must be Arts and Humanities, got '${lastPaper.title}'",
            lastPaper.title.contains("Arts", ignoreCase = true) &&
                lastPaper.title.contains("Humanities", ignoreCase = true)
        )
        println("TEST 5 PASS: BSCS 3rd R 31Dec papers=${papers31Dec.map { "${it.start} ${it.title}" }}, last='${lastPaper.title}' on ${lastPaper.date} (${lastPaper.start}-${lastPaper.end}), room=${schedule.room}")
    }

    @Test
    fun test6_bscs2ndR_lastPaperStatisticsAndProbabilityOn4Jan() {
        val schedule = ExamScheduleEngine.matchClassSchedule(
            dateSheet = dateSheet,
            programCode = "BSCS",
            semester = 2,
            shift = "regular",
            section = null
        )
        assertNotNull("BSCS 2nd R must exist in exam_seed.json", schedule)
        val lastPaper = schedule!!.papers.last()
        assertEquals("2027-01-04", lastPaper.date)
        assertTrue(
            "Last paper for BSCS 2nd R must be Statistics and Probability, got '${lastPaper.title}'",
            lastPaper.title.contains("Statistics", ignoreCase = true) &&
                lastPaper.title.contains("Probability", ignoreCase = true)
        )

        // Confirm app returns to normal on the day after BSCS 2nd R's last paper (5 Jan)
        val dayAfterLast = ExamScheduleEngine.toKarachiMillis("2027-01-05", "08:00")
        val stateAfter = ExamScheduleEngine.evaluate(
            dateSheet = dateSheet,
            student = student("BSCS", 2, "regular"),
            nowMillis = dayAfterLast
        )
        assertEquals(ExamPhase.NORMAL, stateAfter.phase)
        println("TEST 6 PASS: BSCS 2nd R last='${lastPaper.title}' on ${lastPaper.date} (${lastPaper.start}-${lastPaper.end}), room=${schedule.room}, phaseOn5Jan=${stateAfter.phase}")
    }

    @Test
    fun test7_classesWithoutExams_stayNormalWithNoMessage() {
        val now = ExamScheduleEngine.toKarachiMillis("2026-12-28", "09:00")
        ExamScheduleEngine.setDebugNowMillis(now)

        val stateR = ExamScheduleEngine.evaluate(
            dateSheet = dateSheet,
            student = student("BSCS", 5, "regular"),
            nowMillis = ExamScheduleEngine.nowMillis()
        )
        assertEquals(ExamPhase.NORMAL, stateR.phase)
        assertFalse(stateR.showNotPublishedNote)
        assertFalse(stateR.showWeekPausedBanner)
        assertNull(stateR.classSchedule)
        assertTrue(stateR.allClassPapers.isEmpty())

        val stateSS1 = ExamScheduleEngine.evaluate(
            dateSheet = dateSheet,
            student = student("BSCS", 5, "second", "SS1"),
            nowMillis = ExamScheduleEngine.nowMillis()
        )
        assertEquals(ExamPhase.NORMAL, stateSS1.phase)
        assertFalse(stateSS1.showNotPublishedNote)
        assertTrue(stateSS1.allClassPapers.isEmpty())

        // Also verify a last exam on Saturday is included in the exam day strip
        val satPaper = com.example.model.ExamPaper(
            date = "2027-01-02",
            start = "08:30",
            end = "10:30",
            code = "MATH-5121",
            title = "Mathematics-I",
            teacher = "Mr. Aamir Hussain",
            starred = true
        )
        val strip = ExamScheduleEngine.buildExamDayStrip(
            papers = listOf(satPaper),
            todayDate = "2026-12-28",
            firstExamDate = "2026-12-28",
            lastExamDate = "2027-01-02"
        )
        assertTrue(
            "Last exam on Saturday must be included in the exam day strip",
            strip.any { it.dateKey == "2027-01-02" && it.hasExam }
        )
    }

    @Test
    fun secondTimeSectionMatchingAndRemindersBehavior() {
        // Verify Second Time mapping (SS, SS1, SS2)
        val bsai1ss = ExamScheduleEngine.matchClassSchedule(dateSheet, "BSAI", 1, "second", "SS")
        assertNotNull("BSAI 1st SS should match", bsai1ss)
        assertEquals("SS", bsai1ss!!.section)

        // Build mock timetable for BSAI-1-R on Monday & Wednesday
        val sampleLecture = Lecture(
            start = "09:00",
            end = "11:00",
            subject = "Programming Fundamentals",
            code = "COMP-5101",
            type = "Theory",
            teacher = "Mr. Teacher",
            room = "R201",
            raw = "PF"
        )
        val timetable = TimetableData(
            meta = MetaData(version = "test"),
            timeSlots = emptyList(),
            days = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday"),
            classes = emptyList(),
            timetable = mapOf(
                "BSAI-1-R" to mapOf(
                    "Monday" to listOf(sampleLecture),
                    "Tuesday" to listOf(sampleLecture),
                    "Wednesday" to listOf(sampleLecture),
                    "Thursday" to listOf(sampleLecture),
                    "Friday" to listOf(sampleLecture)
                )
            )
        )

        val bsai1RSchedule = ExamScheduleEngine.matchClassSchedule(dateSheet, "BSAI", 1, "regular", null)!!
        val settings = NotificationSettings(enabled = true, leadMinutes = 10, morningSummaryEnabled = true)

        // 1) Before exams: schedule normal lecture reminders and persist their IDs
        val beforeSchedule = NotificationScheduler.buildSchedule(
            data = timetable,
            classId = "BSAI-1-R",
            settings = settings,
            nowCalendar = karachiCal("2026-12-10", "07:00"),
            horizonDays = 5,
            examSchedule = null
        )
        assertTrue(beforeSchedule.any { it.type == NotificationType.LECTURE_REMINDER })
        NotificationHelper.scheduleAll(context, beforeSchedule)
        val oldLectureIds = NotificationHelper.getPersistedAlarmIds(context)
        assertTrue(oldLectureIds.isNotEmpty())

        // 2) During exams (Classes continue = false): NO lecture reminders inside exam window,
        //    only 18:00 day-before & 1-hour-before exam reminders with subject, time, and room
        val duringSchedule = NotificationScheduler.buildSchedule(
            data = timetable,
            classId = "BSAI-1-R",
            settings = settings,
            nowCalendar = karachiCal("2026-12-27", "12:00"),
            horizonDays = 7,
            examSchedule = bsai1RSchedule,
            classesContinueDuringExams = false
        )
        assertTrue(
            "All lecture reminders inside exam window must be suppressed",
            duringSchedule.none { it.type == NotificationType.LECTURE_REMINDER || it.type == NotificationType.MORNING_SUMMARY }
        )
        val dayBeforeReminders = duringSchedule.filter { it.type == NotificationType.EXAM_DAY_BEFORE }
        val oneHourReminders = duringSchedule.filter { it.type == NotificationType.EXAM_ONE_HOUR_BEFORE }
        assertEquals(bsai1RSchedule.papers.size, dayBeforeReminders.size)
        assertEquals(bsai1RSchedule.papers.size, oneHourReminders.size)

        // Check first paper reminders specifically: 27 Dec 18:00 and 28 Dec 08:00, room R110
        assertTrue(dayBeforeReminders.any {
            it.fireAtIso == "2026-12-27T18:00:00" &&
                it.body.contains("Programming Fundamentals") &&
                it.body.contains("09:00 to 11:00") &&
                it.body.contains("Room R110")
        })
        assertTrue(oneHourReminders.any {
            it.fireAtIso == "2026-12-28T08:00:00" &&
                it.body.contains("Programming Fundamentals") &&
                it.body.contains("Room R110")
        })

        // Scheduling exam reminders must replace & cancel all old persisted lecture alarm IDs
        NotificationHelper.scheduleAll(context, duringSchedule)
        val activeIdsDuringExams = NotificationHelper.getPersistedAlarmIds(context)
        assertTrue(
            "Previously scheduled lecture alarm IDs must be cleared",
            oldLectureIds.intersect(activeIdsDuringExams).isEmpty()
        )

        // 3) During exams with "Classes continue during exams" ON: BOTH lecture and exam reminders active
        val continueSchedule = NotificationScheduler.buildSchedule(
            data = timetable,
            classId = "BSAI-1-R",
            settings = settings,
            nowCalendar = karachiCal("2026-12-27", "12:00"),
            horizonDays = 7,
            examSchedule = bsai1RSchedule,
            classesContinueDuringExams = true
        )
        assertTrue(continueSchedule.any { it.type == NotificationType.LECTURE_REMINDER })
        assertTrue(continueSchedule.any { it.type == NotificationType.EXAM_ONE_HOUR_BEFORE })

        // 4) After last paper ends (5 Jan 11:00): lecture reminders return automatically
        val afterExamsSchedule = NotificationScheduler.buildSchedule(
            data = timetable,
            classId = "BSAI-1-R",
            settings = settings,
            nowCalendar = karachiCal("2027-01-05", "11:00"),
            horizonDays = 5,
            examSchedule = bsai1RSchedule,
            classesContinueDuringExams = false
        )
        assertTrue(
            "Lecture reminders must return after last paper ends",
            afterExamsSchedule.any { it.type == NotificationType.LECTURE_REMINDER }
        )
        assertTrue(
            "No future exam reminders remain after last paper ends",
            afterExamsSchedule.none { it.type == NotificationType.EXAM_DAY_BEFORE || it.type == NotificationType.EXAM_ONE_HOUR_BEFORE }
        )
    }

    @Test
    fun adminJsonValidationAcceptsSeedAndRejectsMalformed() {
        val rawSeed = java.io.File("src/test/resources/exam_seed.json").readText()
        val valid = ExamScheduleEngine.parseAndValidateJson(rawSeed)
        assertTrue(valid.isValid)
        assertEquals(18, valid.totalClasses)
        assertEquals(136, valid.totalPapers)
        assertEquals("2026-12-28", valid.firstDate)
        assertEquals("2027-01-05", valid.lastDate)

        val invalid = ExamScheduleEngine.parseAndValidateJson("""{"title":"Bad","classes":[]}""")
        assertFalse(invalid.isValid)
        assertNotNull(invalid.errorMessage)
    }

    @Test
    fun homeExamPeriodView_28DecTo5Jan_coversEveryDateAndPostExam6JanWednesday() {
        val now = ExamScheduleEngine.toKarachiMillis("2026-12-28", "08:00")
        val state = ExamScheduleEngine.evaluate(
            dateSheet = dateSheet,
            student = student("BSAI", 1, "regular"),
            nowMillis = now
        )
        assertEquals(ExamPhase.ACTIVE, state.phase)
        assertEquals("2026-12-28", state.firstExamDate)
        assertEquals("2027-01-05", state.lastExamDate)
        assertEquals("2027-01-06", state.firstClassDayAfterExams)

        // 1) Selecting 28 Dec (today): 1 paper on top + 7 remaining papers below
        val dec28View = ExamScheduleEngine.resolveDateView(state, "2026-12-28", now) as ExamDateViewContent.ExamDay
        assertTrue(dec28View.isToday)
        assertEquals(1, dec28View.featuredPapers.size)
        assertEquals("Programming Fundamentals", dec28View.featuredPapers[0].paper.title)
        assertEquals(7, dec28View.remainingPapers.size)
        assertEquals("2026-12-29", dec28View.remainingPapers.first().paper.date)
        assertEquals("2027-01-05", dec28View.remainingPapers.last().paper.date)

        // 2) Selecting 29 Dec: 29 Dec paper on top + all 6 later papers below (not only 29 Dec)
        val dec29View = ExamScheduleEngine.resolveDateView(state, "2026-12-29", now) as ExamDateViewContent.ExamDay
        assertFalse(dec29View.isToday)
        assertEquals(1, dec29View.featuredPapers.size)
        assertEquals("Application of ICT", dec29View.featuredPapers[0].paper.title)
        assertEquals(6, dec29View.remainingPapers.size)
        assertEquals("2026-12-30", dec29View.remainingPapers.first().paper.date)
        assertEquals("2027-01-05", dec29View.remainingPapers.last().paper.date)

        // 3) Selecting 31 Dec (two papers): BOTH papers on top + all later papers (1 Jan, 4 Jan, 5 Jan) below
        val dec31View = ExamScheduleEngine.resolveDateView(state, "2026-12-31", now) as ExamDateViewContent.ExamDay
        assertEquals(2, dec31View.featuredPapers.size)
        assertEquals("09:00", dec31View.featuredPapers[0].paper.start)
        assertEquals("13:30", dec31View.featuredPapers[1].paper.start)
        assertEquals(3, dec31View.remainingPapers.size)
        assertTrue(dec31View.remainingPapers.all { it.paper.date > "2026-12-31" })

        // 4) Saturday 2 Jan & Sunday 3 Jan have no papers for BSAI 1st R, so they are hidden in Week 1 strip;
        //    opening on free Saturday 2 Jan automatically advances to the coming week (Mon 4 Jan .. Fri 8 Jan)
        assertFalse(state.dayStripItems.any { it.dateKey == "2027-01-02" || it.dateKey == "2027-01-03" })
        val sat2Now = ExamScheduleEngine.toKarachiMillis("2027-01-02", "10:00")
        val sat2State = ExamScheduleEngine.evaluate(dateSheet, student("BSAI", 1, "regular"), sat2Now)
        assertEquals(
            listOf("2027-01-04", "2027-01-05", "2027-01-06", "2027-01-07", "2027-01-08"),
            sat2State.dayStripItems.map { it.dateKey }
        )

        // 5) Selecting 6 Jan 2027 (day after last paper 5 Jan): switches to Wednesday's normal classes
        val jan6View = ExamScheduleEngine.resolveDateView(sat2State, "2027-01-06", sat2Now)
        assertTrue("6 Jan must resolve to PostExamClassDay", jan6View is ExamDateViewContent.PostExamClassDay)
        val postExam6 = jan6View as ExamDateViewContent.PostExamClassDay
        assertEquals("2027-01-06", postExam6.dateKey)
        assertEquals("Wednesday", postExam6.dayName)
        assertFalse(postExam6.isToday)

        // 6) Post-exam days on the Week 2 day strip are Mon-Fri only (6 Jan, 7 Jan, 8 Jan), never Sat/Sun
        val postExamStripDays = sat2State.dayStripItems.filter { it.isPostExamClassDay }
        assertEquals(listOf("2027-01-06", "2027-01-07", "2027-01-08"), postExamStripDays.map { it.dateKey })
        assertTrue(postExamStripDays.none { it.dayName == "Saturday" || it.dayName == "Sunday" })
    }

    @Test
    fun lastPaperOnFriday8Jan2027_skipsWeekendAndResumesMonday11Jan() {
        val fridaySheet = ExamDateSheet(
            title = "Fall 2026 Finals",
            version = 1,
            classes = listOf(
                ExamClassSchedule(
                    program = "BSAI",
                    semester = "1st",
                    section = "R",
                    room = "R110",
                    papers = listOf(
                        ExamPaper(
                            date = "2027-01-04",
                            start = "09:00",
                            end = "11:00",
                            code = "COMP-5101",
                            title = "Programming Fundamentals",
                            teacher = "Mr. Teacher"
                        ),
                        ExamPaper(
                            date = "2027-01-08",
                            start = "09:00",
                            end = "11:00",
                            code = "MATH-5121",
                            title = "Mathematics-I",
                            teacher = "Mr. Aamir"
                        )
                    )
                )
            )
        )
        val bsaiStudent = student("BSAI", 1, "regular")

        // 1) During exam period on Fri 8 Jan: day strip shows ONLY that single week (Mon 4 Jan .. Fri 8 Jan)
        val friNow = ExamScheduleEngine.toKarachiMillis("2027-01-08", "08:00")
        val friState = ExamScheduleEngine.evaluate(fridaySheet, bsaiStudent, friNow)
        assertEquals(ExamPhase.ACTIVE, friState.phase)
        assertEquals("2027-01-11", friState.firstClassDayAfterExams)
        assertEquals(
            listOf("2027-01-04", "2027-01-05", "2027-01-06", "2027-01-07", "2027-01-08"),
            friState.dayStripItems.map { it.dateKey }
        )
        assertFalse(friState.dayStripItems.any { it.dateKey == "2027-01-09" || it.dateKey == "2027-01-10" })

        val mon11View = ExamScheduleEngine.resolveDateView(friState, "2027-01-11", friNow)
        assertTrue(mon11View is ExamDateViewContent.PostExamClassDay)
        assertEquals("Monday", (mon11View as ExamDateViewContent.PostExamClassDay).dayName)

        // 2) Opened on Saturday 9 Jan or Sunday 10 Jan -> NORMAL phase + "Classes resume Monday, 11 Jan" + default day Monday
        for (weekendDate in listOf("2027-01-09", "2027-01-10")) {
            val weekendNow = ExamScheduleEngine.toKarachiMillis(weekendDate, "10:00")
            val weekendState = ExamScheduleEngine.evaluate(fridaySheet, bsaiStudent, weekendNow)
            assertEquals(ExamPhase.NORMAL, weekendState.phase)
            assertEquals("Classes resume Monday, 11 Jan", weekendState.classesResumeLabel)
            assertEquals("Monday", ScheduleClock.getKarachiDefaultTeachingDay(weekendNow))
        }

        // 3) Opened on Monday 11 Jan -> NORMAL phase, banner cleared, Monday is today
        val monNow = ExamScheduleEngine.toKarachiMillis("2027-01-11", "08:00")
        val monState = ExamScheduleEngine.evaluate(fridaySheet, bsaiStudent, monNow)
        assertEquals(ExamPhase.NORMAL, monState.phase)
        assertNull(monState.classesResumeLabel)

        // 4) Lecture reminders paused through Fri 8 Jan (even afternoon) and resume automatically on Mon 11 Jan
        val sampleLecture = Lecture(
            start = "14:00",
            end = "15:30",
            subject = "Programming Fundamentals",
            code = "COMP-5101",
            type = "Theory",
            teacher = "Mr. Teacher",
            room = "R110",
            raw = "PF"
        )
        val timetable = TimetableData(
            meta = MetaData(version = "test"),
            timeSlots = emptyList(),
            days = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday"),
            classes = emptyList(),
            timetable = mapOf(
                "BSAI-1-R" to mapOf(
                    "Monday" to listOf(sampleLecture),
                    "Friday" to listOf(sampleLecture)
                )
            )
        )
        val settings = NotificationSettings(enabled = true, leadMinutes = 10, morningSummaryEnabled = true)
        val scheduleFromFriAfternoon = NotificationScheduler.buildSchedule(
            data = timetable,
            classId = "BSAI-1-R",
            settings = settings,
            nowCalendar = karachiCal("2027-01-08", "11:30"),
            horizonDays = 7,
            examSchedule = fridaySheet.classes.first(),
            classesContinueDuringExams = false
        )
        // Fri 8 Jan 14:00 lecture MUST still be paused (exam period includes full last exam day)
        assertTrue(
            "Friday 8 Jan afternoon lecture reminder must stay paused",
            scheduleFromFriAfternoon.none { it.type == NotificationType.LECTURE_REMINDER && it.fireAtIso.startsWith("2027-01-08") }
        )
        // Mon 11 Jan lecture reminder and morning summary MUST resume automatically
        assertTrue(
            "Lecture reminders must resume automatically on Monday 11 Jan",
            scheduleFromFriAfternoon.any { it.type == NotificationType.LECTURE_REMINDER && it.fireAtIso.startsWith("2027-01-11") }
        )
        assertTrue(
            "Morning summary must resume automatically on Monday 11 Jan",
            scheduleFromFriAfternoon.any { it.type == NotificationType.MORNING_SUMMARY && it.fireAtIso.startsWith("2027-01-11") }
        )
    }

    @Test
    fun teacherNameMatching_ignoresSpacingCaseAndTitleDots_neverMatchesFirstNameAlone() {
        assertTrue(ExamScheduleEngine.teacherNamesMatch("Dr Asma Rana", "Dr. Asma Rana"))
        assertTrue(ExamScheduleEngine.teacherNamesMatch("  dr.   asma   rana ", "Dr Asma Rana"))
        assertTrue(ExamScheduleEngine.teacherNamesMatch("Dr.Asma Rana", "Dr. Asma Rana"))
        assertTrue(ExamScheduleEngine.teacherNamesMatch("Asma Rana", "Dr. Asma Rana"))
        assertTrue(ExamScheduleEngine.teacherNamesMatch("Dr. Asma Rana / Mr. Jahanzaib Ali Khan", "Dr Asma Rana"))
        assertTrue(ExamScheduleEngine.teacherNamesMatch("Dr. Asma Rana / Mr. Jahanzaib Ali Khan", "Mr Jahanzaib Ali Khan"))

        assertFalse("Must never match two different people on first name alone", ExamScheduleEngine.teacherNamesMatch("Dr. Asma Khan", "Dr. Asma Rana"))
        assertFalse("Must never match single first name token against full name", ExamScheduleEngine.teacherNamesMatch("Dr. Asma", "Dr. Asma Rana"))
        assertFalse("Must never match single first name token against full name", ExamScheduleEngine.teacherNamesMatch("Ms. Asma", "Dr. Asma Rana"))
        assertFalse("Must reject conflicting male vs female titles", ExamScheduleEngine.teacherNamesMatch("Mr. Ali Raza", "Ms. Ali Raza"))
        assertFalse("Blank cells must never match", ExamScheduleEngine.teacherNamesMatch("", "Dr. Asma Rana"))
    }

    @Test
    fun teacherWithSeveralPapers_mergesMultiClassPapers_handlesExamDaysNoPaperDaysAndReminders() {
        // 1) Real seed test: "Dr. Asma Rana" (with dot) matches "Dr Asma Rana" (no dot) in exam_seed.json
        val dec28Now = ExamScheduleEngine.toKarachiMillis("2026-12-28", "08:00")
        val asmaSeedState = ExamScheduleEngine.evaluateForTeacher(
            dateSheet = dateSheet,
            teacherName = "Dr. Asma Rana",
            teacherFaculties = setOf("Computing"),
            nowMillis = dec28Now
        )
        assertEquals(ExamPhase.ACTIVE, asmaSeedState.phase)
        assertEquals("2026-12-28", asmaSeedState.firstExamDate)
        assertEquals("2027-01-05", asmaSeedState.lastExamDate)
        assertEquals("2027-01-06", asmaSeedState.firstClassDayAfterExams)
        assertTrue("Dr. Asma Rana must match her GENR-5102 papers from exam_seed.json", asmaSeedState.allTeacherPapers.isNotEmpty())
        assertTrue(
            "All matched papers must list their class labels (program, semester, section)",
            asmaSeedState.allTeacherPapers.all { it.classLabels.isNotEmpty() }
        )

        // On 28 Dec (no paper for Dr. Asma Rana): featuredPapers is empty ("No classes"), remaining papers still listed below
        val asmaDec28View = ExamScheduleEngine.resolveTeacherDateView(asmaSeedState, "2026-12-28", dec28Now) as ExamDateViewContent.ExamDay
        assertTrue(asmaDec28View.featuredPapers.isEmpty())
        assertTrue(asmaDec28View.remainingPapers.isNotEmpty())
        assertTrue(asmaDec28View.remainingPapers.all { it.paper.date > "2026-12-28" })

        // 2) Synthetic multi-paper sheet verifying:
        //    - Same paper + time + room covering multiple classes is merged into ONE card listing all classes
        //    - Two papers on the same day both appear in featuredPapers
        //    - Remaining papers below exclude selected date and stay in date/time order
        val multiPaperSheet = ExamDateSheet(
            title = "Fall 2026 Finals",
            version = 1,
            classes = listOf(
                ExamClassSchedule(
                    faculty = "Computing",
                    program = "BSAI",
                    semester = "1st",
                    section = "R",
                    room = "R110",
                    papers = listOf(
                        ExamPaper("2026-12-28", "09:00", "11:00", "COMP-5101", "Programming Fundamentals", "Dr Asma Rana"),
                        ExamPaper("2026-12-30", "09:00", "11:00", "GENR-5102", "Seerat of Holy Prophet", "Dr. Asma Rana"),
                        ExamPaper("2026-12-30", "13:30", "15:30", "COMP-5109", "Discrete Structures", "dr asma rana")
                    )
                ),
                ExamClassSchedule(
                    faculty = "Computing",
                    program = "BSCS",
                    semester = "1st",
                    section = "SS1",
                    room = "R110",
                    papers = listOf(
                        // Same paper, date, time, and room as BSAI 1st R -> must merge into 1 entry with both classes!
                        ExamPaper("2026-12-28", "09:00", "11:00", "COMP-5101", "Programming Fundamentals", "Dr. Asma Rana"),
                        ExamPaper("2027-01-04", "09:00", "11:00", "COMP-5105", "Digital Logic", "Dr. Asma Rana")
                    )
                )
            )
        )

        val state = ExamScheduleEngine.evaluateForTeacher(
            dateSheet = multiPaperSheet,
            teacherName = "Dr. Asma Rana",
            teacherFaculties = setOf("Computing"),
            nowMillis = dec28Now
        )
        assertEquals(ExamPhase.ACTIVE, state.phase)
        assertEquals("2026-12-28", state.firstExamDate)
        assertEquals("2027-01-04", state.lastExamDate)
        assertEquals("2027-01-05", state.firstClassDayAfterExams)
        // 5 raw rows collapse to 4 merged papers (BSAI 1st R + BSCS 1st SS1 share 28 Dec 09:00 R110)
        assertEquals(4, state.allTeacherPapers.size)

        val mergedFirst = state.allTeacherPapers.first()
        assertEquals("2026-12-28", mergedFirst.paper.date)
        assertEquals("COMP-5101", mergedFirst.paper.code)
        assertEquals("R110", mergedFirst.room)
        assertEquals(listOf("BSAI 1st R", "BSCS 1st SS1"), mergedFirst.classLabels)

        // Selecting 30 Dec (two papers on that day): both featured + 4 Jan paper in remaining
        val dec30View = ExamScheduleEngine.resolveTeacherDateView(state, "2026-12-30", dec28Now) as ExamDateViewContent.ExamDay
        assertEquals(2, dec30View.featuredPapers.size)
        assertEquals(listOf("09:00", "13:30"), dec30View.featuredPapers.map { it.paper.start })
        assertEquals(1, dec30View.remainingPapers.size)
        assertEquals("2027-01-04", dec30View.remainingPapers.first().paper.date)

        // Selecting 29 Dec (no paper on that day): featured empty ("No classes"), remaining has 3 papers (30 Dec x2, 4 Jan)
        val dec29View = ExamScheduleEngine.resolveTeacherDateView(state, "2026-12-29", dec28Now) as ExamDateViewContent.ExamDay
        assertTrue(dec29View.featuredPapers.isEmpty())
        assertEquals(3, dec29View.remainingPapers.size)

        // Selecting 5 Jan (day after last paper 4 Jan): switches to Tuesday's normal classes
        val jan5View = ExamScheduleEngine.resolveTeacherDateView(state, "2027-01-05", dec28Now)
        assertTrue(jan5View is ExamDateViewContent.PostExamClassDay)
        assertEquals("Tuesday", (jan5View as ExamDateViewContent.PostExamClassDay).dayName)

        // Teacher reminders during exams: NO lecture reminders/morning summary on 28 Dec..4 Jan,
        // teacher exam reminders ARE scheduled, and lecture reminders resume on 5 Jan
        val teacherLecture = TeacherLecture(
            start = "09:00",
            end = "11:00",
            subject = "Programming Fundamentals",
            code = "COMP-5101",
            type = "Theory",
            room = "R110",
            classLabels = listOf("BSAI-1-R")
        )
        val teacherIndex = TeacherIndex(
            byTeacher = mapOf(
                "dr_asma_rana" to mapOf(
                    "Monday" to listOf(teacherLecture),
                    "Tuesday" to listOf(teacherLecture),
                    "Wednesday" to listOf(teacherLecture),
                    "Thursday" to listOf(teacherLecture),
                    "Friday" to listOf(teacherLecture)
                )
            ),
            teachers = listOf(
                TeacherInfo(
                    key = "dr_asma_rana",
                    name = "Dr. Asma Rana",
                    department = "Faculty of Computing",
                    lectureCount = 5,
                    faculties = setOf("Computing")
                )
            )
        )
        val emptyTimetable = TimetableData(
            meta = MetaData(version = "test"),
            timeSlots = emptyList(),
            days = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday"),
            classes = emptyList(),
            timetable = emptyMap()
        )
        val settings = NotificationSettings(enabled = true, leadMinutes = 10, morningSummaryEnabled = true)
        val schedule = NotificationScheduler.buildSchedule(
            data = emptyTimetable,
            classId = "teacher:dr_asma_rana",
            settings = settings,
            nowCalendar = karachiCal("2026-12-27", "12:00"),
            horizonDays = 14,
            teacherIndex = teacherIndex,
            examSchedule = null,
            classesContinueDuringExams = false,
            examPauseDateBoundsOverride = Pair(state.firstExamDate!!, state.firstClassDayAfterExams!!),
            teacherExamPapers = state.allTeacherPapers
        )

        // Zero lecture reminders or morning summaries during [2026-12-28 .. 2027-01-04]
        assertTrue(
            "Teacher must receive zero lecture reminders during exam period",
            schedule.none {
                (it.type == NotificationType.LECTURE_REMINDER || it.type == NotificationType.MORNING_SUMMARY) &&
                    it.fireAtIso.substring(0, 10) in "2026-12-28".."2027-01-04"
            }
        )
        // Exam reminders include the merged class list
        assertTrue(
            "Teacher exam reminder must include merged classes",
            schedule.any {
                it.type == NotificationType.EXAM_DAY_BEFORE &&
                    it.fireAtIso == "2026-12-27T18:00:00" &&
                    it.body.contains("BSAI 1st R, BSCS 1st SS1")
            }
        )
        // Normal lecture reminders resume automatically on Tue 5 Jan 2027
        assertTrue(
            "Teacher lecture reminders must resume on first class day after exams (2027-01-05)",
            schedule.any {
                it.type == NotificationType.LECTURE_REMINDER &&
                    it.fireAtIso.startsWith("2027-01-05")
            }
        )
    }

    @Test
    fun teacherWithNoPapersInFacultyDateSheet_showsNoClassesOnlyAndPausesLectureReminders() {
        val now = ExamScheduleEngine.toKarachiMillis("2026-12-29", "09:00")
        val state = ExamScheduleEngine.evaluateForTeacher(
            dateSheet = dateSheet,
            teacherName = "Mr. Unassigned Lecturer",
            teacherFaculties = setOf("Computing"),
            nowMillis = now
        )

        // Exam period still comes from Computing faculty date sheet (28 Dec .. 5 Jan)
        assertEquals(ExamPhase.ACTIVE, state.phase)
        assertEquals("2026-12-28", state.firstExamDate)
        assertEquals("2027-01-05", state.lastExamDate)
        assertEquals("2027-01-06", state.firstClassDayAfterExams)
        assertTrue(state.allTeacherPapers.isEmpty())

        // Every exam date resolves to ExamDay with empty featured & empty remaining -> UI shows "No classes" only
        val dec29View = ExamScheduleEngine.resolveTeacherDateView(state, "2026-12-29", now) as ExamDateViewContent.ExamDay
        assertTrue(dec29View.featuredPapers.isEmpty())
        assertTrue(dec29View.remainingPapers.isEmpty())

        // Selecting 6 Jan resolves to normal Wednesday classes
        val jan6View = ExamScheduleEngine.resolveTeacherDateView(state, "2027-01-06", now)
        assertTrue(jan6View is ExamDateViewContent.PostExamClassDay)
        assertEquals("Wednesday", (jan6View as ExamDateViewContent.PostExamClassDay).dayName)

        // Lecture reminders MUST STILL be paused during [28 Dec .. 5 Jan] even with 0 assigned papers!
        val teacherLecture = TeacherLecture(
            start = "10:00",
            end = "11:00",
            subject = "Software Engineering",
            code = "COMP-5201",
            type = "Theory",
            room = "R202",
            classLabels = listOf("BSCS-5-R")
        )
        val teacherIndex = TeacherIndex(
            byTeacher = mapOf(
                "mr_unassigned_lecturer" to mapOf(
                    "Monday" to listOf(teacherLecture),
                    "Tuesday" to listOf(teacherLecture),
                    "Wednesday" to listOf(teacherLecture),
                    "Thursday" to listOf(teacherLecture),
                    "Friday" to listOf(teacherLecture)
                )
            ),
            teachers = listOf(
                TeacherInfo(
                    key = "mr_unassigned_lecturer",
                    name = "Mr. Unassigned Lecturer",
                    department = "Faculty of Computing",
                    lectureCount = 5,
                    faculties = setOf("Computing")
                )
            )
        )
        val emptyTimetable = TimetableData(
            meta = MetaData(version = "test"),
            timeSlots = emptyList(),
            days = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday"),
            classes = emptyList(),
            timetable = emptyMap()
        )
        val settings = NotificationSettings(enabled = true, leadMinutes = 10, morningSummaryEnabled = true)
        val schedule = NotificationScheduler.buildSchedule(
            data = emptyTimetable,
            classId = "teacher:mr_unassigned_lecturer",
            settings = settings,
            nowCalendar = karachiCal("2026-12-29", "07:00"),
            horizonDays = 14,
            teacherIndex = teacherIndex,
            examSchedule = null,
            classesContinueDuringExams = false,
            examPauseDateBoundsOverride = Pair(state.firstExamDate!!, state.firstClassDayAfterExams!!),
            teacherExamPapers = state.allTeacherPapers
        )

        assertTrue(
            "Zero lecture reminders during exam period even when teacher has no papers",
            schedule.none {
                (it.type == NotificationType.LECTURE_REMINDER || it.type == NotificationType.MORNING_SUMMARY) &&
                    it.fireAtIso.substring(0, 10) in "2026-12-28".."2027-01-05"
            }
        )
        assertTrue(
            "No exam reminders when teacher has no papers",
            schedule.none { it.type == NotificationType.EXAM_DAY_BEFORE || it.type == NotificationType.EXAM_ONE_HOUR_BEFORE }
        )
        assertTrue(
            "Lecture reminders resume on 6 Jan 2027 after exam period ends",
            schedule.any { it.type == NotificationType.LECTURE_REMINDER && it.fireAtIso.startsWith("2027-01-06") }
        )

        // Faculty isolation: teacher in Sciences stays NORMAL when only Computing date sheet is published
        val sciencesState = ExamScheduleEngine.evaluateForTeacher(
            dateSheet = dateSheet,
            teacherName = "Dr. Chemistry Teacher",
            teacherFaculties = setOf("Sciences"),
            nowMillis = now
        )
        assertEquals(ExamPhase.NORMAL, sciencesState.phase)
        assertNull(sciencesState.firstExamDate)
    }

    @Test
    fun teacherAfterExamPeriod_returnsToNormalClassesAndShowsClassesResumeMondayOnWeekend() {
        // 1) After 5 Jan (from exam_seed.json) -> on Wed 6 Jan teacher is in NORMAL phase with no exam screen
        val jan6Now = ExamScheduleEngine.toKarachiMillis("2027-01-06", "08:00")
        val afterSeedState = ExamScheduleEngine.evaluateForTeacher(
            dateSheet = dateSheet,
            teacherName = "Dr. Asma Rana",
            teacherFaculties = setOf("Computing"),
            nowMillis = jan6Now
        )
        assertEquals(ExamPhase.NORMAL, afterSeedState.phase)
        assertNull(afterSeedState.classesResumeLabel)

        // 2) Friday last paper (8 Jan 2027) -> Sat 9 Jan & Sun 10 Jan show "Classes resume Monday, 11 Jan"
        val fridaySheet = ExamDateSheet(
            title = "Fall 2026 Finals",
            version = 1,
            classes = listOf(
                ExamClassSchedule(
                    faculty = "Computing",
                    program = "BSAI",
                    semester = "1st",
                    section = "R",
                    room = "R110",
                    papers = listOf(
                        ExamPaper("2027-01-04", "09:00", "11:00", "COMP-5101", "Programming Fundamentals", "Dr. Asma Rana"),
                        ExamPaper("2027-01-08", "09:00", "11:00", "MATH-5121", "Mathematics-I", "Mr. Aamir Hussain")
                    )
                )
            )
        )

        for (weekendDate in listOf("2027-01-09", "2027-01-10")) {
            val weekendNow = ExamScheduleEngine.toKarachiMillis(weekendDate, "10:00")
            val weekendState = ExamScheduleEngine.evaluateForTeacher(
                dateSheet = fridaySheet,
                teacherName = "Dr. Asma Rana",
                teacherFaculties = setOf("Computing"),
                nowMillis = weekendNow
            )
            assertEquals(ExamPhase.NORMAL, weekendState.phase)
            assertEquals("Classes resume Monday, 11 Jan", weekendState.classesResumeLabel)
            assertEquals("Monday", ScheduleClock.getKarachiDefaultTeachingDay(weekendNow))
        }

        // On Monday 11 Jan -> NORMAL phase, banner cleared
        val monNow = ExamScheduleEngine.toKarachiMillis("2027-01-11", "08:00")
        val monState = ExamScheduleEngine.evaluateForTeacher(
            dateSheet = fridaySheet,
            teacherName = "Dr. Asma Rana",
            teacherFaculties = setOf("Computing"),
            nowMillis = monNow
        )
        assertEquals(ExamPhase.NORMAL, monState.phase)
        assertNull(monState.classesResumeLabel)
    }

    @Test
    fun displayedDateControlsExamMode_fridaySaturdayBeforeMondayExams_studentAndTeacher() {
        // Friday 2026-12-25: 3 days before Monday 2026-12-28 exams
        val friMorning = ExamScheduleEngine.toKarachiMillis("2026-12-25", "09:00")
        val friEvening = ExamScheduleEngine.toKarachiMillis("2026-12-25", "16:00")
        val satMorning = ExamScheduleEngine.toKarachiMillis("2026-12-26", "10:00")
        val bsaiStudent = student("BSAI", 1, "regular")

        val friStudentExam = ExamScheduleEngine.evaluate(dateSheet, bsaiStudent, friMorning)
        assertEquals(ExamPhase.COUNTDOWN, friStudentExam.phase)
        assertEquals("2026-12-28", friStudentExam.firstExamDate)

        // 1) Friday displayed date -> ClassMode, but next schedule day is Monday exam (NOT regular Monday class)
        val friMode = ExamScheduleEngine.resolveDisplayDateMode(
            displayDateKey = "2026-12-25",
            firstExamDate = friStudentExam.firstExamDate,
            lastExamDate = friStudentExam.lastExamDate,
            allPapers = friStudentExam.allClassPapers,
            nowMillis = friMorning
        )
        assertTrue(friMode is DisplayDateScheduleMode.ClassMode)
        val friClassMode = friMode as DisplayDateScheduleMode.ClassMode
        assertTrue(friClassMode.examStartsNext)
        assertNotNull(friClassMode.nextUpcomingExamPaper)
        assertEquals("2026-12-28", friClassMode.nextUpcomingExamPaper!!.paper.date)
        assertEquals("Programming Fundamentals", friClassMode.nextUpcomingExamPaper!!.paper.title)

        // 2) After Friday's last class -> Hero AllDone previews Monday's exam paper, NEVER regular Monday lecture
        val sampleLecture = Lecture(
            start = "09:00",
            end = "11:00",
            subject = "Regular Class Lecture",
            code = "COMP-5101",
            type = "Theory",
            teacher = "Mr. Teacher",
            room = "R201",
            raw = "RC"
        )
        val studentAllDone = ScheduleClock.computeStudentHeroState(
            selectedDay = "Friday",
            lecturesToday = listOf(sampleLecture),
            timetableByDay = mapOf("Monday" to listOf(sampleLecture), "Friday" to listOf(sampleLecture)),
            nowMillis = friEvening,
            firstExamDate = friStudentExam.firstExamDate,
            lastExamDate = friStudentExam.lastExamDate,
            allExamPapers = friStudentExam.allClassPapers
        )
        assertTrue(studentAllDone is com.example.util.StudentHeroState.AllDone)
        val allDone = studentAllDone as com.example.util.StudentHeroState.AllDone
        assertNull("Regular Monday lecture must not be previewed when exams start Monday", allDone.firstNextLecture)
        assertEquals("2026-12-28", allDone.nextExamPaper?.paper?.date)

        // 3) Saturday 2026-12-26 (2 days before Monday exams):
        //    - Banner says exams start in 2 days
        //    - Saturday resolves to ClassMode(isWeekend = true, examStartsNext = true, nextUpcomingExamPaper = Mon 28 Dec)
        //    - Displayed date Monday 2026-12-28 resolves to ExamMode (NEVER regular lectures)
        val satStudentExam = ExamScheduleEngine.evaluate(dateSheet, bsaiStudent, satMorning)
        assertEquals(ExamPhase.COUNTDOWN, satStudentExam.phase)
        assertEquals("Exams start in 2 days", satStudentExam.countdownLabel)

        val satMode = ExamScheduleEngine.resolveDisplayDateMode(
            displayDateKey = "2026-12-26",
            firstExamDate = satStudentExam.firstExamDate,
            lastExamDate = satStudentExam.lastExamDate,
            allPapers = satStudentExam.allClassPapers,
            nowMillis = satMorning
        ) as DisplayDateScheduleMode.ClassMode
        assertTrue(satMode.isWeekend)
        assertTrue(satMode.examStartsNext)
        assertEquals("2026-12-28", satMode.nextUpcomingExamPaper?.paper?.date)

        val monFromSatMode = ExamScheduleEngine.resolveDisplayDateMode(
            displayDateKey = "2026-12-28",
            firstExamDate = satStudentExam.firstExamDate,
            lastExamDate = satStudentExam.lastExamDate,
            allPapers = satStudentExam.allClassPapers,
            nowMillis = satMorning
        )
        assertTrue("Monday 28 Dec must resolve to ExamMode even when today is Saturday 26 Dec", monFromSatMode is DisplayDateScheduleMode.ExamMode)
        val monExamMode = monFromSatMode as DisplayDateScheduleMode.ExamMode
        assertEquals(1, monExamMode.papersOnDate.size)
        assertEquals("Programming Fundamentals", monExamMode.papersOnDate[0].paper.title)

        // 4) Same shared logic for Teacher on Saturday before Monday exams
        val satTeacherExam = ExamScheduleEngine.evaluateForTeacher(
            dateSheet = dateSheet,
            teacherName = "Dr. Asma Rana",
            teacherFaculties = setOf("Computing"),
            nowMillis = satMorning
        )
        assertEquals(ExamPhase.COUNTDOWN, satTeacherExam.phase)
        val teacherNext = ExamScheduleEngine.resolveNextScheduleDay(
            fromDateKey = "2026-12-26",
            firstExamDate = satTeacherExam.firstExamDate,
            lastExamDate = satTeacherExam.lastExamDate,
            allPapers = satTeacherExam.allTeacherPapers
        )
        assertTrue("Teacher next schedule day from Saturday before exams must be NextExam", teacherNext is NextSchedulePreview.NextExam)

        val teacherMonMode = ExamScheduleEngine.resolveDisplayDateMode(
            displayDateKey = "2026-12-28",
            firstExamDate = satTeacherExam.firstExamDate,
            lastExamDate = satTeacherExam.lastExamDate,
            allPapers = satTeacherExam.allTeacherPapers,
            nowMillis = satMorning
        )
        assertTrue("Teacher Monday 28 Dec must resolve to ExamMode", teacherMonMode is DisplayDateScheduleMode.ExamMode)
        val teacherMonExam = teacherMonMode as DisplayDateScheduleMode.ExamMode
        assertTrue("Dr. Asma Rana has no paper on 28 Dec, so papersOnDate is empty", teacherMonExam.papersOnDate.isEmpty())
        assertNotNull("Next paper with date must still be provided on gap day", teacherMonExam.nextPaper)

        // 5) NotificationScheduler starting Friday 25 Dec 07:00:
        //    Friday 25 Dec lecture reminder IS scheduled; Monday 28 Dec..5 Jan lecture reminders are NEVER scheduled
        val timetable = TimetableData(
            meta = MetaData(version = "test"),
            timeSlots = emptyList(),
            days = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday"),
            classes = emptyList(),
            timetable = mapOf(
                "BSAI-1-R" to mapOf(
                    "Monday" to listOf(sampleLecture),
                    "Tuesday" to listOf(sampleLecture),
                    "Wednesday" to listOf(sampleLecture),
                    "Thursday" to listOf(sampleLecture),
                    "Friday" to listOf(sampleLecture)
                )
            )
        )
        val bsai1RSchedule = ExamScheduleEngine.matchClassSchedule(dateSheet, "BSAI", 1, "regular", null)!!
        val settings = NotificationSettings(enabled = true, leadMinutes = 10, morningSummaryEnabled = true)
        val fridaySchedule = NotificationScheduler.buildSchedule(
            data = timetable,
            classId = "BSAI-1-R",
            settings = settings,
            nowCalendar = karachiCal("2026-12-25", "07:00"),
            horizonDays = 7,
            examSchedule = bsai1RSchedule,
            classesContinueDuringExams = false
        )
        assertTrue(
            "Friday 25 Dec (before exams) must still get its lecture reminder",
            fridaySchedule.any { it.type == NotificationType.LECTURE_REMINDER && it.fireAtIso.startsWith("2026-12-25") }
        )
        assertTrue(
            "Monday 28 Dec..5 Jan inside exam period must NEVER get lecture reminders",
            fridaySchedule.none {
                (it.type == NotificationType.LECTURE_REMINDER || it.type == NotificationType.MORNING_SUMMARY) &&
                    it.fireAtIso.substring(0, 10) in "2026-12-28".."2027-01-05"
            }
        )
    }

    @Test
    fun homeDateSelector_singleWeekConditionalWeekendAndFreeWeekendAutoAdvance() {
        val bsaiStudent = student("BSAI", 1, "regular")
        val satBeforeExams = ExamScheduleEngine.toKarachiMillis("2026-12-26", "10:00")
        val satExamState = ExamScheduleEngine.evaluate(dateSheet, bsaiStudent, satBeforeExams)
        val paperDates = satExamState.allClassPapers.map { it.paper.date }.toSet()

        // 1) Free Saturday before Monday exams -> auto-selects coming Monday 2026-12-28 and shows coming week (Mon..Fri)
        val stripSatBeforeExams = ExamScheduleEngine.buildHomeWeekStrip(
            todayDateKey = "2026-12-26",
            firstExamDate = satExamState.firstExamDate,
            lastExamDate = satExamState.lastExamDate,
            paperDateKeys = paperDates,
            hasLectureOnDay = { day -> day in ScheduleClock.TEACHING_DAYS }
        )
        assertEquals("2026-12-28", stripSatBeforeExams.defaultSelectedDateKey)
        assertEquals(
            listOf("2026-12-28", "2026-12-29", "2026-12-30", "2026-12-31", "2027-01-01"),
            stripSatBeforeExams.items.map { it.dateKey }
        )
        // Selected Monday 2026-12-28 resolves to ExamMode (Monday's exam papers, never regular lectures)
        val monMode = ExamScheduleEngine.resolveDisplayDateMode(
            displayDateKey = stripSatBeforeExams.defaultSelectedDateKey,
            firstExamDate = satExamState.firstExamDate,
            lastExamDate = satExamState.lastExamDate,
            allPapers = satExamState.allClassPapers,
            nowMillis = satBeforeExams
        )
        assertTrue(monMode is DisplayDateScheduleMode.ExamMode)
        assertEquals("Programming Fundamentals", (monMode as DisplayDateScheduleMode.ExamMode).papersOnDate.first().paper.title)

        // 2) Free Saturday in normal week (no Saturday lecture) -> auto-selects coming Monday and hides Sat/Sun
        val normalSatFree = ExamScheduleEngine.buildHomeWeekStrip(
            todayDateKey = "2026-05-09",
            firstExamDate = null,
            lastExamDate = null,
            paperDateKeys = emptySet(),
            hasLectureOnDay = { day -> day in ScheduleClock.TEACHING_DAYS }
        )
        assertEquals("2026-05-11", normalSatFree.defaultSelectedDateKey)
        assertEquals(
            listOf("2026-05-11", "2026-05-12", "2026-05-13", "2026-05-14", "2026-05-15"),
            normalSatFree.items.map { it.dateKey }
        )

        // 3) Saturday in normal week WHEN class/teacher HAS a Saturday lecture -> keeps today (Saturday) selected and shows Mon..Sat
        val normalSatBusy = ExamScheduleEngine.buildHomeWeekStrip(
            todayDateKey = "2026-05-09",
            firstExamDate = null,
            lastExamDate = null,
            paperDateKeys = emptySet(),
            hasLectureOnDay = { day -> day in ScheduleClock.TEACHING_DAYS || day == "Saturday" }
        )
        assertEquals("2026-05-09", normalSatBusy.defaultSelectedDateKey)
        assertEquals(
            listOf("2026-05-04", "2026-05-05", "2026-05-06", "2026-05-07", "2026-05-08", "2026-05-09"),
            normalSatBusy.items.map { it.dateKey }
        )
        assertTrue(normalSatBusy.items.last().isToday)

        // 4) Saturday during exams WHEN student/teacher HAS a paper on Saturday 2027-01-02 -> stays on Sat 2 Jan and shows Mon..Sat
        val examSatBusy = ExamScheduleEngine.buildHomeWeekStrip(
            todayDateKey = "2027-01-02",
            firstExamDate = "2026-12-28",
            lastExamDate = "2027-01-05",
            paperDateKeys = setOf("2026-12-28", "2027-01-02", "2027-01-05"),
            hasLectureOnDay = { false }
        )
        assertEquals("2027-01-02", examSatBusy.defaultSelectedDateKey)
        assertEquals(
            listOf("2026-12-28", "2026-12-29", "2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02"),
            examSatBusy.items.map { it.dateKey }
        )

        // 5) Teacher free Saturday during exams (no paper on Sat 2 Jan) -> auto-selects coming Monday 4 Jan and shows Week 2
        val teacherSatNow = ExamScheduleEngine.toKarachiMillis("2027-01-02", "10:00")
        val teacherSatState = ExamScheduleEngine.evaluateForTeacher(
            dateSheet = dateSheet,
            teacherName = "Dr. Asma Rana",
            teacherFaculties = setOf("Computing"),
            nowMillis = teacherSatNow
        )
        val teacherStrip = ExamScheduleEngine.buildHomeWeekStrip(
            todayDateKey = "2027-01-02",
            firstExamDate = teacherSatState.firstExamDate,
            lastExamDate = teacherSatState.lastExamDate,
            paperDateKeys = teacherSatState.allTeacherPapers.map { it.paper.date }.toSet(),
            hasLectureOnDay = { day -> day in ScheduleClock.TEACHING_DAYS }
        )
        assertEquals("2027-01-04", teacherStrip.defaultSelectedDateKey)
        assertEquals(
            listOf("2027-01-04", "2027-01-05", "2027-01-06", "2027-01-07", "2027-01-08"),
            teacherStrip.items.map { it.dateKey }
        )
        // Weekday with no paper inside exam period (e.g. Mon 28 Dec for Dr. Asma Rana) stays visible in Mon..Fri
        val teacherWeek1Strip = ExamScheduleEngine.buildHomeWeekStrip(
            todayDateKey = "2026-12-28",
            firstExamDate = teacherSatState.firstExamDate,
            lastExamDate = teacherSatState.lastExamDate,
            paperDateKeys = teacherSatState.allTeacherPapers.map { it.paper.date }.toSet(),
            hasLectureOnDay = { day -> day in ScheduleClock.TEACHING_DAYS }
        )
        assertTrue(teacherWeek1Strip.items.any { it.dateKey == "2026-12-28" && !it.hasExam })
        assertEquals(5, teacherWeek1Strip.items.size)
    }
}
