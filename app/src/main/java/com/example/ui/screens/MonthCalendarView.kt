package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.ScheduleClock

private val WEEKDAY_HEADERS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/**
 * Classic Month + Grid calendar view: Monday-first 5 or 6 week grid card with
 * up to 3 course-toned dots per day (+ when more than 3), Today on a sand-400
 * rounded square, Selected day on a black/white filled circle, swipe left/right
 * month navigation, and an inline Day panel directly below in the same scroll page.
 */
@Composable
fun MonthCalendarView(
    calendarData: MonthCalendarData,
    selectedDateKey: String,
    liveNowMillis: Long,
    onSelectDate: (MonthCalendarCell) -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onLectureClick: (WeekLectureItem) -> Unit,
    searchQuery: String = "",
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val isSearching = searchQuery.isNotBlank()
    val allCells = remember(calendarData) { calendarData.weeks.flatten() }
    val totalMatchesInMonth = remember(allCells) {
        allCells.filter { it.inCurrentMonth && !it.isHoliday }.sumOf { it.lectures.size }
    }
    val selectedCell = remember(allCells, selectedDateKey) {
        allCells.firstOrNull { it.dateKey == selectedDateKey }
            ?: allCells.firstOrNull { it.dateKey == calendarData.defaultSelectedDateKey }
            ?: allCells.firstOrNull { it.inCurrentMonth }
            ?: allCells.first()
    }

    var accumulatedDrag by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp)
            .testTag("month_calendar_scroll"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Calendar Card fitting full screen width without horizontal scroll
        Surface(
            shape = RoundedCornerShape(AppRadius.card),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(calendarData.monthTitle) {
                    detectHorizontalDragGestures(
                        onDragStart = { accumulatedDrag = 0f },
                        onDragEnd = {
                            if (accumulatedDrag <= -72f) {
                                onNextMonth()
                            } else if (accumulatedDrag >= 72f) {
                                onPreviousMonth()
                            }
                            accumulatedDrag = 0f
                        },
                        onDragCancel = { accumulatedDrag = 0f },
                        onHorizontalDrag = { _, dragAmount ->
                            accumulatedDrag += dragAmount
                        }
                    )
                }
                .testTag("month_calendar_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 12.dp)
            ) {
                // Weekday header row (Mon to Sun, Monday first)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                ) {
                    WEEKDAY_HEADERS.forEachIndexed { index, label ->
                        val isMutedWeekendHeader = (index == 5 && !calendarData.hasSaturdayLectures) ||
                            (index == 6 && !calendarData.hasSundayLectures)
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = if (isMutedWeekendHeader) colors.disabled else colors.muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // 5 or 6 calendar week rows
                calendarData.weeks.forEach { weekRow ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        weekRow.forEach { cell ->
                            val isSelected = cell.dateKey == selectedCell.dateKey
                            val isMutedWeekend = cell.isWeekend && (
                                (cell.dayName == "Saturday" && !calendarData.hasSaturdayLectures) ||
                                    (cell.dayName == "Sunday" && !calendarData.hasSundayLectures)
                                )
                            MonthCalendarDayCell(
                                cell = cell,
                                isSelected = isSelected,
                                isMutedWeekend = isMutedWeekend,
                                isSearchMatchHighlight = isSearching && cell.inCurrentMonth && !cell.isHoliday && cell.lectures.isNotEmpty(),
                                onClick = { onSelectDate(cell) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Day Panel directly below the calendar with smooth directional transition
        val reducedMotion = AppTheme.reducedMotion
        AnimatedContent(
            targetState = selectedCell,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(120)) togetherWith fadeOut(tween(100))
                } else {
                    val direction = if (targetState.dateKey >= initialState.dateKey) 1 else -1
                    (slideInHorizontally(
                        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                        initialOffsetX = { fullWidth -> (fullWidth * 0.12f).toInt() * direction }
                    ) + fadeIn(
                        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                    )) togetherWith (slideOutHorizontally(
                        animationSpec = tween(durationMillis = 170, easing = FastOutSlowInEasing),
                        targetOffsetX = { fullWidth -> -(fullWidth * 0.10f).toInt() * direction }
                    ) + fadeOut(
                        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing)
                    )) using SizeTransform(clip = false)
                }
            },
            label = "month_day_panel_transition"
        ) { targetCell ->
            MonthDayDetailPanel(
                cell = targetCell,
                liveNowMillis = liveNowMillis,
                searchQuery = searchQuery,
                monthTitle = calendarData.monthTitle,
                totalMatchesInMonth = totalMatchesInMonth,
                onLectureClick = onLectureClick
            )
        }
    }
}

@Composable
private fun MonthCalendarDayCell(
    cell: MonthCalendarCell,
    isSelected: Boolean,
    isMutedWeekend: Boolean,
    isSearchMatchHighlight: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val palette = colors.coursePalette
    val lectureCount = if (cell.isHoliday) 0 else cell.lectures.size

    val accessibilityLabel = when {
        cell.isHoliday -> "${cell.fullDateLabel}, Holiday"
        lectureCount == 0 -> "${cell.fullDateLabel}, no classes"
        lectureCount == 1 -> "${cell.fullDateLabel}, 1 lecture"
        else -> "${cell.fullDateLabel}, $lectureCount lectures"
    }

    val reducedMotion = AppTheme.reducedMotion
    val animColorSpec = if (reducedMotion) tween<Color>(0) else tween<Color>(200)

    val badgeBgColor by animateColorAsState(
        targetValue = when {
            isSelected -> colors.primary
            cell.isToday -> colors.accent
            isSearchMatchHighlight -> colors.accentSoft
            else -> Color.Transparent
        },
        animationSpec = animColorSpec,
        label = "month_day_bg_${cell.dateKey}"
    )

    val badgeBorderColor by animateColorAsState(
        targetValue = if (isSelected && cell.isToday) colors.accent else Color.Transparent,
        animationSpec = animColorSpec,
        label = "month_day_border_${cell.dateKey}"
    )

    val badgeScale by animateFloatAsState(
        targetValue = if (isSelected) 1.06f else 1f,
        animationSpec = if (reducedMotion) tween(0) else spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "month_day_scale_${cell.dateKey}"
    )

    val numberColor by animateColorAsState(
        targetValue = when {
            isSelected -> colors.onPrimary
            cell.isToday -> colors.onAccent
            !cell.inCurrentMonth -> colors.disabled
            isMutedWeekend -> colors.disabled
            else -> colors.text
        },
        animationSpec = animColorSpec,
        label = "month_day_text_${cell.dateKey}"
    )

    val badgeShape = if (isSelected) CircleShape else RoundedCornerShape(8.dp)

    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 50.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = accessibilityLabel
                selected = isSelected
            }
            .padding(vertical = 4.dp)
            .testTag("month_day_cell_${cell.dateKey}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .scale(badgeScale)
                .size(30.dp)
                .clip(badgeShape)
                .background(badgeBgColor)
                .border(2.dp, badgeBorderColor, badgeShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = cell.dateNumber.toString(),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = if (isSelected || cell.isToday) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = numberColor,
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.height(3.dp))

        // Up to 3 course-toned dots, plus "+" if more than 3 lectures; distinct holiday mark on holidays
        Row(
            modifier = Modifier.height(10.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (cell.isHoliday) {
                val markAlpha = if (cell.inCurrentMonth) 1f else 0.4f
                Box(
                    modifier = Modifier
                        .width(12.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.indicator.copy(alpha = markAlpha))
                        .testTag("month_holiday_mark_${cell.dateKey}")
                )
            } else if (cell.lectures.isNotEmpty()) {
                val dotAlpha = if (cell.inCurrentMonth) 1f else 0.4f
                val visibleDots = cell.lectures.take(3)
                visibleDots.forEach { lec ->
                    val tone = palette[courseTintIndex(lec.code, lec.subject, palette.size)]
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(tone.bar.copy(alpha = dotAlpha))
                    )
                }
                if (cell.lectures.size > 3) {
                    Text(
                        text = "+",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            lineHeight = 9.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = colors.muted.copy(alpha = dotAlpha)
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthDayDetailPanel(
    cell: MonthCalendarCell,
    liveNowMillis: Long,
    searchQuery: String = "",
    monthTitle: String = "",
    totalMatchesInMonth: Int = 0,
    onLectureClick: (WeekLectureItem) -> Unit
) {
    val colors = AppTheme.colors
    val isSearching = searchQuery.isNotBlank()
    val lectureCount = if (cell.isHoliday) 0 else cell.lectures.size
    val headerText = when {
        cell.isHoliday -> cell.shortDateWithMonth
        lectureCount == 0 -> cell.shortDateWithMonth
        lectureCount == 1 -> "${cell.shortDateWithMonth}, 1 lecture"
        else -> "${cell.shortDateWithMonth}, $lectureCount lectures"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("month_day_panel"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = headerText,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = if (cell.isToday) colors.accentText else colors.text,
                modifier = Modifier.testTag("month_day_panel_header")
            )
            if (cell.isToday) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.chip),
                    color = colors.badgeBg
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
            if (cell.isHoliday) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.chip),
                    color = colors.accentSoft,
                    modifier = Modifier.testTag("month_day_holiday_tag")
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

        if (cell.isHoliday || cell.lectures.isEmpty()) {
            val emptyMessage = when {
                cell.isHoliday && !cell.holidayTitle.isNullOrBlank() -> "${cell.holidayTitle} · No lectures"
                cell.isHoliday -> "No classes (Holiday)"
                isSearching && totalMatchesInMonth == 0 ->
                    "No lectures match \"${searchQuery.trim()}\" in ${monthTitle.ifBlank { "this month" }}"
                isSearching -> "No matching lectures on this day"
                else -> "No classes"
            }
            Text(
                text = emptyMessage,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                color = colors.muted,
                modifier = Modifier
                    .padding(horizontal = 2.dp, vertical = 4.dp)
                    .testTag("month_day_panel_empty")
            )
        } else {
            Surface(
                shape = RoundedCornerShape(AppRadius.card),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AppRadius.card))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    cell.lectures.forEachIndexed { index, lecture ->
                        val isNow = cell.isToday && ScheduleClock.isLectureRunningNow(
                            start = lecture.start,
                            end = lecture.end,
                            dayName = cell.dayName,
                            nowMillis = liveNowMillis
                        )
                        WeekListLectureRow(
                            lecture = lecture,
                            isNow = isNow,
                            onClick = { onLectureClick(lecture) }
                        )
                        if (index < cell.lectures.lastIndex) {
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
