package com.example.notifications

import com.example.model.ExamClassSchedule
import com.example.model.ExamPaperDisplay
import com.example.model.HolidayItem
import com.example.model.Lecture
import com.example.model.TeacherIndex
import com.example.model.TimetableData
import com.example.model.UserProfile
import com.example.util.ExamScheduleEngine
import com.example.util.HolidayEngine
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object NotificationScheduler {

    private val karachiTimeZone: TimeZone = TimeZone.getTimeZone("Asia/Karachi")

    fun buildSchedule(
        data: TimetableData?,
        classId: String?,
        settings: NotificationSettings,
        nowCalendar: Calendar,
        horizonDays: Int = 7,
        teacherIndex: TeacherIndex? = null,
        examSchedule: ExamClassSchedule? = null,
        classesContinueDuringExams: Boolean = false,
        examPauseDateBoundsOverride: Pair<String, String>? = null,
        teacherExamPapers: List<ExamPaperDisplay> = emptyList(),
        holidays: List<HolidayItem> = emptyList(),
        studentProfile: UserProfile.Student? = null
    ): List<ScheduledNotification> {
        if (!settings.enabled || classId.isNullOrBlank()) {
            return emptyList()
        }

        val result = mutableListOf<ScheduledNotification>()

        val baseCal = Calendar.getInstance(karachiTimeZone).apply {
            timeInMillis = nowCalendar.timeInMillis
        }

        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = karachiTimeZone
        }
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
            timeZone = karachiTimeZone
        }
        val dayNameFormat = SimpleDateFormat("EEEE", Locale.US).apply {
            timeZone = karachiTimeZone
        }

        // Resolve exam period bounds [firstExamDate .. lastExamDate] using the same shared
        // ExamScheduleEngine logic used by the Home screen and widget.
        val examFirstDate: String?
        val examLastDate: String?
        if (examPauseDateBoundsOverride != null) {
            examFirstDate = examPauseDateBoundsOverride.first
            examLastDate = examPauseDateBoundsOverride.second
        } else if (examSchedule != null && examSchedule.papers.isNotEmpty()) {
            examFirstDate = examSchedule.papers.minOf { it.date }
            examLastDate = examSchedule.papers.maxOf { it.date }
        } else {
            examFirstDate = null
            examLastDate = null
        }

        if (data != null) {
            val isTeacherTarget = classId.startsWith("teacher:")
            val resolvedStudentClass = if (!isTeacherTarget) {
                data.classes.firstOrNull {
                    it.id.equals(classId, ignoreCase = true) ||
                        it.label.equals(classId, ignoreCase = true)
                }
            } else {
                null
            }

            for (dayOffset in 0 until horizonDays) {
                val dayCal = (baseCal.clone() as Calendar).apply {
                    add(Calendar.DAY_OF_YEAR, dayOffset)
                }

                val dateStr = dateFormat.format(dayCal.time)
                val dayName = dayNameFormat.format(dayCal.time)

                // Pause all lecture reminders & morning summary for any date in the exam period
                // using the single shared ExamScheduleEngine function.
                val isDatePausedForExams = if (examPauseDateBoundsOverride != null) {
                    // Backward-compatible override where second may be either lastExamDate (inclusive)
                    // or firstClassDayAfterExams (exclusive when strictly greater than last exam date).
                    !classesContinueDuringExams &&
                        examFirstDate != null &&
                        examLastDate != null &&
                        (ExamScheduleEngine.isDateInExamPeriod(dateStr, examFirstDate, examLastDate) &&
                            dateStr != examPauseDateBoundsOverride.second ||
                            (examSchedule != null && ExamScheduleEngine.shouldSuppressLecturesOnDate(
                                dateKey = dateStr,
                                firstExamDate = examSchedule.papers.minOfOrNull { it.date },
                                lastExamDate = examSchedule.papers.maxOfOrNull { it.date },
                                classesContinueDuringExams = classesContinueDuringExams
                            )))
                } else {
                    ExamScheduleEngine.shouldSuppressLecturesOnDate(
                        dateKey = dateStr,
                        firstExamDate = examFirstDate,
                        lastExamDate = examLastDate,
                        classesContinueDuringExams = classesContinueDuringExams
                    )
                }
                if (isDatePausedForExams) {
                    continue
                }

                // Pause student lecture reminders & morning summary on dates covered by an active holiday
                if (!isTeacherTarget && holidays.isNotEmpty()) {
                    val isStudentHoliday = if (studentProfile != null || resolvedStudentClass != null) {
                        HolidayEngine.findHolidaysForStudentOnDate(
                            holidays = holidays,
                            student = studentProfile,
                            classInfo = resolvedStudentClass,
                            dateKey = dateStr
                        ).isNotEmpty()
                    } else {
                        HolidayEngine.findHolidaysForClassOnDate(
                            holidays = holidays,
                            classInfo = null,
                            fallbackLabel = classId,
                            dateKey = dateStr
                        ).isNotEmpty()
                    }
                    if (isStudentHoliday) {
                        continue
                    }
                }

                val lectures = getLecturesForClassAndDay(
                    data = data,
                    classId = classId,
                    dayName = dayName,
                    dateStr = dateStr,
                    teacherIndex = teacherIndex,
                    holidays = holidays
                )
                if (lectures.isEmpty()) continue

                // 1. Lecture Reminders
                var scheduledLectureCountForDay = 0
                for (lecture in lectures) {
                    val (startHour, startMinute) = parseTime(lecture.start) ?: continue
                    val (endHour, endMinute) = parseTime(lecture.end) ?: Pair(startHour + 1, startMinute)

                    val lectureStartCal = (dayCal.clone() as Calendar).apply {
                        set(Calendar.HOUR_OF_DAY, startHour)
                        set(Calendar.MINUTE, startMinute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }

                    val fireAtCal = (lectureStartCal.clone() as Calendar).apply {
                        add(Calendar.MINUTE, -settings.leadMinutes)
                    }

                    val fireAtMillis = fireAtCal.timeInMillis
                    if (fireAtMillis <= baseCal.timeInMillis) {
                        continue
                    }

                    val notificationId = generateDeterministicId(dateStr, lecture.start, classId)
                    val lectureKey = "$dateStr|$classId|${lecture.start}"

                    val title = "Next lecture in ${settings.leadMinutes} min"
                    val body = formatLectureNotificationBody(lecture, startHour, startMinute, endHour, endMinute)

                    result.add(
                        ScheduledNotification(
                            id = notificationId,
                            fireAtMillis = fireAtMillis,
                            fireAtIso = isoFormat.format(Date(fireAtMillis)),
                            title = title,
                            body = body,
                            lectureKey = lectureKey,
                            type = NotificationType.LECTURE_REMINDER
                        )
                    )
                    scheduledLectureCountForDay++
                }

                // 2. Morning Summary Notification (if enabled and classes are not paused on this day)
                if (settings.morningSummaryEnabled && scheduledLectureCountForDay > 0) {
                    val (summaryHour, summaryMinute) = parseTime(settings.morningSummaryTime) ?: Pair(7, 0)
                    val summaryCal = (dayCal.clone() as Calendar).apply {
                        set(Calendar.HOUR_OF_DAY, summaryHour)
                        set(Calendar.MINUTE, summaryMinute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }

                    val summaryMillis = summaryCal.timeInMillis
                    if (summaryMillis > baseCal.timeInMillis) {
                        val firstLecture = lectures.minByOrNull { parseMinutes(it.start) }
                        if (firstLecture != null) {
                            val roomFormatted = formatRoomText(firstLecture.room)
                            val summaryId = generateDeterministicId(dateStr, "morning_summary", classId)
                            val summaryKey = "$dateStr|$classId|morning_summary"
                            val summaryTitle = "Today's Schedule"
                            val summaryBody = "Today: ${lectures.size} lectures, first at ${firstLecture.start} in $roomFormatted"

                            result.add(
                                ScheduledNotification(
                                    id = summaryId,
                                    fireAtMillis = summaryMillis,
                                    fireAtIso = isoFormat.format(Date(summaryMillis)),
                                    title = summaryTitle,
                                    body = summaryBody,
                                    lectureKey = summaryKey,
                                    type = NotificationType.MORNING_SUMMARY
                                )
                            )
                        }
                    }
                }
            }
        }

        // 3. Exam Reminders (18:00 day before each paper + 1 hour before each paper)
        if (examSchedule != null && examSchedule.papers.isNotEmpty()) {
            result.addAll(
                buildExamReminders(
                    examSchedule = examSchedule,
                    classId = classId,
                    nowMillis = baseCal.timeInMillis
                )
            )
        } else if (teacherExamPapers.isNotEmpty()) {
            result.addAll(
                buildTeacherExamReminders(
                    teacherExamPapers = teacherExamPapers,
                    classId = classId,
                    nowMillis = baseCal.timeInMillis
                )
            )
        }

        return result.sortedBy { it.fireAtMillis }
    }

    fun buildExamReminders(
        examSchedule: ExamClassSchedule,
        classId: String,
        nowMillis: Long
    ): List<ScheduledNotification> {
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
            timeZone = karachiTimeZone
        }
        val roomFormatted = formatRoomText(examSchedule.room)
        val reminders = mutableListOf<ScheduledNotification>()

        for (paper in examSchedule.papers) {
            val paperStartMillis = ExamScheduleEngine.toKarachiMillis(paper.date, paper.start)
            if (paperStartMillis <= 0L) continue

            val paperBody = "${paper.title} (${paper.code}) | ${paper.start} to ${paper.end} | Room $roomFormatted"

            // A) 18:00 PKT on the day before the paper
            val dayBeforeCal = Calendar.getInstance(karachiTimeZone).apply {
                timeInMillis = paperStartMillis
                add(Calendar.DAY_OF_YEAR, -1)
                set(Calendar.HOUR_OF_DAY, 18)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val dayBeforeMillis = dayBeforeCal.timeInMillis
            if (dayBeforeMillis > nowMillis) {
                val tag = "exam_day_before_${paper.code}_${paper.start}"
                reminders.add(
                    ScheduledNotification(
                        id = generateDeterministicId(paper.date, tag, classId),
                        fireAtMillis = dayBeforeMillis,
                        fireAtIso = isoFormat.format(Date(dayBeforeMillis)),
                        title = "Exam tomorrow: ${paper.title}",
                        body = paperBody,
                        lectureKey = "${paper.date}|$classId|$tag",
                        type = NotificationType.EXAM_DAY_BEFORE
                    )
                )
            }

            // B) 1 hour before the paper start time
            val oneHourBeforeMillis = paperStartMillis - 60L * 60L * 1000L
            if (oneHourBeforeMillis > nowMillis) {
                val tag = "exam_1h_${paper.code}_${paper.start}"
                reminders.add(
                    ScheduledNotification(
                        id = generateDeterministicId(paper.date, tag, classId),
                        fireAtMillis = oneHourBeforeMillis,
                        fireAtIso = isoFormat.format(Date(oneHourBeforeMillis)),
                        title = "Exam in 1 hour: ${paper.title}",
                        body = paperBody,
                        lectureKey = "${paper.date}|$classId|$tag",
                        type = NotificationType.EXAM_ONE_HOUR_BEFORE
                    )
                )
            }
        }

        return reminders.sortedBy { it.fireAtMillis }
    }

    fun buildTeacherExamReminders(
        teacherExamPapers: List<ExamPaperDisplay>,
        classId: String,
        nowMillis: Long
    ): List<ScheduledNotification> {
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
            timeZone = karachiTimeZone
        }
        val reminders = mutableListOf<ScheduledNotification>()

        for (paperDisplay in teacherExamPapers) {
            val paper = paperDisplay.paper
            val paperStartMillis = ExamScheduleEngine.toKarachiMillis(paper.date, paper.start)
            if (paperStartMillis <= 0L) continue

            val roomFormatted = formatRoomText(paperDisplay.room)
            val classesSuffix = if (paperDisplay.classLabels.isNotEmpty()) {
                " | ${paperDisplay.classLabels.joinToString(", ")}"
            } else {
                ""
            }
            val paperBody = "${paper.title} (${paper.code}) | ${paper.start} to ${paper.end} | Room $roomFormatted$classesSuffix"

            // A) 18:00 PKT on the day before the paper
            val dayBeforeCal = Calendar.getInstance(karachiTimeZone).apply {
                timeInMillis = paperStartMillis
                add(Calendar.DAY_OF_YEAR, -1)
                set(Calendar.HOUR_OF_DAY, 18)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val dayBeforeMillis = dayBeforeCal.timeInMillis
            if (dayBeforeMillis > nowMillis) {
                val tag = "teacher_exam_day_before_${paper.code}_${paper.start}_${paperDisplay.room}"
                reminders.add(
                    ScheduledNotification(
                        id = generateDeterministicId(paper.date, tag, classId),
                        fireAtMillis = dayBeforeMillis,
                        fireAtIso = isoFormat.format(Date(dayBeforeMillis)),
                        title = "Exam tomorrow: ${paper.title}",
                        body = paperBody,
                        lectureKey = "${paper.date}|$classId|$tag",
                        type = NotificationType.EXAM_DAY_BEFORE
                    )
                )
            }

            // B) 1 hour before the paper start time
            val oneHourBeforeMillis = paperStartMillis - 60L * 60L * 1000L
            if (oneHourBeforeMillis > nowMillis) {
                val tag = "teacher_exam_1h_${paper.code}_${paper.start}_${paperDisplay.room}"
                reminders.add(
                    ScheduledNotification(
                        id = generateDeterministicId(paper.date, tag, classId),
                        fireAtMillis = oneHourBeforeMillis,
                        fireAtIso = isoFormat.format(Date(oneHourBeforeMillis)),
                        title = "Exam in 1 hour: ${paper.title}",
                        body = paperBody,
                        lectureKey = "${paper.date}|$classId|$tag",
                        type = NotificationType.EXAM_ONE_HOUR_BEFORE
                    )
                )
            }
        }

        return reminders.sortedBy { it.fireAtMillis }
    }

    private fun getLecturesForClassAndDay(
        data: TimetableData,
        classId: String,
        dayName: String,
        dateStr: String,
        teacherIndex: TeacherIndex?,
        holidays: List<HolidayItem>
    ): List<Lecture> {
        if (classId.startsWith("teacher:")) {
            val teacherKey = classId.removePrefix("teacher:")
            val rawTeacherLecs = teacherIndex?.byTeacher?.get(teacherKey)?.get(dayName) ?: emptyList()
            val teacherLecs = if (holidays.isNotEmpty() && rawTeacherLecs.isNotEmpty()) {
                HolidayEngine.filterTeacherLecturesForDate(
                    holidays = holidays,
                    lectures = rawTeacherLecs,
                    allClasses = data.classes,
                    dateKey = dateStr
                ).visibleLectures
            } else {
                rawTeacherLecs
            }
            val teacherName = teacherIndex?.teachers?.find { it.key == teacherKey }?.name ?: teacherKey
            return teacherLecs.map { tLec ->
                Lecture(
                    start = tLec.start,
                    end = tLec.end,
                    subject = tLec.subject,
                    code = tLec.code,
                    type = tLec.type,
                    teacher = teacherName,
                    teacherKey = teacherKey,
                    room = tLec.room,
                    raw = tLec.classLabels.joinToString(", ") { com.example.util.FormatUtils.formatReadableClassLabel(it) }
                )
            }
        }

        val classMap = data.timetable[classId] ?: return emptyList()
        val key = classMap.keys.find { it.equals(dayName, ignoreCase = true) } ?: return emptyList()
        return classMap[key] ?: emptyList()
    }

    fun formatLectureNotificationBody(
        lecture: Lecture,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int
    ): String {
        val typeSuffix = if (!lecture.type.isNullOrBlank()) " (${lecture.type})" else ""
        val subjectWithType = "${lecture.subject}$typeSuffix"

        val roomFormatted = formatRoomText(lecture.room)

        val teacherFormatted = if (!lecture.teacher.isNullOrBlank()) {
            lecture.teacher
        } else {
            "Teacher not announced"
        }

        val timeRangeFormatted = String.format(
            Locale.US,
            "%02d:%02d to %02d:%02d",
            startHour,
            startMinute,
            endHour,
            endMinute
        )

        return "$subjectWithType | Room $roomFormatted | $teacherFormatted | $timeRangeFormatted"
    }

    fun formatRoomText(room: String?): String {
        return when {
            room.isNullOrBlank() -> "Room not assigned yet"
            room.equals("CL", ignoreCase = true) -> "Computer Lab (CL)"
            else -> room
        }
    }

    fun generateDeterministicId(dateStr: String, startOrTag: String, classId: String): Int {
        val raw = "$dateStr|$classId|$startOrTag"
        return (raw.hashCode() and 0x7FFFFFFF)
    }

    private fun parseTime(time: String): Pair<Int, Int>? {
        return try {
            val parts = time.trim().split(":")
            Pair(parts[0].toInt(), parts[1].toInt())
        } catch (_: Exception) {
            null
        }
    }

    private fun parseMinutes(time: String): Int {
        val parsed = parseTime(time) ?: return 0
        return parsed.first * 60 + parsed.second
    }
}
