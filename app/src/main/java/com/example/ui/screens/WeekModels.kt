package com.example.ui.screens

import com.example.model.Lecture
import com.example.model.TeacherLecture
import com.example.model.TimetableData
import com.example.util.FormatUtils
import com.example.util.ScheduleClock
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Holiday dates in Asia/Karachi ("YYYY-MM-DD", e.g. "2026-12-25").
 * Empty by default. Dates in this set show no dots, a small "Holiday" tag
 * in the day panel, and no lectures.
 */
val HOLIDAYS: Set<String> = emptySet()

/**
 * Unified lecture presentation model shared by the Week List view,
 * Week Grid view, Month Calendar, Month Agenda, and Lecture details bottom sheet
 * for both students and teachers.
 */
data class WeekLectureItem(
    val dayName: String,
    val start: String,
    val end: String,
    val subject: String,
    val code: String?,
    val type: String?,
    val secondaryLabel: String?,
    val secondaryCaption: String,
    val room: String?
)

data class WeekDayHeaderInfo(
    val dayName: String,
    val shortDayName: String,
    val dateNumber: String,
    val shortDateLabel: String,
    val isToday: Boolean,
    val isPastDay: Boolean,
    val dateKey: String = "",
    val monthShortName: String = "",
    val fullDateLabel: String = "",
    val isHoliday: Boolean = false,
    val holidayTitle: String? = null
)

data class WeekDateInfo(
    val rangeCaption: String,
    val days: List<WeekDayHeaderInfo>,
    val isWeekend: Boolean,
    val todayIndex: Int,
    val focusDayIndex: Int,
    val titleLabel: String = "This week"
)

data class MonthGridDateInfo(
    val monthTitle: String,
    val isCurrentMonth: Boolean,
    val weekDateInfo: WeekDateInfo
)

data class MonthCalendarCell(
    val dateKey: String,
    val dayName: String,
    val shortDayName: String,
    val dateNumber: Int,
    val shortDateWithMonth: String,
    val fullDateLabel: String,
    val inCurrentMonth: Boolean,
    val isWeekend: Boolean,
    val isToday: Boolean,
    val isPastDay: Boolean,
    val isHoliday: Boolean,
    val lectures: List<WeekLectureItem>,
    val holidayTitle: String? = null
)

data class MonthCalendarData(
    val monthTitle: String,
    val isCurrentMonth: Boolean,
    val weeks: List<List<MonthCalendarCell>>,
    val defaultSelectedDateKey: String,
    val hasSaturdayLectures: Boolean,
    val hasSundayLectures: Boolean
)

data class MonthAgendaDay(
    val dateKey: String,
    val dayName: String,
    val shortDayName: String,
    val dateNumber: String,
    val shortDateLabel: String,
    val shortDateWithMonth: String,
    val fullDateLabel: String,
    val isToday: Boolean,
    val isPastDay: Boolean,
    val lectures: List<WeekLectureItem>
)

data class MonthAgendaWeek(
    val weekKey: String,
    val headerLabel: String,
    val isCurrentWeek: Boolean,
    val isPastWeek: Boolean,
    val days: List<MonthAgendaDay>
)

data class PeriodSearchResult(
    val dateKey: String,
    val dateBadgeLabel: String,
    val fullDateLabel: String,
    val isToday: Boolean,
    val lecture: WeekLectureItem
)

data class GridTimeRange(
    val startHour: Int,
    val endHour: Int,
    val firstLectureMin: Int
)

fun Lecture.toWeekItem(dayName: String): WeekLectureItem = WeekLectureItem(
    dayName = dayName,
    start = start,
    end = end,
    subject = subject,
    code = code,
    type = type,
    secondaryLabel = teacher,
    secondaryCaption = "Teacher",
    room = room
)

fun TeacherLecture.toWeekItem(dayName: String): WeekLectureItem = WeekLectureItem(
    dayName = dayName,
    start = start,
    end = end,
    subject = subject,
    code = code,
    type = type,
    secondaryLabel = classLabels
        .map { FormatUtils.formatReadableClassLabel(it) }
        .joinToString(", ")
        .takeIf { it.isNotBlank() },
    secondaryCaption = if (classLabels.size > 1) "Classes" else "Class",
    room = room
)

/**
 * Resolves all lectures for a class across the teaching days without dropping any entry.
 * Uses exact key matching first with case-insensitive fallback for both class IDs and day names.
 */
fun resolveClassWeekTimetable(
    data: TimetableData?,
    classId: String?,
    days: List<String> = data?.days?.ifEmpty { ScheduleClock.TEACHING_DAYS } ?: ScheduleClock.TEACHING_DAYS
): Map<String, List<Lecture>> {
    if (data == null || classId.isNullOrBlank()) return emptyMap()

    val rawDayMap = data.timetable[classId]
        ?: data.timetable.entries.firstOrNull { it.key.equals(classId, ignoreCase = true) }?.value
        ?: return emptyMap()

    val result = LinkedHashMap<String, List<Lecture>>()
    for (day in days) {
        val rawLectures = rawDayMap[day]
            ?: rawDayMap.entries.firstOrNull { it.key.equals(day, ignoreCase = true) }?.value
            ?: emptyList()
        result[day] = rawLectures.sortedBy { ScheduleClock.parseMinutes(it.start) }
    }
    return result
}

fun hasAnyScheduledLectures(scheduleByDay: Map<String, List<WeekLectureItem>>): Boolean {
    return scheduleByDay.values.any { it.isNotEmpty() }
}

/**
 * Filters a schedule map by whitespace-separated search tokens across subject, course code,
 * type, teacher/class label, room, day name, and start/end time.
 */
fun filterWeekSchedule(
    scheduleByDay: Map<String, List<WeekLectureItem>>,
    query: String
): Map<String, List<WeekLectureItem>> {
    val trimmed = query.trim().lowercase(Locale.US)
    if (trimmed.isEmpty()) return scheduleByDay
    val tokens = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
    if (tokens.isEmpty()) return scheduleByDay

    val result = LinkedHashMap<String, List<WeekLectureItem>>(scheduleByDay.size)
    for ((day, lectures) in scheduleByDay) {
        result[day] = lectures.filter { lecture ->
            matchesLectureQuery(lecture, tokens, day)
        }
    }
    return result
}

private fun matchesLectureQuery(
    lecture: WeekLectureItem,
    tokens: List<String>,
    dayName: String
): Boolean {
    val haystack = buildString {
        append(dayName).append(' ')
        append(dayName.take(3)).append(' ')
        append(lecture.subject).append(' ')
        if (!lecture.code.isNullOrBlank()) append(lecture.code).append(' ')
        if (!lecture.type.isNullOrBlank()) append(lecture.type).append(' ')
        if (!lecture.secondaryLabel.isNullOrBlank()) append(lecture.secondaryLabel).append(' ')
        if (!lecture.room.isNullOrBlank()) {
            append(lecture.room).append(' ')
            append(formatRoomChipLabel(lecture.room)).append(' ')
            append(formatRoomDetailLabel(lecture.room)).append(' ')
        }
        append(lecture.start).append(' ')
        append(lecture.end)
    }.lowercase(Locale.US)
    return tokens.all { token -> haystack.contains(token) }
}

/**
 * Searches lectures within the currently shown period (weekly or monthly) by subject,
 * course code, teacher/class label, and room. Excludes holidays.
 */
fun searchPeriodLectures(
    query: String,
    isMonthPeriod: Boolean,
    weekDateInfo: WeekDateInfo,
    monthCalendarData: MonthCalendarData,
    scheduleByDay: Map<String, List<WeekLectureItem>>
): List<PeriodSearchResult> {
    val trimmed = query.trim().lowercase(Locale.US)
    if (trimmed.isEmpty()) return emptyList()
    val tokens = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
    if (tokens.isEmpty()) return emptyList()

    val results = mutableListOf<PeriodSearchResult>()
    if (isMonthPeriod) {
        for (week in monthCalendarData.weeks) {
            for (cell in week) {
                if (!cell.inCurrentMonth || cell.isHoliday) continue
                for (lec in cell.lectures) {
                    if (matchesLectureQuery(lec, tokens, cell.dayName)) {
                        results.add(
                            PeriodSearchResult(
                                dateKey = cell.dateKey,
                                dateBadgeLabel = cell.shortDateWithMonth,
                                fullDateLabel = cell.fullDateLabel,
                                isToday = cell.isToday,
                                lecture = lec
                            )
                        )
                    }
                }
            }
        }
    } else {
        for (dayHeader in weekDateInfo.days) {
            if (dayHeader.isHoliday) continue
            val lecs = scheduleByDay[dayHeader.dayName].orEmpty()
            val badge = if (dayHeader.monthShortName.isNotBlank()) {
                "${dayHeader.shortDayName} ${dayHeader.dateNumber} ${dayHeader.monthShortName}"
            } else {
                dayHeader.shortDateLabel
            }
            for (lec in lecs) {
                if (matchesLectureQuery(lec, tokens, dayHeader.dayName)) {
                    results.add(
                        PeriodSearchResult(
                            dateKey = dayHeader.dateKey.ifBlank { dayHeader.dayName },
                            dateBadgeLabel = badge,
                            fullDateLabel = dayHeader.fullDateLabel.ifBlank { dayHeader.dayName },
                            isToday = dayHeader.isToday,
                            lecture = lec
                        )
                    )
                }
            }
        }
    }
    return results
}

/**
 * Computes Asia/Karachi calendar dates for a teaching week (weekOffset 0 = active week,
 * -1 = previous week, +1 = next week), title label, date range caption
 * (for example "Mon 21 to Fri 25 Dec"), today marker, past-day flags, and holidays.
 * On weekends (when weekOffset == 0), no day is marked past so the entire week shows expanded.
 */
fun computeWeekDateInfo(
    days: List<String>,
    nowMillis: Long = System.currentTimeMillis(),
    weekOffset: Int = 0,
    holidays: Set<String> = HOLIDAYS,
    holidayTitleForDate: ((String) -> String?)? = null
): WeekDateInfo {
    val activeDays = days.ifEmpty { ScheduleClock.TEACHING_DAYS }
    val cal = ScheduleClock.getKarachiCalendar(nowMillis)
    val todayYear = cal.get(Calendar.YEAR)
    val todayMonth = cal.get(Calendar.MONTH)
    val todayDay = cal.get(Calendar.DAY_OF_MONTH)
    val dow = cal.get(Calendar.DAY_OF_WEEK)
    val isWeekend = (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY)

    // Compute the Monday of the active teaching week (upcoming Monday on weekends), shifted by weekOffset
    val mondayCal = (cal.clone() as Calendar).apply {
        when (dow) {
            Calendar.MONDAY -> Unit
            Calendar.TUESDAY -> add(Calendar.DAY_OF_YEAR, -1)
            Calendar.WEDNESDAY -> add(Calendar.DAY_OF_YEAR, -2)
            Calendar.THURSDAY -> add(Calendar.DAY_OF_YEAR, -3)
            Calendar.FRIDAY -> add(Calendar.DAY_OF_YEAR, -4)
            Calendar.SATURDAY -> add(Calendar.DAY_OF_YEAR, 2)
            Calendar.SUNDAY -> add(Calendar.DAY_OF_YEAR, 1)
        }
        if (weekOffset != 0) {
            add(Calendar.DAY_OF_YEAR, weekOffset * 7)
        }
    }

    val actualTodayName = ScheduleClock.getKarachiActualDayName(nowMillis)
    val todayTeachingOffset = if (isWeekend) -1 else teachingDayOffset(actualTodayName)

    val monthFormat = SimpleDateFormat("MMM", Locale.US).apply {
        timeZone = ScheduleClock.KARACHI_TZ
    }
    val fullMonthFormat = SimpleDateFormat("MMMM", Locale.US).apply {
        timeZone = ScheduleClock.KARACHI_TZ
    }

    val dayInfos = activeDays.map { dayName ->
        val offset = teachingDayOffset(dayName)
        val dayCal = (mondayCal.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, offset)
        }
        val year = dayCal.get(Calendar.YEAR)
        val month = dayCal.get(Calendar.MONTH)
        val dayOfMonth = dayCal.get(Calendar.DAY_OF_MONTH)
        val dateNum = dayOfMonth.toString()
        val shortName = dayName.take(3)
        val dateKey = formatDateKey(year, month, dayOfMonth)
        val monthShort = monthFormat.format(dayCal.time)
        val fullMonth = fullMonthFormat.format(dayCal.time)
        val isToday = (year == todayYear && month == todayMonth && dayOfMonth == todayDay)
        val isPast = when {
            weekOffset < 0 -> true
            weekOffset > 0 -> false
            else -> !isWeekend && todayTeachingOffset >= 0 && offset < todayTeachingOffset
        }
        val dynamicHolidayTitle = holidayTitleForDate?.invoke(dateKey)?.takeIf { it.isNotBlank() }
        val isHoliday = dynamicHolidayTitle != null || dateKey in holidays
        WeekDayHeaderInfo(
            dayName = dayName,
            shortDayName = shortName,
            dateNumber = dateNum,
            shortDateLabel = "$shortName $dateNum",
            isToday = isToday,
            isPastDay = isPast,
            dateKey = dateKey,
            monthShortName = monthShort,
            fullDateLabel = "$dayName $dateNum $fullMonth",
            isHoliday = isHoliday,
            holidayTitle = dynamicHolidayTitle
        )
    }

    val firstCal = (mondayCal.clone() as Calendar).apply {
        add(Calendar.DAY_OF_YEAR, teachingDayOffset(activeDays.first()))
    }
    val lastCal = (mondayCal.clone() as Calendar).apply {
        add(Calendar.DAY_OF_YEAR, teachingDayOffset(activeDays.last()))
    }
    val firstMonth = monthFormat.format(firstCal.time)
    val lastMonth = monthFormat.format(lastCal.time)
    val firstShort = activeDays.first().take(3)
    val lastShort = activeDays.last().take(3)
    val firstNum = firstCal.get(Calendar.DAY_OF_MONTH)
    val lastNum = lastCal.get(Calendar.DAY_OF_MONTH)

    val rangeCaption = if (firstMonth == lastMonth) {
        "$firstShort $firstNum to $lastShort $lastNum $lastMonth"
    } else {
        "$firstShort $firstNum $firstMonth to $lastShort $lastNum $lastMonth"
    }

    val mondayNum = mondayCal.get(Calendar.DAY_OF_MONTH)
    val mondayMonth = monthFormat.format(mondayCal.time)
    val titleLabel = if (weekOffset == 0) "This week" else "Week of $mondayNum $mondayMonth"

    val todayIdx = dayInfos.indexOfFirst { it.isToday }
    val focusIdx = if (todayIdx >= 0) todayIdx else 0

    return WeekDateInfo(
        rangeCaption = rangeCaption,
        days = dayInfos,
        isWeekend = isWeekend && weekOffset == 0,
        todayIndex = todayIdx,
        focusDayIndex = focusIdx,
        titleLabel = titleLabel
    )
}

/**
 * Builds a classic Monday-first monthly calendar matrix (5 or 6 rows x 7 days)
 * using Asia/Karachi dates, mapping each date to its repeating weekly timetable
 * while respecting HOLIDAYS.
 */
fun computeMonthCalendarData(
    scheduleByDay: Map<String, List<WeekLectureItem>>,
    monthOffset: Int = 0,
    nowMillis: Long = System.currentTimeMillis(),
    holidays: Set<String> = HOLIDAYS,
    holidayTitleForDate: ((String) -> String?)? = null,
    lecturesForDate: ((String, String) -> List<WeekLectureItem>)? = null
): MonthCalendarData {
    val todayCal = ScheduleClock.getKarachiCalendar(nowMillis)
    val todayYear = todayCal.get(Calendar.YEAR)
    val todayMonth = todayCal.get(Calendar.MONTH)
    val todayDay = todayCal.get(Calendar.DAY_OF_MONTH)
    val todayDateKey = formatDateKey(todayYear, todayMonth, todayDay)

    val targetCal = (todayCal.clone() as Calendar).apply {
        set(Calendar.DAY_OF_MONTH, 1)
        add(Calendar.MONTH, monthOffset)
    }
    val targetYear = targetCal.get(Calendar.YEAR)
    val targetMonth = targetCal.get(Calendar.MONTH)
    val maxDay = targetCal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val isCurrentMonth = (targetYear == todayYear && targetMonth == todayMonth)

    val monthTitleFormat = SimpleDateFormat("MMMM yyyy", Locale.US).apply {
        timeZone = ScheduleClock.KARACHI_TZ
    }
    val shortMonthFormat = SimpleDateFormat("MMM", Locale.US).apply {
        timeZone = ScheduleClock.KARACHI_TZ
    }
    val fullMonthFormat = SimpleDateFormat("MMMM", Locale.US).apply {
        timeZone = ScheduleClock.KARACHI_TZ
    }
    val monthTitle = monthTitleFormat.format(targetCal.time)

    // Find Monday on or before the 1st of targetMonth
    val firstDow = targetCal.get(Calendar.DAY_OF_WEEK)
    val leadingDays = mondayBasedColumnIndex(firstDow)
    val totalNeededCells = leadingDays + maxDay
    val totalWeeks = if (totalNeededCells <= 35) 5 else 6

    val cursor = (targetCal.clone() as Calendar).apply {
        add(Calendar.DAY_OF_YEAR, -leadingDays)
    }

    val scheduleLookup = LinkedHashMap<String, List<WeekLectureItem>>()
    for ((k, v) in scheduleByDay) {
        scheduleLookup[k.trim().lowercase(Locale.US)] = v
    }

    val hasSaturdayLectures = scheduleLookup["saturday"].orEmpty().isNotEmpty()
    val hasSundayLectures = scheduleLookup["sunday"].orEmpty().isNotEmpty()

    val weeks = mutableListOf<List<MonthCalendarCell>>()
    for (w in 0 until totalWeeks) {
        val row = mutableListOf<MonthCalendarCell>()
        for (c in 0 until 7) {
            val cellYear = cursor.get(Calendar.YEAR)
            val cellMonth = cursor.get(Calendar.MONTH)
            val cellDay = cursor.get(Calendar.DAY_OF_MONTH)
            val cellDow = cursor.get(Calendar.DAY_OF_WEEK)
            val dayName = calendarDowToDayName(cellDow)
            val shortDay = dayName.take(3)
            val dateKey = formatDateKey(cellYear, cellMonth, cellDay)
            val shortMonth = shortMonthFormat.format(cursor.time)
            val fullMonth = fullMonthFormat.format(cursor.time)
            val inCurrentMonth = (cellYear == targetYear && cellMonth == targetMonth)
            val isWeekend = (cellDow == Calendar.SATURDAY || cellDow == Calendar.SUNDAY)
            val isToday = (dateKey == todayDateKey)
            val isPastDay = isDateBefore(cellYear, cellMonth, cellDay, todayYear, todayMonth, todayDay)
            val dynamicHolidayTitle = holidayTitleForDate?.invoke(dateKey)?.takeIf { it.isNotBlank() }
            val isHoliday = dynamicHolidayTitle != null || dateKey in holidays
            val lectures = when {
                isHoliday -> emptyList()
                lecturesForDate != null -> lecturesForDate(dateKey, dayName)
                else -> scheduleLookup[dayName.lowercase(Locale.US)].orEmpty()
            }

            row.add(
                MonthCalendarCell(
                    dateKey = dateKey,
                    dayName = dayName,
                    shortDayName = shortDay,
                    dateNumber = cellDay,
                    shortDateWithMonth = "$shortDay $cellDay $shortMonth",
                    fullDateLabel = "$dayName $cellDay $fullMonth",
                    inCurrentMonth = inCurrentMonth,
                    isWeekend = isWeekend,
                    isToday = isToday,
                    isPastDay = isPastDay,
                    isHoliday = isHoliday,
                    lectures = lectures,
                    holidayTitle = dynamicHolidayTitle
                )
            )
            cursor.add(Calendar.DAY_OF_YEAR, 1)
        }
        weeks.add(row)
    }

    val defaultSelectedDateKey = if (isCurrentMonth) {
        todayDateKey
    } else {
        formatDateKey(targetYear, targetMonth, 1)
    }

    return MonthCalendarData(
        monthTitle = monthTitle,
        isCurrentMonth = isCurrentMonth,
        weeks = weeks,
        defaultSelectedDateKey = defaultSelectedDateKey,
        hasSaturdayLectures = hasSaturdayLectures,
        hasSundayLectures = hasSundayLectures
    )
}

/**
 * Builds the Month + List agenda grouped by Monday-first week headers ("Week of 21 Dec").
 * Only days belonging to the target month that have lectures (not holidays, not free days)
 * are included. Past weeks are flagged so they start collapsed.
 */
fun computeMonthAgenda(
    calendarData: MonthCalendarData
): List<MonthAgendaWeek> {
    val result = mutableListOf<MonthAgendaWeek>()
    for (weekRow in calendarData.weeks) {
        val inMonthCells = weekRow.filter { it.inCurrentMonth }
        if (inMonthCells.isEmpty()) continue

        val daysWithLectures = inMonthCells
            .filter { !it.isHoliday && it.lectures.isNotEmpty() }
            .map { cell ->
                MonthAgendaDay(
                    dateKey = cell.dateKey,
                    dayName = cell.dayName,
                    shortDayName = cell.shortDayName,
                    dateNumber = cell.dateNumber.toString(),
                    shortDateLabel = "${cell.shortDayName} ${cell.dateNumber}",
                    shortDateWithMonth = cell.shortDateWithMonth,
                    fullDateLabel = cell.fullDateLabel,
                    isToday = cell.isToday,
                    isPastDay = cell.isPastDay,
                    lectures = cell.lectures
                )
            }
        if (daysWithLectures.isEmpty()) continue

        val mondayCell = weekRow.first()
        val mondayMonth = mondayCell.shortDateWithMonth.split(" ").lastOrNull().orEmpty()
        val headerLabel = "Week of ${mondayCell.dateNumber} $mondayMonth"
        val isCurrentWeek = weekRow.any { it.isToday }
        val isPastWeek = !isCurrentWeek && weekRow.all { it.isPastDay }

        result.add(
            MonthAgendaWeek(
                weekKey = mondayCell.dateKey,
                headerLabel = headerLabel,
                isCurrentWeek = isCurrentWeek,
                isPastWeek = isPastWeek,
                days = daysWithLectures
            )
        )
    }
    return result
}

/**
 * Computes Asia/Karachi calendar dates for all teaching days in a target month
 * (offset from the current month: 0 = current month, -1 = previous, +1 = next).
 */
fun computeMonthDateInfo(
    days: List<String>,
    monthOffset: Int = 0,
    nowMillis: Long = System.currentTimeMillis()
): MonthGridDateInfo {
    val activeDays = days.ifEmpty { ScheduleClock.TEACHING_DAYS }
    val dowToDayName = LinkedHashMap<Int, String>()
    for (dayName in activeDays) {
        val calDow = dayNameToCalendarDow(dayName)
        if (calDow != -1 && !dowToDayName.containsKey(calDow)) {
            dowToDayName[calDow] = dayName
        }
    }

    val todayCal = ScheduleClock.getKarachiCalendar(nowMillis)
    val todayYear = todayCal.get(Calendar.YEAR)
    val todayMonth = todayCal.get(Calendar.MONTH)
    val todayDay = todayCal.get(Calendar.DAY_OF_MONTH)
    val todayDow = todayCal.get(Calendar.DAY_OF_WEEK)
    val isWeekend = (todayDow == Calendar.SATURDAY || todayDow == Calendar.SUNDAY)

    val targetCal = (todayCal.clone() as Calendar).apply {
        set(Calendar.DAY_OF_MONTH, 1)
        add(Calendar.MONTH, monthOffset)
    }
    val targetYear = targetCal.get(Calendar.YEAR)
    val targetMonth = targetCal.get(Calendar.MONTH)
    val maxDay = targetCal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val isCurrentMonth = (targetYear == todayYear && targetMonth == todayMonth)

    val monthTitleFormat = SimpleDateFormat("MMMM yyyy", Locale.US).apply {
        timeZone = ScheduleClock.KARACHI_TZ
    }
    val shortMonthFormat = SimpleDateFormat("MMM", Locale.US).apply {
        timeZone = ScheduleClock.KARACHI_TZ
    }
    val monthTitle = monthTitleFormat.format(targetCal.time)
    val shortMonth = shortMonthFormat.format(targetCal.time)

    val dayInfos = mutableListOf<WeekDayHeaderInfo>()
    for (dayOfMonth in 1..maxDay) {
        val cellCal = (targetCal.clone() as Calendar).apply {
            set(Calendar.DAY_OF_MONTH, dayOfMonth)
        }
        val calDow = cellCal.get(Calendar.DAY_OF_WEEK)
        val matchedDayName = dowToDayName[calDow] ?: continue
        val shortName = matchedDayName.take(3)
        val isToday = (targetYear == todayYear && targetMonth == todayMonth && dayOfMonth == todayDay)
        val isPast = isDateBefore(targetYear, targetMonth, dayOfMonth, todayYear, todayMonth, todayDay)
        dayInfos.add(
            WeekDayHeaderInfo(
                dayName = matchedDayName,
                shortDayName = shortName,
                dateNumber = dayOfMonth.toString(),
                shortDateLabel = "$shortName $dayOfMonth",
                isToday = isToday,
                isPastDay = isPast,
                dateKey = formatDateKey(targetYear, targetMonth, dayOfMonth),
                monthShortName = shortMonth
            )
        )
    }

    val rangeCaption = if (dayInfos.isNotEmpty()) {
        val first = dayInfos.first()
        val last = dayInfos.last()
        "${first.shortDayName} ${first.dateNumber} to ${last.shortDayName} ${last.dateNumber} $shortMonth $targetYear"
    } else {
        monthTitle
    }

    val todayIdx = dayInfos.indexOfFirst { it.isToday }
    val focusIdx = when {
        todayIdx >= 0 -> todayIdx
        isCurrentMonth -> {
            val nextUpcoming = dayInfos.indexOfFirst { !it.isPastDay }
            if (nextUpcoming >= 0) nextUpcoming else (dayInfos.lastIndex).coerceAtLeast(0)
        }
        else -> 0
    }

    return MonthGridDateInfo(
        monthTitle = monthTitle,
        isCurrentMonth = isCurrentMonth,
        weekDateInfo = WeekDateInfo(
            rangeCaption = rangeCaption,
            days = dayInfos,
            isWeekend = isWeekend,
            todayIndex = todayIdx,
            focusDayIndex = focusIdx
        )
    )
}

private fun formatDateKey(year: Int, monthZeroBased: Int, dayOfMonth: Int): String {
    return String.format(Locale.US, "%04d-%02d-%02d", year, monthZeroBased + 1, dayOfMonth)
}

private fun isDateBefore(y1: Int, m1: Int, d1: Int, y2: Int, m2: Int, d2: Int): Boolean {
    return when {
        y1 < y2 -> true
        y1 > y2 -> false
        m1 < m2 -> true
        m1 > m2 -> false
        else -> d1 < d2
    }
}

private fun mondayBasedColumnIndex(calDow: Int): Int {
    return when (calDow) {
        Calendar.MONDAY -> 0
        Calendar.TUESDAY -> 1
        Calendar.WEDNESDAY -> 2
        Calendar.THURSDAY -> 3
        Calendar.FRIDAY -> 4
        Calendar.SATURDAY -> 5
        Calendar.SUNDAY -> 6
        else -> 0
    }
}

private fun calendarDowToDayName(calDow: Int): String {
    return when (calDow) {
        Calendar.MONDAY -> "Monday"
        Calendar.TUESDAY -> "Tuesday"
        Calendar.WEDNESDAY -> "Wednesday"
        Calendar.THURSDAY -> "Thursday"
        Calendar.FRIDAY -> "Friday"
        Calendar.SATURDAY -> "Saturday"
        Calendar.SUNDAY -> "Sunday"
        else -> "Monday"
    }
}

private fun dayNameToCalendarDow(dayName: String): Int {
    return when (dayName.trim().lowercase(Locale.US).take(3)) {
        "mon" -> Calendar.MONDAY
        "tue" -> Calendar.TUESDAY
        "wed" -> Calendar.WEDNESDAY
        "thu" -> Calendar.THURSDAY
        "fri" -> Calendar.FRIDAY
        "sat" -> Calendar.SATURDAY
        "sun" -> Calendar.SUNDAY
        else -> -1
    }
}

private fun teachingDayOffset(dayName: String): Int {
    return when (dayName.trim().lowercase(Locale.US).take(3)) {
        "mon" -> 0
        "tue" -> 1
        "wed" -> 2
        "thu" -> 3
        "fri" -> 4
        "sat" -> 5
        "sun" -> 6
        else -> 0
    }
}

/**
 * Computes the visible Grid time axis range from the week's lectures:
 * earliest lecture start hour through latest lecture end hour plus one empty hour of padding.
 */
fun computeGridTimeRange(scheduleByDay: Map<String, List<WeekLectureItem>>): GridTimeRange {
    val allLectures = scheduleByDay.values.flatten()
    val validStarts = allLectures.map { ScheduleClock.parseMinutes(it.start) }.filter { it >= 0 }
    val validEnds = allLectures.map { ScheduleClock.parseMinutes(it.end) }.filter { it > 0 }

    if (validStarts.isEmpty() || validEnds.isEmpty()) {
        return GridTimeRange(startHour = 8, endHour = 14, firstLectureMin = 8 * 60)
    }

    val earliestMin = validStarts.min()
    val latestEndMin = validEnds.max()
    val startHour = (earliestMin / 60).coerceIn(6, 20)
    val endHourCeil = (latestEndMin + 59) / 60
    val endHour = (endHourCeil + 1).coerceIn(startHour + 2, 22)

    return GridTimeRange(
        startHour = startHour,
        endHour = endHour,
        firstLectureMin = earliestMin
    )
}

/**
 * Deterministic 32-bit FNV-1a hash from course code (fallback subject) so a course
 * always receives the same soft color tint across every day and app launch.
 */
fun courseTintIndex(code: String?, subject: String, paletteSize: Int = 6): Int {
    if (paletteSize <= 0) return 0
    val key = code?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotBlank() }
        ?: subject.trim().lowercase(Locale.US)
    var hash = 0x811c9dc5.toInt()
    for (ch in key) {
        hash = hash xor ch.code
        hash *= 0x01000193
    }
    return (hash and 0x7fffffff) % paletteSize
}

fun formatRoomChipLabel(room: String?): String {
    val trimmed = room?.trim().orEmpty()
    if (trimmed.isEmpty()) return "-"
    return if (trimmed.equals("CL", ignoreCase = true)) "Lab" else trimmed
}

fun formatRoomDetailLabel(room: String?): String {
    val trimmed = room?.trim().orEmpty()
    if (trimmed.isEmpty()) return "Not assigned"
    return if (trimmed.equals("CL", ignoreCase = true)) "Computer Lab (CL)" else trimmed
}

fun formatHourLabel(hour24: Int, is24Hour: Boolean = true): String {
    return com.example.util.FormatUtils.formatHourLabel(hour24, is24Hour)
}
