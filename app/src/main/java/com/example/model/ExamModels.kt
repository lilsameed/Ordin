package com.example.model

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class ExamDateSheet(
    val title: String,
    val version: Int = 1,
    val classes: List<ExamClassSchedule>
)

@JsonClass(generateAdapter = true)
data class ExamClassSchedule(
    val program: String,
    val semester: String,
    val section: String,
    val room: String,
    val papers: List<ExamPaper>,
    val faculty: String? = null,
    val department: String? = null
)

@JsonClass(generateAdapter = true)
data class ExamPaper(
    val date: String,
    val start: String,
    val end: String,
    val code: String,
    val title: String,
    val teacher: String,
    val starred: Boolean = false,
    val room: String? = null,
    val note: String? = null
)

enum class ExamPhase {
    NORMAL,
    COUNTDOWN,
    ACTIVE,
    NOT_PUBLISHED
}

data class ExamPaperDisplay(
    val paper: ExamPaper,
    val room: String,
    val startMillis: Long,
    val endMillis: Long,
    val isRunningNow: Boolean,
    val dateLabel: String,
    val classLabels: List<String> = emptyList()
)

data class ExamDayStripItem(
    val dateKey: String,
    val dayName: String,
    val shortDayName: String,
    val dayOfMonth: Int,
    val monthShort: String,
    val isToday: Boolean,
    val hasExam: Boolean,
    val showMonthBadge: Boolean = false,
    val isPostExamClassDay: Boolean = false,
    val isHoliday: Boolean = false
)

data class HomeWeekStrip(
    val defaultSelectedDateKey: String,
    val items: List<ExamDayStripItem>
)

sealed class ExamDateViewContent {
    /** Selected date is inside [firstExamDate..lastExamDate]. */
    data class ExamDay(
        val dateKey: String,
        val isToday: Boolean,
        val featuredPapers: List<ExamPaperDisplay>,
        val remainingPapers: List<ExamPaperDisplay>
    ) : ExamDateViewContent()

    /** Selected date is strictly after lastExamDate -> render normal class view for dayName (Mon-Fri). */
    data class PostExamClassDay(
        val dateKey: String,
        val dayName: String,
        val isToday: Boolean
    ) : ExamDateViewContent()
}

/**
 * Single shared decision of whether a displayed/evaluated calendar date (YYYY-MM-DD)
 * runs in exam mode or class mode, used across Home, next-day previews, widget, and notifications.
 */
sealed class DisplayDateScheduleMode {
    data class ExamMode(
        val dateKey: String,
        val isToday: Boolean,
        val papersOnDate: List<ExamPaperDisplay>,
        val remainingPapers: List<ExamPaperDisplay>,
        val nextPaper: ExamPaperDisplay?
    ) : DisplayDateScheduleMode()

    data class ClassMode(
        val dateKey: String,
        val dayName: String,
        val isToday: Boolean,
        val isWeekend: Boolean,
        val nextUpcomingExamPaper: ExamPaperDisplay?,
        val examStartsNext: Boolean,
        val firstExamDate: String?
    ) : DisplayDateScheduleMode()
}

/**
 * Shared resolution of what comes next after a reference calendar date.
 * Always checks exam mode FIRST for the candidate next weekday before falling back to regular classes.
 */
sealed class NextSchedulePreview {
    data class NextExam(
        val paper: ExamPaperDisplay,
        val firstExamDate: String
    ) : NextSchedulePreview()

    data class NextExamPeriodNoPapers(
        val firstExamDate: String
    ) : NextSchedulePreview()

    data class NextClassDay(
        val dateKey: String,
        val dayName: String
    ) : NextSchedulePreview()
}

data class StudentExamUiState(
    val phase: ExamPhase = ExamPhase.NORMAL,
    val dateSheetTitle: String = "",
    val classSchedule: ExamClassSchedule? = null,
    val daysUntilStart: Int = 0,
    val countdownLabel: String? = null,
    val firstExamDate: String? = null,
    val lastExamDate: String? = null,
    val firstClassDayAfterExams: String? = null,
    val classesResumeLabel: String? = null,
    val nextPaper: ExamPaperDisplay? = null,
    val remainingPapers: List<ExamPaperDisplay> = emptyList(),
    val allUpcomingPapers: List<ExamPaperDisplay> = emptyList(),
    val allClassPapers: List<ExamPaperDisplay> = emptyList(),
    val dayStripItems: List<ExamDayStripItem> = emptyList(),
    val classesContinueDuringExams: Boolean = false,
    val showNotPublishedNote: Boolean = false,
    val showWeekPausedBanner: Boolean = false
)

data class TeacherExamUiState(
    val phase: ExamPhase = ExamPhase.NORMAL,
    val dateSheetTitle: String = "",
    val daysUntilStart: Int = 0,
    val countdownLabel: String? = null,
    val firstExamDate: String? = null,
    val lastExamDate: String? = null,
    val firstClassDayAfterExams: String? = null,
    val classesResumeLabel: String? = null,
    val allTeacherPapers: List<ExamPaperDisplay> = emptyList(),
    val dayStripItems: List<ExamDayStripItem> = emptyList(),
    val showWeekPausedBanner: Boolean = false
)

data class ExamValidationResult(
    val isValid: Boolean,
    val dateSheet: ExamDateSheet? = null,
    val errorMessage: String? = null,
    val totalClasses: Int = 0,
    val totalPapers: Int = 0,
    val firstDate: String? = null,
    val lastDate: String? = null
)
