package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.FormatUtils
import com.example.util.LocalIs24HourFormat
import com.example.util.ScheduleClock
import java.util.Locale

/**
 * Month + List scrolling agenda with sticky week headers ("Week of 21 Dec"),
 * hiding days without lectures, collapsing past weeks to their header,
 * keeping today's week expanded, and opening scrolled to today.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MonthAgendaView(
    agendaWeeks: List<MonthAgendaWeek>,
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

    val expandedPastWeeks = remember(agendaWeeks) {
        mutableStateMapOf<String, Boolean>()
    }

    // Open scrolled to the week containing today (or first matching week when searching)
    LaunchedEffect(agendaWeeks, isSearching) {
        if (agendaWeeks.isEmpty()) return@LaunchedEffect
        val targetWeekIdx = if (isSearching) {
            agendaWeeks.indexOfFirst { it.isCurrentWeek }
                .takeIf { it >= 0 }
                ?: 0
        } else {
            agendaWeeks.indexOfFirst { it.isCurrentWeek }
                .takeIf { it >= 0 }
                ?: agendaWeeks.indexOfFirst { !it.isPastWeek }.takeIf { it >= 0 }
                ?: 0
        }
        if (targetWeekIdx > 0) {
            listState.scrollToItem(targetWeekIdx * 2)
        } else {
            listState.scrollToItem(0)
        }
    }

    if (agendaWeeks.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .testTag("month_agenda_empty"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (isSearching) {
                    "No lectures match \"${searchQuery.trim()}\" this month"
                } else {
                    "No classes scheduled this month"
                },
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
            .testTag("month_agenda_list"),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        agendaWeeks.forEach { week ->
            val isCollapsed = !isSearching && week.isPastWeek && expandedPastWeeks[week.weekKey] != true
            val totalWeekLectures = week.days.sumOf { it.lectures.size }

            stickyHeader(key = "agenda_week_header_${week.weekKey}") {
                MonthAgendaWeekStickyHeader(
                    week = week,
                    lectureCount = totalWeekLectures,
                    isCollapsed = isCollapsed,
                    onTogglePastWeek = if (!isSearching && week.isPastWeek) {
                        { expandedPastWeeks[week.weekKey] = isCollapsed }
                    } else {
                        null
                    }
                )
            }

            item(key = "agenda_week_body_${week.weekKey}") {
                if (!isSearching && week.isPastWeek) {
                    AnimatedVisibility(
                        visible = !isCollapsed,
                        enter = expandVertically(tween(animMs)) + fadeIn(tween(animMs)),
                        exit = shrinkVertically(tween(animMs)) + fadeOut(tween(animMs))
                    ) {
                        MonthAgendaWeekDays(
                            days = week.days,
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
                    MonthAgendaWeekDays(
                        days = week.days,
                        liveNowMillis = liveNowMillis,
                        onLectureClick = onLectureClick
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthAgendaWeekStickyHeader(
    week: MonthAgendaWeek,
    lectureCount: Int,
    isCollapsed: Boolean,
    onTogglePastWeek: (() -> Unit)?
) {
    val colors = AppTheme.colors
    val countLabel = if (lectureCount == 1) "1 lecture" else "$lectureCount lectures"

    val headerModifier = Modifier
        .fillMaxWidth()
        .background(colors.bg)
        .let { base ->
            if (onTogglePastWeek != null) {
                base
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable(onClick = onTogglePastWeek)
            } else {
                base.defaultMinSize(minHeight = 44.dp)
            }
        }
        .padding(top = 10.dp, bottom = 8.dp)
        .testTag("month_agenda_week_${week.weekKey}")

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
                text = week.headerLabel,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = when {
                    week.isCurrentWeek -> colors.accentText
                    week.isPastWeek && isCollapsed -> colors.muted
                    else -> colors.text
                }
            )
            if (week.isCurrentWeek) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.chip),
                    color = colors.accentSoft
                ) {
                    Text(
                        text = "This week",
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
                text = countLabel,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = colors.muted
            )
            if (onTogglePastWeek != null) {
                Icon(
                    imageVector = if (isCollapsed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                    contentDescription = if (isCollapsed) "Expand ${week.headerLabel}" else "Collapse ${week.headerLabel}",
                    tint = colors.muted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun MonthAgendaWeekDays(
    days: List<MonthAgendaDay>,
    liveNowMillis: Long,
    onLectureClick: (WeekLectureItem) -> Unit
) {
    val colors = AppTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        days.forEach { day ->
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = day.dayName,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = if (day.isToday) colors.accentText else colors.text
                        )
                        if (day.isToday) {
                            Surface(
                                shape = RoundedCornerShape(AppRadius.chip),
                                color = colors.badgeBg
                            ) {
                                Text(
                                    text = "Today",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = colors.badgeText,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    val lecCount = if (day.lectures.size == 1) "1 lecture" else "${day.lectures.size} lectures"
                    Text(
                        text = "${day.shortDateLabel} · $lecCount",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = colors.muted
                    )
                }

                Surface(
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AppRadius.card))
                        .testTag("month_agenda_day_${day.dateKey}")
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        day.lectures.forEachIndexed { index, lecture ->
                            val isNow = day.isToday && ScheduleClock.isLectureRunningNow(
                                start = lecture.start,
                                end = lecture.end,
                                dayName = day.dayName,
                                nowMillis = liveNowMillis
                            )
                            WeekListLectureRow(
                                lecture = lecture,
                                isNow = isNow,
                                onClick = { onLectureClick(lecture) }
                            )
                            if (index < day.lectures.lastIndex) {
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
}

/**
 * Search results list shown across all 4 Week/Month + List/Grid combinations while
 * the search field contains text. Highlights matching tokens in semibold and displays
 * each lecture's day and date badge ("Tue 22 Dec").
 */
@Composable
fun WeekSearchResultsList(
    query: String,
    results: List<PeriodSearchResult>,
    onLectureClick: (WeekLectureItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val tokens = remember(query) {
        query.trim().lowercase(Locale.US).split(Regex("\\s+")).filter { it.isNotBlank() }
    }

    if (results.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .testTag("week_search_empty_state"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "No lectures found",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("week_search_results_list"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        items(
            items = results,
            key = { "${it.dateKey}_${it.lecture.start}_${it.lecture.subject}" }
        ) { item ->
            val lecture = item.lecture
            val is24Hour = LocalIs24HourFormat.current
            val roomLabel = formatRoomChipLabel(lecture.room)
            val isLab = lecture.type.equals("Lab", ignoreCase = true)

            Surface(
                shape = RoundedCornerShape(AppRadius.card),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AppRadius.card))
                    .clickable { onLectureClick(lecture) }
                    .testTag("week_search_result_${item.dateKey}_${lecture.start}")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Date badge row ("Tue 22 Dec" + optional "Today")
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = highlightQueryMatches(item.dateBadgeLabel, tokens, colors.text),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = if (item.isToday) colors.accentText else colors.muted
                        )
                        if (item.isToday) {
                            Surface(
                                shape = RoundedCornerShape(AppRadius.chip),
                                color = colors.badgeBg
                            ) {
                                Text(
                                    text = "Today",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = colors.badgeText,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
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
                                color = colors.text,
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
                                text = highlightQueryMatches(lecture.subject, tokens, colors.text),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 15.sp,
                                    lineHeight = 20.sp,
                                    fontWeight = FontWeight.Normal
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
                                        text = highlightQueryMatches(lecture.code, tokens, colors.text),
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
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                if (!lecture.secondaryLabel.isNullOrBlank()) {
                                    val prefix = if (!lecture.code.isNullOrBlank() || isLab) "· " else ""
                                    Text(
                                        text = highlightQueryMatches(
                                            "$prefix${lecture.secondaryLabel}",
                                            tokens,
                                            colors.text
                                        ),
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                        color = colors.muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(AppRadius.chip),
                            color = colors.accentSoft
                        ) {
                            Text(
                                text = highlightQueryMatches(roomLabel, tokens, colors.text),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                color = colors.text,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun highlightQueryMatches(
    text: String,
    tokens: List<String>,
    highlightColor: Color
): AnnotatedString {
    if (tokens.isEmpty() || text.isEmpty()) return AnnotatedString(text)
    val lower = text.lowercase(Locale.US)
    return buildAnnotatedString {
        append(text)
        for (token in tokens) {
            if (token.isEmpty()) continue
            var startIndex = lower.indexOf(token)
            while (startIndex >= 0) {
                val endIndex = (startIndex + token.length).coerceAtMost(text.length)
                addStyle(
                    style = SpanStyle(
                        fontWeight = FontWeight.SemiBold,
                        color = highlightColor
                    ),
                    start = startIndex,
                    end = endIndex
                )
                startIndex = lower.indexOf(token, startIndex + token.length)
            }
        }
    }
}
