package com.example.util

import com.example.model.ExamPaperDisplay
import com.example.model.Lecture
import com.example.model.NextSchedulePreview
import com.example.model.TeacherInfo
import com.example.model.TeacherLecture
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

sealed class StudentHeroState {
    data class Running(
        val lecture: Lecture,
        val progress: Float,
        val minutesRemaining: Int
    ) : StudentHeroState()

    data class NextUp(
        val lecture: Lecture,
        val minutesUntilStart: Int
    ) : StudentHeroState()

    data class AllDone(
        val nextDayName: String?,
        val firstNextLecture: Lecture?,
        val nextExamPaper: ExamPaperDisplay? = null,
        val examStartsNextDate: String? = null
    ) : StudentHeroState()

    data object Hidden : StudentHeroState()
}

sealed class TeacherHeroState {
    data class Running(
        val lecture: TeacherLecture,
        val progress: Float,
        val minutesRemaining: Int
    ) : TeacherHeroState()

    data class NextUp(
        val lecture: TeacherLecture,
        val minutesUntilStart: Int
    ) : TeacherHeroState()

    data class AllDone(
        val nextDayName: String?,
        val firstNextLecture: TeacherLecture?,
        val nextExamPaper: ExamPaperDisplay? = null,
        val examStartsNextDate: String? = null
    ) : TeacherHeroState()

    data object Hidden : TeacherHeroState()
}

/**
 * Pure, testable Asia/Karachi time and schedule calculation utilities.
 * Every function accepts an explicit timestamp so unit tests can mock exact clocks.
 */
object ScheduleClock {

    val KARACHI_TZ: TimeZone = TimeZone.getTimeZone("Asia/Karachi")
    val TEACHING_DAYS: List<String> = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday")

    private val TITLE_PREFIX_REGEX = Regex(
        "^(?:(?:prof\\.?|professor|dr\\.?|mr\\.?|mrs\\.?|ms\\.?|miss|engr\\.?)\\s+)+",
        RegexOption.IGNORE_CASE
    )

    fun getKarachiCalendar(nowMillis: Long = System.currentTimeMillis()): Calendar {
        return Calendar.getInstance(KARACHI_TZ).apply {
            timeInMillis = nowMillis
        }
    }

    fun getKarachiDateKey(nowMillis: Long = System.currentTimeMillis()): String {
        val cal = getKarachiCalendar(nowMillis)
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        return String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
    }

    fun getKarachiActualDayName(nowMillis: Long = System.currentTimeMillis()): String {
        val cal = getKarachiCalendar(nowMillis)
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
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

    fun getKarachiDefaultTeachingDay(nowMillis: Long = System.currentTimeMillis()): String {
        val actual = getKarachiActualDayName(nowMillis)
        return if (actual in TEACHING_DAYS) actual else "Monday"
    }

    fun isSelectedDayToday(dayName: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        return getKarachiActualDayName(nowMillis).equals(dayName.trim(), ignoreCase = true)
    }

    fun getKarachiMinutesOfDay(nowMillis: Long = System.currentTimeMillis()): Int {
        val cal = getKarachiCalendar(nowMillis)
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    fun getKarachiGreeting(nowMillis: Long = System.currentTimeMillis()): String {
        val hour = getKarachiCalendar(nowMillis).get(Calendar.HOUR_OF_DAY)
        return when {
            hour < 12 -> "Good morning"
            hour < 17 -> "Good afternoon"
            else -> "Good evening"
        }
    }

    fun parseMinutes(timeStr: String): Int {
        val parts = timeStr.trim().split(":")
        if (parts.size != 2) return -1
        val hour = parts[0].toIntOrNull() ?: return -1
        val minute = parts[1].toIntOrNull() ?: return -1
        return hour * 60 + minute
    }

    fun formatDurationMinutes(totalMinutes: Int): String {
        val safe = totalMinutes.coerceAtLeast(1)
        val hours = safe / 60
        val mins = safe % 60
        return when {
            hours == 0 -> "$mins min"
            mins == 0 -> "$hours hr"
            else -> "$hours hr $mins min"
        }
    }

    fun isLectureRunningNow(
        start: String,
        end: String,
        dayName: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (!isSelectedDayToday(dayName, nowMillis)) return false
        val startMin = parseMinutes(start)
        val endMin = parseMinutes(end)
        if (startMin < 0 || endMin <= startMin) return false
        val nowMin = getKarachiMinutesOfDay(nowMillis)
        return nowMin in startMin until endMin
    }

    fun computeStudentHeroState(
        selectedDay: String,
        lecturesToday: List<Lecture>,
        timetableByDay: Map<String, List<Lecture>>,
        nowMillis: Long = System.currentTimeMillis(),
        firstExamDate: String? = null,
        lastExamDate: String? = null,
        allExamPapers: List<ExamPaperDisplay> = emptyList()
    ): StudentHeroState {
        if (!isSelectedDayToday(selectedDay, nowMillis)) {
            return StudentHeroState.Hidden
        }

        val nowMin = getKarachiMinutesOfDay(nowMillis)
        val sortedToday = lecturesToday.sortedBy { parseMinutes(it.start) }

        val running = sortedToday.firstOrNull { lec ->
            val s = parseMinutes(lec.start)
            val e = parseMinutes(lec.end)
            s >= 0 && e > s && nowMin in s until e
        }
        if (running != null) {
            val s = parseMinutes(running.start)
            val e = parseMinutes(running.end)
            val duration = (e - s).coerceAtLeast(1)
            val elapsed = (nowMin - s).coerceIn(0, duration)
            val progress = (elapsed.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            return StudentHeroState.Running(
                lecture = running,
                progress = progress,
                minutesRemaining = (e - nowMin).coerceAtLeast(1)
            )
        }

        val next = sortedToday.firstOrNull { lec ->
            val s = parseMinutes(lec.start)
            s > nowMin
        }
        if (next != null) {
            val s = parseMinutes(next.start)
            return StudentHeroState.NextUp(
                lecture = next,
                minutesUntilStart = (s - nowMin).coerceAtLeast(1)
            )
        }

        val todayDateKey = getKarachiDateKey(nowMillis)
        val nextPreview = ExamScheduleEngine.resolveNextScheduleDay(
            fromDateKey = todayDateKey,
            firstExamDate = firstExamDate,
            lastExamDate = lastExamDate,
            allPapers = allExamPapers
        )
        when (nextPreview) {
            is NextSchedulePreview.NextExam -> {
                return StudentHeroState.AllDone(
                    nextDayName = null,
                    firstNextLecture = null,
                    nextExamPaper = nextPreview.paper,
                    examStartsNextDate = nextPreview.firstExamDate
                )
            }
            is NextSchedulePreview.NextExamPeriodNoPapers -> {
                return StudentHeroState.AllDone(
                    nextDayName = null,
                    firstNextLecture = null,
                    nextExamPaper = null,
                    examStartsNextDate = nextPreview.firstExamDate
                )
            }
            is NextSchedulePreview.NextClassDay -> Unit
        }

        val (nextDayName, firstNext) = findNextTeachingDayFirstLecture(selectedDay, timetableByDay)
        return StudentHeroState.AllDone(
            nextDayName = nextDayName,
            firstNextLecture = firstNext
        )
    }

    fun computeTeacherHeroState(
        selectedDay: String,
        lecturesToday: List<TeacherLecture>,
        scheduleByDay: Map<String, List<TeacherLecture>>,
        nowMillis: Long = System.currentTimeMillis(),
        firstExamDate: String? = null,
        lastExamDate: String? = null,
        allExamPapers: List<ExamPaperDisplay> = emptyList()
    ): TeacherHeroState {
        if (!isSelectedDayToday(selectedDay, nowMillis)) {
            return TeacherHeroState.Hidden
        }

        val nowMin = getKarachiMinutesOfDay(nowMillis)
        val sortedToday = lecturesToday.sortedBy { parseMinutes(it.start) }

        val running = sortedToday.firstOrNull { lec ->
            val s = parseMinutes(lec.start)
            val e = parseMinutes(lec.end)
            s >= 0 && e > s && nowMin in s until e
        }
        if (running != null) {
            val s = parseMinutes(running.start)
            val e = parseMinutes(running.end)
            val duration = (e - s).coerceAtLeast(1)
            val elapsed = (nowMin - s).coerceIn(0, duration)
            val progress = (elapsed.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            return TeacherHeroState.Running(
                lecture = running,
                progress = progress,
                minutesRemaining = (e - nowMin).coerceAtLeast(1)
            )
        }

        val next = sortedToday.firstOrNull { lec ->
            val s = parseMinutes(lec.start)
            s > nowMin
        }
        if (next != null) {
            val s = parseMinutes(next.start)
            return TeacherHeroState.NextUp(
                lecture = next,
                minutesUntilStart = (s - nowMin).coerceAtLeast(1)
            )
        }

        val todayDateKey = getKarachiDateKey(nowMillis)
        val nextPreview = ExamScheduleEngine.resolveNextScheduleDay(
            fromDateKey = todayDateKey,
            firstExamDate = firstExamDate,
            lastExamDate = lastExamDate,
            allPapers = allExamPapers
        )
        when (nextPreview) {
            is NextSchedulePreview.NextExam -> {
                return TeacherHeroState.AllDone(
                    nextDayName = null,
                    firstNextLecture = null,
                    nextExamPaper = nextPreview.paper,
                    examStartsNextDate = nextPreview.firstExamDate
                )
            }
            is NextSchedulePreview.NextExamPeriodNoPapers -> {
                return TeacherHeroState.AllDone(
                    nextDayName = null,
                    firstNextLecture = null,
                    nextExamPaper = null,
                    examStartsNextDate = nextPreview.firstExamDate
                )
            }
            is NextSchedulePreview.NextClassDay -> Unit
        }

        val (nextDayName, firstNext) = findNextTeachingDayFirstTeacherLecture(selectedDay, scheduleByDay)
        return TeacherHeroState.AllDone(
            nextDayName = nextDayName,
            firstNextLecture = firstNext
        )
    }

    private fun findNextTeachingDayFirstLecture(
        currentDay: String,
        timetableByDay: Map<String, List<Lecture>>
    ): Pair<String?, Lecture?> {
        val startIdx = TEACHING_DAYS.indexOfFirst { it.equals(currentDay, ignoreCase = true) }
        val orderedDays = if (startIdx >= 0) {
            (1..TEACHING_DAYS.size).map { offset ->
                TEACHING_DAYS[(startIdx + offset) % TEACHING_DAYS.size]
            }
        } else {
            TEACHING_DAYS
        }
        for (day in orderedDays) {
            val first = timetableByDay[day]?.minByOrNull { parseMinutes(it.start) }
            if (first != null) {
                return Pair(day, first)
            }
        }
        return Pair(null, null)
    }

    private fun findNextTeachingDayFirstTeacherLecture(
        currentDay: String,
        scheduleByDay: Map<String, List<TeacherLecture>>
    ): Pair<String?, TeacherLecture?> {
        val startIdx = TEACHING_DAYS.indexOfFirst { it.equals(currentDay, ignoreCase = true) }
        val orderedDays = if (startIdx >= 0) {
            (1..TEACHING_DAYS.size).map { offset ->
                TEACHING_DAYS[(startIdx + offset) % TEACHING_DAYS.size]
            }
        } else {
            TEACHING_DAYS
        }
        for (day in orderedDays) {
            val first = scheduleByDay[day]?.minByOrNull { parseMinutes(it.start) }
            if (first != null) {
                return Pair(day, first)
            }
        }
        return Pair(null, null)
    }

    fun stripTitleForSort(name: String): String {
        val trimmed = name.trim()
        val stripped = TITLE_PREFIX_REGEX.replaceFirst(trimmed, "").trim()
        return if (stripped.isNotBlank()) stripped else trimmed
    }

    fun teacherSortInitial(name: String): Char {
        val key = stripTitleForSort(name)
        val first = key.firstOrNull { it.isLetter() }?.uppercaseChar()
        return first ?: '#'
    }

    fun sortTeachersByName(teachers: List<TeacherInfo>): List<TeacherInfo> {
        return teachers.sortedWith(
            compareBy<TeacherInfo> { stripTitleForSort(it.name).lowercase(Locale.US) }
                .thenBy { it.name.lowercase(Locale.US) }
        )
    }

    fun normalizeFacultyDisplayName(department: String?): String {
        if (department.isNullOrBlank()) return "Computer Science & Information Technology"
        return if (department.contains("Computer Science", ignoreCase = true) ||
            department.contains("DCSIT", ignoreCase = true)
        ) {
            "Computer Science & Information Technology"
        } else {
            department
        }
    }
}
