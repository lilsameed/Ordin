package com.example.widget

import com.example.data.DepartmentsData
import com.example.model.CampusNotice
import com.example.model.ExamDateSheet
import com.example.model.ExamPaperDisplay
import com.example.model.ExamPhase
import com.example.model.HolidayItem
import com.example.model.Lecture
import com.example.model.TeacherIndex
import com.example.model.TeacherLecture
import com.example.model.TimetableData
import com.example.model.UserProfile
import com.example.model.toFilter
import com.example.util.ExamScheduleEngine
import com.example.util.FormatUtils
import com.example.util.HolidayEngine
import com.example.util.ScheduleClock
import java.util.Calendar
import java.util.Locale

data class WidgetUpcomingRow(
    val title: String,
    val meta: String,
    val time: String
)

data class OrdinWidgetSnapshot(
    val headerTitle: String,
    val dateLabel: String,
    val badge: String,
    val statusText: String,
    val heroTitle: String,
    val heroSubtitle: String,
    val heroTime: String,
    val heroRoom: String,
    val isHeroHighlighted: Boolean,
    val campusNoticeText: String?,
    val upcomingHeading: String,
    val upcomingRows: List<WidgetUpcomingRow>,
    val nextRefreshAtMillis: Long
)

/**
 * Pure, deterministic state builder shared by both the live Android Home Screen Widget
 * (RemoteViews) and the in-app Menu -> Widget Preview screen.
 *
 * Strictly preserves all Ordin domain rules:
 * 1. Exam period precedence over regular classes and holidays (for both students and teachers).
 * 2. Student holidays suppress lectures and the "Now" card; teacher partial holidays keep uncovered classes.
 * 3. Deleted selected class shows "Timetable not available".
 * 4. Weekend shows "Classes resume Monday" with Monday preview rows.
 * 5. Campus notice banner respects university/faculty scope and inclusive expiry date.
 */
object WidgetStateBuilder {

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
        val defaultNextRefresh = computeNextBoundaryRefresh(nowMillis, emptyList())

        if (profile == null) {
            val noticeText = campusNotice?.takeIf { it.isVisibleForFaculty(emptySet(), todayDateKey) }?.text
            return OrdinWidgetSnapshot(
                headerTitle = "Ordin",
                dateLabel = dateLabel,
                badge = "SETUP",
                statusText = "Choose your class",
                heroTitle = "Set up your timetable",
                heroSubtitle = "Tap to choose your faculty, program, and section.",
                heroTime = "",
                heroRoom = "",
                isHeroHighlighted = false,
                campusNoticeText = noticeText,
                upcomingHeading = "",
                upcomingRows = emptyList(),
                nextRefreshAtMillis = defaultNextRefresh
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

        // 1. Exam period check (takes precedence over lectures and holidays)
        val examState = ExamScheduleEngine.evaluate(
            dateSheet = examDateSheet,
            student = student,
            nowMillis = nowMillis,
            classesContinueDuringExams = classesContinueDuringExams
        )
        if (examState.phase == ExamPhase.ACTIVE && examState.firstExamDate != null && examState.lastExamDate != null) {
            if (todayDateKey >= examState.firstExamDate && todayDateKey <= examState.lastExamDate) {
                return buildExamSnapshot(
                    headerTitle = headerTitle,
                    dateLabel = dateLabel,
                    allPapers = examState.allClassPapers,
                    todayDateKey = todayDateKey,
                    nowMillis = nowMillis,
                    campusNoticeText = noticeText,
                    emptyTodayTitle = "No paper on this day",
                    isTeacher = false
                )
            }
        }

        // 2. Deleted / unavailable selected class check (only when timetable is non-empty or empty with no match)
        val hasClassesLoaded = timetable != null && timetable.classes.isNotEmpty()
        val classSchedule = if (resolvedClassId != null) timetable?.timetable?.get(resolvedClassId) else null
        if (hasClassesLoaded && resolvedClass == null) {
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "NOTICE",
                statusText = "Class removed",
                heroTitle = "Timetable not available",
                heroSubtitle = "Tap Ordin to choose another class.",
                heroTime = "",
                heroRoom = "",
                isHeroHighlighted = false,
                campusNoticeText = noticeText,
                upcomingHeading = "",
                upcomingRows = emptyList(),
                nextRefreshAtMillis = computeNextBoundaryRefresh(nowMillis, emptyList())
            )
        }

        // 3. Holiday check (cancels lectures and suppresses "Now" card)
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
                isHeroHighlighted = false,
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
                statusText = "Waiting for sync",
                heroTitle = "Timetable not available",
                heroSubtitle = "Open Ordin to refresh or choose another class.",
                heroTime = "",
                heroRoom = "",
                isHeroHighlighted = false,
                campusNoticeText = noticeText,
                upcomingHeading = "",
                upcomingRows = emptyList(),
                nextRefreshAtMillis = computeNextBoundaryRefresh(nowMillis, emptyList())
            )
        }

        val actualDay = ScheduleClock.getKarachiActualDayName(nowMillis)
        if (actualDay == "Saturday" || actualDay == "Sunday") {
            val mondayLectures = (classSchedule["Monday"] ?: emptyList())
                .sortedBy { ScheduleClock.parseMinutes(it.start) }
            val first = mondayLectures.firstOrNull()
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "WEEKEND",
                statusText = "Classes resume Monday",
                heroTitle = first?.subject ?: "Classes resume Monday",
                heroSubtitle = if (first != null) {
                    listOfNotNull("Monday first class", first.teacher).joinToString(" · ")
                } else {
                    "No lectures scheduled on weekends"
                },
                heroTime = if (first != null) "${first.start} - ${first.end}" else "",
                heroRoom = first?.room.orEmpty(),
                isHeroHighlighted = false,
                campusNoticeText = noticeText,
                upcomingHeading = if (mondayLectures.size > 1) "Monday preview" else "",
                upcomingRows = mondayLectures.drop(1).take(4).map { it.toUpcomingRow() },
                nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
            )
        }

        val todayLectures = (classSchedule[actualDay] ?: emptyList())
            .sortedBy { ScheduleClock.parseMinutes(it.start) }
        val boundaryTimes = todayLectures.flatMap { listOf(it.start, it.end) }
        val nextRefresh = computeNextBoundaryRefresh(nowMillis, boundaryTimes)

        if (todayLectures.isEmpty()) {
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "FREE DAY",
                statusText = "No classes on $actualDay",
                heroTitle = "No classes scheduled today",
                heroSubtitle = "Open Ordin to view the full week.",
                heroTime = "",
                heroRoom = "",
                isHeroHighlighted = false,
                campusNoticeText = noticeText,
                upcomingHeading = "",
                upcomingRows = emptyList(),
                nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
            )
        }

        val nowMin = ScheduleClock.getKarachiMinutesOfDay(nowMillis)
        val running = todayLectures.firstOrNull { lec ->
            val s = ScheduleClock.parseMinutes(lec.start)
            val e = ScheduleClock.parseMinutes(lec.end)
            s >= 0 && e > s && nowMin in s until e
        }
        if (running != null) {
            val endMin = ScheduleClock.parseMinutes(running.end)
            val remainingMin = (endMin - nowMin).coerceAtLeast(1)
            val later = todayLectures.filter { ScheduleClock.parseMinutes(it.start) >= endMin }
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "NOW",
                statusText = "${ScheduleClock.formatDurationMinutes(remainingMin)} left",
                heroTitle = running.subject,
                heroSubtitle = listOfNotNull(running.teacher, running.type).filter { it.isNotBlank() }.joinToString(" · "),
                heroTime = "${running.start} - ${running.end}",
                heroRoom = running.room.orEmpty(),
                isHeroHighlighted = true,
                campusNoticeText = noticeText,
                upcomingHeading = if (later.isNotEmpty()) "Up next today (${later.size})" else "",
                upcomingRows = later.take(4).map { it.toUpcomingRow() },
                nextRefreshAtMillis = nextRefresh
            )
        }

        val nextUp = todayLectures.firstOrNull { ScheduleClock.parseMinutes(it.start) > nowMin }
        if (nextUp != null) {
            val startMin = ScheduleClock.parseMinutes(nextUp.start)
            val untilMin = (startMin - nowMin).coerceAtLeast(1)
            val afterNext = todayLectures.filter { it !== nextUp && ScheduleClock.parseMinutes(it.start) >= startMin }
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "NEXT",
                statusText = "Starts in ${ScheduleClock.formatDurationMinutes(untilMin)}",
                heroTitle = nextUp.subject,
                heroSubtitle = listOfNotNull(nextUp.teacher, nextUp.type).filter { it.isNotBlank() }.joinToString(" · "),
                heroTime = "${nextUp.start} - ${nextUp.end}",
                heroRoom = nextUp.room.orEmpty(),
                isHeroHighlighted = false,
                campusNoticeText = noticeText,
                upcomingHeading = if (afterNext.isNotEmpty()) "Later today (${afterNext.size})" else "",
                upcomingRows = afterNext.take(4).map { it.toUpcomingRow() },
                nextRefreshAtMillis = nextRefresh
            )
        }

        return OrdinWidgetSnapshot(
            headerTitle = headerTitle,
            dateLabel = dateLabel,
            badge = "DONE",
            statusText = "${todayLectures.size} class${if (todayLectures.size == 1) "" else "es"} finished",
            heroTitle = "All done for today",
            heroSubtitle = "Tap Ordin to check tomorrow's schedule.",
            heroTime = "",
            heroRoom = "",
            isHeroHighlighted = false,
            campusNoticeText = noticeText,
            upcomingHeading = "",
            upcomingRows = emptyList(),
            nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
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

        // 1. Teacher exam mode (during faculty exam period, never show class lectures)
        val teacherExamState = ExamScheduleEngine.evaluateForTeacher(
            dateSheet = examDateSheet,
            teacherName = teacher.teacherName,
            teacherFaculties = teacherFaculties,
            nowMillis = nowMillis
        )
        if (teacherExamState.phase == ExamPhase.ACTIVE &&
            teacherExamState.firstExamDate != null &&
            teacherExamState.lastExamDate != null &&
            todayDateKey >= teacherExamState.firstExamDate &&
            todayDateKey <= teacherExamState.lastExamDate
        ) {
            return buildExamSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                allPapers = teacherExamState.allTeacherPapers,
                todayDateKey = todayDateKey,
                nowMillis = nowMillis,
                campusNoticeText = noticeText,
                emptyTodayTitle = "No classes",
                isTeacher = true
            )
        }

        val scheduleByDay = teacherIndex?.byTeacher?.get(teacher.teacherKey) ?: emptyMap()
        val actualDay = ScheduleClock.getKarachiActualDayName(nowMillis)

        if (actualDay == "Saturday" || actualDay == "Sunday") {
            val mondayLectures = (scheduleByDay["Monday"] ?: emptyList())
                .sortedBy { ScheduleClock.parseMinutes(it.start) }
            val first = mondayLectures.firstOrNull()
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "WEEKEND",
                statusText = "Classes resume Monday",
                heroTitle = first?.subject ?: "Classes resume Monday",
                heroSubtitle = if (first != null) {
                    first.classLabels.joinToString(", ") { FormatUtils.formatReadableClassLabel(it) }
                } else {
                    "No classes on weekends"
                },
                heroTime = if (first != null) "${first.start} - ${first.end}" else "",
                heroRoom = first?.room.orEmpty(),
                isHeroHighlighted = false,
                campusNoticeText = noticeText,
                upcomingHeading = if (mondayLectures.size > 1) "Monday preview" else "",
                upcomingRows = mondayLectures.drop(1).take(4).map { it.toUpcomingRow() },
                nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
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
                isHeroHighlighted = false,
                campusNoticeText = noticeText,
                upcomingHeading = "",
                upcomingRows = emptyList(),
                nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
            )
        }

        val todayLectures = holidayResult.visibleLectures
        val boundaryTimes = todayLectures.flatMap { listOf(it.start, it.end) }
        val nextRefresh = computeNextBoundaryRefresh(nowMillis, boundaryTimes)

        if (todayLectures.isEmpty()) {
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "FREE DAY",
                statusText = "No classes on $actualDay",
                heroTitle = "No classes scheduled today",
                heroSubtitle = "Open Ordin to view the full week.",
                heroTime = "",
                heroRoom = "",
                isHeroHighlighted = false,
                campusNoticeText = noticeText,
                upcomingHeading = "",
                upcomingRows = emptyList(),
                nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
            )
        }

        val nowMin = ScheduleClock.getKarachiMinutesOfDay(nowMillis)
        val running = todayLectures.firstOrNull { lec ->
            val s = ScheduleClock.parseMinutes(lec.start)
            val e = ScheduleClock.parseMinutes(lec.end)
            s >= 0 && e > s && nowMin in s until e
        }
        if (running != null) {
            val endMin = ScheduleClock.parseMinutes(running.end)
            val remainingMin = (endMin - nowMin).coerceAtLeast(1)
            val later = todayLectures.filter { ScheduleClock.parseMinutes(it.start) >= endMin }
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "NOW",
                statusText = "${ScheduleClock.formatDurationMinutes(remainingMin)} left",
                heroTitle = running.subject,
                heroSubtitle = running.classLabels.joinToString(", ") { FormatUtils.formatReadableClassLabel(it) },
                heroTime = "${running.start} - ${running.end}",
                heroRoom = running.room.orEmpty(),
                isHeroHighlighted = true,
                campusNoticeText = noticeText,
                upcomingHeading = if (later.isNotEmpty()) "Up next today (${later.size})" else "",
                upcomingRows = later.take(4).map { it.toUpcomingRow() },
                nextRefreshAtMillis = nextRefresh
            )
        }

        val nextUp = todayLectures.firstOrNull { ScheduleClock.parseMinutes(it.start) > nowMin }
        if (nextUp != null) {
            val startMin = ScheduleClock.parseMinutes(nextUp.start)
            val untilMin = (startMin - nowMin).coerceAtLeast(1)
            val afterNext = todayLectures.filter { it !== nextUp && ScheduleClock.parseMinutes(it.start) >= startMin }
            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "NEXT",
                statusText = "Starts in ${ScheduleClock.formatDurationMinutes(untilMin)}",
                heroTitle = nextUp.subject,
                heroSubtitle = nextUp.classLabels.joinToString(", ") { FormatUtils.formatReadableClassLabel(it) },
                heroTime = "${nextUp.start} - ${nextUp.end}",
                heroRoom = nextUp.room.orEmpty(),
                isHeroHighlighted = false,
                campusNoticeText = noticeText,
                upcomingHeading = if (afterNext.isNotEmpty()) "Later today (${afterNext.size})" else "",
                upcomingRows = afterNext.take(4).map { it.toUpcomingRow() },
                nextRefreshAtMillis = nextRefresh
            )
        }

        return OrdinWidgetSnapshot(
            headerTitle = headerTitle,
            dateLabel = dateLabel,
            badge = "DONE",
            statusText = "${todayLectures.size} class${if (todayLectures.size == 1) "" else "es"} finished",
            heroTitle = "All done for today",
            heroSubtitle = "Tap Ordin to view upcoming teaching days.",
            heroTime = "",
            heroRoom = "",
            isHeroHighlighted = false,
            campusNoticeText = noticeText,
            upcomingHeading = "",
            upcomingRows = emptyList(),
            nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
        )
    }

    private fun buildExamSnapshot(
        headerTitle: String,
        dateLabel: String,
        allPapers: List<ExamPaperDisplay>,
        todayDateKey: String,
        nowMillis: Long,
        campusNoticeText: String?,
        emptyTodayTitle: String,
        isTeacher: Boolean
    ): OrdinWidgetSnapshot {
        val sorted = allPapers.sortedWith(compareBy<ExamPaperDisplay>({ it.paper.date }, { it.paper.start }))
        val todayPapers = sorted.filter { it.paper.date == todayDateKey }
        val remainingPapers = sorted.filter { it.paper.date > todayDateKey }

        val boundaryTimes = todayPapers.flatMap { listOf(it.paper.start, it.paper.end) }
        val nextRefresh = computeNextBoundaryRefresh(nowMillis, boundaryTimes)

        if (todayPapers.isNotEmpty()) {
            val primary = todayPapers.firstOrNull { it.endMillis > nowMillis } ?: todayPapers.first()
            val statusText = when {
                nowMillis in primary.startMillis until primary.endMillis -> {
                    val left = ((primary.endMillis - nowMillis) / 60_000L).toInt().coerceAtLeast(1)
                    "${ScheduleClock.formatDurationMinutes(left)} left"
                }
                nowMillis < primary.startMillis -> {
                    val until = ((primary.startMillis - nowMillis) / 60_000L).toInt().coerceAtLeast(1)
                    "Starts in ${ScheduleClock.formatDurationMinutes(until)}"
                }
                else -> "Completed today"
            }

            val heroSubtitle = if (isTeacher) {
                listOfNotNull(
                    primary.paper.code.takeIf { it.isNotBlank() },
                    primary.classLabels.takeIf { it.isNotEmpty() }?.joinToString(", ")
                ).joinToString(" · ")
            } else {
                listOfNotNull(
                    primary.paper.code.takeIf { it.isNotBlank() },
                    primary.paper.teacher.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
            }

            val rows = buildList {
                todayPapers.filter { it !== primary }.forEach { extra ->
                    add(
                        WidgetUpcomingRow(
                            title = extra.paper.title.ifBlank { extra.paper.code },
                            meta = listOfNotNull(extra.room.takeIf { it.isNotBlank() }, "Today").joinToString(" · "),
                            time = "${extra.paper.start} - ${extra.paper.end}"
                        )
                    )
                }
                remainingPapers.forEach { rem ->
                    add(
                        WidgetUpcomingRow(
                            title = rem.paper.title.ifBlank { rem.paper.code },
                            meta = listOfNotNull(rem.paper.start.takeIf { it.isNotBlank() }, rem.room.takeIf { it.isNotBlank() }).joinToString(" · "),
                            time = rem.dateLabel
                        )
                    )
                }
            }.take(4)

            return OrdinWidgetSnapshot(
                headerTitle = headerTitle,
                dateLabel = dateLabel,
                badge = "EXAM",
                statusText = statusText,
                heroTitle = primary.paper.title.ifBlank { primary.paper.code },
                heroSubtitle = heroSubtitle.ifBlank { "Published exam paper" },
                heroTime = "${primary.paper.start} - ${primary.paper.end}",
                heroRoom = primary.room,
                isHeroHighlighted = true,
                campusNoticeText = campusNoticeText,
                upcomingHeading = if (rows.isNotEmpty()) "Remaining papers (${remainingPapers.size})" else "",
                upcomingRows = rows,
                nextRefreshAtMillis = nextRefresh
            )
        }

        val nextPaper = remainingPapers.firstOrNull()
        val subtitle = if (nextPaper != null) {
            "Next: ${nextPaper.paper.title.ifBlank { nextPaper.paper.code }} (${nextPaper.dateLabel})"
        } else if (isTeacher) {
            "No exam duty scheduled during this exam period."
        } else {
            "No remaining papers."
        }

        return OrdinWidgetSnapshot(
            headerTitle = headerTitle,
            dateLabel = dateLabel,
            badge = "EXAM",
            statusText = if (remainingPapers.isNotEmpty()) {
                "${remainingPapers.size} paper${if (remainingPapers.size == 1) "" else "s"} left"
            } else {
                "Exam period"
            },
            heroTitle = emptyTodayTitle,
            heroSubtitle = subtitle,
            heroTime = "",
            heroRoom = "",
            isHeroHighlighted = false,
            campusNoticeText = campusNoticeText,
            upcomingHeading = if (remainingPapers.isNotEmpty()) "Remaining papers (${remainingPapers.size})" else "",
            upcomingRows = remainingPapers.take(4).map { rem ->
                WidgetUpcomingRow(
                    title = rem.paper.title.ifBlank { rem.paper.code },
                    meta = listOfNotNull(rem.paper.start.takeIf { it.isNotBlank() }, rem.room.takeIf { it.isNotBlank() }).joinToString(" · "),
                    time = rem.dateLabel
                )
            },
            nextRefreshAtMillis = computeNextMidnightMillis(nowMillis)
        )
    }

    private fun Lecture.toUpcomingRow(): WidgetUpcomingRow {
        return WidgetUpcomingRow(
            title = subject,
            meta = listOfNotNull(room?.takeIf { it.isNotBlank() }, teacher?.takeIf { it.isNotBlank() }).joinToString(" · "),
            time = "$start - $end"
        )
    }

    private fun TeacherLecture.toUpcomingRow(): WidgetUpcomingRow {
        val classesText = classLabels.joinToString(", ") { FormatUtils.formatReadableClassLabel(it) }
        return WidgetUpcomingRow(
            title = subject,
            meta = listOfNotNull(room?.takeIf { it.isNotBlank() }, classesText.takeIf { it.isNotBlank() }).joinToString(" · "),
            time = "$start - $end"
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

    fun computeNextBoundaryRefresh(nowMillis: Long, boundaryTimeStrings: List<String>): Long {
        val cal = ScheduleClock.getKarachiCalendar(nowMillis)
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val nextBoundaryMin = boundaryTimeStrings
            .map { ScheduleClock.parseMinutes(it) }
            .filter { it > nowMin }
            .minOrNull()

        val fallbackMillis = nowMillis + 15 * 60_000L
        if (nextBoundaryMin == null) {
            return minOf(fallbackMillis, computeNextMidnightMillis(nowMillis))
        }

        val boundaryCal = ScheduleClock.getKarachiCalendar(nowMillis).apply {
            set(Calendar.HOUR_OF_DAY, nextBoundaryMin / 60)
            set(Calendar.MINUTE, nextBoundaryMin % 60)
            set(Calendar.SECOND, 2)
            set(Calendar.MILLISECOND, 0)
        }
        val candidate = boundaryCal.timeInMillis
        return if (candidate > nowMillis) minOf(candidate, fallbackMillis) else fallbackMillis
    }

    private fun computeNextMidnightMillis(nowMillis: Long): Long {
        val cal = ScheduleClock.getKarachiCalendar(nowMillis).apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 1)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }
}
