package com.example.util

import com.example.BuildConfig
import com.example.data.DepartmentsData
import com.example.model.DisplayDateScheduleMode
import com.example.model.ExamClassSchedule
import com.example.model.ExamDateSheet
import com.example.model.ExamDateViewContent
import com.example.model.ExamDayStripItem
import com.example.model.ExamPaper
import com.example.model.ExamPaperDisplay
import com.example.model.ExamPhase
import com.example.model.ExamValidationResult
import com.example.model.HomeWeekStrip
import com.example.model.NextSchedulePreview
import com.example.model.StudentExamUiState
import com.example.model.TeacherExamUiState
import com.example.model.UserProfile
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure Asia/Karachi exam schedule evaluation, class matching, JSON validation,
 * and debug-only clock override (strictly disabled in release builds).
 */
object ExamScheduleEngine {

    const val STARRED_PAPER_NOTE = "Marked * on the date sheet. Check if it applies to you."
    const val NOT_PUBLISHED_NOTE = "Date sheet not published yet"
    const val WEEK_PAUSED_LINE = "Classes are paused for exams"
    const val COUNTDOWN_WINDOW_DAYS = 14

    private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val TIME_REGEX = Regex("^\\d{2}:\\d{2}$")
    private val KARACHI_TZ: TimeZone = ScheduleClock.KARACHI_TZ

    @Volatile
    private var debugClockOverrideMillis: Long? = null

    /**
     * Returns current epoch millis, honoring debug overrides ONLY in debug builds.
     * In release builds BuildConfig.DEBUG is false and system time is always used.
     */
    fun nowMillis(): Long {
        return if (BuildConfig.DEBUG) {
            debugClockOverrideMillis ?: System.currentTimeMillis()
        } else {
            System.currentTimeMillis()
        }
    }

    /**
     * Temporary debug-only date override used during development and automated tests.
     * No-op in release builds.
     */
    fun setDebugNowMillis(millis: Long?) {
        if (BuildConfig.DEBUG) {
            debugClockOverrideMillis = millis
        }
    }

    fun getDebugNowMillis(): Long? {
        return if (BuildConfig.DEBUG) debugClockOverrideMillis else null
    }

    fun toKarachiMillis(dateStr: String, timeStr: String): Long {
        val dateParts = dateStr.trim().split("-")
        val timeParts = timeStr.trim().split(":")
        if (dateParts.size != 3 || timeParts.size != 2) return -1L
        val year = dateParts[0].toIntOrNull() ?: return -1L
        val month = dateParts[1].toIntOrNull() ?: return -1L
        val day = dateParts[2].toIntOrNull() ?: return -1L
        val hour = timeParts[0].toIntOrNull() ?: return -1L
        val minute = timeParts[1].toIntOrNull() ?: return -1L
        if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59) return -1L

        val cal = Calendar.getInstance(KARACHI_TZ).apply {
            isLenient = false
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return try {
            cal.timeInMillis
        } catch (_: Exception) {
            -1L
        }
    }

    fun calendarDaysBetween(fromDateStr: String, toDateStr: String): Int {
        val fromUtc = toUtcDayNumber(fromDateStr) ?: return 0
        val toUtc = toUtcDayNumber(toDateStr) ?: return 0
        return (toUtc - fromUtc).toInt()
    }

    private fun toUtcDayNumber(dateStr: String): Long? {
        val parts = dateStr.trim().split("-")
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            isLenient = false
            clear()
            set(Calendar.YEAR, y)
            set(Calendar.MONTH, m - 1)
            set(Calendar.DAY_OF_MONTH, d)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return try {
            cal.timeInMillis / 86_400_000L
        } catch (_: Exception) {
            null
        }
    }

    fun formatDateLabel(dateStr: String): String {
        val millis = toKarachiMillis(dateStr, "12:00")
        if (millis < 0L) return dateStr
        val fmt = SimpleDateFormat("EEE, d MMM", Locale.US).apply {
            timeZone = KARACHI_TZ
        }
        return fmt.format(Date(millis))
    }

    fun formatFullDateHeader(dateStr: String): String {
        val millis = toKarachiMillis(dateStr, "12:00")
        if (millis < 0L) return dateStr
        val fmt = SimpleDateFormat("EEEE, d MMM yyyy", Locale.US).apply {
            timeZone = KARACHI_TZ
        }
        return fmt.format(Date(millis))
    }

    fun formatClassesResumeLabel(resumeDateKey: String): String {
        val millis = toKarachiMillis(resumeDateKey, "12:00")
        if (millis < 0L) return "Classes resume $resumeDateKey"
        val fmt = SimpleDateFormat("EEEE, d MMM", Locale.US).apply {
            timeZone = KARACHI_TZ
        }
        return "Classes resume ${fmt.format(Date(millis))}"
    }

    /**
     * Returns the first teaching day (Monday-Friday) strictly after [lastExamDate].
     * If the day after [lastExamDate] is Saturday or Sunday, returns the following Monday.
     */
    fun firstClassDayAfter(lastExamDate: String): String? {
        return nextTeachingWeekdayAfter(lastExamDate)
    }

    /**
     * Returns the next teaching weekday (Monday-Friday) strictly after [dateKey] ("yyyy-MM-dd").
     * Skips Saturday and Sunday.
     */
    fun nextTeachingWeekdayAfter(dateKey: String): String? {
        val ms = toKarachiMillis(dateKey, "12:00")
        if (ms < 0L) return null
        val cal = ScheduleClock.getKarachiCalendar(ms)
        cal.add(Calendar.DAY_OF_YEAR, 1)
        while (
            cal.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY ||
            cal.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY
        ) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = KARACHI_TZ }
        return fmt.format(cal.time)
    }

    fun dayNameForDate(dateKey: String): String {
        val ms = toKarachiMillis(dateKey, "12:00")
        if (ms < 0L) return "Monday"
        val fmt = SimpleDateFormat("EEEE", Locale.US).apply { timeZone = KARACHI_TZ }
        return fmt.format(Date(ms))
    }

    /**
     * Single shared predicate checking whether [dateKey] ("yyyy-MM-dd") falls inside the
     * inclusive exam period [firstExamDate .. lastExamDate].
     * Used by the banner, Home screen (student & teacher), next-day previews, widget, and notifications.
     */
    fun isDateInExamPeriod(
        dateKey: String,
        firstExamDate: String?,
        lastExamDate: String?
    ): Boolean {
        val first = firstExamDate?.trim().orEmpty()
        val last = lastExamDate?.trim().orEmpty()
        if (first.isBlank() || last.isBlank() || dateKey.isBlank()) return false
        return dateKey >= first && dateKey <= last
    }

    /**
     * Shared check used by NotificationScheduler so lecture reminders & morning summaries
     * are never scheduled for any date inside the exam period.
     */
    fun shouldSuppressLecturesOnDate(
        dateKey: String,
        firstExamDate: String?,
        lastExamDate: String?,
        classesContinueDuringExams: Boolean = false
    ): Boolean {
        if (classesContinueDuringExams) return false
        return isDateInExamPeriod(dateKey, firstExamDate, lastExamDate)
    }

    /**
     * Shared "next class day" calculation that checks exam mode FIRST.
     * Finds the next weekday (Mon-Fri) strictly after [fromDateKey]; if that weekday falls inside
     * [firstExamDate .. lastExamDate], returns [NextSchedulePreview.NextExam] (with the first
     * upcoming paper) or [NextSchedulePreview.NextExamPeriodNoPapers] instead of a regular class day.
     */
    fun resolveNextScheduleDay(
        fromDateKey: String,
        firstExamDate: String?,
        lastExamDate: String?,
        allPapers: List<ExamPaperDisplay>
    ): NextSchedulePreview {
        val nextWeekday = nextTeachingWeekdayAfter(fromDateKey)
            ?: return NextSchedulePreview.NextClassDay(fromDateKey, dayNameForDate(fromDateKey))
        if (isDateInExamPeriod(nextWeekday, firstExamDate, lastExamDate)) {
            val sortedPapers = allPapers.sortedWith(
                compareBy<ExamPaperDisplay> { it.paper.date }
                    .thenBy { ScheduleClock.parseMinutes(it.paper.start) }
            )
            val nextPaper = sortedPapers.firstOrNull { it.paper.date >= nextWeekday }
                ?: sortedPapers.firstOrNull { it.paper.date > fromDateKey }
            return if (nextPaper != null) {
                NextSchedulePreview.NextExam(
                    paper = nextPaper,
                    firstExamDate = firstExamDate!!
                )
            } else {
                NextSchedulePreview.NextExamPeriodNoPapers(
                    firstExamDate = firstExamDate!!
                )
            }
        }
        return NextSchedulePreview.NextClassDay(
            dateKey = nextWeekday,
            dayName = dayNameForDate(nextWeekday)
        )
    }

    /**
     * Single shared function deciding between ExamMode and ClassMode for ANY displayed date
     * [displayDateKey] ("yyyy-MM-dd"), not just today's date.
     * - If [displayDateKey] falls inside [firstExamDate .. lastExamDate]: returns [DisplayDateScheduleMode.ExamMode].
     * - Otherwise: returns [DisplayDateScheduleMode.ClassMode], with [examStartsNext] and
     *   [nextUpcomingExamPaper] populated via [resolveNextScheduleDay] so weekend / empty-day /
     *   "next class day" previews always check exam mode first.
     */
    fun resolveDisplayDateMode(
        displayDateKey: String,
        firstExamDate: String?,
        lastExamDate: String?,
        allPapers: List<ExamPaperDisplay>,
        nowMillis: Long = nowMillis()
    ): DisplayDateScheduleMode {
        val todayDate = ScheduleClock.getKarachiDateKey(nowMillis)
        val isToday = displayDateKey == todayDate
        val sortedPapers = allPapers.sortedWith(
            compareBy<ExamPaperDisplay> { it.paper.date }
                .thenBy { ScheduleClock.parseMinutes(it.paper.start) }
        )

        if (isDateInExamPeriod(displayDateKey, firstExamDate, lastExamDate)) {
            val papersOnDate = sortedPapers.filter { it.paper.date == displayDateKey }
            val remainingPapers = sortedPapers.filter { it.paper.date > displayDateKey }
            return DisplayDateScheduleMode.ExamMode(
                dateKey = displayDateKey,
                isToday = isToday,
                papersOnDate = papersOnDate,
                remainingPapers = remainingPapers,
                nextPaper = remainingPapers.firstOrNull()
            )
        }

        val dayName = dayNameForDate(displayDateKey)
        val isWeekend = dayName == "Saturday" || dayName == "Sunday"
        val nextPreview = resolveNextScheduleDay(
            fromDateKey = displayDateKey,
            firstExamDate = firstExamDate,
            lastExamDate = lastExamDate,
            allPapers = sortedPapers
        )
        val nextUpcomingPaper = (nextPreview as? NextSchedulePreview.NextExam)?.paper
        val examStartsNext = nextPreview is NextSchedulePreview.NextExam ||
            nextPreview is NextSchedulePreview.NextExamPeriodNoPapers

        return DisplayDateScheduleMode.ClassMode(
            dateKey = displayDateKey,
            dayName = dayName,
            isToday = isToday,
            isWeekend = isWeekend,
            nextUpcomingExamPaper = nextUpcomingPaper,
            examStartsNext = examStartsNext,
            firstExamDate = firstExamDate
        )
    }

    fun parseSemesterNumber(raw: String): Int? {
        val digits = raw.trim().takeWhile { it.isDigit() }
        return digits.toIntOrNull()
    }

    /**
     * Matches student's selected class by program, semester, and section (R, SS, SS1, SS2).
     * First Time ("regular") maps to "R". Second Time ("second") maps to "SS", "SS1", or "SS2".
     */
    fun matchClassSchedule(
        dateSheet: ExamDateSheet?,
        programCode: String,
        semester: Int,
        shift: String,
        section: String?
    ): ExamClassSchedule? {
        if (dateSheet == null) return null
        val targetProgram = programCode.trim().uppercase(Locale.US)
        val targetProgramSpaced = targetProgram.replace("_", " ")
        val normalizedShift = shift.trim().lowercase(Locale.US)
        val normalizedSection = section?.trim()?.uppercase(Locale.US).orEmpty()

        val targetSection = when {
            normalizedShift == "regular" || normalizedShift == "first" || normalizedShift == "r" -> {
                if (normalizedSection.isNotBlank()) normalizedSection else "R"
            }
            normalizedShift == "second" || normalizedShift == "ss" || normalizedShift == "afternoon" -> {
                when (normalizedSection) {
                    "SS1", "1" -> "SS1"
                    "SS2", "2" -> "SS2"
                    "SS", "" -> "SS"
                    else -> normalizedSection
                }
            }
            normalizedSection.isNotBlank() -> normalizedSection
            else -> "R"
        }

        val candidates = dateSheet.classes.filter { cls ->
            val clsProg = cls.program.trim().uppercase(Locale.US)
            (clsProg == targetProgram || clsProg == targetProgramSpaced) &&
                parseSemesterNumber(cls.semester) == semester
        }
        if (candidates.isEmpty()) return null

        return candidates.firstOrNull {
            it.section.trim().uppercase(Locale.US) == targetSection
        } ?: if (normalizedShift == "regular" || normalizedShift == "first" || normalizedShift == "r") {
            candidates.firstOrNull { it.section.trim().equals("R", ignoreCase = true) || it.section.isBlank() }
        } else {
            null
        }
    }

    fun evaluate(
        dateSheet: ExamDateSheet?,
        student: UserProfile.Student?,
        nowMillis: Long = nowMillis(),
        classesContinueDuringExams: Boolean = false
    ): StudentExamUiState {
        if (dateSheet == null || student == null || dateSheet.classes.isEmpty()) {
            return StudentExamUiState(
                phase = ExamPhase.NORMAL,
                classesContinueDuringExams = classesContinueDuringExams
            )
        }

        val todayDate = ScheduleClock.getKarachiDateKey(nowMillis)
        val matched = matchClassSchedule(
            dateSheet = dateSheet,
            programCode = student.programCode,
            semester = student.semester,
            shift = student.shift,
            section = student.section
        )

        if (matched == null) {
            return StudentExamUiState(
                phase = ExamPhase.NORMAL,
                dateSheetTitle = dateSheet.title,
                classesContinueDuringExams = classesContinueDuringExams,
                showNotPublishedNote = false,
                showWeekPausedBanner = false
            )
        }

        val sortedPapers = matched.papers.sortedWith(
            compareBy<ExamPaper> { it.date }
                .thenBy { ScheduleClock.parseMinutes(it.start) }
        )
        if (sortedPapers.isEmpty()) {
            return StudentExamUiState(
                phase = ExamPhase.NORMAL,
                dateSheetTitle = dateSheet.title,
                classesContinueDuringExams = classesContinueDuringExams,
                showNotPublishedNote = false,
                showWeekPausedBanner = false
            )
        }

        val allDisplay = sortedPapers.map { paper ->
            val startMs = toKarachiMillis(paper.date, paper.start)
            val endMs = toKarachiMillis(paper.date, paper.end)
            ExamPaperDisplay(
                paper = paper,
                room = paper.room?.takeIf { it.isNotBlank() } ?: matched.room,
                startMillis = startMs,
                endMillis = endMs,
                isRunningNow = startMs > 0L && endMs > startMs && nowMillis in startMs until endMs,
                dateLabel = formatDateLabel(paper.date)
            )
        }

        val firstDate = sortedPapers.first().date
        val lastDate = sortedPapers.last().date
        val firstClassAfter = firstClassDayAfter(lastDate)
        val daysUntilFirst = calendarDaysBetween(todayDate, firstDate)

        // From the day after the last paper -> back to normal class mode automatically.
        // If today falls on the weekend bridge between lastDate and firstClassAfter (e.g. Sat/Sun after Friday last paper),
        // show "Classes resume Monday, [date]" and that Monday's lectures.
        if (todayDate > lastDate) {
            val resumeLabel = if (firstClassAfter != null && todayDate < firstClassAfter) {
                formatClassesResumeLabel(firstClassAfter)
            } else {
                null
            }
            return StudentExamUiState(
                phase = ExamPhase.NORMAL,
                dateSheetTitle = dateSheet.title,
                classSchedule = matched,
                firstExamDate = firstDate,
                lastExamDate = lastDate,
                firstClassDayAfterExams = firstClassAfter,
                classesResumeLabel = resumeLabel,
                allClassPapers = allDisplay,
                classesContinueDuringExams = classesContinueDuringExams
            )
        }

        // More than 14 days before the first paper -> normal
        if (daysUntilFirst > COUNTDOWN_WINDOW_DAYS) {
            return StudentExamUiState(
                phase = ExamPhase.NORMAL,
                dateSheetTitle = dateSheet.title,
                classSchedule = matched,
                daysUntilStart = daysUntilFirst,
                firstExamDate = firstDate,
                lastExamDate = lastDate,
                firstClassDayAfterExams = firstClassAfter,
                allClassPapers = allDisplay,
                classesContinueDuringExams = classesContinueDuringExams
            )
        }

        // 1..14 days before the first paper -> countdown banner + normal lectures
        if (daysUntilFirst in 1..COUNTDOWN_WINDOW_DAYS) {
            val label = if (daysUntilFirst == 1) {
                "Exams start tomorrow"
            } else {
                "Exams start in $daysUntilFirst days"
            }
            return StudentExamUiState(
                phase = ExamPhase.COUNTDOWN,
                dateSheetTitle = dateSheet.title,
                classSchedule = matched,
                daysUntilStart = daysUntilFirst,
                countdownLabel = label,
                firstExamDate = firstDate,
                lastExamDate = lastDate,
                firstClassDayAfterExams = firstClassAfter,
                allClassPapers = allDisplay,
                classesContinueDuringExams = classesContinueDuringExams
            )
        }

        // Active exam window: from first paper day (00:00) until last paper ends
        val upcoming = allDisplay.filter { it.endMillis > nowMillis }
        val next = upcoming.firstOrNull()
        val remaining = if (upcoming.size > 1) upcoming.drop(1) else emptyList()
        val dayStrip = buildExamDayStrip(
            papers = sortedPapers,
            todayDate = todayDate,
            firstExamDate = firstDate,
            lastExamDate = lastDate
        )

        return StudentExamUiState(
            phase = ExamPhase.ACTIVE,
            dateSheetTitle = dateSheet.title,
            classSchedule = matched,
            daysUntilStart = 0,
            firstExamDate = firstDate,
            lastExamDate = lastDate,
            firstClassDayAfterExams = firstClassAfter,
            nextPaper = next,
            remainingPapers = remaining,
            allUpcomingPapers = upcoming,
            allClassPapers = allDisplay,
            dayStripItems = dayStrip,
            classesContinueDuringExams = classesContinueDuringExams,
            showNotPublishedNote = false,
            showWeekPausedBanner = !classesContinueDuringExams
        )
    }

    /**
     * Resolves what the Home page should render for any [selectedDateKey] during active exams:
     * - If [selectedDateKey] is strictly after [StudentExamUiState.lastExamDate], returns
     *   [ExamDateViewContent.PostExamClassDay] so Home displays the normal class timetable for that weekday.
     * - Otherwise (inside the exam period), returns [ExamDateViewContent.ExamDay] with:
     *   - featuredPapers: the paper(s) on [selectedDateKey] (0 if none, 1 or 2+ if scheduled that day)
     *   - remainingPapers: every paper strictly after [selectedDateKey] in date and time order.
     */
    fun resolveDateView(
        state: StudentExamUiState,
        selectedDateKey: String,
        nowMillis: Long = nowMillis()
    ): ExamDateViewContent {
        val mode = resolveDisplayDateMode(
            displayDateKey = selectedDateKey,
            firstExamDate = state.firstExamDate,
            lastExamDate = state.lastExamDate,
            allPapers = state.allClassPapers,
            nowMillis = nowMillis
        )
        return when (mode) {
            is DisplayDateScheduleMode.ExamMode -> ExamDateViewContent.ExamDay(
                dateKey = mode.dateKey,
                isToday = mode.isToday,
                featuredPapers = mode.papersOnDate,
                remainingPapers = mode.remainingPapers
            )
            is DisplayDateScheduleMode.ClassMode -> ExamDateViewContent.PostExamClassDay(
                dateKey = mode.dateKey,
                dayName = mode.dayName,
                isToday = mode.isToday
            )
        }
    }

    /**
     * Determines whether a weekend date (Saturday or Sunday) should be visible in the Home date selector:
     * - Inside the exam period: ONLY if the selected class or teacher actually has a paper on [dateKey].
     * - Outside the exam period: ONLY if the selected class or teacher actually has a lecture on that day.
     */
    fun shouldShowWeekendDate(
        dateKey: String,
        firstExamDate: String?,
        lastExamDate: String?,
        paperDateKeys: Set<String>,
        hasLectureOnDay: (String) -> Boolean
    ): Boolean {
        val dayName = dayNameForDate(dateKey)
        if (dayName != "Saturday" && dayName != "Sunday") return true
        return if (isDateInExamPeriod(dateKey, firstExamDate, lastExamDate)) {
            dateKey in paperDateKeys
        } else {
            hasLectureOnDay(dayName)
        }
    }

    /**
     * Resolves the default selected date ("yyyy-MM-dd") on the Home screen:
     * - Monday to Friday: today's date.
     * - Saturday or Sunday WITH a scheduled lecture (normal week) or exam paper (during exams): today's date.
     * - Free Saturday or Sunday (no lecture and no paper): the coming Monday.
     */
    fun resolveHomeDefaultDateKey(
        todayDateKey: String,
        firstExamDate: String?,
        lastExamDate: String?,
        paperDateKeys: Set<String>,
        hasLectureOnDay: (String) -> Boolean
    ): String {
        val todayDay = dayNameForDate(todayDateKey)
        val isWeekend = todayDay == "Saturday" || todayDay == "Sunday"
        if (!isWeekend) return todayDateKey
        val showToday = shouldShowWeekendDate(
            dateKey = todayDateKey,
            firstExamDate = firstExamDate,
            lastExamDate = lastExamDate,
            paperDateKeys = paperDateKeys,
            hasLectureOnDay = hasLectureOnDay
        )
        if (showToday) return todayDateKey
        return nextTeachingWeekdayAfter(todayDateKey) ?: todayDateKey
    }

    /**
     * Builds the single-week fixed-row Home date selector for the week containing [selectedDateKey]
     * (or the default selected date when [selectedDateKey] is null).
     *
     * Rules:
     * - Shows one week at a time (Monday to Friday of the selected day's week).
     * - Includes Saturday or Sunday ONLY if the selected class or teacher has a lecture on that day
     *   in normal weeks, or a paper on that date during exams.
     * - On a free weekend (Saturday/Sunday with no lecture or paper), [HomeWeekStrip.defaultSelectedDateKey]
     *   is the coming Monday and the coming week is returned.
     */
    fun buildHomeWeekStrip(
        todayDateKey: String,
        selectedDateKey: String? = null,
        firstExamDate: String?,
        lastExamDate: String?,
        paperDateKeys: Set<String>,
        hasLectureOnDay: (String) -> Boolean,
        isHolidayOnDate: (String) -> Boolean = { false }
    ): HomeWeekStrip {
        val defaultDateKey = resolveHomeDefaultDateKey(
            todayDateKey = todayDateKey,
            firstExamDate = firstExamDate,
            lastExamDate = lastExamDate,
            paperDateKeys = paperDateKeys,
            hasLectureOnDay = hasLectureOnDay
        )
        val anchorDateKey = selectedDateKey?.takeIf { it.isNotBlank() } ?: defaultDateKey
        val mondayCal = mondayOfWeek(anchorDateKey) ?: return HomeWeekStrip(defaultDateKey, emptyList())

        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = KARACHI_TZ }
        val dayNameFmt = SimpleDateFormat("EEEE", Locale.US).apply { timeZone = KARACHI_TZ }
        val shortDayFmt = SimpleDateFormat("EEE", Locale.US).apply { timeZone = KARACHI_TZ }
        val monthShortFmt = SimpleDateFormat("MMM", Locale.US).apply { timeZone = KARACHI_TZ }

        val items = mutableListOf<ExamDayStripItem>()
        for (offset in 0..6) {
            val dayCal = (mondayCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }
            val dateKey = dateFmt.format(dayCal.time)
            val dayName = dayNameFmt.format(dayCal.time)
            val isWeekend = offset >= 5
            if (isWeekend && !shouldShowWeekendDate(
                    dateKey = dateKey,
                    firstExamDate = firstExamDate,
                    lastExamDate = lastExamDate,
                    paperDateKeys = paperDateKeys,
                    hasLectureOnDay = hasLectureOnDay
                )
            ) {
                continue
            }
            val isInExamPeriod = isDateInExamPeriod(dateKey, firstExamDate, lastExamDate)
            val isPostExam = !lastExamDate.isNullOrBlank() && dateKey > lastExamDate
            val hasExam = dateKey in paperDateKeys
            val isHoliday = !isInExamPeriod && isHolidayOnDate(dateKey)
            items.add(
                ExamDayStripItem(
                    dateKey = dateKey,
                    dayName = dayName,
                    shortDayName = shortDayFmt.format(dayCal.time),
                    dayOfMonth = dayCal.get(Calendar.DAY_OF_MONTH),
                    monthShort = monthShortFmt.format(dayCal.time),
                    isToday = dateKey == todayDateKey,
                    hasExam = hasExam,
                    showMonthBadge = false,
                    isPostExamClassDay = isPostExam,
                    isHoliday = isHoliday
                )
            )
        }
        return HomeWeekStrip(
            defaultSelectedDateKey = defaultDateKey,
            items = items
        )
    }

    /**
     * Builds the single-week Home Day Strip during active exams:
     * Shows one week at a time (same week as [selectedDateKey], or coming week on a free weekend),
     * always showing Mon-Fri and showing Saturday/Sunday only if a paper is scheduled on that date.
     */
    fun buildExamDayStrip(
        papers: List<ExamPaper>,
        todayDate: String,
        firstExamDate: String,
        lastExamDate: String,
        selectedDateKey: String? = null
    ): List<ExamDayStripItem> {
        val paperDateSet = papers.map { it.date }.toSet()
        val effectiveSelected = selectedDateKey ?: if (todayDate < firstExamDate) firstExamDate else null
        return buildHomeWeekStrip(
            todayDateKey = todayDate,
            selectedDateKey = effectiveSelected,
            firstExamDate = firstExamDate,
            lastExamDate = lastExamDate,
            paperDateKeys = paperDateSet,
            hasLectureOnDay = { false }
        ).items
    }

    private fun mondayOfWeek(dateStr: String): Calendar? {
        val ms = toKarachiMillis(dateStr, "12:00")
        if (ms < 0L) return null
        val cal = ScheduleClock.getKarachiCalendar(ms)
        val offset = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 0
            Calendar.TUESDAY -> 1
            Calendar.WEDNESDAY -> 2
            Calendar.THURSDAY -> 3
            Calendar.FRIDAY -> 4
            Calendar.SATURDAY -> 5
            Calendar.SUNDAY -> 6
            else -> 0
        }
        cal.add(Calendar.DAY_OF_YEAR, -offset)
        return cal
    }

    private fun fridayOfWeek(dateStr: String): Calendar? {
        val mon = mondayOfWeek(dateStr) ?: return null
        mon.add(Calendar.DAY_OF_YEAR, 4)
        return mon
    }

    fun papersForDate(state: StudentExamUiState, dateKey: String): List<ExamPaperDisplay> {
        return state.allClassPapers.filter { it.paper.date == dateKey }
    }

    private val TEACHER_TITLE_WORDS = setOf(
        "prof", "professor", "dr", "mr", "mrs", "ms", "miss", "engr", "sir", "madam", "ma'am", "maam"
    )
    private val MALE_TITLES = setOf("mr", "sir")
    private val FEMALE_TITLES = setOf("ms", "mrs", "miss", "madam", "ma'am", "maam")
    private val CO_TEACHER_SPLIT_REGEX = Regex("""[/&;,]""")

    private data class ParsedTeacherIdentity(
        val fullNormalized: String,
        val coreName: String,
        val genderHint: String?
    )

    private fun parseTeacherIdentity(raw: String): ParsedTeacherIdentity? {
        val cleaned = raw.trim()
            .replace("(", " ")
            .replace(")", " ")
            .replace("[", " ")
            .replace("]", " ")
            .replace(".", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .lowercase(Locale.US)

        if (cleaned.isBlank() || cleaned == "?" || cleaned == "tba" || cleaned == "teacher not announced") {
            return null
        }

        val tokens = cleaned.split(" ").filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null

        var idx = 0
        var genderHint: String? = null
        while (idx < tokens.size && tokens[idx] in TEACHER_TITLE_WORDS) {
            val t = tokens[idx]
            if (t in MALE_TITLES) genderHint = "m"
            else if (t in FEMALE_TITLES) genderHint = "f"
            idx++
        }

        val coreTokens = tokens.drop(idx)
        val coreName = coreTokens.joinToString(" ")
        if (coreName.isBlank()) return null

        return ParsedTeacherIdentity(
            fullNormalized = tokens.joinToString(" "),
            coreName = coreName,
            genderHint = genderHint
        )
    }

    /**
     * Matches two teacher name strings from the timetable and exam date sheet.
     * Ignores spacing, letter case, and dots in titles (e.g. "Dr Asma Rana" == "Dr. Asma Rana"),
     * supports co-teacher separators (/, &, ;, ,), and never matches two different people
     * on first name alone or conflicting gendered titles.
     */
    fun teacherNamesMatch(dateSheetTeacherCell: String, targetTeacherName: String): Boolean {
        val target = parseTeacherIdentity(targetTeacherName) ?: return false
        val segments = CO_TEACHER_SPLIT_REGEX.split(dateSheetTeacherCell)
        for (segment in segments) {
            val candidate = parseTeacherIdentity(segment) ?: continue
            if (candidate.fullNormalized == target.fullNormalized) {
                return true
            }
            if (candidate.coreName == target.coreName) {
                val conflictingGender = candidate.genderHint != null &&
                    target.genderHint != null &&
                    candidate.genderHint != target.genderHint
                if (!conflictingGender) {
                    return true
                }
            }
        }
        return false
    }

    fun resolveFacultiesFromNames(faculties: Set<String>, department: String?): Set<String> {
        val fromSet = faculties
            .mapNotNull { it.trim().takeIf(String::isNotBlank) }
            .map { DepartmentsData.normalizeFacultyName(it) }
            .toSet()
        if (fromSet.isNotEmpty()) return fromSet

        val dept = department?.trim()?.takeIf { it.isNotBlank() } ?: return emptySet()
        DepartmentsData.getFacultyByNameOrAlias(dept)?.let { return setOf(it.name) }
        val stripped = dept.lowercase(Locale.US).removePrefix("department of ").trim()
        DepartmentsData.ALL_FACULTIES.firstOrNull { fac ->
            fac.departments.any { d ->
                d.equals(dept, ignoreCase = true) || d.equals(stripped, ignoreCase = true)
            }
        }?.let { return setOf(it.name) }
        if (stripped.contains("computer science") || stripped.contains("cs & it") ||
            stripped.contains("dcsit") || stripped.contains("computing")
        ) {
            return setOf(DepartmentsData.FACULTY_COMPUTING.name)
        }
        return setOf(DepartmentsData.normalizeFacultyName(dept))
    }

    fun resolveExamClassFaculty(cls: ExamClassSchedule): String {
        val explicitFac = cls.faculty?.trim()?.takeIf { it.isNotBlank() }
        if (explicitFac != null) {
            return DepartmentsData.normalizeFacultyName(explicitFac)
        }
        val explicitDept = cls.department?.trim()?.takeIf { it.isNotBlank() }
        if (explicitDept != null) {
            resolveFacultiesFromNames(emptySet(), explicitDept).firstOrNull()?.let { return it }
        }
        val normProg = cls.program.trim().uppercase(Locale.US).replace(Regex("[\\s_-]+"), "")
        if (normProg.isNotBlank()) {
            DepartmentsData.ALL_FACULTIES.firstOrNull { fac ->
                fac.programs.any { prog ->
                    val normCode = prog.code.trim().uppercase(Locale.US).replace(Regex("[\\s_-]+"), "")
                    val normSheet = prog.sheetCode?.trim()?.uppercase(Locale.US)?.replace(Regex("[\\s_-]+"), "")
                    normProg == normCode || (normSheet != null && normProg == normSheet)
                }
            }?.let { return it.name }

            val upperProg = cls.program.trim().uppercase(Locale.US)
            DepartmentsData.ALL_FACULTIES.firstOrNull { fac ->
                fac.departments.any { dept ->
                    val token = dept.uppercase(Locale.US).split(" ").firstOrNull().orEmpty()
                    token.length >= 4 && upperProg.contains(token)
                }
            }?.let { return it.name }
        }
        return DepartmentsData.FACULTY_COMPUTING.name
    }

    fun formatExamClassLabel(cls: ExamClassSchedule): String {
        val prog = FormatUtils.formatCompactProgramLabel(cls.program, cls.program)
        val semNum = parseSemesterNumber(cls.semester)
        val semLabel = if (semNum != null) {
            "${semNum}${FormatUtils.getOrdinal(semNum)}"
        } else {
            cls.semester.trim()
        }
        val section = cls.section.trim().uppercase(Locale.US)
        return listOf(prog, semLabel, section).filter { it.isNotBlank() }.joinToString(" ")
    }

    /**
     * Evaluates exam mode for a teacher using the published date sheet of the teacher's faculty.
     * - Exam period runs from the first to the last paper on the teacher's faculty date sheet.
     * - During the exam period, class lectures are never shown to the teacher.
     * - Duplicate rows for the same paper, date, time, and room across multiple classes are merged
     *   into a single ExamPaperDisplay listing all covered classes.
     * - Starting the day after the last paper, returns to ExamPhase.NORMAL (and on a weekend bridge
     *   sets classesResumeLabel so Monday's classes are shown under "Classes resume Monday, ...").
     */
    fun evaluateForTeacher(
        dateSheet: ExamDateSheet?,
        teacherName: String,
        teacherFaculties: Set<String>,
        nowMillis: Long = nowMillis()
    ): TeacherExamUiState {
        if (dateSheet == null || dateSheet.classes.isEmpty() || teacherName.isBlank()) {
            return TeacherExamUiState(phase = ExamPhase.NORMAL)
        }

        val normalizedFaculties = teacherFaculties
            .mapNotNull { it.trim().takeIf(String::isNotBlank) }
            .map { DepartmentsData.normalizeFacultyName(it) }
            .toSet()

        val facultyClasses = if (normalizedFaculties.isNotEmpty()) {
            dateSheet.classes.filter { cls ->
                val clsFaculty = resolveExamClassFaculty(cls)
                normalizedFaculties.any { it.equals(clsFaculty, ignoreCase = true) }
            }
        } else {
            dateSheet.classes
        }

        val allFacultyPapers = facultyClasses.flatMap { it.papers }
        if (allFacultyPapers.isEmpty()) {
            return TeacherExamUiState(phase = ExamPhase.NORMAL)
        }

        val firstDate = allFacultyPapers.minOf { it.date }
        val lastDate = allFacultyPapers.maxOf { it.date }
        val firstClassAfter = firstClassDayAfter(lastDate)
        val todayDate = ScheduleClock.getKarachiDateKey(nowMillis)
        val daysUntilFirst = calendarDaysBetween(todayDate, firstDate)

        // Collect all papers assigned to this teacher in their faculty's date sheet,
        // merging identical paper + date + time + room across multiple classes into one entry.
        data class MergedPaperAcc(
            val paper: ExamPaper,
            val room: String,
            val classLabels: MutableList<String>,
            var starred: Boolean,
            var note: String?
        )

        val mergedByKey = LinkedHashMap<String, MergedPaperAcc>()
        for (cls in facultyClasses) {
            val classLabel = formatExamClassLabel(cls)
            for (paper in cls.papers) {
                if (!teacherNamesMatch(paper.teacher, teacherName)) continue
                val effectiveRoom = paper.room?.takeIf { it.isNotBlank() } ?: cls.room
                val codeKey = paper.code.trim().uppercase(Locale.US).replace(Regex("[\\s-]+"), "")
                val titleKey = paper.title.trim().lowercase(Locale.US).replace(Regex("\\s+"), " ")
                val roomKey = effectiveRoom.trim().lowercase(Locale.US).replace(Regex("\\s+"), " ")
                val mergeKey = "${paper.date}|${paper.start}|${paper.end}|$roomKey|${codeKey.ifBlank { titleKey }}"

                val existing = mergedByKey[mergeKey]
                if (existing != null) {
                    if (classLabel.isNotBlank() && existing.classLabels.none { it.equals(classLabel, ignoreCase = true) }) {
                        existing.classLabels.add(classLabel)
                    }
                    if (paper.starred) existing.starred = true
                    if (existing.note.isNullOrBlank() && !paper.note.isNullOrBlank()) {
                        existing.note = paper.note
                    }
                } else {
                    val labels = mutableListOf<String>()
                    if (classLabel.isNotBlank()) labels.add(classLabel)
                    mergedByKey[mergeKey] = MergedPaperAcc(
                        paper = paper,
                        room = effectiveRoom,
                        classLabels = labels,
                        starred = paper.starred,
                        note = paper.note
                    )
                }
            }
        }

        val teacherPapersDisplay = mergedByKey.values
            .map { acc ->
                val effectivePaper = acc.paper.copy(
                    starred = acc.starred,
                    note = acc.note
                )
                val startMs = toKarachiMillis(effectivePaper.date, effectivePaper.start)
                val endMs = toKarachiMillis(effectivePaper.date, effectivePaper.end)
                ExamPaperDisplay(
                    paper = effectivePaper,
                    room = acc.room,
                    startMillis = startMs,
                    endMillis = endMs,
                    isRunningNow = startMs > 0L && endMs > startMs && nowMillis in startMs until endMs,
                    dateLabel = formatDateLabel(effectivePaper.date),
                    classLabels = acc.classLabels.toList()
                )
            }
            .sortedWith(
                compareBy<ExamPaperDisplay> { it.paper.date }
                    .thenBy { ScheduleClock.parseMinutes(it.paper.start) }
                    .thenBy { it.paper.code.lowercase(Locale.US) }
                    .thenBy { it.room.lowercase(Locale.US) }
            )

        // From the day after the last paper on the faculty date sheet -> normal class mode automatically
        if (todayDate > lastDate) {
            val resumeLabel = if (firstClassAfter != null && todayDate < firstClassAfter) {
                formatClassesResumeLabel(firstClassAfter)
            } else {
                null
            }
            return TeacherExamUiState(
                phase = ExamPhase.NORMAL,
                dateSheetTitle = dateSheet.title,
                firstExamDate = firstDate,
                lastExamDate = lastDate,
                firstClassDayAfterExams = firstClassAfter,
                classesResumeLabel = resumeLabel,
                allTeacherPapers = teacherPapersDisplay,
                showWeekPausedBanner = false
            )
        }

        // Before exam period begins
        if (daysUntilFirst > COUNTDOWN_WINDOW_DAYS) {
            return TeacherExamUiState(
                phase = ExamPhase.NORMAL,
                dateSheetTitle = dateSheet.title,
                daysUntilStart = daysUntilFirst,
                firstExamDate = firstDate,
                lastExamDate = lastDate,
                firstClassDayAfterExams = firstClassAfter,
                allTeacherPapers = teacherPapersDisplay,
                showWeekPausedBanner = false
            )
        }

        if (daysUntilFirst in 1..COUNTDOWN_WINDOW_DAYS) {
            val label = if (daysUntilFirst == 1) {
                "Exams start tomorrow"
            } else {
                "Exams start in $daysUntilFirst days"
            }
            return TeacherExamUiState(
                phase = ExamPhase.COUNTDOWN,
                dateSheetTitle = dateSheet.title,
                daysUntilStart = daysUntilFirst,
                countdownLabel = label,
                firstExamDate = firstDate,
                lastExamDate = lastDate,
                firstClassDayAfterExams = firstClassAfter,
                allTeacherPapers = teacherPapersDisplay,
                showWeekPausedBanner = false
            )
        }

        // Active exam window: [firstDate .. lastDate] of the teacher's faculty date sheet
        val teacherRawPapers = teacherPapersDisplay.map { it.paper }
        val dayStrip = buildExamDayStrip(
            papers = teacherRawPapers,
            todayDate = todayDate,
            firstExamDate = firstDate,
            lastExamDate = lastDate
        )

        return TeacherExamUiState(
            phase = ExamPhase.ACTIVE,
            dateSheetTitle = dateSheet.title,
            daysUntilStart = 0,
            firstExamDate = firstDate,
            lastExamDate = lastDate,
            firstClassDayAfterExams = firstClassAfter,
            allTeacherPapers = teacherPapersDisplay,
            dayStripItems = dayStrip,
            showWeekPausedBanner = true
        )
    }

    /**
     * Resolves what any teacher view should render for [selectedDateKey] during active exams:
     * - Strictly after [TeacherExamUiState.lastExamDate] -> [ExamDateViewContent.PostExamClassDay]
     * - Inside [firstExamDate..lastExamDate] -> [ExamDateViewContent.ExamDay] with all papers for
     *   [selectedDateKey] on top and all later papers strictly after [selectedDateKey] below.
     */
    fun resolveTeacherDateView(
        state: TeacherExamUiState,
        selectedDateKey: String,
        nowMillis: Long = nowMillis()
    ): ExamDateViewContent {
        val mode = resolveDisplayDateMode(
            displayDateKey = selectedDateKey,
            firstExamDate = state.firstExamDate,
            lastExamDate = state.lastExamDate,
            allPapers = state.allTeacherPapers,
            nowMillis = nowMillis
        )
        return when (mode) {
            is DisplayDateScheduleMode.ExamMode -> ExamDateViewContent.ExamDay(
                dateKey = mode.dateKey,
                isToday = mode.isToday,
                featuredPapers = mode.papersOnDate,
                remainingPapers = mode.remainingPapers
            )
            is DisplayDateScheduleMode.ClassMode -> ExamDateViewContent.PostExamClassDay(
                dateKey = mode.dateKey,
                dayName = mode.dayName,
                isToday = mode.isToday
            )
        }
    }

    /**
     * Parses and strictly validates an exam date sheet JSON in the same shape as exam_seed.json.
     */
    fun parseAndValidateJson(rawJson: String): ExamValidationResult {
        if (rawJson.isBlank()) {
            return ExamValidationResult(isValid = false, errorMessage = "The selected JSON file is empty.")
        }
        return try {
            val root = JSONObject(rawJson)
            val title = root.optString("title", "").trim()
            if (title.isBlank()) {
                return ExamValidationResult(isValid = false, errorMessage = "Missing required 'title' field.")
            }
            val version = root.optInt("version", 1)
            if (version < 1) {
                return ExamValidationResult(isValid = false, errorMessage = "'version' must be 1 or greater.")
            }
            val classesArr = root.optJSONArray("classes")
                ?: return ExamValidationResult(isValid = false, errorMessage = "Missing required 'classes' array.")
            if (classesArr.length() == 0) {
                return ExamValidationResult(isValid = false, errorMessage = "'classes' array cannot be empty.")
            }

            val parsedClasses = mutableListOf<ExamClassSchedule>()
            var totalPapers = 0
            var minDate: String? = null
            var maxDate: String? = null

            for (i in 0 until classesArr.length()) {
                val clsObj = classesArr.optJSONObject(i)
                    ?: return ExamValidationResult(isValid = false, errorMessage = "Class entry #${i + 1} is not an object.")
                val program = clsObj.optString("program", "").trim()
                val semester = clsObj.optString("semester", "").trim()
                val section = clsObj.optString("section", "").trim()
                val room = clsObj.optString("room", "").trim()

                if (program.isBlank() || semester.isBlank() || section.isBlank() || room.isBlank()) {
                    return ExamValidationResult(
                        isValid = false,
                        errorMessage = "Class entry #${i + 1} must include program, semester, section, and room."
                    )
                }
                if (parseSemesterNumber(semester) == null) {
                    return ExamValidationResult(
                        isValid = false,
                        errorMessage = "Class $program $semester has an invalid semester value."
                    )
                }

                val papersArr = clsObj.optJSONArray("papers")
                    ?: return ExamValidationResult(
                        isValid = false,
                        errorMessage = "Class $program $semester $section is missing 'papers'."
                    )
                if (papersArr.length() == 0) {
                    return ExamValidationResult(
                        isValid = false,
                        errorMessage = "Class $program $semester $section has no papers."
                    )
                }

                val papers = mutableListOf<ExamPaper>()
                for (j in 0 until papersArr.length()) {
                    val pObj = papersArr.optJSONObject(j)
                        ?: return ExamValidationResult(
                            isValid = false,
                            errorMessage = "Paper #${j + 1} in $program $semester $section is not an object."
                        )
                    val date = pObj.optString("date", "").trim()
                    val start = pObj.optString("start", "").trim()
                    val end = pObj.optString("end", "").trim()
                    val code = pObj.optString("code", "").trim()
                    val paperTitle = pObj.optString("title", "").trim()
                    val teacher = pObj.optString("teacher", "").trim()
                    val starred = pObj.optBoolean("starred", false)

                    if (!DATE_REGEX.matches(date)) {
                        return ExamValidationResult(
                            isValid = false,
                            errorMessage = "Invalid date '$date' in $program $semester $section (expected YYYY-MM-DD)."
                        )
                    }
                    if (!TIME_REGEX.matches(start) || !TIME_REGEX.matches(end)) {
                        return ExamValidationResult(
                            isValid = false,
                            errorMessage = "Invalid time '$start' to '$end' in $program $semester $section (expected HH:mm)."
                        )
                    }
                    val startMs = toKarachiMillis(date, start)
                    val endMs = toKarachiMillis(date, end)
                    if (startMs < 0L || endMs <= startMs) {
                        return ExamValidationResult(
                            isValid = false,
                            errorMessage = "End time must be after start time for '$paperTitle' on $date."
                        )
                    }
                    if (code.isBlank() || paperTitle.isBlank()) {
                        return ExamValidationResult(
                            isValid = false,
                            errorMessage = "Paper on $date in $program $semester $section is missing code or title."
                        )
                    }

                    if (minDate == null || date < minDate) minDate = date
                    if (maxDate == null || date > maxDate) maxDate = date

                    val paperRoom = pObj.optString("room", "").trim().takeIf { it.isNotBlank() }
                    val paperNote = pObj.optString("note", "").trim().takeIf { it.isNotBlank() }

                    papers.add(
                        ExamPaper(
                            date = date,
                            start = start,
                            end = end,
                            code = code,
                            title = paperTitle,
                            teacher = teacher,
                            starred = starred,
                            room = paperRoom,
                            note = paperNote
                        )
                    )
                    totalPapers++
                }

                parsedClasses.add(
                    ExamClassSchedule(
                        program = program,
                        semester = semester,
                        section = section,
                        room = room,
                        papers = papers.sortedWith(compareBy<ExamPaper> { it.date }.thenBy { ScheduleClock.parseMinutes(it.start) }),
                        faculty = clsObj.optString("faculty", "").trim().takeIf { it.isNotBlank() },
                        department = clsObj.optString("department", "").trim().takeIf { it.isNotBlank() }
                    )
                )
            }

            val sheet = ExamDateSheet(
                title = title,
                version = version,
                classes = parsedClasses
            )
            ExamValidationResult(
                isValid = true,
                dateSheet = sheet,
                totalClasses = parsedClasses.size,
                totalPapers = totalPapers,
                firstDate = minDate,
                lastDate = maxDate
            )
        } catch (e: Exception) {
            ExamValidationResult(
                isValid = false,
                errorMessage = "Could not read JSON: ${e.message ?: "invalid syntax"}"
            )
        }
    }
}
