package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.ScheduleClock
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

/**
 * Slim Mon-Fri day strip with real Asia/Karachi dates, a smoothly sliding selected pill,
 * volume-preserving squash-and-stretch feedback on all day/date buttons, and a subtle Today marker.
 */
@Composable
fun DayStripCard(
    daysList: List<String>,
    selectedDay: String,
    onDaySelected: (String) -> Unit,
    hasLecturesByDay: Map<String, Boolean>,
    nowMillis: Long = System.currentTimeMillis(),
    holidayDays: Set<String> = emptySet(),
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val reducedMotion = AppTheme.reducedMotion
    val haptics = LocalHapticFeedback.current
    val todayDayName = remember(nowMillis) { ScheduleClock.getKarachiActualDayName(nowMillis) }

    val dayDates = remember(daysList, nowMillis) {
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
            val dateNumber = dayCal.get(Calendar.DAY_OF_MONTH)
            val isToday = dayName.equals(todayDayName, ignoreCase = true)
            Pair(dateNumber, isToday)
        }
    }

    val selectedIndex = remember(daysList, selectedDay) {
        daysList.indexOfFirst { it.equals(selectedDay, ignoreCase = true) }.coerceAtLeast(0)
    }

    // Track pill squash-and-stretch when switching days or re-tapping the selected day
    var previousSelectedIndex by remember { mutableIntStateOf(selectedIndex) }
    var pillPulseTrigger by remember { mutableIntStateOf(0) }
    var lastJumpDistance by remember { mutableIntStateOf(0) }
    var selectedSlotPressed by remember { mutableIntStateOf(-1) }

    val pillScaleX = remember { Animatable(1f) }
    val pillScaleY = remember { Animatable(1f) }

    LaunchedEffect(selectedIndex, pillPulseTrigger) {
        val distance = abs(selectedIndex - previousSelectedIndex)
        val effectiveDistance = if (distance > 0) distance else lastJumpDistance
        val isInitialComposition = distance == 0 && pillPulseTrigger == 0
        previousSelectedIndex = selectedIndex

        if (isInitialComposition) return@LaunchedEffect

        if (reducedMotion) {
            pillScaleX.snapTo(1f)
            pillScaleY.snapTo(1f)
            return@LaunchedEffect
        }

        if (effectiveDistance > 0) {
            // Horizontal travel: stretch wide along travel axis, squash on landing, then springy stretch & settle
            val travelStretchX = (1.18f + (effectiveDistance - 1).coerceAtMost(3) * 0.04f)
            val travelSquashY = (0.85f - (effectiveDistance - 1).coerceAtMost(3) * 0.02f)

            val jobX = launch {
                pillScaleX.animateTo(
                    targetValue = 1f,
                    animationSpec = keyframes {
                        durationMillis = 440
                        1.0f at 0
                        travelStretchX at 110 using FastOutSlowInEasing
                        0.87f at 225 using FastOutSlowInEasing
                        1.06f at 320 using LinearOutSlowInEasing
                        0.98f at 385 using LinearOutSlowInEasing
                        1.0f at 440
                    }
                )
            }
            val jobY = launch {
                pillScaleY.animateTo(
                    targetValue = 1f,
                    animationSpec = keyframes {
                        durationMillis = 440
                        1.0f at 0
                        travelSquashY at 110 using FastOutSlowInEasing
                        1.15f at 225 using FastOutSlowInEasing
                        0.94f at 320 using LinearOutSlowInEasing
                        1.02f at 385 using LinearOutSlowInEasing
                        1.0f at 440
                    }
                )
            }
            jobX.join()
            jobY.join()
            lastJumpDistance = 0
        } else {
            // Same-day tap: crisp vertical squash -> rebound stretch -> settle
            val jobX = launch {
                pillScaleX.animateTo(
                    targetValue = 1f,
                    animationSpec = keyframes {
                        durationMillis = 400
                        1.0f at 0
                        1.18f at 75 using FastOutSlowInEasing
                        0.88f at 175 using FastOutSlowInEasing
                        1.06f at 265 using LinearOutSlowInEasing
                        0.98f at 335 using LinearOutSlowInEasing
                        1.0f at 400
                    }
                )
            }
            val jobY = launch {
                pillScaleY.animateTo(
                    targetValue = 1f,
                    animationSpec = keyframes {
                        durationMillis = 400
                        1.0f at 0
                        0.84f at 75 using FastOutSlowInEasing
                        1.14f at 175 using FastOutSlowInEasing
                        0.94f at 265 using LinearOutSlowInEasing
                        1.02f at 335 using LinearOutSlowInEasing
                        1.0f at 400
                    }
                )
            }
            jobX.join()
            jobY.join()
        }
    }

    val isActivePillPressed = selectedSlotPressed == selectedIndex
    val activePillPressScaleX by animateFloatAsState(
        targetValue = if (!reducedMotion && isActivePillPressed) 1.12f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow),
        label = "active_pill_press_scale_x"
    )
    val activePillPressScaleY by animateFloatAsState(
        targetValue = if (!reducedMotion && isActivePillPressed) 0.88f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow),
        label = "active_pill_press_scale_y"
    )

    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        modifier = modifier.fillMaxWidth()
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            val count = daysList.size.coerceAtLeast(1)
            val slotWidth = maxWidth / count
            val pillOffsetX by animateDpAsState(
                targetValue = slotWidth * selectedIndex,
                animationSpec = if (reducedMotion) {
                    tween(durationMillis = 0)
                } else {
                    spring(
                        dampingRatio = 0.72f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                },
                label = "day_strip_pill_offset"
            )

            // Smoothly sliding active pill with volume-preserving squash-and-stretch
            val slotHeight = if (holidayDays.isNotEmpty()) 60.dp else 56.dp
            Box(
                modifier = Modifier
                    .offset(x = pillOffsetX)
                    .width(slotWidth)
                    .height(slotHeight)
                    .graphicsLayer {
                        scaleX = pillScaleX.value * activePillPressScaleX
                        scaleY = pillScaleY.value * activePillPressScaleY
                    }
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.primary)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                daysList.forEachIndexed { index, dayName ->
                    val isSelected = index == selectedIndex
                    val shortName = dayName.take(3)
                    val (dateNumber, isToday) = dayDates.getOrElse(index) { Pair(1, false) }
                    val isHoliday = holidayDays.any { it.equals(dayName, ignoreCase = true) }

                    DayStripSlotButton(
                        dayName = dayName,
                        shortName = shortName,
                        dateNumber = dateNumber,
                        isToday = isToday,
                        isSelected = isSelected,
                        isHoliday = isHoliday,
                        showHolidayRow = holidayDays.isNotEmpty(),
                        reducedMotion = reducedMotion,
                        onPressedChange = { pressed ->
                            if (pressed) {
                                selectedSlotPressed = index
                            } else if (selectedSlotPressed == index) {
                                selectedSlotPressed = -1
                            }
                        },
                        onClick = {
                            if (!reducedMotion) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            lastJumpDistance = abs(index - selectedIndex)
                            pillPulseTrigger++
                            onDaySelected(dayName)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun DayStripSlotButton(
    dayName: String,
    shortName: String,
    dateNumber: Int,
    isToday: Boolean,
    isSelected: Boolean,
    isHoliday: Boolean = false,
    showHolidayRow: Boolean = false,
    reducedMotion: Boolean,
    onPressedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    LaunchedEffect(isPressed) {
        onPressedChange(isPressed)
    }

    // Press-down elastic squash (wide & compressed)
    val pressScaleX by animateFloatAsState(
        targetValue = if (!reducedMotion && isPressed) 1.13f else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMediumLow),
        label = "day_slot_press_scale_x_$dayName"
    )
    val pressScaleY by animateFloatAsState(
        targetValue = if (!reducedMotion && isPressed) 0.87f else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMediumLow),
        label = "day_slot_press_scale_y_$dayName"
    )

    // Tap & selection rebound squash-and-stretch
    var tapBounceTrigger by remember { mutableIntStateOf(0) }
    val bounceScaleX = remember { Animatable(1f) }
    val bounceScaleY = remember { Animatable(1f) }

    LaunchedEffect(tapBounceTrigger) {
        if (tapBounceTrigger == 0) return@LaunchedEffect
        if (reducedMotion) {
            bounceScaleX.snapTo(1f)
            bounceScaleY.snapTo(1f)
            return@LaunchedEffect
        }

        val jobX = launch {
            bounceScaleX.animateTo(
                targetValue = 1f,
                animationSpec = keyframes {
                    durationMillis = 420
                    1.0f at 0
                    1.18f at 75 using FastOutSlowInEasing
                    0.87f at 180 using FastOutSlowInEasing
                    1.07f at 275 using LinearOutSlowInEasing
                    0.98f at 350 using LinearOutSlowInEasing
                    1.0f at 420
                }
            )
        }
        val jobY = launch {
            bounceScaleY.animateTo(
                targetValue = 1f,
                animationSpec = keyframes {
                    durationMillis = 420
                    1.0f at 0
                    0.84f at 75 using FastOutSlowInEasing
                    1.16f at 180 using FastOutSlowInEasing
                    0.93f at 275 using LinearOutSlowInEasing
                    1.02f at 350 using LinearOutSlowInEasing
                    1.0f at 420
                }
            )
        }
        jobX.join()
        jobY.join()
    }

    val colorAnimSpec = if (reducedMotion) {
        tween<Color>(durationMillis = 0)
    } else {
        tween<Color>(durationMillis = 200)
    }

    val dayLabelColor by animateColorAsState(
        targetValue = when {
            isSelected -> colors.onPrimary
            isToday -> colors.accentText
            else -> colors.muted
        },
        animationSpec = colorAnimSpec,
        label = "day_label_color_$dayName"
    )
    val dateNumberColor by animateColorAsState(
        targetValue = when {
            isSelected -> colors.onPrimary
            isToday -> colors.accentText
            else -> colors.text
        },
        animationSpec = colorAnimSpec,
        label = "date_number_color_$dayName"
    )
    val todayBorderColor by animateColorAsState(
        targetValue = if (isToday && !isSelected) colors.accent else Color.Transparent,
        animationSpec = colorAnimSpec,
        label = "today_border_color_$dayName"
    )

    val holidayDotColor by animateColorAsState(
        targetValue = when {
            !isHoliday -> Color.Transparent
            isSelected -> colors.onPrimary
            isToday -> colors.accentText
            else -> colors.indicator
        },
        animationSpec = colorAnimSpec,
        label = "holiday_dot_color_$dayName"
    )
    val slotHeight = if (showHolidayRow) 60.dp else 56.dp

    Box(
        modifier = modifier
            .height(slotHeight)
            .graphicsLayer {
                scaleX = pressScaleX * bounceScaleX.value
                scaleY = pressScaleY * bounceScaleY.value
            }
            .clip(RoundedCornerShape(12.dp))
            .border(
                width = 1.5.dp,
                color = todayBorderColor,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Tab
            ) {
                tapBounceTrigger++
                onClick()
            }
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
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                fontWeight = if (isToday || isSelected) FontWeight.SemiBold else FontWeight.Medium,
                color = dayLabelColor
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = String.format(Locale.US, "%d", dateNumber),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Medium,
                color = dateNumberColor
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
