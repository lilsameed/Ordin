package com.example

import com.example.parser.TimetableParser
import com.example.ui.screens.computeGridTimeRange
import com.example.ui.screens.computeMonthAgenda
import com.example.ui.screens.computeMonthCalendarData
import com.example.ui.screens.computeMonthDateInfo
import com.example.ui.screens.computeWeekDateInfo
import com.example.ui.screens.courseTintIndex
import com.example.ui.screens.filterWeekSchedule
import com.example.ui.screens.formatRoomChipLabel
import com.example.ui.screens.formatRoomDetailLabel
import com.example.ui.screens.hasAnyScheduledLectures
import com.example.ui.screens.resolveClassWeekTimetable
import com.example.ui.screens.searchPeriodLectures
import com.example.ui.screens.toWeekItem
import com.example.util.ScheduleClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar

class WeekScreenDataTest {

    private fun loadBundledTimetable() = TimetableParser.parseCsv(
        File("src/test/resources/TT_DCSIT_FALL_2026_V_1_6.csv").readText()
    )

    @Test
    fun bsit7thFirstTime_weekScreenMatchesParsedLectureCountsPerDay() {
        val data = loadBundledTimetable()
        val classId = "BSIT-7-R"

        val parsedByDay = data.timetable[classId]
        assertNotNull("BSIT-7-R must exist in parsed timetable", parsedByDay)

        val resolvedByDay = resolveClassWeekTimetable(data, classId, data.days)

        // Exact per-day counts from TT_DCSIT_FALL_2026_V_1_6.csv for BSIT 7TH R
        val expectedCounts = mapOf(
            "Monday" to 1,
            "Tuesday" to 3,
            "Wednesday" to 4,
            "Thursday" to 2,
            "Friday" to 0
        )

        for ((day, expectedCount) in expectedCounts) {
            val parsedCount = parsedByDay?.get(day)?.size ?: 0
            val weekScreenCount = resolvedByDay[day]?.size ?: 0
            assertEquals("Parsed count mismatch on $day for BSIT 7th First Time", expectedCount, parsedCount)
            assertEquals("Week screen count mismatch on $day for BSIT 7th First Time", parsedCount, weekScreenCount)
        }

        // Verify Monday includes IT Infrastructure (ITCC-407, Ms. Seemal Niazi, R221) from 10:00 to 12:00
        val mondayLectures = resolvedByDay["Monday"].orEmpty()
        assertEquals(1, mondayLectures.size)
        val itInfra = mondayLectures.first()
        assertEquals("IT Infrastructure", itInfra.subject)
        assertEquals("ITCC-407", itInfra.code)
        assertEquals("Ms. Seemal Niazi", itInfra.teacher)
        assertEquals("R221", itInfra.room)
        assertEquals("10:00", itInfra.start)
        assertEquals("12:00", itInfra.end)
    }

    @Test
    fun weekScreenResolver_dropsZeroLecturesAcrossAllClasses() {
        val data = loadBundledTimetable()
        assertEquals(34, data.classes.size)

        for (cls in data.classes) {
            val resolved = resolveClassWeekTimetable(data, cls.id, data.days)
            val parsedMap = data.timetable[cls.id].orEmpty()
            for (day in data.days) {
                assertEquals(
                    "Dropped lectures for ${cls.id} on $day",
                    parsedMap[day].orEmpty().size,
                    resolved[day].orEmpty().size
                )
            }
        }
    }

    @Test
    fun courseTintIndex_isDeterministicByCourseCode() {
        val idx1 = courseTintIndex("ITCC-407", "IT Infrastructure", 6)
        val idx2 = courseTintIndex("itcc-407", "IT Infrastructure", 6)
        assertEquals(idx1, idx2)
        assertTrue(idx1 in 0 until 6)
    }

    @Test
    fun roomFormatting_handlesComputerLabAndMissingValues() {
        assertEquals("Lab", formatRoomChipLabel("CL"))
        assertEquals("Lab", formatRoomChipLabel("cl"))
        assertEquals("Computer Lab (CL)", formatRoomDetailLabel("CL"))
        assertEquals("R221", formatRoomChipLabel("R221"))
        assertEquals("R221", formatRoomDetailLabel("R221"))
        assertEquals("-", formatRoomChipLabel(null))
        assertEquals("Not assigned", formatRoomDetailLabel(null))
    }

    @Test
    fun gridTimeRange_usesEarliestStartToLatestEndPlusOneHourPadding() {
        val data = loadBundledTimetable()
        val resolved = resolveClassWeekTimetable(data, "BSIT-7-R", data.days)
        val mapped = resolved.mapValues { (day, list) -> list.map { it.toWeekItem(day) } }

        val range = computeGridTimeRange(mapped)
        // BSIT 7TH R runs from 08:00 to 12:00 -> padded to 13:00
        assertEquals(8, range.startHour)
        assertEquals(13, range.endHour)
        assertEquals(8 * 60, range.firstLectureMin)
    }

    @Test
    fun weekDateInfo_marksPastDaysOnWeekdaysAndExpandsAllOnWeekend() {
        // Wednesday 16 Dec 2026 in Asia/Karachi
        val wedCal = Calendar.getInstance(ScheduleClock.KARACHI_TZ).apply {
            set(2026, Calendar.DECEMBER, 16, 10, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val wedInfo = computeWeekDateInfo(ScheduleClock.TEACHING_DAYS, wedCal.timeInMillis)
        assertFalse(wedInfo.isWeekend)
        assertEquals(2, wedInfo.todayIndex)
        assertEquals("This week", wedInfo.titleLabel)
        assertTrue(wedInfo.days[0].isPastDay)  // Monday
        assertTrue(wedInfo.days[1].isPastDay)  // Tuesday
        assertTrue(wedInfo.days[2].isToday)    // Wednesday
        assertFalse(wedInfo.days[3].isPastDay) // Thursday
        assertFalse(wedInfo.days[4].isPastDay) // Friday

        val nextWeek = computeWeekDateInfo(ScheduleClock.TEACHING_DAYS, wedCal.timeInMillis, weekOffset = 1)
        assertEquals("Week of 21 Dec", nextWeek.titleLabel)
        assertEquals(-1, nextWeek.todayIndex)
        assertTrue(nextWeek.days.none { it.isPastDay })

        // Saturday 19 Dec 2026 in Asia/Karachi
        val satCal = Calendar.getInstance(ScheduleClock.KARACHI_TZ).apply {
            set(2026, Calendar.DECEMBER, 19, 10, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val satInfo = computeWeekDateInfo(ScheduleClock.TEACHING_DAYS, satCal.timeInMillis)
        assertTrue(satInfo.isWeekend)
        assertEquals(-1, satInfo.todayIndex)
        assertTrue(satInfo.days.none { it.isPastDay })
    }

    @Test
    fun monthDateInfo_listsAllTeachingDaysInMonthAndMarksExactTodayOnly() {
        // Wednesday 16 Dec 2026 in Asia/Karachi
        val wedCal = Calendar.getInstance(ScheduleClock.KARACHI_TZ).apply {
            set(2026, Calendar.DECEMBER, 16, 10, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val decInfo = computeMonthDateInfo(
            days = ScheduleClock.TEACHING_DAYS,
            monthOffset = 0,
            nowMillis = wedCal.timeInMillis
        )
        assertEquals("December 2026", decInfo.monthTitle)
        assertTrue(decInfo.isCurrentMonth)
        // December 2026 has 23 weekdays (Tue Dec 1 through Thu Dec 31)
        assertEquals(23, decInfo.weekDateInfo.days.size)
        assertEquals(1, decInfo.weekDateInfo.days.count { it.isToday })
        val todayHeader = decInfo.weekDateInfo.days[decInfo.weekDateInfo.todayIndex]
        assertEquals("Wednesday", todayHeader.dayName)
        assertEquals("16", todayHeader.dateNumber)
        assertEquals(decInfo.weekDateInfo.todayIndex, decInfo.weekDateInfo.focusDayIndex)

        val janInfo = computeMonthDateInfo(
            days = ScheduleClock.TEACHING_DAYS,
            monthOffset = 1,
            nowMillis = wedCal.timeInMillis
        )
        assertEquals("January 2027", janInfo.monthTitle)
        assertFalse(janInfo.isCurrentMonth)
        assertEquals(-1, janInfo.weekDateInfo.todayIndex)
        assertEquals(0, janInfo.weekDateInfo.focusDayIndex)
    }

    @Test
    fun monthCalendarAndAgenda_buildMondayFirstGridRespectHolidaysAndHideEmptyDays() {
        val data = loadBundledTimetable()
        val resolved = resolveClassWeekTimetable(data, "BSIT-7-R", data.days)
        val mapped = resolved.mapValues { (day, list) -> list.map { it.toWeekItem(day) } }

        // Tuesday 22 Dec 2026 in Asia/Karachi
        val tueCal = Calendar.getInstance(ScheduleClock.KARACHI_TZ).apply {
            set(2026, Calendar.DECEMBER, 22, 9, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val holidays = setOf("2026-12-25")
        val calendar = computeMonthCalendarData(
            scheduleByDay = mapped,
            monthOffset = 0,
            nowMillis = tueCal.timeInMillis,
            holidays = holidays
        )

        assertEquals("December 2026", calendar.monthTitle)
        assertTrue(calendar.isCurrentMonth)
        assertEquals("2026-12-22", calendar.defaultSelectedDateKey)
        assertTrue(calendar.weeks.size in 5..6)
        assertTrue(calendar.weeks.all { it.size == 7 })
        assertEquals("Monday", calendar.weeks.first().first().dayName)

        val allCells = calendar.weeks.flatten()
        val tue22 = allCells.first { it.dateKey == "2026-12-22" }
        assertTrue(tue22.isToday)
        assertEquals(3, tue22.lectures.size)

        val fri25 = allCells.first { it.dateKey == "2026-12-25" }
        assertTrue(fri25.isHoliday)
        assertTrue(fri25.lectures.isEmpty())

        // Agenda hides weekends, Fridays (0 lectures for BSIT-7-R), and holidays
        val agenda = computeMonthAgenda(calendar)
        assertTrue(agenda.isNotEmpty())
        assertTrue(agenda.all { week -> week.days.all { it.lectures.isNotEmpty() } })
        assertTrue(agenda.any { it.isCurrentWeek && it.headerLabel == "Week of 21 Dec" })
        assertTrue(agenda.first().isPastWeek)

        // Period search in week vs month
        val weekInfo = computeWeekDateInfo(ScheduleClock.TEACHING_DAYS, tueCal.timeInMillis)
        val weekSearch = searchPeriodLectures(
            query = "R221",
            isMonthPeriod = false,
            weekDateInfo = weekInfo,
            monthCalendarData = calendar,
            scheduleByDay = mapped
        )
        val monthSearch = searchPeriodLectures(
            query = "R221",
            isMonthPeriod = true,
            weekDateInfo = weekInfo,
            monthCalendarData = calendar,
            scheduleByDay = mapped
        )
        assertTrue(weekSearch.isNotEmpty())
        assertTrue(monthSearch.size >= weekSearch.size)
        assertTrue(monthSearch.none { it.dateKey == "2026-12-25" })
    }

    @Test
    fun filterWeekSchedule_matchesSubjectTeacherRoomAndDay() {
        val data = loadBundledTimetable()
        val resolved = resolveClassWeekTimetable(data, "BSIT-7-R", data.days)
        val mapped = resolved.mapValues { (day, list) -> list.map { it.toWeekItem(day) } }

        val bySubjectAndRoom = filterWeekSchedule(mapped, "infrastructure r221")
        assertEquals(1, bySubjectAndRoom["Monday"]?.size)
        assertEquals(0, bySubjectAndRoom["Tuesday"]?.size)

        val noMatch = filterWeekSchedule(mapped, "nonexistent_course_xyz")
        assertFalse(hasAnyScheduledLectures(noMatch))
    }

    @Test
    fun karachiDateKey_changesOnNextCalendarDay() {
        val day1 = Calendar.getInstance(ScheduleClock.KARACHI_TZ).apply {
            set(2026, Calendar.DECEMBER, 16, 18, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val day1Later = Calendar.getInstance(ScheduleClock.KARACHI_TZ).apply {
            set(2026, Calendar.DECEMBER, 16, 23, 55, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val day2 = Calendar.getInstance(ScheduleClock.KARACHI_TZ).apply {
            set(2026, Calendar.DECEMBER, 17, 8, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        assertEquals("2026-12-16", ScheduleClock.getKarachiDateKey(day1))
        assertEquals(ScheduleClock.getKarachiDateKey(day1), ScheduleClock.getKarachiDateKey(day1Later))
        assertNotEquals(ScheduleClock.getKarachiDateKey(day1), ScheduleClock.getKarachiDateKey(day2))
        assertEquals("2026-12-17", ScheduleClock.getKarachiDateKey(day2))
    }
}
