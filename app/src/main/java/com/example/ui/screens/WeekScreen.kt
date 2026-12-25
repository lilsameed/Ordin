package com.example.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import com.example.ui.components.DissolvingTextOverlay
import com.example.ui.components.SearchClearButton
import com.example.ui.components.rememberDissolveClearState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.example.model.ClassInfo
import com.example.model.HolidayItem
import com.example.model.HolidayScopeType
import com.example.model.TeacherLecture
import com.example.model.UserProfile
import com.example.model.toFilter
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.FormatUtils
import com.example.util.HolidayEngine
import com.example.util.LocalIs24HourFormat
import com.example.util.ScheduleClock
import com.example.viewmodel.TimetableViewModel
import kotlinx.coroutines.delay

private enum class ScheduleContentKey {
    WEEK_LIST,
    WEEK_GRID,
    MONTH_LIST,
    MONTH_GRID
}

/**
 * Student Week tab supporting all 4 combinations:
 * Week + List, Week + Grid, Month + List (agenda), and Month + Grid (calendar + Day panel),
 * plus period search and Lecture details bottom sheet.
 */
@Composable
fun WeekScreen(
    viewModel: TimetableViewModel,
    nowMillis: Long = System.currentTimeMillis(),
    onChangeClass: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val timetableData by viewModel.timetableData.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val userProfile by viewModel.userProfile.collectAsState()
    val selectedClass by viewModel.selectedClass.collectAsState()
    val savedViewMode by viewModel.weekViewMode.collectAsState()
    val savedPeriodMode by viewModel.weekPeriodMode.collectAsState()
    val examDateSheet by viewModel.examDateSheet.collectAsState()
    val classesContinueDuringExams by viewModel.classesContinueDuringExams.collectAsState()
    val holidays by viewModel.holidays.collectAsState()

    val student = userProfile as? UserProfile.Student
    val activeFilter = remember(selectedClass, student) { selectedClass ?: student?.toFilter() }
    val resolvedClass = remember(timetableData, activeFilter) {
        activeFilter?.let { timetableData?.resolveClassInfo(it) }
    }
    val classId = remember(resolvedClass, activeFilter) {
        resolvedClass?.id ?: activeFilter?.classId
    }
    val days = timetableData?.days?.ifEmpty { ScheduleClock.TEACHING_DAYS } ?: ScheduleClock.TEACHING_DAYS

    val examState = remember(examDateSheet, student, nowMillis, classesContinueDuringExams) {
        com.example.util.ExamScheduleEngine.evaluate(
            dateSheet = examDateSheet,
            student = student,
            nowMillis = nowMillis,
            classesContinueDuringExams = classesContinueDuringExams
        )
    }

    val classTimetable = remember(timetableData, classId, days) {
        resolveClassWeekTimetable(timetableData, classId, days)
    }

    val scheduleByDay: Map<String, List<WeekLectureItem>> = remember(classTimetable, days) {
        days.associateWith { day ->
            classTimetable[day].orEmpty().map { it.toWeekItem(day) }
        }
    }

    fun buildShareText(): String {
        val sb = StringBuilder()
        sb.append("Ordin weekly timetable")
        if (student != null) {
            val progLabel = FormatUtils.formatCompactProgramLabel(student.programCode, student.programName)
            sb.append(": $progLabel ${student.semester}")
        }
        sb.append("\n\n")
        for (day in days) {
            val lecs = classTimetable[day].orEmpty()
            sb.append("$day:\n")
            if (lecs.isEmpty()) {
                sb.append("  No classes\n")
            } else {
                for (lec in lecs) {
                    sb.append("  ${lec.start} to ${lec.end}  ${lec.subject}")
                    if (!lec.room.isNullOrBlank()) sb.append(" (${lec.room})")
                    sb.append("\n")
                }
            }
            sb.append("\n")
        }
        return sb.toString().trim()
    }

    WeekScheduleShell(
        days = days,
        scheduleByDay = scheduleByDay,
        isLoading = timetableData == null || (timetableData!!.classes.isEmpty() && isRefreshing),
        viewMode = savedViewMode,
        onViewModeChange = { viewModel.saveWeekViewMode(it) },
        periodMode = savedPeriodMode,
        onPeriodModeChange = { viewModel.saveWeekPeriodMode(it) },
        nowMillis = nowMillis,
        emptyTitle = if (resolvedClass == null) "Timetable not available" else "No lectures scheduled",
        emptyActionLabel = "Choose another class",
        onEmptyAction = onChangeClass,
        shareTestTag = "week_share_button",
        onShareClick = {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, buildShareText())
            }
            context.startActivity(Intent.createChooser(intent, "Share weekly timetable"))
        },
        examBannerText = if (examState.showWeekPausedBanner) {
            com.example.util.ExamScheduleEngine.WEEK_PAUSED_LINE
        } else {
            null
        },
        holidayTitleForDate = { dateKey ->
            HolidayEngine.findHolidaysForStudentOnDate(holidays, student, resolvedClass, dateKey)
                .joinToString(" · ") { it.title }
                .takeIf { it.isNotBlank() }
        },
        modifier = modifier
    )
}

/**
 * Teacher Week tab sharing the exact same Weekly/Monthly + List/Grid layout,
 * showing the class label in place of the teacher name on each lecture row.
 */
@Composable
fun TeacherWeekScreen(
    teacherName: String,
    scheduleByDay: Map<String, List<TeacherLecture>>,
    teacherExamState: com.example.model.TeacherExamUiState? = null,
    holidays: List<HolidayItem> = emptyList(),
    allClasses: List<ClassInfo> = emptyList(),
    days: List<String> = ScheduleClock.TEACHING_DAYS,
    nowMillis: Long = System.currentTimeMillis(),
    viewModel: TimetableViewModel? = null,
    isLoading: Boolean = false,
    onChangeTeacher: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    if (teacherExamState != null && teacherExamState.phase == com.example.model.ExamPhase.ACTIVE) {
        val colors = AppTheme.colors
        val papers = teacherExamState.allTeacherPapers
        fun buildTeacherExamShareText(): String {
            val sb = StringBuilder()
            sb.append("Exam schedule: $teacherName\n\n")
            if (papers.isEmpty()) {
                sb.append("No classes\n")
            } else {
                for (item in papers) {
                    val classesText = item.classLabels.joinToString(", ")
                    sb.append("${item.dateLabel}  ${item.paper.start} to ${item.paper.end}  ${item.paper.title}")
                    if (item.paper.code.isNotBlank()) sb.append(" (${item.paper.code})")
                    if (classesText.isNotBlank()) sb.append(" - $classesText")
                    if (item.room.isNotBlank()) sb.append(" [${item.room}]")
                    sb.append("\n")
                }
            }
            return sb.toString().trim()
        }

        Column(
            modifier = modifier
                .fillMaxSize()
                .background(colors.bg)
                .padding(horizontal = 16.dp)
                .testTag("teacher_week_exam_view")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Exam schedule",
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (teacherExamState.dateSheetTitle.isNotBlank()) {
                        Text(
                            text = teacherExamState.dateSheetTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (papers.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, buildTeacherExamShareText())
                            }
                            context.startActivity(Intent.createChooser(intent, "Share exam schedule"))
                        },
                        modifier = Modifier.testTag("teacher_week_exam_share_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = "Share exam schedule",
                            tint = colors.text,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(AppRadius.chip),
                color = colors.surface2,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .testTag("teacher_week_exam_paused_banner")
            ) {
                Text(
                    text = com.example.util.ExamScheduleEngine.WEEK_PAUSED_LINE,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                if (papers.isEmpty()) {
                    item(key = "teacher_week_no_classes") {
                        com.example.ui.components.NoPaperOnDayCard(
                            dateLabel = "",
                            isToday = true,
                            title = "No classes",
                            showViewFullDateSheet = false,
                            onViewFullDateSheet = {}
                        )
                    }
                } else {
                    papers.forEachIndexed { idx, paperDisplay ->
                        item(key = "teacher_week_paper_${idx}_${paperDisplay.paper.date}_${paperDisplay.paper.start}_${paperDisplay.paper.code}_${paperDisplay.room}") {
                            com.example.ui.components.ExamPaperRowCard(
                                paperDisplay = paperDisplay,
                                showDateBadge = true
                            )
                        }
                    }
                }
            }
        }
        return
    }

    val persistedMode = if (viewModel != null) {
        viewModel.weekViewMode.collectAsState().value
    } else {
        "list"
    }
    val persistedPeriod = if (viewModel != null) {
        viewModel.weekPeriodMode.collectAsState().value
    } else {
        "week"
    }
    var localFallbackMode by remember { mutableStateOf("list") }
    var localFallbackPeriod by remember { mutableStateOf("week") }
    val activeMode = if (viewModel != null) persistedMode else localFallbackMode
    val activePeriod = if (viewModel != null) persistedPeriod else localFallbackPeriod

    val mappedSchedule: Map<String, List<WeekLectureItem>> = remember(scheduleByDay, days) {
        days.associateWith { day ->
            val raw = scheduleByDay[day]
                ?: scheduleByDay.entries.firstOrNull { it.key.equals(day, ignoreCase = true) }?.value
                ?: emptyList()
            raw.sortedBy { ScheduleClock.parseMinutes(it.start) }.map { it.toWeekItem(day) }
        }
    }

    fun buildTeacherShareText(): String {
        val sb = StringBuilder()
        sb.append("Teaching schedule: $teacherName\n\n")
        for (day in days) {
            val lecs = scheduleByDay[day].orEmpty()
            sb.append("$day:\n")
            if (lecs.isEmpty()) {
                sb.append("  No classes\n")
            } else {
                for (lec in lecs) {
                    sb.append("  ${lec.start} to ${lec.end}  ${lec.subject}")
                    if (lec.classLabels.isNotEmpty()) {
                        sb.append(" (${lec.classLabels.joinToString(", ") { FormatUtils.formatReadableClassLabel(it) }})")
                    }
                    if (!lec.room.isNullOrBlank()) sb.append(" [${lec.room}]")
                    sb.append("\n")
                }
            }
            sb.append("\n")
        }
        return sb.toString().trim()
    }

    WeekScheduleShell(
        days = days,
        scheduleByDay = mappedSchedule,
        isLoading = isLoading,
        viewMode = activeMode,
        onViewModeChange = { next ->
            if (viewModel != null) {
                viewModel.saveWeekViewMode(next)
            } else {
                localFallbackMode = next
            }
        },
        periodMode = activePeriod,
        onPeriodModeChange = { next ->
            if (viewModel != null) {
                viewModel.saveWeekPeriodMode(next)
            } else {
                localFallbackPeriod = next
            }
        },
        nowMillis = nowMillis,
        emptyTitle = "Timetable not available",
        emptyActionLabel = "Change teacher",
        onEmptyAction = onChangeTeacher,
        shareTestTag = "teacher_week_share_button",
        onShareClick = {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, buildTeacherShareText())
            }
            context.startActivity(Intent.createChooser(intent, "Share weekly schedule"))
        },
        examBannerText = teacherExamState?.classesResumeLabel,
        holidayTitleForDate = { dateKey ->
            val dayName = com.example.util.ExamScheduleEngine.dayNameForDate(dateKey)
            val raw = scheduleByDay[dayName]
                ?: scheduleByDay.entries.firstOrNull { it.key.equals(dayName, ignoreCase = true) }?.value
                ?: emptyList()
            val filtered = HolidayEngine.filterTeacherLecturesForDate(holidays, raw, allClasses, dateKey)
            when {
                filtered.allHiddenByHoliday -> filtered.coveringHolidays.joinToString(" · ") { it.title }
                raw.isEmpty() -> holidays.filter {
                    HolidayEngine.isDateInHoliday(dateKey, it) && it.parsedScope == HolidayScopeType.UNIVERSITY
                }.joinToString(" · ") { it.title }.takeIf { it.isNotBlank() }
                else -> null
            }
        },
        lecturesForDate = { dateKey, dayName ->
            val raw = scheduleByDay[dayName]
                ?: scheduleByDay.entries.firstOrNull { it.key.equals(dayName, ignoreCase = true) }?.value
                ?: emptyList()
            HolidayEngine.filterTeacherLecturesForDate(holidays, raw, allClasses, dateKey)
                .visibleLectures
                .sortedBy { ScheduleClock.parseMinutes(it.start) }
                .map { it.toWeekItem(dayName) }
        },
        modifier = modifier
    )
}

@Composable
internal fun WeekScheduleShell(
    days: List<String>,
    scheduleByDay: Map<String, List<WeekLectureItem>>,
    isLoading: Boolean,
    viewMode: String,
    onViewModeChange: (String) -> Unit,
    periodMode: String,
    onPeriodModeChange: (String) -> Unit,
    nowMillis: Long,
    emptyTitle: String,
    emptyActionLabel: String? = null,
    onEmptyAction: (() -> Unit)? = null,
    shareTestTag: String,
    onShareClick: () -> Unit,
    topBar: (@Composable () -> Unit)? = null,
    examBannerText: String? = null,
    holidayTitleForDate: ((String) -> String?)? = null,
    lecturesForDate: ((String, String) -> List<WeekLectureItem>)? = null,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val reducedMotion = AppTheme.reducedMotion
    var selectedLecture by remember { mutableStateOf<WeekLectureItem?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var weekOffset by remember { mutableStateOf(0) }
    var monthOffset by remember { mutableStateOf(0) }

    // Keep Now markers and time line updated every minute while the Week screen is visible
    var minuteTickOffset by remember(nowMillis) { mutableStateOf(0L) }
    LaunchedEffect(nowMillis) {
        while (true) {
            delay(60_000L)
            minuteTickOffset += 60_000L
        }
    }
    val liveNowMillis = nowMillis + minuteTickOffset
    val isGridMode = viewMode.equals("grid", ignoreCase = true)
    val isMonthPeriod = periodMode.equals("month", ignoreCase = true)

    val hasLectures = remember(scheduleByDay) { hasAnyScheduledLectures(scheduleByDay) }
    val isSearching = searchQuery.isNotBlank()

    val weekDateInfo = remember(days, weekOffset, liveNowMillis, holidayTitleForDate) {
        computeWeekDateInfo(
            days = days,
            nowMillis = liveNowMillis,
            weekOffset = weekOffset,
            holidayTitleForDate = holidayTitleForDate
        )
    }
    val effectiveWeekScheduleByDay = remember(scheduleByDay, weekDateInfo, lecturesForDate) {
        if (lecturesForDate == null) {
            scheduleByDay
        } else {
            weekDateInfo.days.associate { dayHeader ->
                val list = if (dayHeader.isHoliday) {
                    emptyList()
                } else {
                    lecturesForDate(dayHeader.dateKey, dayHeader.dayName)
                }
                dayHeader.dayName to list
            }
        }
    }
    val filteredScheduleByDay = remember(effectiveWeekScheduleByDay, searchQuery) {
        if (searchQuery.isBlank()) effectiveWeekScheduleByDay else filterWeekSchedule(effectiveWeekScheduleByDay, searchQuery)
    }
    val monthCalendarData = remember(scheduleByDay, searchQuery, monthOffset, liveNowMillis, holidayTitleForDate, lecturesForDate) {
        val baseFiltered = if (searchQuery.isBlank()) scheduleByDay else filterWeekSchedule(scheduleByDay, searchQuery)
        val perDateProvider: ((String, String) -> List<WeekLectureItem>)? = if (lecturesForDate != null) {
            { dateKey, dayName ->
                val rawForDate = lecturesForDate(dateKey, dayName)
                if (searchQuery.isBlank()) {
                    rawForDate
                } else {
                    filterWeekSchedule(mapOf(dayName to rawForDate), searchQuery)[dayName].orEmpty()
                }
            }
        } else {
            null
        }
        computeMonthCalendarData(
            scheduleByDay = baseFiltered,
            monthOffset = monthOffset,
            nowMillis = liveNowMillis,
            holidayTitleForDate = holidayTitleForDate,
            lecturesForDate = perDateProvider
        )
    }
    val monthAgendaWeeks = remember(monthCalendarData) {
        computeMonthAgenda(monthCalendarData)
    }

    var selectedMonthDateKey by remember(monthCalendarData.monthTitle) {
        mutableStateOf(monthCalendarData.defaultSelectedDateKey)
    }

    // While searching in Month Calendar view, jump to the nearest matching day if the current selection has no match
    LaunchedEffect(searchQuery, monthCalendarData) {
        if (!isSearching) return@LaunchedEffect
        val inMonthCells = monthCalendarData.weeks.flatten().filter { it.inCurrentMonth }
        val currentSelection = inMonthCells.firstOrNull { it.dateKey == selectedMonthDateKey }
        if (currentSelection != null && !currentSelection.isHoliday && currentSelection.lectures.isNotEmpty()) {
            return@LaunchedEffect
        }
        val bestMatch = inMonthCells.firstOrNull { !it.isPastDay && !it.isHoliday && it.lectures.isNotEmpty() }
            ?: inMonthCells.firstOrNull { !it.isHoliday && it.lectures.isNotEmpty() }
        if (bestMatch != null) {
            selectedMonthDateKey = bestMatch.dateKey
        }
    }

    val isOffCurrentPeriod = if (isMonthPeriod) monthOffset != 0 else weekOffset != 0

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .padding(horizontal = 16.dp)
    ) {
        topBar?.invoke()

        if (!examBannerText.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(AppRadius.chip),
                color = colors.surface2,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 2.dp)
                    .testTag("week_exam_paused_banner")
            ) {
                Text(
                    text = examBannerText,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // 1. Title row: title + subtitle (weekly only) + optional Today chip on left;
        //    compact round prev/next period chevrons + share button on right.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (topBar != null) 4.dp else 12.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isMonthPeriod) monthCalendarData.monthTitle else weekDateInfo.titleLabel,
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("week_screen_title")
                )
                if (!isMonthPeriod) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = weekDateInfo.rangeCaption,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = colors.muted,
                        modifier = Modifier.testTag("week_date_range")
                    )
                }
                if (isOffCurrentPeriod) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Surface(
                        onClick = {
                            if (isMonthPeriod) {
                                monthOffset = 0
                                selectedMonthDateKey = ScheduleClock.getKarachiDateKey(liveNowMillis)
                            } else {
                                weekOffset = 0
                            }
                        },
                        shape = RoundedCornerShape(AppRadius.chip),
                        color = colors.badgeBg,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("week_today_jump_chip")
                    ) {
                        Text(
                            text = "Today",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = colors.badgeText,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                RoundPeriodChevronButton(
                    icon = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                    contentDescription = if (isMonthPeriod) "Previous month" else "Previous week",
                    testTag = "week_prev_period_button",
                    onClick = {
                        if (isMonthPeriod) monthOffset -= 1 else weekOffset -= 1
                    }
                )
                RoundPeriodChevronButton(
                    icon = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = if (isMonthPeriod) "Next month" else "Next week",
                    testTag = "week_next_period_button",
                    onClick = {
                        if (isMonthPeriod) monthOffset += 1 else weekOffset += 1
                    }
                )
                IconButton(
                    onClick = onShareClick,
                    modifier = Modifier.testTag(shareTestTag)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = "Share weekly timetable",
                        tint = colors.text,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 2. View type control: List | Grid
        WeekModeSegmentedControl(
            isGridSelected = isGridMode,
            onSelectMode = onViewModeChange
        )

        // 3. Search and period selector row (48 dp height, search on left + Week/Month dropdown on right)
        if (!isLoading && hasLectures) {
            Spacer(modifier = Modifier.height(10.dp))
            SearchAndPeriodRow(
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                isMonthPeriod = isMonthPeriod,
                onSelectPeriod = { next ->
                    onPeriodModeChange(next)
                }
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // 4. Content area with smooth subtle transition
        when {
            isLoading -> {
                WeekLoadingSkeleton()
            }
            !hasLectures -> {
                WeekEmptyState(
                    title = emptyTitle,
                    actionLabel = emptyActionLabel,
                    onAction = onEmptyAction
                )
            }
            else -> {
                val contentKey = when {
                    isMonthPeriod && isGridMode -> ScheduleContentKey.MONTH_GRID
                    isMonthPeriod -> ScheduleContentKey.MONTH_LIST
                    isGridMode -> ScheduleContentKey.WEEK_GRID
                    else -> ScheduleContentKey.WEEK_LIST
                }
                val transitionMs = if (reducedMotion) 0 else 150
                AnimatedContent(
                    targetState = contentKey,
                    transitionSpec = {
                        fadeIn(tween(transitionMs)) togetherWith fadeOut(tween(transitionMs))
                    },
                    label = "week_content_transition",
                    modifier = Modifier.weight(1f)
                ) { target ->
                    when (target) {
                        ScheduleContentKey.MONTH_GRID -> {
                            MonthCalendarView(
                                calendarData = monthCalendarData,
                                selectedDateKey = selectedMonthDateKey,
                                liveNowMillis = liveNowMillis,
                                onSelectDate = { cell -> selectedMonthDateKey = cell.dateKey },
                                onPreviousMonth = { monthOffset -= 1 },
                                onNextMonth = { monthOffset += 1 },
                                onLectureClick = { selectedLecture = it },
                                searchQuery = searchQuery,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        ScheduleContentKey.MONTH_LIST -> {
                            MonthAgendaView(
                                agendaWeeks = monthAgendaWeeks,
                                liveNowMillis = liveNowMillis,
                                onLectureClick = { selectedLecture = it },
                                searchQuery = searchQuery,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        ScheduleContentKey.WEEK_GRID -> {
                            WeekGridView(
                                dateInfo = weekDateInfo,
                                scheduleByDay = filteredScheduleByDay,
                                fullScheduleByDay = scheduleByDay,
                                liveNowMillis = liveNowMillis,
                                onLectureClick = { selectedLecture = it },
                                searchQuery = searchQuery,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        ScheduleContentKey.WEEK_LIST -> {
                            WeekListView(
                                dateInfo = weekDateInfo,
                                scheduleByDay = filteredScheduleByDay,
                                liveNowMillis = liveNowMillis,
                                onLectureClick = { selectedLecture = it },
                                searchQuery = searchQuery,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
    }

    selectedLecture?.let { lecture ->
        LectureDetailsBottomSheet(
            lecture = lecture,
            onDismiss = { selectedLecture = null }
        )
    }
}

@Composable
private fun RoundPeriodChevronButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit
) {
    val colors = AppTheme.colors
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag(testTag)
    ) {
        Surface(
            shape = CircleShape,
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = colors.text,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun SearchAndPeriodRow(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    isMonthPeriod: Boolean,
    onSelectPeriod: (String) -> Unit
) {
    val colors = AppTheme.colors
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var isSearchFocused by remember { mutableStateOf(false) }
    var periodMenuExpanded by remember { mutableStateOf(false) }
    val dissolveState = rememberDissolveClearState(
        query = searchQuery,
        onQueryChange = onSearchQueryChange
    )
    val searchTextStyle = MaterialTheme.typography.bodyMedium.copy(
        fontSize = 14.sp,
        color = colors.text
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Left: compact 48 dp search field taking remaining width
        Surface(
            shape = RoundedCornerShape(AppRadius.input),
            color = colors.surface,
            border = BorderStroke(
                width = if (isSearchFocused) 1.5.dp else 1.dp,
                color = if (isSearchFocused) colors.primary else colors.outlineBorder
            ),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 12.dp, end = 0.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = colors.muted,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = colors.muted,
                            maxLines = 1,
                            modifier = Modifier.graphicsLayer {
                                alpha = dissolveState.placeholderAlpha
                            }
                        )
                    }
                    dissolveState.dissolvingText?.let { dissolving ->
                        DissolvingTextOverlay(
                            text = dissolving,
                            progress = dissolveState.progress,
                            textStyle = searchTextStyle,
                            textColor = colors.text,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { next ->
                            if (next.isNotEmpty() && dissolveState.isDissolving) {
                                dissolveState.cancelDissolve()
                            }
                            onSearchQueryChange(next)
                        },
                        singleLine = true,
                        textStyle = searchTextStyle,
                        cursorBrush = SolidColor(colors.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboardController?.hide()
                                focusManager.clearFocus()
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { isSearchFocused = it.isFocused }
                            .testTag("week_search_input")
                    )
                }
                SearchClearButton(
                    visible = searchQuery.isNotEmpty(),
                    iconSize = 18.dp,
                    onClick = {
                        dissolveState.clearWithDissolve(searchQuery) {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                        }
                    },
                    modifier = Modifier.testTag("week_search_clear")
                )
            }
        }

        // Right: outlined period dropdown button (fixed ~104 dp width, same 48 dp height)
        Box {
            Surface(
                onClick = { periodMenuExpanded = true },
                shape = RoundedCornerShape(AppRadius.input),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.outlineBorder),
                modifier = Modifier
                    .width(106.dp)
                    .height(48.dp)
                    .semantics {
                        contentDescription = "Choose weekly or monthly view"
                    }
                    .testTag("week_period_dropdown_button")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CalendarMonth,
                        contentDescription = null,
                        tint = colors.text,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (isMonthPeriod) "Month" else "Week",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = colors.text,
                        maxLines = 1
                    )
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                        tint = colors.muted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            DropdownMenu(
                expanded = periodMenuExpanded,
                onDismissRequest = { periodMenuExpanded = false },
                containerColor = colors.surface,
                shape = RoundedCornerShape(AppRadius.input),
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.testTag("week_period_dropdown_menu")
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "Weekly view",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                fontWeight = if (!isMonthPeriod) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = colors.text
                        )
                    },
                    trailingIcon = if (!isMonthPeriod) {
                        {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = "Selected",
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else null,
                    onClick = {
                        periodMenuExpanded = false
                        onSelectPeriod("week")
                    },
                    modifier = Modifier.testTag("period_menu_weekly")
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "Monthly view",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                fontWeight = if (isMonthPeriod) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = colors.text
                        )
                    },
                    trailingIcon = if (isMonthPeriod) {
                        {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = "Selected",
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else null,
                    onClick = {
                        periodMenuExpanded = false
                        onSelectPeriod("month")
                    },
                    modifier = Modifier.testTag("period_menu_monthly")
                )
            }
        }
    }
}

@Composable
internal fun WeekModeSegmentedControl(
    isGridSelected: Boolean,
    onSelectMode: (String) -> Unit
) {
    val colors = AppTheme.colors
    val reducedMotion = AppTheme.reducedMotion
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val thumbFraction = remember { Animatable(if (isGridSelected) 1f else 0f) }
    var isDragging by remember { mutableStateOf(false) }
    var lastDragDeltaPx by remember { mutableFloatStateOf(0f) }
    val currentOnSelectMode by rememberUpdatedState(onSelectMode)
    val currentIsGridSelected by rememberUpdatedState(isGridSelected)

    LaunchedEffect(isGridSelected, reducedMotion) {
        if (!isDragging) {
            val target = if (isGridSelected) 1f else 0f
            if (reducedMotion) {
                thumbFraction.snapTo(target)
            } else {
                thumbFraction.animateTo(
                    targetValue = target,
                    animationSpec = spring(
                        dampingRatio = 0.85f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }
    }

    val gapPx = with(density) { 3.dp.toPx() }

    Surface(
        shape = RoundedCornerShape(AppRadius.input),
        color = colors.surface2,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("week_mode_segmented")
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp)
                .pointerInput(reducedMotion) {
                    val maxSlidePx = ((size.width - gapPx) / 2f + gapPx).coerceAtLeast(1f)
                    detectHorizontalDragGestures(
                        onDragStart = {
                            isDragging = true
                            lastDragDeltaPx = 0f
                        },
                        onDragEnd = {
                            isDragging = false
                            val current = thumbFraction.value
                            val selectGrid = when {
                                lastDragDeltaPx > 6f -> true
                                lastDragDeltaPx < -6f -> false
                                else -> current >= 0.5f
                            }
                            val target = if (selectGrid) 1f else 0f
                            if (selectGrid != currentIsGridSelected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnSelectMode(if (selectGrid) "grid" else "list")
                            }
                            scope.launch {
                                if (reducedMotion) {
                                    thumbFraction.snapTo(target)
                                } else {
                                    thumbFraction.animateTo(
                                        targetValue = target,
                                        animationSpec = spring(
                                            dampingRatio = 0.85f,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    )
                                }
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                            val target = if (currentIsGridSelected) 1f else 0f
                            scope.launch {
                                if (reducedMotion) {
                                    thumbFraction.snapTo(target)
                                } else {
                                    thumbFraction.animateTo(
                                        targetValue = target,
                                        animationSpec = spring(
                                            dampingRatio = 0.85f,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    )
                                }
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            lastDragDeltaPx = dragAmount
                            val next = (thumbFraction.value + dragAmount / maxSlidePx).coerceIn(0f, 1f)
                            scope.launch {
                                thumbFraction.snapTo(next)
                            }
                        }
                    )
                }
        ) {
            val innerWidthPx = with(density) { maxWidth.toPx() }
            val tabWidthPx = ((innerWidthPx - gapPx) / 2f).coerceAtLeast(1f)
            val tabWidthDp = with(density) { tabWidthPx.toDp() }
            val slideDistancePx = tabWidthPx + gapPx
            val fraction = thumbFraction.value.coerceIn(0f, 1f)

            // Sliding active pill thumb
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.segmentActive,
                border = if (colors.segmentActiveBorder != Color.Transparent) {
                    BorderStroke(1.dp, colors.segmentActiveBorder)
                } else {
                    null
                },
                modifier = Modifier
                    .width(tabWidthDp)
                    .fillMaxHeight()
                    .offset {
                        IntOffset(
                            x = (fraction * slideDistancePx).roundToInt(),
                            y = 0
                        )
                    }
            ) {}

            // Labels row layered cleanly above the sliding thumb
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SegmentedTabLabel(
                    label = "List",
                    activeFraction = 1f - fraction,
                    isSelected = !isGridSelected,
                    onClick = { onSelectMode("list") },
                    testTag = "week_mode_list",
                    modifier = Modifier.weight(1f)
                )
                SegmentedTabLabel(
                    label = "Grid",
                    activeFraction = fraction,
                    isSelected = isGridSelected,
                    onClick = { onSelectMode("grid") },
                    testTag = "week_mode_grid",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SegmentedTabLabel(
    label: String,
    activeFraction: Float,
    isSelected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val clamped = activeFraction.coerceIn(0f, 1f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(10.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .semantics { selected = isSelected }
            .testTag(testTag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 14.sp,
                fontWeight = if (clamped >= 0.5f) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = lerp(colors.muted, colors.segmentActiveText, clamped)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WeekListView(
    dateInfo: WeekDateInfo,
    scheduleByDay: Map<String, List<WeekLectureItem>>,
    liveNowMillis: Long,
    onLectureClick: (WeekLectureItem) -> Unit,
    searchQuery: String = "",
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val reducedMotion = AppTheme.reducedMotion
    val animMs = if (reducedMotion) 0 else 180
    val isSearching = searchQuery.isNotBlank()
    val listState = rememberLazyListState()

    // Track manually toggled past days (past days start collapsed; weekends and search show expanded)
    val expandedPastDays = remember(dateInfo.rangeCaption, dateInfo.todayIndex, dateInfo.isWeekend) {
        mutableStateMapOf<String, Boolean>()
    }

    val visibleDays = remember(dateInfo.days, scheduleByDay, isSearching) {
        if (!isSearching) {
            dateInfo.days
        } else {
            dateInfo.days.filter { dayHeader ->
                !dayHeader.isHoliday && scheduleByDay[dayHeader.dayName].orEmpty().isNotEmpty()
            }
        }
    }

    // Auto-scroll to today's section on open (or top when searching)
    LaunchedEffect(dateInfo.rangeCaption, dateInfo.todayIndex, isSearching) {
        if (!isSearching && dateInfo.todayIndex > 0) {
            listState.scrollToItem(index = dateInfo.todayIndex * 2)
        } else {
            listState.scrollToItem(0)
        }
    }

    if (isSearching && visibleDays.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .testTag("week_list_search_empty"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "No lectures match \"${searchQuery.trim()}\" this week",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted
            )
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .testTag("week_list_view"),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        visibleDays.forEach { dayHeader ->
            val dayLectures = if (dayHeader.isHoliday) emptyList() else scheduleByDay[dayHeader.dayName].orEmpty()
            val isCollapsed = !isSearching && dayHeader.isPastDay && expandedPastDays[dayHeader.dayName] != true

            stickyHeader(key = "header_${dayHeader.dayName}") {
                WeekListDayStickyHeader(
                    dayHeader = dayHeader,
                    lectureCount = dayLectures.size,
                    isCollapsed = isCollapsed,
                    onTogglePastDay = if (!isSearching && dayHeader.isPastDay) {
                        { expandedPastDays[dayHeader.dayName] = isCollapsed }
                    } else {
                        null
                    }
                )
            }

            item(key = "body_${dayHeader.dayName}") {
                if (!isSearching && dayHeader.isPastDay) {
                    AnimatedVisibility(
                        visible = !isCollapsed,
                        enter = expandVertically(tween(animMs)) + fadeIn(tween(animMs)),
                        exit = shrinkVertically(tween(animMs)) + fadeOut(tween(animMs))
                    ) {
                        WeekDaySectionBody(
                            dayHeader = dayHeader,
                            lectures = dayLectures,
                            liveNowMillis = liveNowMillis,
                            onLectureClick = onLectureClick
                        )
                    }
                    if (isCollapsed) {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = colors.line,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                } else {
                    WeekDaySectionBody(
                        dayHeader = dayHeader,
                        lectures = dayLectures,
                        liveNowMillis = liveNowMillis,
                        onLectureClick = onLectureClick
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekListDayStickyHeader(
    dayHeader: WeekDayHeaderInfo,
    lectureCount: Int,
    isCollapsed: Boolean,
    onTogglePastDay: (() -> Unit)?
) {
    val colors = AppTheme.colors
    val rightSummary = when {
        dayHeader.isHoliday -> "${dayHeader.shortDateLabel} · Holiday"
        lectureCount == 0 && !isCollapsed -> dayHeader.shortDateLabel
        lectureCount == 0 -> "${dayHeader.shortDateLabel} · No classes"
        lectureCount == 1 -> "${dayHeader.shortDateLabel} · 1 lecture"
        else -> "${dayHeader.shortDateLabel} · $lectureCount lectures"
    }

    val headerModifier = Modifier
        .fillMaxWidth()
        .background(colors.bg)
        .let { base ->
            if (onTogglePastDay != null) {
                base
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable(onClick = onTogglePastDay)
            } else {
                base.defaultMinSize(minHeight = 44.dp)
            }
        }
        .padding(top = 10.dp, bottom = 8.dp)
        .testTag("week_day_header_${dayHeader.dayName}")

    Row(
        modifier = headerModifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = dayHeader.dayName,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = when {
                    dayHeader.isToday -> colors.accentText
                    dayHeader.isPastDay && isCollapsed -> colors.muted
                    else -> colors.text
                }
            )
            if (dayHeader.isToday) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.chip),
                    color = colors.badgeBg,
                    modifier = Modifier.testTag("week_today_pill")
                ) {
                    Text(
                        text = "Today",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = colors.badgeText,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            if (dayHeader.isHoliday) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.chip),
                    color = colors.accentSoft
                ) {
                    Text(
                        text = "Holiday",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = colors.text,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = rightSummary,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = colors.muted
            )
            if (onTogglePastDay != null) {
                Icon(
                    imageVector = if (isCollapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                    contentDescription = if (isCollapsed) "Expand ${dayHeader.dayName}" else "Collapse ${dayHeader.dayName}",
                    tint = colors.muted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun WeekDaySectionBody(
    dayHeader: WeekDayHeaderInfo,
    lectures: List<WeekLectureItem>,
    liveNowMillis: Long,
    onLectureClick: (WeekLectureItem) -> Unit
) {
    val colors = AppTheme.colors
    if (dayHeader.isHoliday || lectures.isEmpty()) {
        val emptyText = when {
            dayHeader.isHoliday && !dayHeader.holidayTitle.isNullOrBlank() ->
                "${dayHeader.holidayTitle} · No lectures"
            dayHeader.isHoliday -> "No classes (Holiday)"
            else -> "No classes"
        }
        Text(
            text = emptyText,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
            color = colors.muted,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 2.dp, top = 2.dp, bottom = 14.dp)
                .testTag("week_empty_day_${dayHeader.dayName}")
        )
        return
    }

    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp)
            .clip(RoundedCornerShape(AppRadius.card))
            .testTag("week_day_group_${dayHeader.dayName}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            lectures.forEachIndexed { index, lecture ->
                val isNow = dayHeader.isToday && ScheduleClock.isLectureRunningNow(
                    start = lecture.start,
                    end = lecture.end,
                    dayName = dayHeader.dayName,
                    nowMillis = liveNowMillis
                )
                WeekListLectureRow(
                    lecture = lecture,
                    isNow = isNow,
                    onClick = { onLectureClick(lecture) }
                )
                if (index < lectures.lastIndex) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = colors.line,
                        modifier = Modifier.padding(start = 72.dp, end = 16.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun WeekListLectureRow(
    lecture: WeekLectureItem,
    isNow: Boolean,
    onClick: () -> Unit
) {
    val colors = AppTheme.colors
    val is24Hour = LocalIs24HourFormat.current
    val roomLabel = formatRoomChipLabel(lecture.room)
    val isLab = lecture.type.equals("Lab", ignoreCase = true)

    val rowModifier = Modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = 72.dp)
        .let { base ->
            if (isNow) {
                base
                    .padding(4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surface2.copy(alpha = 0.45f))
                    .border(1.5.dp, colors.indicator, RoundedCornerShape(12.dp))
            } else {
                base
            }
        }
        .clickable(onClick = onClick)
        .padding(horizontal = if (isNow) 12.dp else 16.dp, vertical = 12.dp)
        .testTag("week_lecture_row_${lecture.dayName}_${lecture.start}")

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.width(if (is24Hour) 56.dp else 68.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = FormatUtils.formatDisplayTime(lecture.start, is24Hour),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = if (isNow) colors.accentText else colors.text,
                maxLines = 1
            )
            Text(
                text = FormatUtils.formatDisplayTime(lecture.end, is24Hour),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = colors.muted,
                maxLines = 1
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = lecture.subject,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = colors.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!lecture.code.isNullOrBlank()) {
                    Text(
                        text = lecture.code,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = colors.muted,
                        maxLines = 1
                    )
                }
                if (isLab) {
                    Surface(
                        shape = RoundedCornerShape(AppRadius.chip),
                        color = Color.Transparent,
                        border = BorderStroke(1.dp, colors.outlineBorder)
                    ) {
                        Text(
                            text = "Lab",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = colors.accentText,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
                if (!lecture.secondaryLabel.isNullOrBlank()) {
                    val prefix = if (!lecture.code.isNullOrBlank() || isLab) "· " else ""
                    Text(
                        text = "$prefix${lecture.secondaryLabel}",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = colors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(AppRadius.chip),
                color = colors.accentSoft,
                modifier = Modifier.widthIn(max = 120.dp)
            ) {
                Text(
                    text = roomLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = colors.text,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
            if (isNow) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.chip),
                    color = colors.badgeBg,
                    modifier = Modifier.testTag("week_lecture_now_tag")
                ) {
                    Text(
                        text = "Now",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = colors.badgeText,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LectureDetailsBottomSheet(
    lecture: WeekLectureItem,
    onDismiss: () -> Unit
) {
    val colors = AppTheme.colors
    val is24Hour = LocalIs24HourFormat.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val typeLabel = if (lecture.type.equals("Lab", ignoreCase = true)) "Lab" else "Theory"
    val isLab = typeLabel == "Lab"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = AppRadius.sheet, topEnd = AppRadius.sheet),
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.line) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("week_lecture_details_sheet")
        ) {
            Text(
                text = lecture.subject,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = colors.text
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!lecture.code.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(AppRadius.chip),
                        color = colors.surface2
                    ) {
                        Text(
                            text = lecture.code,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = colors.text,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(AppRadius.chip),
                    color = if (isLab) Color.Transparent else colors.surface2,
                    border = if (isLab) BorderStroke(1.dp, colors.outlineBorder) else null
                ) {
                    Text(
                        text = typeLabel,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = if (isLab) colors.accentText else colors.muted,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Surface(
                shape = RoundedCornerShape(AppRadius.card),
                color = colors.bg,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    LectureDetailRow(
                        label = "Time",
                        value = "${lecture.dayName}, ${FormatUtils.formatDisplayTime(lecture.start, is24Hour)} to ${FormatUtils.formatDisplayTime(lecture.end, is24Hour)}"
                    )
                    HorizontalDivider(thickness = 1.dp, color = colors.line)
                    LectureDetailRow(
                        label = lecture.secondaryCaption,
                        value = lecture.secondaryLabel ?: "Not announced"
                    )
                    HorizontalDivider(thickness = 1.dp, color = colors.line)
                    LectureDetailRow(
                        label = "Room",
                        value = formatRoomDetailLabel(lecture.room)
                    )
                }
            }
        }
    }
}

@Composable
private fun LectureDetailRow(
    label: String,
    value: String
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            color = colors.muted
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = colors.text
        )
    }
}

@Composable
private fun WeekLoadingSkeleton() {
    val colors = AppTheme.colors
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("week_loading_skeleton")
    ) {
        repeat(2) {
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.surface2)
            )
            Surface(
                shape = RoundedCornerShape(AppRadius.card),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    repeat(3) { rowIdx ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(72.dp)
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(48.dp)
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(colors.surface2)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.75f)
                                        .height(14.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(colors.surface2)
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.5f)
                                        .height(12.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(colors.surface2)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .width(52.dp)
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(AppRadius.chip))
                                    .background(colors.accentSoft.copy(alpha = 0.5f))
                            )
                        }
                        if (rowIdx < 2) {
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = colors.line,
                                modifier = Modifier.padding(start = 72.dp, end = 16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekEmptyState(
    title: String,
    actionLabel: String?,
    onAction: (() -> Unit)?
) {
    val colors = AppTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("week_empty_state"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(AppRadius.card),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.surface2),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CalendarMonth,
                        contentDescription = null,
                        tint = colors.sand500,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = colors.text
                )
                if (!actionLabel.isNullOrBlank() && onAction != null) {
                    Button(
                        onClick = onAction,
                        shape = RoundedCornerShape(AppRadius.input),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("week_empty_change_class_button")
                    ) {
                        Text(
                            text = actionLabel,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                    }
                }
            }
        }
    }
}
