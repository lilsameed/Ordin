package com.example.ui.screens

import android.content.res.Configuration
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.ScheduleClock
import kotlin.math.roundToInt

private val TIME_AXIS_WIDTH = 46.dp
private val DAY_HEADER_HEIGHT = 56.dp
private val HOUR_HEIGHT = 80.dp
private const val BREAK_START_MIN = 12 * 60 + 50
private const val BREAK_END_MIN = 13 * 60 + 10

private data class PositionedGridBlock(
    val lecture: WeekLectureItem,
    val startMin: Int,
    val endMin: Int,
    val laneIndex: Int,
    val laneCount: Int
)

/**
 * Custom fling behavior that snaps horizontal scroll cleanly to whole column boundaries
 * so a day column is never cut in half at the left or right edge after scrolling.
 */
private class ColumnSnapFlingBehavior(
    private val getScrollOffset: () -> Int,
    private val columnWidthPx: Float,
    private val maxColumnIndex: Int,
    private val animateTo: suspend (Int) -> Unit
) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        if (columnWidthPx <= 1f || maxColumnIndex <= 0) return 0f
        val current = getScrollOffset().toFloat()
        val decay = exponentialDecay<Float>(frictionMultiplier = 2.2f)
        val projected = decay.calculateTargetValue(current, initialVelocity)
        val rawIndex = (projected / columnWidthPx).roundToInt()
        val currentIndex = (current / columnWidthPx).roundToInt()
        val steppedIndex = when {
            initialVelocity > 350f -> (currentIndex + 1).coerceAtLeast(rawIndex)
            initialVelocity < -350f -> (currentIndex - 1).coerceAtMost(rawIndex)
            else -> rawIndex
        }.coerceIn(0, maxColumnIndex)
        val targetPx = (steppedIndex * columnWidthPx).roundToInt()
        animateTo(targetPx)
        return 0f
    }
}

/**
 * Calendar-style weekly Grid view with proportional lecture blocks, fixed opaque left
 * time axis, sticky day headers, whole-column snap scrolling (never cutting a column
 * in half), course-toned blocks, live Now indicator line, and subtle hatched break band.
 */
@Composable
fun WeekGridView(
    dateInfo: WeekDateInfo,
    scheduleByDay: Map<String, List<WeekLectureItem>>,
    liveNowMillis: Long,
    onLectureClick: (WeekLectureItem) -> Unit,
    fullScheduleByDay: Map<String, List<WeekLectureItem>> = scheduleByDay,
    searchQuery: String = "",
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val reducedMotion = AppTheme.reducedMotion
    val isSearching = searchQuery.isNotBlank()
    val hasFilteredLectures = remember(scheduleByDay) { hasAnyScheduledLectures(scheduleByDay) }

    val timeRange = remember(scheduleByDay, fullScheduleByDay, hasFilteredLectures) {
        computeGridTimeRange(if (hasFilteredLectures) scheduleByDay else fullScheduleByDay)
    }
    val totalHours = (timeRange.endHour - timeRange.startHour).coerceAtLeast(2)
    val totalGridHeight = HOUR_HEIGHT * totalHours
    val startBaseMin = timeRange.startHour * 60
    val endBaseMin = timeRange.endHour * 60

    val positionedByDay = remember(scheduleByDay, dateInfo.days) {
        dateInfo.days.associate { dayHeader ->
            val raw = if (dayHeader.isHoliday) emptyList() else scheduleByDay[dayHeader.dayName].orEmpty()
            dayHeader.dayName to layoutDayOverlapBlocks(raw)
        }
    }

    val horizontalScrollState = rememberScrollState()
    val verticalScrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(bottom = 12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(AppRadius.card),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(AppRadius.card))
                .testTag("week_grid_container")
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val availableGridWidth = (maxWidth - TIME_AXIS_WIDTH).coerceAtLeast(180.dp)
                val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
                    availableGridWidth >= 520.dp
                val dayCount = dateInfo.days.size.coerceAtLeast(1)

                // Show an exact integer number of full columns: 2 in portrait, all days in landscape
                val visibleColumns = if (isLandscape) dayCount else minOf(2, dayCount)
                val columnWidth: Dp = availableGridWidth / visibleColumns
                val columnWidthPx = with(density) { columnWidth.toPx() }.coerceAtLeast(1f)
                val maxStartColumn = (dayCount - visibleColumns).coerceAtLeast(0)
                val totalGridWidth = columnWidth * dayCount

                val snapFlingBehavior = remember(columnWidthPx, maxStartColumn, reducedMotion) {
                    ColumnSnapFlingBehavior(
                        getScrollOffset = { horizontalScrollState.value },
                        columnWidthPx = columnWidthPx,
                        maxColumnIndex = maxStartColumn,
                        animateTo = { target ->
                            if (reducedMotion) {
                                horizontalScrollState.scrollTo(target)
                            } else {
                                horizontalScrollState.animateScrollTo(target)
                            }
                        }
                    )
                }

                // Snap to nearest whole column after a slow drag with zero fling velocity
                LaunchedEffect(horizontalScrollState.isScrollInProgress, columnWidthPx, maxStartColumn) {
                    if (!horizontalScrollState.isScrollInProgress && maxStartColumn > 0) {
                        val nearestCol = (horizontalScrollState.value / columnWidthPx)
                            .roundToInt()
                            .coerceIn(0, maxStartColumn)
                        val snappedPx = (nearestCol * columnWidthPx).roundToInt()
                        if (kotlin.math.abs(horizontalScrollState.value - snappedPx) > 1) {
                            if (reducedMotion) {
                                horizontalScrollState.scrollTo(snappedPx)
                            } else {
                                horizontalScrollState.animateScrollTo(snappedPx)
                            }
                        }
                    }
                }

                // On open, week change, or search change: align Today's column (or first matching column while searching)
                LaunchedEffect(
                    dateInfo.rangeCaption,
                    dateInfo.focusDayIndex,
                    isLandscape,
                    timeRange.firstLectureMin,
                    columnWidthPx,
                    searchQuery
                ) {
                    val firstMatchingDayIndex = if (isSearching) {
                        dateInfo.days.indexOfFirst { d ->
                            !d.isHoliday && positionedByDay[d.dayName].orEmpty().isNotEmpty()
                        }
                    } else {
                        -1
                    }
                    val focusCol = when {
                        isLandscape -> 0
                        isSearching && firstMatchingDayIndex >= 0 -> {
                            val defaultFocus = dateInfo.focusDayIndex.coerceIn(0, maxStartColumn)
                            val defaultHasMatch = (defaultFocus until (defaultFocus + visibleColumns).coerceAtMost(dayCount)).any { idx ->
                                val d = dateInfo.days[idx]
                                !d.isHoliday && positionedByDay[d.dayName].orEmpty().isNotEmpty()
                            }
                            if (defaultHasMatch) defaultFocus else firstMatchingDayIndex.coerceIn(0, maxStartColumn)
                        }
                        else -> dateInfo.focusDayIndex.coerceIn(0, maxStartColumn)
                    }
                    val targetX = (focusCol * columnWidthPx).roundToInt().coerceAtLeast(0)
                    horizontalScrollState.scrollTo(targetX)

                    val firstOffsetMinutes = (timeRange.firstLectureMin - startBaseMin).coerceAtLeast(0)
                    val targetY = with(density) {
                        ((firstOffsetMinutes / 60f) * HOUR_HEIGHT.toPx() - 6.dp.toPx()).toInt()
                    }
                    verticalScrollState.scrollTo(targetY.coerceAtLeast(0))
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    // 1. Sticky top header row (opaque corner + horizontally synced whole-column day headers)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(DAY_HEADER_HEIGHT)
                            .background(colors.surface)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(TIME_AXIS_WIDTH)
                                .fillMaxHeight()
                                .background(colors.surface)
                                .zIndex(2f)
                        )
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clipToBounds()
                                .horizontalScroll(
                                    state = horizontalScrollState,
                                    flingBehavior = snapFlingBehavior
                                )
                        ) {
                            dateInfo.days.forEach { dayHeader ->
                                GridDayHeaderCell(
                                    dayHeader = dayHeader,
                                    width = columnWidth
                                )
                            }
                        }
                    }

                    HorizontalDivider(thickness = 1.dp, color = colors.line)

                    // 2. Vertically scrolled body with fixed opaque left time axis
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(verticalScrollState)
                    ) {
                        // Fixed opaque left time axis column
                        Box(
                            modifier = Modifier
                                .width(TIME_AXIS_WIDTH)
                                .height(totalGridHeight)
                                .background(colors.surface)
                                .zIndex(2f)
                                .testTag("week_grid_time_axis")
                        ) {
                            for (i in 0 until totalHours) {
                                val hour = timeRange.startHour + i
                                val yOffset = HOUR_HEIGHT * i + if (i == 0) 4.dp else 2.dp
                                val is24Hour = com.example.util.LocalIs24HourFormat.current
                                Text(
                                    text = formatHourLabel(hour, is24Hour),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Normal
                                    ),
                                    color = colors.muted,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .offset(y = yOffset)
                                        .padding(end = 6.dp)
                                )
                            }
                        }

                        // Horizontally snap-scrollable calendar columns, clipped cleanly at time axis edge
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(totalGridHeight)
                                .clipToBounds()
                                .horizontalScroll(
                                    state = horizontalScrollState,
                                    flingBehavior = snapFlingBehavior
                                )
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(totalGridWidth)
                                    .height(totalGridHeight)
                            ) {
                                // Today's faint sand tinted column background
                                if (dateInfo.todayIndex >= 0) {
                                    Box(
                                        modifier = Modifier
                                            .offset(x = columnWidth * dateInfo.todayIndex)
                                            .width(columnWidth)
                                            .fillMaxHeight()
                                            .background(colors.accent.copy(alpha = 0.12f))
                                    )
                                }

                                // Thin horizontal hour lines only (no vertical lines)
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val hourPx = HOUR_HEIGHT.toPx()
                                    for (i in 1 until totalHours) {
                                        val y = hourPx * i
                                        drawLine(
                                            color = colors.line,
                                            start = Offset(0f, y),
                                            end = Offset(size.width, y),
                                            strokeWidth = 1.dp.toPx()
                                        )
                                    }
                                }

                                // Subtle hatched prayer/lunch break band across all columns
                                if (BREAK_END_MIN > startBaseMin && BREAK_START_MIN < endBaseMin) {
                                    val breakTop = minutesToDp(
                                        (BREAK_START_MIN - startBaseMin).coerceAtLeast(0)
                                    )
                                    val breakHeight = minutesToDp(
                                        (BREAK_END_MIN.coerceAtMost(endBaseMin) - BREAK_START_MIN.coerceAtLeast(startBaseMin))
                                            .coerceAtLeast(16)
                                    )
                                    BreakHatchedBand(
                                        topOffset = breakTop,
                                        bandHeight = breakHeight,
                                        totalWidth = totalGridWidth,
                                        columnWidth = columnWidth,
                                        dayCount = dayCount
                                    )
                                }

                                // Per-day columns: holiday/empty labels and proportional lecture blocks
                                dateInfo.days.forEachIndexed { dayIndex, dayHeader ->
                                    val colLeft = columnWidth * dayIndex
                                    val blocks = positionedByDay[dayHeader.dayName].orEmpty()

                                    if (dayHeader.isHoliday) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                            modifier = Modifier
                                                .offset(x = colLeft, y = 12.dp)
                                                .width(columnWidth)
                                                .padding(horizontal = 6.dp)
                                        ) {
                                            Text(
                                                text = "Holiday",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                color = colors.accentText,
                                                textAlign = TextAlign.Center
                                            )
                                            if (!dayHeader.holidayTitle.isNullOrBlank()) {
                                                Text(
                                                    text = dayHeader.holidayTitle,
                                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                                                    color = colors.muted,
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 3,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    } else if (blocks.isEmpty()) {
                                        if (!isSearching) {
                                            Text(
                                                text = "No classes",
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                                color = colors.muted,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier
                                                    .offset(x = colLeft, y = 12.dp)
                                                    .width(columnWidth)
                                                    .padding(horizontal = 6.dp)
                                            )
                                        }
                                    } else {
                                        blocks.forEach { block ->
                                            val gap = 4.dp
                                            val laneWidth = (columnWidth - gap * (block.laneCount + 1)) / block.laneCount
                                            val blockLeft = colLeft + gap + (laneWidth + gap) * block.laneIndex
                                            val blockTop = minutesToDp(block.startMin - startBaseMin) + 2.dp
                                            val rawHeight = minutesToDp(block.endMin - block.startMin) - 4.dp
                                            val blockHeight = rawHeight.coerceAtLeast(36.dp)

                                            val isNow = dayHeader.isToday && ScheduleClock.isLectureRunningNow(
                                                start = block.lecture.start,
                                                end = block.lecture.end,
                                                dayName = dayHeader.dayName,
                                                nowMillis = liveNowMillis
                                            )

                                            GridLectureBlock(
                                                lecture = block.lecture,
                                                durationMinutes = block.endMin - block.startMin,
                                                isNow = isNow,
                                                isLandscape = isLandscape,
                                                blockTag = "week_grid_block_${block.lecture.dayName}_${block.lecture.start}",
                                                onClick = { onLectureClick(block.lecture) },
                                                modifier = Modifier
                                                    .offset(x = blockLeft, y = blockTop)
                                                    .width(laneWidth.coerceAtLeast(48.dp))
                                                    .height(blockHeight)
                                            )
                                        }
                                    }
                                }

                                // Live "Now" indicator line + dot on today's column
                                if (dateInfo.todayIndex >= 0) {
                                    val nowMin = ScheduleClock.getKarachiMinutesOfDay(liveNowMillis)
                                    if (nowMin in startBaseMin..endBaseMin) {
                                        val nowY = minutesToDp(nowMin - startBaseMin)
                                        val colLeft = columnWidth * dateInfo.todayIndex
                                        NowTimeIndicatorLine(
                                            modifier = Modifier
                                                .offset(x = colLeft - 4.dp, y = nowY - 4.dp)
                                                .width(columnWidth + 4.dp)
                                                .height(8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (isSearching && !hasFilteredLectures) {
                    Surface(
                        shape = RoundedCornerShape(AppRadius.chip),
                        color = colors.surface2,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp)
                            .testTag("week_grid_search_empty")
                    ) {
                        Text(
                            text = "No lectures match \"${searchQuery.trim()}\"",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GridDayHeaderCell(
    dayHeader: WeekDayHeaderInfo,
    width: Dp
) {
    val colors = AppTheme.colors

    Box(
        modifier = Modifier
            .width(width)
            .fillMaxHeight()
            .background(colors.surface)
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .testTag("week_grid_header_${dayHeader.dayName}"),
        contentAlignment = Alignment.Center
    ) {
        if (dayHeader.isToday) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.badgeBg,
                modifier = Modifier.fillMaxSize()
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = dayHeader.shortDayName,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = colors.badgeText.copy(alpha = 0.85f)
                    )
                    Spacer(modifier = Modifier.height(1.dp))
                    Text(
                        text = dayHeader.dateNumber,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = colors.badgeText
                    )
                }
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = dayHeader.shortDayName,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal
                    ),
                    color = colors.muted
                )
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = dayHeader.dateNumber,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = colors.text
                )
            }
        }
    }
}

@Composable
private fun GridLectureBlock(
    lecture: WeekLectureItem,
    durationMinutes: Int,
    isNow: Boolean,
    isLandscape: Boolean,
    blockTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val isTwoHourOrLonger = durationMinutes >= 110
    val subjectMaxLines = if (isTwoHourOrLonger) 5 else 3
    val subjectFontSize = if (isLandscape) 13.sp else 12.sp
    val subjectLineHeight = if (isLandscape) 16.sp else 14.5.sp
    val roomLabel = formatRoomChipLabel(lecture.room)

    val palette = colors.coursePalette
    val toneIndex = courseTintIndex(lecture.code, lecture.subject, palette.size)
    val tone = palette[toneIndex]

    val nowBg = if (colors.isDark) colors.accent else colors.primary
    val nowFg = if (colors.isDark) colors.onAccent else colors.onPrimary

    val blockBg = if (isNow) nowBg else tone.bg
    val barColor = if (isNow) nowFg else tone.bar
    val titleColor = if (isNow) nowFg else tone.title
    val subtitleColor = if (isNow) nowFg.copy(alpha = 0.78f) else tone.subtitle

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = blockBg,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(blockTag)
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(barColor)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = 7.dp, end = 6.dp, top = 6.dp, bottom = 5.dp)
            ) {
                Text(
                    text = lecture.subject,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = subjectFontSize,
                        lineHeight = subjectLineHeight,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = titleColor,
                    maxLines = subjectMaxLines,
                    overflow = TextOverflow.Ellipsis
                )

                if (isTwoHourOrLonger && !lecture.secondaryLabel.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = lecture.secondaryLabel,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = if (isLandscape) 12.sp else 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Normal
                        ),
                        color = subtitleColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = roomLabel,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = if (isLandscape) 12.5.sp else 12.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isNow) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(nowFg)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BreakHatchedBand(
    topOffset: Dp,
    bandHeight: Dp,
    totalWidth: Dp,
    columnWidth: Dp,
    dayCount: Int
) {
    val colors = AppTheme.colors
    Box(
        modifier = Modifier
            .offset(y = topOffset)
            .width(totalWidth)
            .height(bandHeight)
            .background(colors.accentSoft.copy(alpha = 0.35f))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 10.dp.toPx()
            val stroke = 1.dp.toPx()
            var x = -size.height
            while (x < size.width + size.height) {
                drawLine(
                    color = colors.accentSoft,
                    start = Offset(x, size.height),
                    end = Offset(x + size.height, 0f),
                    strokeWidth = stroke
                )
                x += step
            }
        }
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(dayCount) {
                Box(
                    modifier = Modifier
                        .width(columnWidth)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Break",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = colors.sand500
                    )
                }
            }
        }
    }
}

@Composable
private fun NowTimeIndicatorLine(modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier.testTag("week_grid_now_line"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(colors.indicator)
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.5.dp)
                .background(colors.indicator)
        )
    }
}

private fun minutesToDp(minutes: Int): Dp {
    return HOUR_HEIGHT * (minutes / 60f)
}

/**
 * Computes non-overlapping horizontal lanes for lectures within a single day column.
 * Normal non-overlapping lectures get laneCount = 1 (full column width).
 */
private fun layoutDayOverlapBlocks(lectures: List<WeekLectureItem>): List<PositionedGridBlock> {
    val valid = lectures.mapNotNull { lec ->
        val s = ScheduleClock.parseMinutes(lec.start)
        val e = ScheduleClock.parseMinutes(lec.end)
        if (s >= 0 && e > s) Triple(lec, s, e) else null
    }.sortedWith(compareBy<Triple<WeekLectureItem, Int, Int>> { it.second }.thenBy { it.third })

    if (valid.isEmpty()) return emptyList()

    val result = mutableListOf<PositionedGridBlock>()
    var i = 0
    while (i < valid.size) {
        val cluster = mutableListOf(valid[i])
        var clusterMaxEnd = valid[i].third
        var j = i + 1
        while (j < valid.size && valid[j].second < clusterMaxEnd) {
            cluster.add(valid[j])
            clusterMaxEnd = maxOf(clusterMaxEnd, valid[j].third)
            j++
        }

        val laneEnds = mutableListOf<Int>()
        val assigned = mutableListOf<Pair<Triple<WeekLectureItem, Int, Int>, Int>>()
        for (item in cluster) {
            val freeLane = laneEnds.indexOfFirst { it <= item.second }
            val laneIdx = if (freeLane >= 0) {
                laneEnds[freeLane] = item.third
                freeLane
            } else {
                laneEnds.add(item.third)
                laneEnds.lastIndex
            }
            assigned.add(item to laneIdx)
        }

        val totalLanes = laneEnds.size.coerceAtLeast(1)
        for ((item, laneIdx) in assigned) {
            result.add(
                PositionedGridBlock(
                    lecture = item.first,
                    startMin = item.second,
                    endMin = item.third,
                    laneIndex = laneIdx,
                    laneCount = totalLanes
                )
            )
        }
        i = j
    }
    return result
}
