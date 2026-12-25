package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.model.ExamDayStripItem
import com.example.model.ExamPaperDisplay
import com.example.model.StudentExamUiState
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.ExamScheduleEngine
import com.example.util.FormatUtils
import com.example.util.LocalIs24HourFormat
import com.example.util.ScheduleClock
import java.util.Locale

/**
 * Small quiet note shown when the student's class does not have a published exam date sheet yet.
 */
@Composable
fun ExamNotPublishedNote(modifier: Modifier = Modifier) {
    val colors = AppTheme.colors
    Surface(
        shape = RoundedCornerShape(AppRadius.input),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        modifier = modifier
            .fillMaxWidth()
            .testTag("exam_not_published_note")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = colors.muted,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = ExamScheduleEngine.NOT_PUBLISHED_NOTE,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted
            )
        }
    }
}

/**
 * Countdown card shown 1 to 14 days before the class's first exam paper.
 * Tapping opens the full class date sheet.
 */
@Composable
fun ExamCountdownCard(
    countdownLabel: String,
    firstPaperDateLabel: String?,
    totalPapers: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface2,
        border = BorderStroke(1.dp, colors.line),
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clip(RoundedCornerShape(AppRadius.card))
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("exam_countdown_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.EventNote,
                    contentDescription = null,
                    tint = colors.accentText,
                    modifier = Modifier.size(20.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = countdownLabel,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.text,
                    modifier = Modifier.testTag("exam_countdown_label")
                )
                val sub = buildString {
                    if (!firstPaperDateLabel.isNullOrBlank()) {
                        append("Starts $firstPaperDateLabel")
                    }
                    if (totalPapers > 0) {
                        if (isNotEmpty()) append(" · ")
                        append("$totalPapers papers")
                    }
                }
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Date sheet",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.accentText
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = "Open full date sheet",
                    tint = colors.accentText,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Exam Day Strip shown during active exams:
 * Displays current week plus following week when exams continue into it,
 * with a dot marker under every exam date. Tapping a date filters to that day's papers.
 */
@Composable
fun ExamDayStripCard(
    items: List<ExamDayStripItem>,
    selectedDateKey: String?,
    onDateSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val colors = AppTheme.colors
    val listState = rememberLazyListState()

    val focusIndex = items.indexOfFirst {
        if (selectedDateKey != null) it.dateKey == selectedDateKey else it.isToday
    }.coerceAtLeast(0)

    val todayKey = items.firstOrNull { it.isToday }?.dateKey
    LaunchedEffect(items.firstOrNull()?.dateKey, todayKey) {
        if (focusIndex > 2) {
            listState.scrollToItem((focusIndex - 1).coerceAtLeast(0))
        }
    }

    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        modifier = modifier
            .fillMaxWidth()
            .testTag("exam_day_strip")
    ) {
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(items, key = { it.dateKey }) { item ->
                val isSelected = selectedDateKey == item.dateKey
                val bgColor = if (isSelected) colors.primary else Color.Transparent
                val borderColor = when {
                    isSelected -> Color.Transparent
                    item.isToday -> colors.accent
                    else -> Color.Transparent
                }
                val topLabelColor = when {
                    isSelected -> colors.onPrimary
                    item.isToday -> colors.accentText
                    else -> colors.muted
                }
                val dateNumColor = when {
                    isSelected -> colors.onPrimary
                    item.isToday -> colors.accentText
                    else -> colors.text
                }
                val dotColor = if (isSelected) colors.onPrimary else colors.indicator

                Box(
                    modifier = Modifier
                        .width(58.dp)
                        .height(64.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(bgColor)
                        .border(
                            width = if (borderColor != Color.Transparent) 1.5.dp else 0.dp,
                            color = borderColor,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable(role = Role.Tab) { onDateSelected(item.dateKey) }
                        .semantics { selected = isSelected }
                        .testTag("exam_day_item_${item.dateKey}"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(vertical = 4.dp)
                    ) {
                        Text(
                            text = when {
                                item.isToday -> "Today"
                                item.showMonthBadge -> item.monthShort
                                else -> item.shortDayName
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            fontWeight = if (item.isToday || isSelected || item.showMonthBadge) {
                                FontWeight.SemiBold
                            } else {
                                FontWeight.Medium
                            },
                            color = topLabelColor,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = String.format(Locale.US, "%d", item.dayOfMonth),
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                            fontWeight = if (isSelected || item.isToday) FontWeight.SemiBold else FontWeight.Medium,
                            color = dateNumColor
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(if (item.hasExam) dotColor else Color.Transparent)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Large inverse-surface hero card for the next upcoming (or currently running) exam paper,
 * matching HeroLectureCard styling with an "Exam" tag and prominent date-sheet room.
 */
@Composable
fun NextExamHeroCard(
    paperDisplay: ExamPaperDisplay,
    nowMillis: Long,
    onViewFullDateSheet: () -> Unit,
    showViewFullDateSheetFooter: Boolean = true,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val fg = colors.onInverseSurface
    val fgMuted = colors.onInverseSurface.copy(alpha = 0.72f)
    val fgAccent = colors.inverseAccent
    val paper = paperDisplay.paper

    val isTodayPaper = paper.date == ScheduleClock.getKarachiDateKey(nowMillis)
    val statusText = when {
        paperDisplay.isRunningNow -> {
            val minsLeft = ((paperDisplay.endMillis - nowMillis) / 60_000L).toInt().coerceAtLeast(1)
            "In progress · ${ScheduleClock.formatDurationMinutes(minsLeft)} left"
        }
        isTodayPaper && nowMillis < paperDisplay.startMillis -> {
            val minsUntil = ((paperDisplay.startMillis - nowMillis) / 60_000L).toInt().coerceAtLeast(1)
            "Today · starts in ${ScheduleClock.formatDurationMinutes(minsUntil)}"
        }
        isTodayPaper -> {
            "Today · completed"
        }
        else -> paperDisplay.dateLabel
    }

    val progress = if (paperDisplay.isRunningNow) {
        val total = (paperDisplay.endMillis - paperDisplay.startMillis).coerceAtLeast(1L)
        ((nowMillis - paperDisplay.startMillis).toFloat() / total.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }

    val is24Hour = LocalIs24HourFormat.current
    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.inverseSurface,
        modifier = modifier
            .fillMaxWidth()
            .testTag("next_exam_hero_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 15.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.chip),
                    color = fgAccent,
                    modifier = Modifier.testTag("exam_hero_tag")
                ) {
                    Text(
                        text = "Exam",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        ),
                        color = colors.inverseSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }

                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = fgMuted,
                    modifier = Modifier.testTag("next_exam_status")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = paper.title,
                style = MaterialTheme.typography.headlineSmall,
                color = fg,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("next_exam_title")
            )

            Spacer(modifier = Modifier.height(4.dp))

            if (paperDisplay.classLabels.isNotEmpty()) {
                if (paper.code.isNotBlank()) {
                    Text(
                        text = paper.code,
                        style = MaterialTheme.typography.bodySmall,
                        color = fgMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = paperDisplay.classLabels.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = fg.copy(alpha = 0.88f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("next_exam_classes")
                )
            } else {
                val metaLine = buildString {
                    append(paper.code)
                    if (paper.teacher.isNotBlank()) {
                        append(" · ")
                        append(paper.teacher)
                    }
                }
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = fgMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${FormatUtils.formatDisplayTime(paper.start, is24Hour)} to ${FormatUtils.formatDisplayTime(paper.end, is24Hour)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = fg
                )
                Text(
                    text = paperDisplay.room,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = fgAccent,
                    modifier = Modifier.testTag("next_exam_room")
                )
            }

            if (progress != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(fg.copy(alpha = 0.25f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(100.dp))
                            .background(fgAccent)
                    )
                }
            }

            if (paper.starred) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = fg.copy(alpha = 0.10f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("next_exam_starred_note")
                ) {
                    Text(
                        text = ExamScheduleEngine.STARRED_PAPER_NOTE,
                        style = MaterialTheme.typography.bodySmall,
                        color = fgAccent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }

            if (showViewFullDateSheetFooter) {
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button, onClick = onViewFullDateSheet)
                        .padding(vertical = 4.dp)
                        .testTag("open_full_date_sheet_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "View full date sheet",
                        style = MaterialTheme.typography.labelMedium,
                        color = fgMuted
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = "View full date sheet",
                        tint = fgMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * Shown on top of Home during the exam period when the selected date has no paper
 * (including Saturday or Sunday inside the exam window). Remaining papers stay listed below.
 */
@Composable
fun NoPaperOnDayCard(
    dateLabel: String,
    isToday: Boolean,
    onViewFullDateSheet: () -> Unit,
    title: String = "No paper on this day",
    showViewFullDateSheet: Boolean = true,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        modifier = modifier
            .fillMaxWidth()
            .testTag("no_paper_on_day_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.chip),
                    color = colors.accentSoft
                ) {
                    Text(
                        text = "Exam period",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp
                        ),
                        color = colors.accentText,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = if (isToday) "Today" else dateLabel,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = colors.muted
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.text,
                modifier = Modifier.testTag("no_paper_on_day_title")
            )

            if (showViewFullDateSheet) {
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button, onClick = onViewFullDateSheet)
                        .padding(vertical = 4.dp)
                        .testTag("no_paper_open_full_date_sheet_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "View full date sheet",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.accentText
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = "View full date sheet",
                        tint = colors.accentText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * Quiet banner shown on the weekend immediately following the last exam paper
 * (e.g. Saturday or Sunday after a Friday last paper) above Monday's lectures.
 */
@Composable
fun ClassesResumeBannerCard(
    label: String,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface2,
        border = BorderStroke(1.dp, colors.line),
        modifier = modifier
            .fillMaxWidth()
            .testTag("classes_resume_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.EventNote,
                    contentDescription = null,
                    tint = colors.accentText,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.text,
                    modifier = Modifier.testTag("classes_resume_label")
                )
                Text(
                    text = "Exams finished. Regular timetable below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted
                )
            }
        }
    }
}

/**
 * Compact exam paper card matching LectureCard proportions, using the date sheet room and exact paper times.
 */
@Composable
fun ExamPaperRowCard(
    paperDisplay: ExamPaperDisplay,
    showDateBadge: Boolean = true,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val is24Hour = LocalIs24HourFormat.current
    val paper = paperDisplay.paper
    val border = if (paperDisplay.isRunningNow) {
        BorderStroke(1.5.dp, colors.indicator)
    } else {
        BorderStroke(1.dp, colors.line)
    }

    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = border,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 76.dp)
            .testTag("exam_paper_card_${paper.code}_${paper.date}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.width(if (is24Hour) 50.dp else 72.dp),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        text = FormatUtils.formatDisplayTime(paper.start, is24Hour),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (paperDisplay.isRunningNow) colors.accentText else colors.text,
                        maxLines = 1,
                        softWrap = false
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = FormatUtils.formatDisplayTime(paper.end, is24Hour),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Box(
                    modifier = Modifier
                        .padding(horizontal = 10.dp)
                        .width(1.dp)
                        .height(42.dp)
                        .background(if (paperDisplay.isRunningNow) colors.indicator else colors.line)
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    if (showDateBadge) {
                        Text(
                            text = paperDisplay.dateLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.accentText,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = paper.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                        color = colors.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (paperDisplay.classLabels.isNotEmpty()) {
                        if (paper.code.isNotBlank()) {
                            Text(
                                text = paper.code,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = paperDisplay.classLabels.joinToString(", "),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = colors.text.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        val codeAndTeacher = buildString {
                            append(paper.code)
                            if (paper.teacher.isNotBlank()) {
                                append(" · ")
                                append(paper.teacher)
                            }
                        }
                        Text(
                            text = codeAndTeacher,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = colors.accentSoft,
                    modifier = Modifier.widthIn(max = 110.dp)
                ) {
                    Text(
                        text = paperDisplay.room,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.text,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            if (paper.starred) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.warningSoft,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("exam_paper_starred_note")
                ) {
                    Text(
                        text = ExamScheduleEngine.STARRED_PAPER_NOTE,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = colors.warning,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            if (!paper.note.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.surface2,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = paper.note,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = colors.muted,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

/**
 * Full-screen modal displaying the complete exam date sheet for the student's selected class.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullExamDateSheetModal(
    examState: StudentExamUiState,
    classLabel: String,
    onDismiss: () -> Unit
) {
    val colors = AppTheme.colors

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(onBack = onDismiss)
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = colors.bg,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "Exam date sheet",
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.text
                            )
                            Text(
                                text = examState.dateSheetTitle.ifBlank { classLabel },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("full_date_sheet_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                                tint = colors.text
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.bg)
                )
            }
        ) { paddingValues ->
            val papers = examState.allClassPapers
            val room = examState.classSchedule?.room.orEmpty()

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = paddingValues.calculateTopPadding())
                    .padding(horizontal = 16.dp)
                    .testTag("full_exam_date_sheet"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(
                    top = 6.dp,
                    bottom = paddingValues.calculateBottomPadding() + 32.dp
                )
            ) {
                item(key = "sheet_summary") {
                    Surface(
                        shape = RoundedCornerShape(AppRadius.card),
                        color = colors.surface2,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = classLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${papers.size} papers scheduled",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.muted
                                )
                            }
                            if (room.isNotBlank()) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = colors.accentSoft
                                ) {
                                    Text(
                                        text = "Room $room",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.text,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                itemsIndexed(
                    items = papers,
                    key = { idx, it -> "${idx}_${it.paper.date}_${it.paper.start}_${it.paper.code}" }
                ) { _, display ->
                    ExamPaperRowCard(
                        paperDisplay = display,
                        showDateBadge = true
                    )
                }
            }
        }
    }
}

/**
 * Full-screen modal displaying all exam papers assigned to a teacher in the published date sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullTeacherExamDateSheetModal(
    teacherName: String,
    dateSheetTitle: String,
    papers: List<ExamPaperDisplay>,
    onDismiss: () -> Unit
) {
    val colors = AppTheme.colors

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(onBack = onDismiss)
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = colors.bg,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "Exam date sheet",
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.text
                            )
                            Text(
                                text = dateSheetTitle.ifBlank { teacherName },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("teacher_full_date_sheet_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                                tint = colors.text
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.bg)
                )
            }
        ) { paddingValues ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = paddingValues.calculateTopPadding())
                    .padding(horizontal = 16.dp)
                    .testTag("teacher_full_exam_date_sheet"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(
                    top = 6.dp,
                    bottom = paddingValues.calculateBottomPadding() + 32.dp
                )
            ) {
                item(key = "teacher_sheet_summary") {
                    Surface(
                        shape = RoundedCornerShape(AppRadius.card),
                        color = colors.surface2,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = teacherName,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val paperWord = if (papers.size == 1) "paper" else "papers"
                            Text(
                                text = "${papers.size} $paperWord assigned",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted
                            )
                        }
                    }
                }

                itemsIndexed(
                    items = papers,
                    key = { idx, it -> "${idx}_${it.paper.date}_${it.paper.start}_${it.paper.code}_${it.room}" }
                ) { _, display ->
                    ExamPaperRowCard(
                        paperDisplay = display,
                        showDateBadge = true
                    )
                }
            }
        }
    }
}
