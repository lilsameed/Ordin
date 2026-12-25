package com.example.ui.components

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ExamDayStripItem
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.ScheduleClock
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val SmoothDecelerateEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Shared smooth directional transition for Home schedule content when changing dates
 * via the top date strip (used across both normal and exam modes for students and teachers).
 */
fun AnimatedContentTransitionScope<String>.homeDateContentTransitionSpec(
    reducedMotion: Boolean
): ContentTransform {
    if (reducedMotion) {
        return fadeIn(tween(120)) togetherWith fadeOut(tween(100))
    }
    val direction = if (targetState >= initialState) 1 else -1
    return (slideInHorizontally(
        animationSpec = tween(durationMillis = 280, easing = SmoothDecelerateEasing),
        initialOffsetX = { fullWidth -> (fullWidth * 0.08f).toInt() * direction }
    ) + fadeIn(
        animationSpec = tween(durationMillis = 240, easing = SmoothDecelerateEasing)
    )) togetherWith (slideOutHorizontally(
        animationSpec = tween(durationMillis = 200, easing = SmoothDecelerateEasing),
        targetOffsetX = { fullWidth -> -(fullWidth * 0.06f).toInt() * direction }
    ) + fadeOut(
        animationSpec = tween(durationMillis = 150, easing = FastOutLinearInEasing)
    )) using SizeTransform(clip = false)
}

/**
 * Fixed single-week date selector used on the Home screen across both normal lecture days
 * and the exam period. Never scrolls horizontally; renders one fixed row with a GPU-gliding
 * active pill, drag-to-scrub support, smooth pill-synchronized text transitions, real
 * Asia/Karachi dates, and Today outline.
 */
@Composable
fun HomeDateStripCard(
    items: List<ExamDayStripItem>,
    selectedDateKey: String,
    onDateSelected: (ExamDayStripItem) -> Unit,
    hasActiveSelection: Boolean = true,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val colors = AppTheme.colors
    val reducedMotion = AppTheme.reducedMotion
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val showHolidayRow = remember(items) { items.any { it.isHoliday } }

    val selectedIndex = remember(items, selectedDateKey) {
        items.indexOfFirst { it.dateKey == selectedDateKey }.coerceAtLeast(0)
    }

    val pillIndex = remember { Animatable(selectedIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }

    val currentItems by rememberUpdatedState(items)
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOnDateSelected by rememberUpdatedState(onDateSelected)

    LaunchedEffect(selectedIndex, items.size, reducedMotion) {
        val clampedTarget = selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)).toFloat()
        if (!isDragging) {
            if (reducedMotion) {
                pillIndex.snapTo(clampedTarget)
            } else {
                pillIndex.animateTo(
                    targetValue = clampedTarget,
                    animationSpec = spring(
                        dampingRatio = 0.88f,
                        stiffness = 400f
                    )
                )
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_day_strip")
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .pointerInput(items.size, reducedMotion) {
                    val count = items.size.coerceAtLeast(1)
                    if (count <= 1) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = {
                            isDragging = true
                        },
                        onDragEnd = {
                            isDragging = false
                            val list = currentItems
                            val targetIdx = pillIndex.value.roundToInt().coerceIn(0, (list.size - 1).coerceAtLeast(0))
                            if (targetIdx != currentSelectedIndex && targetIdx in list.indices) {
                                if (!reducedMotion) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                currentOnDateSelected(list[targetIdx])
                            }
                            scope.launch {
                                if (reducedMotion) {
                                    pillIndex.snapTo(targetIdx.toFloat())
                                } else {
                                    pillIndex.animateTo(
                                        targetValue = targetIdx.toFloat(),
                                        animationSpec = spring(
                                            dampingRatio = 0.88f,
                                            stiffness = 400f
                                        )
                                    )
                                }
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                            val target = currentSelectedIndex.toFloat()
                            scope.launch {
                                if (reducedMotion) {
                                    pillIndex.snapTo(target)
                                } else {
                                    pillIndex.animateTo(
                                        targetValue = target,
                                        animationSpec = spring(
                                            dampingRatio = 0.88f,
                                            stiffness = 400f
                                        )
                                    )
                                }
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val slotPx = (size.width.toFloat() / count).coerceAtLeast(1f)
                            val next = (pillIndex.value + dragAmount / slotPx)
                                .coerceIn(0f, (count - 1).toFloat())
                            scope.launch {
                                pillIndex.snapTo(next)
                            }
                        }
                    )
                }
        ) {
            val count = items.size.coerceAtLeast(1)
            val slotWidth = maxWidth / count
            val slotWidthPx = with(density) { slotWidth.toPx() }
            val slotHeight = if (showHolidayRow) 60.dp else 56.dp

            if (hasActiveSelection) {
                Box(
                    modifier = Modifier
                        .width(slotWidth)
                        .height(slotHeight)
                        .graphicsLayer {
                            val maxIndex = (count - 1).coerceAtLeast(0).toFloat()
                            translationX = pillIndex.value.coerceIn(0f, maxIndex) * slotWidthPx
                        }
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.primary)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { index, item ->
                    val isSelected = hasActiveSelection && index == selectedIndex
                    DayStripSlotButton(
                        index = index,
                        dayName = item.dayName,
                        shortName = item.shortDayName,
                        dateNumber = item.dayOfMonth,
                        isToday = item.isToday,
                        isSelected = isSelected,
                        hasActiveSelection = hasActiveSelection,
                        pillIndexProvider = { pillIndex.value },
                        isHoliday = item.isHoliday,
                        showHolidayRow = showHolidayRow,
                        compactLabel = count >= 7,
                        reducedMotion = reducedMotion,
                        onClick = {
                            if (!reducedMotion) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onDateSelected(item)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/**
 * Legacy day-name wrapper delegating directly to [HomeDateStripCard] so every day strip
 * shares the exact same fixed-row layout, size, and animation.
 */
@Composable
fun DayStripCard(
    daysList: List<String>,
    selectedDay: String,
    onDaySelected: (String) -> Unit,
    hasLecturesByDay: Map<String, Boolean>,
    nowMillis: Long = System.currentTimeMillis(),
    holidayDays: Set<String> = emptySet(),
    hasActiveSelection: Boolean = true,
    modifier: Modifier = Modifier
) {
    val todayDayName = remember(nowMillis) { ScheduleClock.getKarachiActualDayName(nowMillis) }
    val items = remember(daysList, nowMillis, holidayDays, todayDayName) {
        val cal = ScheduleClock.getKarachiCalendar(nowMillis)
        val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
        val daysOffsetToMonday = when (dayOfWeek) {
            Calendar.MONDAY -> 0
            Calendar.TUESDAY -> -1
            Calendar.WEDNESDAY -> -2
            Calendar.THURSDAY -> -3
            Calendar.FRIDAY -> -4
            Calendar.SATURDAY -> 2
            Calendar.SUNDAY -> 1
            else -> 0
        }
        cal.add(Calendar.DAY_OF_YEAR, daysOffsetToMonday)
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = ScheduleClock.KARACHI_TZ }
        val monthShortFmt = SimpleDateFormat("MMM", Locale.US).apply { timeZone = ScheduleClock.KARACHI_TZ }

        daysList.map { dayName ->
            val dayCal = cal.clone() as Calendar
            val offsetFromMonday = when (dayName.lowercase(Locale.US)) {
                "monday" -> 0
                "tuesday" -> 1
                "wednesday" -> 2
                "thursday" -> 3
                "friday" -> 4
                "saturday" -> 5
                "sunday" -> 6
                else -> 0
            }
            dayCal.add(Calendar.DAY_OF_YEAR, offsetFromMonday)
            ExamDayStripItem(
                dateKey = dateFmt.format(dayCal.time),
                dayName = dayName,
                shortDayName = dayName.take(3),
                dayOfMonth = dayCal.get(Calendar.DAY_OF_MONTH),
                monthShort = monthShortFmt.format(dayCal.time),
                isToday = dayName.equals(todayDayName, ignoreCase = true),
                hasExam = false,
                showMonthBadge = false,
                isPostExamClassDay = false,
                isHoliday = holidayDays.any { it.equals(dayName, ignoreCase = true) }
            )
        }
    }
    val selectedDateKey = remember(items, selectedDay) {
        items.firstOrNull { it.dayName.equals(selectedDay, ignoreCase = true) }?.dateKey
            ?: items.firstOrNull()?.dateKey.orEmpty()
    }

    HomeDateStripCard(
        items = items,
        selectedDateKey = selectedDateKey,
        onDateSelected = { onDaySelected(it.dayName) },
        hasActiveSelection = hasActiveSelection,
        modifier = modifier
    )
}

@Composable
private fun DayStripSlotButton(
    index: Int,
    dayName: String,
    shortName: String,
    dateNumber: Int,
    isToday: Boolean,
    isSelected: Boolean,
    hasActiveSelection: Boolean,
    pillIndexProvider: () -> Float,
    isHoliday: Boolean = false,
    showHolidayRow: Boolean = false,
    compactLabel: Boolean = false,
    reducedMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val activeFraction = if (hasActiveSelection) {
        (1f - abs(pillIndexProvider() - index)).coerceIn(0f, 1f)
    } else {
        0f
    }

    val pressScale by animateFloatAsState(
        targetValue = if (!reducedMotion && isPressed) 0.95f else 1f,
        animationSpec = spring(
            dampingRatio = 0.85f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "day_slot_press_scale_$dayName"
    )

    val unselectedLabelColor = if (isToday) colors.accentText else colors.muted
    val unselectedNumberColor = if (isToday) colors.accentText else colors.text
    val unselectedHolidayDotColor = if (isToday) colors.accentText else colors.indicator

    val dayLabelColor = lerp(unselectedLabelColor, colors.onPrimary, activeFraction)
    val dateNumberColor = lerp(unselectedNumberColor, colors.onPrimary, activeFraction)
    val todayBorderColor = if (isToday) {
        colors.accent.copy(alpha = (1f - activeFraction).coerceIn(0f, 1f))
    } else {
        Color.Transparent
    }
    val holidayDotColor = if (isHoliday) {
        lerp(unselectedHolidayDotColor, colors.onPrimary, activeFraction)
    } else {
        Color.Transparent
    }
    val isVisuallyActive = activeFraction >= 0.5f
    val slotHeight = if (showHolidayRow) 60.dp else 56.dp

    Box(
        modifier = modifier
            .height(slotHeight)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(RoundedCornerShape(12.dp))
            .border(
                width = 1.5.dp,
                color = todayBorderColor,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .semantics {
                selected = isSelected
                if (isHoliday) {
                    contentDescription = "$dayName $dateNumber, Holiday"
                }
            }
            .testTag("day_column_$dayName"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(vertical = 4.dp)
        ) {
            Text(
                text = if (isToday) "Today" else shortName,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = if (compactLabel) 10.sp else 11.sp),
                fontWeight = if (isToday || isVisuallyActive) FontWeight.SemiBold else FontWeight.Medium,
                color = dayLabelColor,
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = String.format(Locale.US, "%d", dateNumber),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                fontWeight = if (isVisuallyActive || isToday) FontWeight.SemiBold else FontWeight.Medium,
                color = dateNumberColor,
                maxLines = 1,
                softWrap = false
            )
            if (showHolidayRow) {
                Spacer(modifier = Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(holidayDotColor)
                        .then(
                            if (isHoliday) Modifier.testTag("day_holiday_mark_$dayName") else Modifier
                        )
                )
            }
        }
    }
}
