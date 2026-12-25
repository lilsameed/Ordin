package com.example.widget

import com.example.data.DepartmentsData
import com.example.model.CampusNotice
import com.example.model.DisplayDateScheduleMode
import com.example.model.ExamDateSheet
import com.example.model.ExamPaperDisplay
import com.example.model.HolidayItem
import com.example.model.Lecture
import com.example.model.NextSchedulePreview
import com.example.model.TeacherIndex
import com.example.model.TeacherLecture
import com.example.model.TimetableData
import com.example.model.UserProfile
import com.example.model.toFilter
import com.example.util.ExamScheduleEngine
import com.example.util.FormatUtils
import com.example.util.HolidayEngine
import com.example.util.ScheduleClock
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class WidgetUpcomingRow(
    val startTime: String,
    val endTime: String,
    val title: String,
    val meta: String
) {
    val time: String
        get() = if (endTime.isNotBlank()) "$startTime - $endTime" else startTime
}

data class OrdinWidgetSnapshot(
    val headerTitle: String,
    val dateLabel: String,
    val badge: String,
    val statusText: String,
    val heroTitle: String,
    val heroSubtitle: String,
    val heroTime: String,
    val heroRoom: String,
    val heroStartTime: String = "",
    val heroEndTime: String = "",
    val heroCompactTime: String = "",
    val heroTeacherOrClass: String = "",
    val progressPercent: Int? = null,
    val isHeroHighlighted: Boolean,
    val isCenteredState: Boolean = false,
    val centeredDetail: String = "",
    val campusNoticeText: String?,
    val upcomingHeading: String,
    val upcomingRows: List<WidgetUpcomingRow>,
    val nextRefreshAtMillis: Long
)

/**
 * Pure, deterministic state builder for the responsive Ordin Home Screen Widget.
 *
 * Uses ExamScheduleEngine.resolveDisplayDateMode and resolveNextScheduleDay so the widget,
 * Home screen, banner, and lecture reminders always agree on exam mode vs class mode.
 */
object WidgetStateBuilder {

    const val MAX_UPCOMING_ROWS = 6
    private const val ACTIVE_MINUTE_WINDOW_MINUTES = 120

    fun build(
        timetable: TimetableData?,
        teacherIndex: TeacherIndex?,
        profile: UserProfile?,
        examDateSheet: ExamDateSheet?,
        classesContinueDuringExams: Boolean = false,
        holidays: List<HolidayItem> = emptyList(),
        campusNotice: CampusNotice? = null,
        nowMillis: Long = ExamScheduleEngine.nowMillis()
    ): OrdinWidgetSnapshot {
        val todayDateKey = ScheduleClock.getKarachiDateKey(nowMillis)
        val dateLabel = ExamScheduleEngine.formatDateLabel(todayDateKey)
        val midnightRefresh = computeNextMidnightMillis(nowMillis)

        if (profile == null) {
            val noticeText = campusNotice?.takeIf { it.isVisibleForFaculty(emptySet(), todayDateKey) }?.text
            return OrdinWidgetSnapshot(
                headerTitle = "Ordin",
                dateLabel = dateLabel,
                badge = "SETUP",
                statusText = "",
                heroTitle = "Set up your timetable",
                heroSubtitle = "Tap to choose your faculty, program, and section.",
                heroTime = "",
                heroRoom = "",
                progressPercent = null,
                isHeroHighlighted = false,
                isCenteredState = true,
                centeredDetail = "",
                campusNoticeText = noticeText,
                upcomingHeading = "",
                upcomingRows = emptyList(),
                nextRefreshAtMillis = midnightRefresh
            )
        }

        return when (profile) {
            is UserProfile.Student -> buildForStudent(
                timetable = timetable,
                student = profile,
                examDateSheet = examDateSheet,
                classesContinueDuringExams = classesContinueDuringExams,
                holidays = holidays,
                campusNotice = campusNotice,
                nowMillis = nowMillis,
                todayDateKey = todayDateKey,
                dateLabel = dateLabel
            )
            is UserProfile.Teacher -> buildForTeacher(
                timetable = timetable,
                teacherIndex = teacherIndex,
                teacher = profile,
                examDateSheet = examDateSheet,
                holidays = holidays,
                campusNotice = campusNotice,
                nowMillis = nowMillis,
                todayDateKey = todayDateKey,
                dateLabel = dateLabel
            )
        }
    }

    private fun buildForStudent(
        timetable: TimetableData?,
        student: UserProfile.Student,
        examDateSheet: ExamDateSheet?,
        classesContinueDuringExams: Boolean,
        holidays: List<HolidayItem>,
        campusNotice: CampusNotice?,
        nowMillis: Long,
        todayDateKey: String,
        dateLabel: String
    ): OrdinWidgetSnapshot {
        val filter = student.toFilter()
        val resolvedClass = timetable?.resolveClassInfo(filter)
        val resolvedClassId = resolvedClass?.id ?: timetable?.resolveClassId(filter)
        val headerTitle = resolvedClass?.label
            ?.takeIf { it.isNotBlank() }
            ?: FormatUtils.formatReadableClassLabel(filter.classId)

        val facultyId = resolveStudentFacultyId(student, resolvedClass?.faculty)
        val noticeText = campusNotice?.takeIf { it.isVisibleForFaculty(setOfNotNull(facultyId), todayDateKey) }?.text

        // 1. Shared exam vs class mode decision for today's displayed date
        val examState = ExamScheduleEngine.evaluate(
            dateSheet = examDateSheet,
            student = student,
            nowMillis = nowMillis,
            classesContinueDuringExams = classesContinueDuringExams
        )
        val todayMode = ExamScheduleEngine.resolveDisplayDateMode(
            displayDateKey = todayDateKey,
            firstExamDate = examState.firstExamDate,
            lastExamDate = examState.lastExamDate,
            allPapers = examState.allClassPapers,
            nowMillis = nowMillis
        )
        if (todayMode is DisplayDateScheduleMode.ExamMode) {
            return buildExamSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                examMode = todayMode,
                classesResumeLabel = examState.classesResumeLabel,
                nowMillis = nowMillis,
                campusNoticeText = noticeText,
                isTeacher = false
            )
        }

        // 2. Deleted / unavailable selected class check
        val hasClassesLoaded = timetable != null && timetable.classes.isNotEmpty()
        val classSchedule = if (resolvedClassId != null) timetable?.timetable?.get(resolvedClassId) else null
        if (hasClassesLoaded && resolvedClass == null) {
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "NOTICE",
                statusText = "",
                heroTitle = "Timetable not available",
                heroSubtitle = "Your selected class was removed.",
                heroTime = "",
                heroRoom = "",
                progressPercent = null,
                isHeroHighlighted = false,
                isCenteredState = true,
                centeredDetail = "Tap Ordin to choose another class",
                campusNoticeText = noticeText,
                upcomingHeading = "",
                upcomingRows = emptyList(),
                nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
            )
        }

        // 3. Holiday check (cancels lectures and suppresses Now card)
        val todayHolidays = HolidayEngine.findHolidaysForStudentOnDate(
            holidays = holidays,
            student = student,
            classInfo = resolvedClass,
            dateKey = todayDateKey
        )
        if (todayHolidays.isNotEmpty()) {
            val holiday = todayHolidays.first()
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "HOLIDAY",
                statusText = "No lectures today",
                heroTitle = holiday.title,
                heroSubtitle = HolidayEngine.formatHolidayDateRange(holiday),
                heroTime = "",
                heroRoom = "",
                progressPercent = null,
                isHeroHighlighted = false,
                isCenteredState = true,
                centeredDetail = "No lectures today",
                campusNoticeText = noticeText,
                upcomingHeading = "",
                upcomingRows = emptyList(),
                nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
            )
        }

        if (classSchedule == null) {
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "TIMETABLE",
                statusText = "",
                heroTitle = "Timetable not available",
                heroSubtitle = "Open Ordin to refresh or choose a class.",
                heroTime = "",
                heroRoom = "",
                progressPercent = null,
                isHeroHighlighted = false,
                isCenteredState = true,
                centeredDetail = "",
                campusNoticeText = noticeText,
                upcomingHeading = "",
                upcomingRows = emptyList(),
                nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
            )
        }

        val actualDay = ScheduleClock.getKarachiActualDayName(nowMillis)
        val nextSchedulePreview = ExamScheduleEngine.resolveNextScheduleDay(
            fromDateKey = todayDateKey,
            firstExamDate = examState.firstExamDate,
            lastExamDate = examState.lastExamDate,
            allPapers = examState.allClassPapers
        )

        // 4. Weekend (Saturday / Sunday): neatly centred "No classes today" with next exam OR next class day
        if (actualDay == "Saturday" || actualDay == "Sunday") {
            return buildNoClassesTodaySnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "WEEKEND",
                nextPreview = nextSchedulePreview,
                nextClassLookup = { findNextStudentLecture(actualDay, classSchedule) },
                campusNoticeText = noticeText,
                nowMillis = nowMillis
            )
        }

        val todayLectures = (classSchedule[actualDay] ?: emptyList())
            .sortedBy { ScheduleClock.parseMinutes(it.start) }

        // 5. Free weekday (no classes today)
        if (todayLectures.isEmpty()) {
            return buildNoClassesTodaySnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "NO CLASSES",
                nextPreview = nextSchedulePreview,
                nextClassLookup = { findNextStudentLecture(actualDay, classSchedule) },
                campusNoticeText = noticeText,
                nowMillis = nowMillis
            )
        }

        val nowMin = ScheduleClock.getKarachiMinutesOfDay(nowMillis)
        val boundaryTimes = todayLectures.flatMap { listOf(it.start, it.end) }

        // 6. Currently running class (NOW + progress bar)
        val running = todayLectures.firstOrNull { lec ->
            val s = ScheduleClock.parseMinutes(lec.start)
            val e = ScheduleClock.parseMinutes(lec.end)
            s >= 0 && e > s && nowMin in s until e
        }
        if (running != null) {
            val startMin = ScheduleClock.parseMinutes(running.start)
            val endMin = ScheduleClock.parseMinutes(running.end)
            val duration = (endMin - startMin).coerceAtLeast(1)
            val elapsed = (nowMin - startMin).coerceIn(0, duration)
            val progressPct = ((elapsed * 100) / duration).coerceIn(2, 100)
            val remainingMin = (endMin - nowMin).coerceAtLeast(1)
            val later = todayLectures.filter { ScheduleClock.parseMinutes(it.start) >= endMin }

            val studentTeacher = running.teacher?.takeIf { it.isNotBlank() }.orEmpty()
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "NOW",
                statusText = "${ScheduleClock.formatDurationMinutes(remainingMin)} left",
                heroTitle = running.subject,
                heroSubtitle = listOfNotNull(
                    running.teacher?.takeIf { it.isNotBlank() },
                    running.type?.takeIf { it.isNotBlank() }
                ).joinToString(" · "),
                heroTime = "${running.start} - ${running.end}",
                heroRoom = running.room.orEmpty(),
                heroStartTime = running.start,
                heroEndTime = running.end,
                heroCompactTime = "${running.start} - ${running.end}",
                heroTeacherOrClass = studentTeacher,
                progressPercent = progressPct,
                isHeroHighlighted = true,
                isCenteredState = false,
                centeredDetail = "",
                campusNoticeText = noticeText,
                upcomingHeading = if (later.isNotEmpty()) "Up next" else "",
                upcomingRows = later.take(MAX_UPCOMING_ROWS).map { it.toUpcomingRow() },
                nextRefreshAtMillis = computeNextRefreshMillis(
                    nowMillis = nowMillis,
                    boundaryTimeStrings = boundaryTimes,
                    isActiveMinuteTick = true
                )
            )
        }

        // 7. Next upcoming class today (NEXT + Starts in X min)
        val nextUp = todayLectures.firstOrNull { ScheduleClock.parseMinutes(it.start) > nowMin }
        if (nextUp != null) {
            val startMin = ScheduleClock.parseMinutes(nextUp.start)
            val untilMin = (startMin - nowMin).coerceAtLeast(1)
            val afterNext = todayLectures.filter { it !== nextUp && ScheduleClock.parseMinutes(it.start) >= startMin }
            val tickEveryMinute = untilMin <= ACTIVE_MINUTE_WINDOW_MINUTES
            val studentTeacher = nextUp.teacher?.takeIf { it.isNotBlank() }.orEmpty()

            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "NEXT",
                statusText = "Starts in ${ScheduleClock.formatDurationMinutes(untilMin)}",
                heroTitle = nextUp.subject,
                heroSubtitle = listOfNotNull(
                    nextUp.teacher?.takeIf { it.isNotBlank() },
                    nextUp.type?.takeIf { it.isNotBlank() }
                ).joinToString(" · "),
                heroTime = "${nextUp.start} - ${nextUp.end}",
                heroRoom = nextUp.room.orEmpty(),
                heroStartTime = nextUp.start,
                heroEndTime = nextUp.end,
                heroCompactTime = "${nextUp.start} - ${nextUp.end}",
                heroTeacherOrClass = studentTeacher,
                progressPercent = null,
                isHeroHighlighted = false,
                isCenteredState = false,
                centeredDetail = "",
                campusNoticeText = noticeText,
                upcomingHeading = if (afterNext.isNotEmpty()) "Later today" else "",
                upcomingRows = afterNext.take(MAX_UPCOMING_ROWS).map { it.toUpcomingRow() },
                nextRefreshAtMillis = computeNextRefreshMillis(
                    nowMillis = nowMillis,
                    boundaryTimeStrings = boundaryTimes,
                    isActiveMinuteTick = tickEveryMinute
                )
            )
        }

        // 8. Classes finished for today (neatly centred, checks exam mode first for next day)
        return buildClassesFinishedSnapshot(
            headerTitle = headerTitle,
            dateLabel = dateLabel,
            nextPreview = nextSchedulePreview,
            nextClassLookup = { findNextStudentLecture(actualDay, classSchedule) },
            campusNoticeText = noticeText,
            nowMillis = nowMillis
        )
    }

    private fun buildForTeacher(
        timetable: TimetableData?,
        teacherIndex: TeacherIndex?,
        teacher: UserProfile.Teacher,
        examDateSheet: ExamDateSheet?,
        holidays: List<HolidayItem>,
        campusNotice: CampusNotice?,
        nowMillis: Long,
        todayDateKey: String,
        dateLabel: String
    ): OrdinWidgetSnapshot {
        val headerTitle = teacher.teacherName
        val teacherInfo = teacherIndex?.teachers?.firstOrNull { it.key == teacher.teacherKey }
        val teacherFaculties = ExamScheduleEngine.resolveFacultiesFromNames(
            faculties = teacherInfo?.faculties.orEmpty(),
            department = teacherInfo?.department ?: teacher.department
        )
        val teacherFacultyIds = teacherFaculties.ifEmpty {
            setOfNotNull(DepartmentsData.getFacultyByNameOrAlias(teacher.department)?.id)
        }
        val noticeText = campusNotice?.takeIf { it.isVisibleForFaculty(teacherFacultyIds, todayDateKey) }?.text

        // 1. Shared exam vs class mode decision for today's displayed date
        val teacherExamState = ExamScheduleEngine.evaluateForTeacher(
            dateSheet = examDateSheet,
            teacherName = teacher.teacherName,
            teacherFaculties = teacherFaculties,
            nowMillis = nowMillis
        )
        val todayMode = ExamScheduleEngine.resolveDisplayDateMode(
            displayDateKey = todayDateKey,
            firstExamDate = teacherExamState.firstExamDate,
            lastExamDate = teacherExamState.lastExamDate,
            allPapers = teacherExamState.allTeacherPapers,
            nowMillis = nowMillis
        )
        if (todayMode is DisplayDateScheduleMode.ExamMode) {
            return buildExamSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                examMode = todayMode,
                classesResumeLabel = teacherExamState.classesResumeLabel,
                nowMillis = nowMillis,
                campusNoticeText = noticeText,
                isTeacher = true
            )
        }

        val scheduleByDay = teacherIndex?.byTeacher?.get(teacher.teacherKey) ?: emptyMap()
        val actualDay = ScheduleClock.getKarachiActualDayName(nowMillis)
        val nextSchedulePreview = ExamScheduleEngine.resolveNextScheduleDay(
            fromDateKey = todayDateKey,
            firstExamDate = teacherExamState.firstExamDate,
            lastExamDate = teacherExamState.lastExamDate,
            allPapers = teacherExamState.allTeacherPapers
        )

        if (actualDay == "Saturday" || actualDay == "Sunday") {
            return buildNoClassesTodaySnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "WEEKEND",
                nextPreview = nextSchedulePreview,
                nextClassLookup = { findNextTeacherLecture(actualDay, scheduleByDay) },
                campusNoticeText = noticeText,
                nowMillis = nowMillis
            )
        }

        val rawToday = (scheduleByDay[actualDay] ?: emptyList())
            .sortedBy { ScheduleClock.parseMinutes(it.start) }

        val holidayResult = HolidayEngine.filterTeacherLecturesForDate(
            holidays = holidays,
            lectures = rawToday,
            allClasses = timetable?.classes.orEmpty(),
            dateKey = todayDateKey
        )

        if (holidayResult.allHiddenByHoliday) {
            val holiday = holidayResult.coveringHolidays.first()
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "HOLIDAY",
                statusText = "Classes cancelled",
                heroTitle = holiday.title,
                heroSubtitle = HolidayEngine.formatHolidayDateRange(holiday),
                heroTime = "",
                heroRoom = "",
                progressPercent = null,
                isHeroHighlighted = false,
                isCenteredState = true,
                centeredDetail = "Classes cancelled today",
                campusNoticeText = noticeText,
                upcomingHeading = "",
                upcomingRows = emptyList(),
                nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
            )
        }

        val todayLectures = holidayResult.visibleLectures
        if (todayLectures.isEmpty()) {
            return buildNoClassesTodaySnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "NO CLASSES",
                nextPreview = nextSchedulePreview,
                nextClassLookup = { findNextTeacherLecture(actualDay, scheduleByDay) },
                campusNoticeText = noticeText,
                nowMillis = nowMillis
            )
        }

        val nowMin = ScheduleClock.getKarachiMinutesOfDay(nowMillis)
        val boundaryTimes = todayLectures.flatMap { listOf(it.start, it.end) }

        val running = todayLectures.firstOrNull { lec ->
            val s = ScheduleClock.parseMinutes(lec.start)
            val e = ScheduleClock.parseMinutes(lec.end)
            s >= 0 && e > s && nowMin in s until e
        }
        if (running != null) {
            val startMin = ScheduleClock.parseMinutes(running.start)
            val endMin = ScheduleClock.parseMinutes(running.end)
            val duration = (endMin - startMin).coerceAtLeast(1)
            val elapsed = (nowMin - startMin).coerceIn(0, duration)
            val progressPct = ((elapsed * 100) / duration).coerceIn(2, 100)
            val remainingMin = (endMin - nowMin).coerceAtLeast(1)
            val later = todayLectures.filter { ScheduleClock.parseMinutes(it.start) >= endMin }

            val classLabelsText = running.classLabels.joinToString(", ") { FormatUtils.formatReadableClassLabel(it) }
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "NOW",
                statusText = "${ScheduleClock.formatDurationMinutes(remainingMin)} left",
                heroTitle = running.subject,
                heroSubtitle = classLabelsText,
                heroTime = "${running.start} - ${running.end}",
                heroRoom = running.room.orEmpty(),
                heroStartTime = running.start,
                heroEndTime = running.end,
                heroCompactTime = "${running.start} - ${running.end}",
                heroTeacherOrClass = classLabelsText,
                progressPercent = progressPct,
                isHeroHighlighted = true,
                isCenteredState = false,
                centeredDetail = "",
                campusNoticeText = noticeText,
                upcomingHeading = if (later.isNotEmpty()) "Up next" else "",
                upcomingRows = later.take(MAX_UPCOMING_ROWS).map { it.toUpcomingRow() },
                nextRefreshAtMillis = computeNextRefreshMillis(
                    nowMillis = nowMillis,
                    boundaryTimeStrings = boundaryTimes,
                    isActiveMinuteTick = true
                )
            )
        }

        val nextUp = todayLectures.firstOrNull { ScheduleClock.parseMinutes(it.start) > nowMin }
        if (nextUp != null) {
            val startMin = ScheduleClock.parseMinutes(nextUp.start)
            val untilMin = (startMin - nowMin).coerceAtLeast(1)
            val afterNext = todayLectures.filter { it !== nextUp && ScheduleClock.parseMinutes(it.start) >= startMin }
            val tickEveryMinute = untilMin <= ACTIVE_MINUTE_WINDOW_MINUTES
            val classLabelsText = nextUp.classLabels.joinToString(", ") { FormatUtils.formatReadableClassLabel(it) }

            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "NEXT",
                statusText = "Starts in ${ScheduleClock.formatDurationMinutes(untilMin)}",
                heroTitle = nextUp.subject,
                heroSubtitle = classLabelsText,
                heroTime = "${nextUp.start} - ${nextUp.end}",
                heroRoom = nextUp.room.orEmpty(),
                heroStartTime = nextUp.start,
                heroEndTime = nextUp.end,
                heroCompactTime = "${nextUp.start} - ${nextUp.end}",
                heroTeacherOrClass = classLabelsText,
                progressPercent = null,
                isHeroHighlighted = false,
                isCenteredState = false,
                centeredDetail = "",
                campusNoticeText = noticeText,
                upcomingHeading = if (afterNext.isNotEmpty()) "Later today" else "",
                upcomingRows = afterNext.take(MAX_UPCOMING_ROWS).map { it.toUpcomingRow() },
                nextRefreshAtMillis = computeNextRefreshMillis(
                    nowMillis = nowMillis,
                    boundaryTimeStrings = boundaryTimes,
                    isActiveMinuteTick = tickEveryMinute
                )
            )
        }

        return buildClassesFinishedSnapshot(
            headerTitle = headerTitle,
            dateLabel = dateLabel,
            nextPreview = nextSchedulePreview,
            nextClassLookup = { findNextTeacherLecture(actualDay, scheduleByDay) },
            campusNoticeText = noticeText,
            nowMillis = nowMillis
        )
    }

    private data class NextClassSummary(
        val dayName: String,
        val subject: String,
        val timeRange: String,
        val room: String
    )

    private fun buildNoClassesTodaySnapshot(
        headerTitle: String,
        dateLabel: String,
        badge: String,
        nextPreview: NextSchedulePreview,
        nextClassLookup: () -> NextClassSummary?,
        campusNoticeText: String?,
        nowMillis: Long
    ): OrdinWidgetSnapshot {
        val subtitle: String
        val detail: String
        when (nextPreview) {
            is NextSchedulePreview.NextExam -> {
                val p = nextPreview.paper
                subtitle = "First exam · ${p.dateLabel} · ${p.paper.title.ifBlank { p.paper.code }}"
                detail = listOfNotNull(
                    "${p.paper.start} - ${p.paper.end}".takeIf { p.paper.start.isNotBlank() },
                    p.room.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
            }
            is NextSchedulePreview.NextExamPeriodNoPapers -> {
                subtitle = "Exams start ${ExamScheduleEngine.formatDateLabel(nextPreview.firstExamDate)}"
                detail = "No papers assigned yet"
            }
            is NextSchedulePreview.NextClassDay -> {
                val nextClass = nextClassLookup()
                val nextDateStr = formatDayAndShortDate(nextPreview.dayName, nextPreview.dateKey)
                if (nextClass != null) {
                    val label = if (nextClass.dayName.equals(nextPreview.dayName, ignoreCase = true)) {
                        nextDateStr
                    } else {
                        nextClass.dayName
                    }
                    subtitle = "Next · $label · ${nextClass.subject}"
                    detail = listOfNotNull(
                        nextClass.timeRange.takeIf { it.isNotBlank() },
                        nextClass.room.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                } else {
                    subtitle = "Classes resume $nextDateStr"
                    detail = ""
                }
            }
        }

        return OrdinWidgetSnapshot(
            headerTitle = headerTitle,
            dateLabel = dateLabel,
            badge = badge,
            statusText = "",
            heroTitle = "No classes today",
            heroSubtitle = subtitle,
            heroTime = "",
            heroRoom = "",
            progressPercent = null,
            isHeroHighlighted = false,
            isCenteredState = true,
            centeredDetail = detail,
            campusNoticeText = campusNoticeText,
            upcomingHeading = "",
            upcomingRows = emptyList(),
            nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
        )
    }

    private fun buildClassesFinishedSnapshot(
        headerTitle: String,
        dateLabel: String,
        nextPreview: NextSchedulePreview,
        nextClassLookup: () -> NextClassSummary?,
        campusNoticeText: String?,
        nowMillis: Long
    ): OrdinWidgetSnapshot {
        val subtitle: String
        val detail: String
        when (nextPreview) {
            is NextSchedulePreview.NextExam -> {
                val p = nextPreview.paper
                subtitle = "Next exam · ${p.dateLabel} · ${p.paper.title.ifBlank { p.paper.code }}"
                detail = listOfNotNull(
                    "${p.paper.start} - ${p.paper.end}".takeIf { p.paper.start.isNotBlank() },
                    p.room.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
            }
            is NextSchedulePreview.NextExamPeriodNoPapers -> {
                subtitle = "Exams start ${ExamScheduleEngine.formatDateLabel(nextPreview.firstExamDate)}"
                detail = ""
            }
            is NextSchedulePreview.NextClassDay -> {
                val nextClass = nextClassLookup()
                val nextDateStr = formatDayAndShortDate(nextPreview.dayName, nextPreview.dateKey)
                if (nextClass != null) {
                    val label = if (nextClass.dayName.equals(nextPreview.dayName, ignoreCase = true)) {
                        nextDateStr
                    } else {
                        nextClass.dayName
                    }
                    subtitle = "Next · $label · ${nextClass.subject}"
                    detail = listOfNotNull(
                        nextClass.timeRange.takeIf { it.isNotBlank() },
                        nextClass.room.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                } else {
                    subtitle = "Classes resume $nextDateStr"
                    detail = ""
                }
            }
        }

        return OrdinWidgetSnapshot(
            headerTitle = headerTitle,
            dateLabel = dateLabel,
            badge = "DONE",
            statusText = "",
            heroTitle = "Classes finished for today",
            heroSubtitle = subtitle,
            heroTime = "",
            heroRoom = "",
            progressPercent = null,
            isHeroHighlighted = false,
            isCenteredState = true,
            centeredDetail = detail,
            campusNoticeText = campusNoticeText,
            upcomingHeading = "",
            upcomingRows = emptyList(),
            nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
        )
    }

    private fun buildExamSnapshot(
        headerTitle: String,
        dateLabel: String,
        examMode: DisplayDateScheduleMode.ExamMode,
        classesResumeLabel: String?,
        nowMillis: Long,
        campusNoticeText: String?,
        isTeacher: Boolean
    ): OrdinWidgetSnapshot {
        val todayPapers = examMode.papersOnDate
        val remainingPapers = examMode.remainingPapers
        val boundaryTimes = todayPapers.flatMap { listOf(it.paper.start, it.paper.end) }

        if (todayPapers.isNotEmpty()) {
            // Only consider UNFINISHED papers today; once a paper finishes, never keep it highlighted at the top.
            val unfinishedToday = todayPapers.filter { it.endMillis > nowMillis }

            if (unfinishedToday.isNotEmpty()) {
                val primary = unfinishedToday.first()
                val isRunning = primary.startMillis > 0L && primary.endMillis > primary.startMillis &&
                    nowMillis in primary.startMillis until primary.endMillis
                val isUpcomingToday = primary.startMillis > nowMillis
                val progressPct = if (isRunning) {
                    val total = (primary.endMillis - primary.startMillis).coerceAtLeast(1L)
                    (((nowMillis - primary.startMillis) * 100L) / total).toInt().coerceIn(2, 100)
                } else {
                    null
                }
                val statusText = when {
                    isRunning -> {
                        val left = ((primary.endMillis - nowMillis) / 60_000L).toInt().coerceAtLeast(1)
                        "${ScheduleClock.formatDurationMinutes(left)} left"
                    }
                    isUpcomingToday -> {
                        val until = ((primary.startMillis - nowMillis) / 60_000L).toInt().coerceAtLeast(1)
                        "Starts in ${ScheduleClock.formatDurationMinutes(until)}"
                    }
                    else -> ""
                }

                val rows = buildList {
                    unfinishedToday.drop(1).forEach { extra ->
                        add(
                            WidgetUpcomingRow(
                                startTime = extra.paper.start,
                                endTime = extra.paper.end,
                                title = extra.paper.title.ifBlank { extra.paper.code },
                                meta = buildExamRowMeta(extra, isTeacher)
                            )
                        )
                    }
                    remainingPapers.forEach { rem ->
                        add(
                            WidgetUpcomingRow(
                                startTime = formatShortDayMonth(rem.paper.date),
                                endTime = rem.paper.start,
                                title = rem.paper.title.ifBlank { rem.paper.code },
                                meta = buildExamRowMeta(rem, isTeacher)
                            )
                        )
                    }
                }.take(MAX_UPCOMING_ROWS)

                val tickEveryMinute = isRunning ||
                    (isUpcomingToday && ((primary.startMillis - nowMillis) / 60_000L) <= ACTIVE_MINUTE_WINDOW_MINUTES)

                return OrdinWidgetSnapshot(
                    headerTitle = headerTitle,
                    dateLabel = dateLabel,
                    badge = "EXAM",
                    statusText = statusText,
                    heroTitle = primary.paper.title.ifBlank { primary.paper.code },
                    heroSubtitle = buildExamHeroSubtitle(primary, isTeacher).ifBlank { "Published exam paper" },
                    heroTime = "${primary.paper.start} - ${primary.paper.end}",
                    heroRoom = primary.room,
                    heroStartTime = primary.paper.start,
                    heroEndTime = primary.paper.end,
                    heroCompactTime = "${primary.paper.start} - ${primary.paper.end}",
                    heroTeacherOrClass = buildExamHeroTeacherOrClass(primary, isTeacher),
                    progressPercent = progressPct,
                    isHeroHighlighted = true,
                    isCenteredState = false,
                    centeredDetail = "",
                    campusNoticeText = campusNoticeText,
                    upcomingHeading = if (rows.isNotEmpty()) "Remaining papers" else "",
                    upcomingRows = rows,
                    nextRefreshAtMillis = computeNextRefreshMillis(
                        nowMillis = nowMillis,
                        boundaryTimeStrings = boundaryTimes,
                        isActiveMinuteTick = tickEveryMinute
                    )
                )
            }

            // All papers today have finished -> promote the next upcoming paper to the top position!
            if (remainingPapers.isNotEmpty()) {
                val nextPaper = remainingPapers.first()
                val shortDate = formatShortDayMonth(nextPaper.paper.date)
                val timeRange = listOf(nextPaper.paper.start, nextPaper.paper.end)
                    .filter { it.isNotBlank() }
                    .joinToString(" - ")
                val rows = remainingPapers.drop(1).take(MAX_UPCOMING_ROWS).map { rem ->
                    WidgetUpcomingRow(
                        startTime = formatShortDayMonth(rem.paper.date),
                        endTime = rem.paper.start,
                        title = rem.paper.title.ifBlank { rem.paper.code },
                        meta = buildExamRowMeta(rem, isTeacher)
                    )
                }

                return OrdinWidgetSnapshot(
                    headerTitle = headerTitle,
                    dateLabel = dateLabel,
                    badge = "EXAM",
                    statusText = nextPaper.dateLabel,
                    heroTitle = nextPaper.paper.title.ifBlank { nextPaper.paper.code },
                    heroSubtitle = buildExamHeroSubtitle(nextPaper, isTeacher).ifBlank { "Next exam paper" },
                    heroTime = if (timeRange.isNotBlank()) "$shortDate · $timeRange" else nextPaper.dateLabel,
                    heroRoom = nextPaper.room,
                    heroStartTime = shortDate,
                    heroEndTime = nextPaper.paper.start,
                    heroCompactTime = if (nextPaper.paper.start.isNotBlank()) "$shortDate · ${nextPaper.paper.start}" else shortDate,
                    heroTeacherOrClass = buildExamHeroTeacherOrClass(nextPaper, isTeacher),
                    progressPercent = null,
                    isHeroHighlighted = true,
                    isCenteredState = false,
                    centeredDetail = "",
                    campusNoticeText = campusNoticeText,
                    upcomingHeading = if (rows.isNotEmpty()) "Remaining papers" else "",
                    upcomingRows = rows,
                    nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
                )
            }

            // All papers for today AND the entire date sheet have finished -> clean centred state with next date
            val resumeText = classesResumeLabel?.takeIf { it.isNotBlank() }
                ?.let { if (it.startsWith("Classes", ignoreCase = true)) it else "Classes resume $it" }
                ?: "No remaining papers"
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "DONE",
                statusText = "",
                heroTitle = "Exams finished",
                heroSubtitle = resumeText,
                heroTime = "",
                heroRoom = "",
                progressPercent = null,
                isHeroHighlighted = false,
                isCenteredState = true,
                centeredDetail = "",
                campusNoticeText = campusNoticeText,
                upcomingHeading = "",
                upcomingRows = emptyList(),
                nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
            )
        }

        // Exam period, no paper today -> neatly centred with next paper date, time & room
        val nextPaper = examMode.nextPaper
        val subtitle = when {
            nextPaper != null -> "Next paper · ${nextPaper.dateLabel} · ${nextPaper.paper.title.ifBlank { nextPaper.paper.code }}"
            !classesResumeLabel.isNullOrBlank() -> if (classesResumeLabel.startsWith("Classes", ignoreCase = true)) {
                classesResumeLabel
            } else {
                "Classes resume $classesResumeLabel"
            }
            isTeacher -> "No exam duty assigned in this date sheet"
            else -> "No remaining papers"
        }
        val detail = if (nextPaper != null) {
            listOfNotNull(
                "${nextPaper.paper.start} - ${nextPaper.paper.end}".takeIf { nextPaper.paper.start.isNotBlank() },
                nextPaper.room.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
        } else {
            ""
        }

        return OrdinWidgetSnapshot(
            headerTitle = headerTitle,
            dateLabel = dateLabel,
            badge = "EXAM",
            statusText = "",
            heroTitle = "No paper today",
            heroSubtitle = subtitle,
            heroTime = "",
            heroRoom = "",
            progressPercent = null,
            isHeroHighlighted = false,
            isCenteredState = true,
            centeredDetail = detail,
            campusNoticeText = campusNoticeText,
            upcomingHeading = "",
            upcomingRows = emptyList(),
            nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
        )
    }

    private fun buildExamHeroSubtitle(display: ExamPaperDisplay, isTeacher: Boolean): String {
        return if (isTeacher) {
            listOfNotNull(
                display.paper.code.takeIf { it.isNotBlank() },
                display.classLabels.takeIf { it.isNotEmpty() }?.joinToString(", ")
            ).joinToString(" · ")
        } else {
            listOfNotNull(
                display.paper.code.takeIf { it.isNotBlank() },
                display.paper.teacher.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
        }
    }

    private fun buildExamHeroTeacherOrClass(display: ExamPaperDisplay, isTeacher: Boolean): String {
        return if (isTeacher) {
            display.classLabels.takeIf { it.isNotEmpty() }?.joinToString(", ")
                ?: display.paper.code
        } else {
            display.paper.teacher.ifBlank { display.paper.code }
        }
    }

    private fun formatDayAndShortDate(dayName: String, dateKey: String): String {
        val shortDate = formatShortDayMonth(dateKey)
        return if (shortDate.isNotBlank() && shortDate != dateKey) {
            "$dayName, $shortDate"
        } else {
            dayName
        }
    }

    private fun buildExamRowMeta(display: ExamPaperDisplay, isTeacher: Boolean): String {
        val secondary = if (isTeacher) {
            display.classLabels.takeIf { it.isNotEmpty() }?.joinToString(", ")
        } else {
            display.paper.teacher.takeIf { it.isNotBlank() } ?: display.paper.code.takeIf { it.isNotBlank() }
        }
        return listOfNotNull(
            display.room.takeIf { it.isNotBlank() },
            secondary
        ).joinToString(" · ")
    }

    private fun formatShortDayMonth(dateKey: String): String {
        val ms = ExamScheduleEngine.toKarachiMillis(dateKey, "12:00")
        if (ms < 0L) return dateKey
        val fmt = SimpleDateFormat("d MMM", Locale.US).apply {
            timeZone = ScheduleClock.KARACHI_TZ
        }
        return fmt.format(Date(ms))
    }

    private fun findNextStudentLecture(
        currentDay: String,
        classSchedule: Map<String, List<Lecture>>
    ): NextClassSummary? {
        val days = ScheduleClock.TEACHING_DAYS
        val startIdx = days.indexOfFirst { it.equals(currentDay, ignoreCase = true) }
        val orderedDays = if (startIdx >= 0) {
            (1..days.size).map { offset -> days[(startIdx + offset) % days.size] }
        } else {
            days
        }
        for (day in orderedDays) {
            val first = classSchedule[day]?.minByOrNull { ScheduleClock.parseMinutes(it.start) }
            if (first != null) {
                return NextClassSummary(
                    dayName = day,
                    subject = first.subject,
                    timeRange = "${first.start} - ${first.end}",
                    room = first.room.orEmpty()
                )
            }
        }
        return null
    }

    private fun findNextTeacherLecture(
        currentDay: String,
        scheduleByDay: Map<String, List<TeacherLecture>>
    ): NextClassSummary? {
        val days = ScheduleClock.TEACHING_DAYS
        val startIdx = days.indexOfFirst { it.equals(currentDay, ignoreCase = true) }
        val orderedDays = if (startIdx >= 0) {
            (1..days.size).map { offset -> days[(startIdx + offset) % days.size] }
        } else {
            days
        }
        for (day in orderedDays) {
            val first = scheduleByDay[day]?.minByOrNull { ScheduleClock.parseMinutes(it.start) }
            if (first != null) {
                return NextClassSummary(
                    dayName = day,
                    subject = first.subject,
                    timeRange = "${first.start} - ${first.end}",
                    room = first.room.orEmpty()
                )
            }
        }
        return null
    }

    private fun Lecture.toUpcomingRow(): WidgetUpcomingRow {
        return WidgetUpcomingRow(
            startTime = start,
            endTime = end,
            title = subject,
            meta = listOfNotNull(
                room?.takeIf { it.isNotBlank() },
                teacher?.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
        )
    }

    private fun TeacherLecture.toUpcomingRow(): WidgetUpcomingRow {
        val classesText = classLabels.joinToString(", ") { FormatUtils.formatReadableClassLabel(it) }
        return WidgetUpcomingRow(
            startTime = start,
            endTime = end,
            title = subject,
            meta = listOfNotNull(
                room?.takeIf { it.isNotBlank() },
                classesText.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
        )
    }

    private fun resolveStudentFacultyId(student: UserProfile.Student, classFaculty: String?): String? {
        val byClass = DepartmentsData.getFacultyByNameOrAlias(classFaculty)?.id
        if (!byClass.isNullOrBlank()) return byClass
        val byDept = DepartmentsData.getFacultyByNameOrAlias(student.department)?.id
        if (!byDept.isNullOrBlank()) return byDept
        val progKey = HolidayEngine.normalizeCompactKey(student.programCode)
        return DepartmentsData.ALL_FACULTIES.firstOrNull { fac ->
            fac.programs.any { p ->
                HolidayEngine.normalizeCompactKey(p.code) == progKey ||
                    HolidayEngine.normalizeCompactKey(p.name) == HolidayEngine.normalizeCompactKey(student.programName)
            }
        }?.id
    }

    fun computeNextRefreshMillis(
        nowMillis: Long,
        boundaryTimeStrings: List<String>,
        isActiveMinuteTick: Boolean
    ): Long {
        val midnight = computeNextMidnightMillis(nowMillis)
        if (isActiveMinuteTick) {
            val nextMinute = ((nowMillis / 60_000L) + 1L) * 60_000L + 1_000L
            return minOf(nextMinute, midnight)
        }
        return computeNextBoundaryRefresh(nowMillis, boundaryTimeStrings)
    }

    fun computeNextBoundaryRefresh(nowMillis: Long, boundaryTimeStrings: List<String>): Long {
        val cal = ScheduleClock.getKarachiCalendar(nowMillis)
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val nextBoundaryMin = boundaryTimeStrings
            .map { ScheduleClock.parseMinutes(it) }
            .filter { it > nowMin }
            .minOrNull()

        val midnight = computeNextMidnightMillis(nowMillis)
        val fallbackMillis = minOf(nowMillis + 15 * 60_000L, midnight)
        if (nextBoundaryMin == null) {
            return fallbackMillis
        }

        val boundaryCal = ScheduleClock.getKarachiCalendar(nowMillis).apply {
            set(Calendar.HOUR_OF_DAY, nextBoundaryMin / 60)
            set(Calendar.MINUTE, nextBoundaryMin % 60)
            set(Calendar.SECOND, 2)
            set(Calendar.MILLISECOND, 0)
        }
        val candidate = boundaryCal.timeInMillis
        val preWindowCandidate = candidate - ACTIVE_MINUTE_WINDOW_MINUTES * 60_000L
        val earliestTarget = when {
            preWindowCandidate > nowMillis -> minOf(preWindowCandidate, candidate)
            candidate > nowMillis -> candidate
            else -> fallbackMillis
        }
        return minOf(earliestTarget, fallbackMillis)
    }

    fun computeNextMidnightMillis(nowMillis: Long): Long {
        val cal = ScheduleClock.getKarachiCalendar(nowMillis).apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 5)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }
}
