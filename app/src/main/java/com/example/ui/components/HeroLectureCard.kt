package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.ExamScheduleEngine
import com.example.util.FormatUtils
import com.example.util.LocalIs24HourFormat
import com.example.util.ScheduleClock
import com.example.util.StudentHeroState
import com.example.util.TeacherHeroState

private fun formatHeroRoom(room: String?): String = when {
    room.isNullOrBlank() -> "Room TBA"
    room.equals("CL", ignoreCase = true) -> "Computer Lab"
    else -> room
}

/**
 * Inverse surface hero card shown ONLY when viewing today
 * (black with warm off-white text and sand room accent in light theme,
 * sand-400 with near-black text in dark theme).
 * Uses a clean thin horizontal progress bar when a lecture is running.
 */
@Composable
fun HeroLectureCard(
    state: StudentHeroState,
    onDismissAllDone: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (state is StudentHeroState.Hidden) return
    val colors = AppTheme.colors
    val is24Hour = LocalIs24HourFormat.current
    val fg = colors.heroText
    val fgMuted = colors.heroMuted
    val fgAccent = colors.heroAccent

    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.heroBg,
        border = if (colors.heroBorder != Color.Transparent) BorderStroke(1.dp, colors.heroBorder) else null,
        modifier = modifier
            .fillMaxWidth()
            .testTag("hero_lecture_card")
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
            when (state) {
                is StudentHeroState.Running -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Now",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = fg
                        )
                        Text(
                            text = "${ScheduleClock.formatDurationMinutes(state.minutesRemaining)} left",
                            style = MaterialTheme.typography.bodySmall,
                            color = fgMuted
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = state.lecture.subject,
                        style = MaterialTheme.typography.headlineSmall,
                        color = fg,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${FormatUtils.formatDisplayTime(state.lecture.start, is24Hour)} to ${FormatUtils.formatDisplayTime(state.lecture.end, is24Hour)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = fgMuted
                        )
                        Text(
                            text = formatHeroRoom(state.lecture.room),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = fgAccent
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    ThinProgressBar(progress = state.progress)
                }

                is StudentHeroState.NextUp -> {
                    Text(
                        text = "Next up, starts in ${ScheduleClock.formatDurationMinutes(state.minutesUntilStart)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = fgMuted
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = state.lecture.subject,
                        style = MaterialTheme.typography.headlineSmall,
                        color = fg,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${FormatUtils.formatDisplayTime(state.lecture.start, is24Hour)} to ${FormatUtils.formatDisplayTime(state.lecture.end, is24Hour)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = fgMuted
                        )
                        Text(
                            text = formatHeroRoom(state.lecture.room),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = fgAccent
                        )
                    }
                }

                is StudentHeroState.AllDone -> {
                    Text(
                        text = "All done for today",
                        style = MaterialTheme.typography.titleMedium,
                        color = fg,
                        modifier = Modifier.padding(end = if (onDismissAllDone != null) 32.dp else 0.dp)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    val nextExam = state.nextExamPaper
                    val nextLec = state.firstNextLecture
                    val nextDay = state.nextDayName
                    when {
                        nextExam != null -> {
                            Text(
                                text = "Next exam (${nextExam.dateLabel}): ${nextExam.paper.title} at ${FormatUtils.formatDisplayTime(nextExam.paper.start, is24Hour)}, ${formatHeroRoom(nextExam.room)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = fgMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        !state.examStartsNextDate.isNullOrBlank() -> {
                            Text(
                                text = "Exams start ${ExamScheduleEngine.formatDateLabel(state.examStartsNextDate)}.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = fgMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        nextLec != null && nextDay != null -> {
                            Text(
                                text = "Next on $nextDay: ${nextLec.subject} at ${FormatUtils.formatDisplayTime(nextLec.start, is24Hour)}, ${formatHeroRoom(nextLec.room)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = fgMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        else -> {
                            Text(
                                text = "No upcoming lectures on the schedule.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = fgMuted
                            )
                        }
                    }
                }

                StudentHeroState.Hidden -> Unit
            }
            }
            if (state is StudentHeroState.AllDone && onDismissAllDone != null) {
                IconButton(
                    onClick = onDismissAllDone,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .testTag("dismiss_all_done_card")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Dismiss all done card",
                        tint = fgMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun TeacherHeroLectureCard(
    state: TeacherHeroState,
    onDismissAllDone: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (state is TeacherHeroState.Hidden) return
    val colors = AppTheme.colors
    val is24Hour = LocalIs24HourFormat.current
    val fg = colors.heroText
    val fgMuted = colors.heroMuted
    val fgAccent = colors.heroAccent

    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.heroBg,
        border = if (colors.heroBorder != Color.Transparent) BorderStroke(1.dp, colors.heroBorder) else null,
        modifier = modifier
            .fillMaxWidth()
            .testTag("teacher_hero_lecture_card")
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
            when (state) {
                is TeacherHeroState.Running -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Now",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = fg
                        )
                        Text(
                            text = "${ScheduleClock.formatDurationMinutes(state.minutesRemaining)} left",
                            style = MaterialTheme.typography.bodySmall,
                            color = fgMuted
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = state.lecture.subject,
                        style = MaterialTheme.typography.headlineSmall,
                        color = fg,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${FormatUtils.formatDisplayTime(state.lecture.start, is24Hour)} to ${FormatUtils.formatDisplayTime(state.lecture.end, is24Hour)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = fgMuted
                        )
                        Text(
                            text = formatHeroRoom(state.lecture.room),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = fgAccent
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    ThinProgressBar(progress = state.progress)
                }

                is TeacherHeroState.NextUp -> {
                    Text(
                        text = "Next up, starts in ${ScheduleClock.formatDurationMinutes(state.minutesUntilStart)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = fgMuted
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = state.lecture.subject,
                        style = MaterialTheme.typography.headlineSmall,
                        color = fg,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${FormatUtils.formatDisplayTime(state.lecture.start, is24Hour)} to ${FormatUtils.formatDisplayTime(state.lecture.end, is24Hour)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = fgMuted
                        )
                        Text(
                            text = formatHeroRoom(state.lecture.room),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = fgAccent
                        )
                    }
                }

                is TeacherHeroState.AllDone -> {
                    Text(
                        text = "All done for today",
                        style = MaterialTheme.typography.titleMedium,
                        color = fg,
                        modifier = Modifier.padding(end = if (onDismissAllDone != null) 32.dp else 0.dp)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    val nextExam = state.nextExamPaper
                    val nextLec = state.firstNextLecture
                    val nextDay = state.nextDayName
                    when {
                        nextExam != null -> {
                            Text(
                                text = "Next exam (${nextExam.dateLabel}): ${nextExam.paper.title} at ${FormatUtils.formatDisplayTime(nextExam.paper.start, is24Hour)}, ${formatHeroRoom(nextExam.room)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = fgMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        !state.examStartsNextDate.isNullOrBlank() -> {
                            Text(
                                text = "Exams start ${ExamScheduleEngine.formatDateLabel(state.examStartsNextDate)}.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = fgMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        nextLec != null && nextDay != null -> {
                            Text(
                                text = "Next on $nextDay: ${nextLec.subject} at ${FormatUtils.formatDisplayTime(nextLec.start, is24Hour)}, ${formatHeroRoom(nextLec.room)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = fgMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        else -> {
                            Text(
                                text = "No upcoming lectures on your schedule.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = fgMuted
                            )
                        }
                    }
                }

                TeacherHeroState.Hidden -> Unit
            }
            }
            if (state is TeacherHeroState.AllDone && onDismissAllDone != null) {
                IconButton(
                    onClick = onDismissAllDone,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .testTag("teacher_dismiss_all_done_card")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Dismiss all done card",
                        tint = fgMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ThinProgressBar(progress: Float) {
    val colors = AppTheme.colors
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(colors.heroProgressTrack)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(clamped)
                .fillMaxHeight()
                .clip(RoundedCornerShape(100.dp))
                .background(colors.heroAccent)
        )
    }
}
