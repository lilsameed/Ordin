package com.example.util

import com.example.data.DepartmentsData
import com.example.model.Lecture
import com.example.model.TeacherInfo
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ScheduleClockTest {

    private fun karachiMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Karachi")).apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    private val sampleMondayLectures = listOf(
        Lecture(
            start = "08:00",
            end = "10:00",
            subject = "Programming Fundamentals",
            code = "COMP-5101",
            type = "Theory",
            teacher = "Mr. Jahanzaib Ali Khan",
            room = "R110",
            raw = ""
        ),
        Lecture(
            start = "11:00",
            end = "12:00",
            subject = "Operating Systems",
            code = "CMPC-301",
            type = "Lab",
            teacher = "Mr. Najaf Ali Khan",
            room = "R18",
            raw = ""
        )
    )

    private val sampleTuesdayLectures = listOf(
        Lecture(
            start = "09:00",
            end = "10:00",
            subject = "Database Systems",
            code = "CMPC-305",
            type = "Theory",
            teacher = "Dr. Abdul Rauf Khan",
            room = "R210",
            raw = ""
        )
    )

    private val sampleTimetable = mapOf(
        "Monday" to sampleMondayLectures,
        "Tuesday" to sampleTuesdayLectures
    )

    @Test
    fun testBeforeLectureShowsNextUpNotHappeningNow() {
        // Monday 2026-03-02 at 10:25 Asia/Karachi (35 min before 11:00 Operating Systems)
        val now = karachiMillis(2026, 3, 2, 10, 25)
        val state = ScheduleClock.computeStudentHeroState(
            selectedDay = "Monday",
            lecturesToday = sampleMondayLectures,
            timetableByDay = sampleTimetable,
            nowMillis = now
        )

        assertTrue("Expected NextUp at 10:25 before 11:00 lecture, got $state", state is StudentHeroState.NextUp)
        val nextUp = state as StudentHeroState.NextUp
        assertEquals("Operating Systems", nextUp.lecture.subject)
        assertEquals(35, nextUp.minutesUntilStart)
        assertFalse(ScheduleClock.isLectureRunningNow("11:00", "12:00", "Monday", now))
    }

    @Test
    fun testDuringLectureShowsRunningAndExactProgress() {
        // Monday 2026-03-02 at 11:15 Asia/Karachi (25% through 11:00 to 12:00)
        val now = karachiMillis(2026, 3, 2, 11, 15)
        val state = ScheduleClock.computeStudentHeroState(
            selectedDay = "Monday",
            lecturesToday = sampleMondayLectures,
            timetableByDay = sampleTimetable,
            nowMillis = now
        )

        assertTrue("Expected Running at 11:15, got $state", state is StudentHeroState.Running)
        val running = state as StudentHeroState.Running
        assertEquals("Operating Systems", running.lecture.subject)
        assertEquals(0.25f, running.progress, 0.001f)
        assertEquals(45, running.minutesRemaining)
        assertTrue(ScheduleClock.isLectureRunningNow("11:00", "12:00", "Monday", now))

        // Exact start boundary (11:00) is running
        val atStart = karachiMillis(2026, 3, 2, 11, 0)
        assertTrue(ScheduleClock.isLectureRunningNow("11:00", "12:00", "Monday", atStart))

        // Exact end boundary (12:00) is NOT running
        val atEnd = karachiMillis(2026, 3, 2, 12, 0)
        assertFalse(ScheduleClock.isLectureRunningNow("11:00", "12:00", "Monday", atEnd))
    }

    @Test
    fun testAfterAllLecturesShowsAllDoneAndNextDayFirstLecture() {
        // Monday 2026-03-02 at 14:30 Asia/Karachi (all Monday lectures finished)
        val now = karachiMillis(2026, 3, 2, 14, 30)
        val state = ScheduleClock.computeStudentHeroState(
            selectedDay = "Monday",
            lecturesToday = sampleMondayLectures,
            timetableByDay = sampleTimetable,
            nowMillis = now
        )

        assertTrue("Expected AllDone at 14:30, got $state", state is StudentHeroState.AllDone)
        val allDone = state as StudentHeroState.AllDone
        assertEquals("Tuesday", allDone.nextDayName)
        assertEquals("Database Systems", allDone.firstNextLecture?.subject)
    }

    @Test
    fun testHeroCardHiddenWhenViewingOtherDay() {
        // Monday 2026-03-02 at 08:30 Asia/Karachi, user views Tuesday
        val now = karachiMillis(2026, 3, 2, 8, 30)
        val state = ScheduleClock.computeStudentHeroState(
            selectedDay = "Tuesday",
            lecturesToday = sampleTuesdayLectures,
            timetableByDay = sampleTimetable,
            nowMillis = now
        )
        assertEquals(StudentHeroState.Hidden, state)
        assertFalse(ScheduleClock.isLectureRunningNow("08:00", "10:00", "Tuesday", now))
    }

    @Test
    fun testDayChangesAtMidnightAsiaKarachiRegardlessOfDeviceTimezone() {
        val originalTz = TimeZone.getDefault()
        try {
            // Simulate a phone in Los Angeles (UTC-8) to ensure Asia/Karachi (UTC+5) is always respected
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))

            val beforeMidnightPkt = karachiMillis(2026, 3, 2, 23, 59) // Monday 23:59 PKT
            val atMidnightPkt = karachiMillis(2026, 3, 3, 0, 0)       // Tuesday 00:00 PKT

            assertEquals("Monday", ScheduleClock.getKarachiActualDayName(beforeMidnightPkt))
            assertEquals("Tuesday", ScheduleClock.getKarachiActualDayName(atMidnightPkt))
            assertTrue(ScheduleClock.isSelectedDayToday("Monday", beforeMidnightPkt))
            assertFalse(ScheduleClock.isSelectedDayToday("Tuesday", beforeMidnightPkt))
            assertTrue(ScheduleClock.isSelectedDayToday("Tuesday", atMidnightPkt))
            assertFalse(ScheduleClock.isSelectedDayToday("Monday", atMidnightPkt))

            assertEquals("Good evening", ScheduleClock.getKarachiGreeting(beforeMidnightPkt))
            assertEquals("Good morning", ScheduleClock.getKarachiGreeting(atMidnightPkt))
        } finally {
            TimeZone.setDefault(originalTz)
        }
    }

    @Test
    fun testTeacherSortingIgnoresTitles() {
        val teachers = listOf(
            TeacherInfo("mr_bilal", "Mr. Bilal Ahmed", "Faculty of Computing", 10),
            TeacherInfo("dr_abdul", "Dr. Abdul Rauf Khan", "Faculty of Computing", 12),
            TeacherInfo("ms_amna", "Ms. Amna Bibi", "Faculty of Computing", 8),
            TeacherInfo("prof_dr_adeel", "Prof. Dr. Adeel Raza", "Faculty of Computing", 6)
        )

        val sorted = ScheduleClock.sortTeachersByName(teachers)
        assertEquals(
            listOf(
                "Dr. Abdul Rauf Khan",
                "Prof. Dr. Adeel Raza",
                "Ms. Amna Bibi",
                "Mr. Bilal Ahmed"
            ),
            sorted.map { it.name }
        )
        assertEquals('A', ScheduleClock.teacherSortInitial("Dr. Abdul Rauf Khan"))
        assertEquals('A', ScheduleClock.teacherSortInitial("Prof. Dr. Adeel Raza"))
        assertEquals('A', ScheduleClock.teacherSortInitial("Ms. Amna Bibi"))
        assertEquals('B', ScheduleClock.teacherSortInitial("Mr. Bilal Ahmed"))
    }

    @Test
    fun testFacultyOfComputingHasOnlyRealDegreePrograms() {
        val codes = DepartmentsData.FACULTY_COMPUTING.programs.map { it.code }
        assertEquals(listOf("BSAI", "BSCS", "BSIT", "BSSE"), codes)
        assertFalse(codes.any { it.contains("5TH", ignoreCase = true) })
        assertFalse(DepartmentsData.FACULTY_COMPUTING.programs.any { it.name.contains("5th", ignoreCase = true) })
    }
}
