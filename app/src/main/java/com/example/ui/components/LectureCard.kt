package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.Lecture
import com.example.model.TeacherLecture
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.FormatUtils
import com.example.util.LocalIs24HourFormat

/**
 * Compact ~72dp student lecture row:
 * Left: start & end time (two lines)
 * Middle: subject + small line with course code, Lab/Theory tag, and teacher name
 * Right: bold room chip
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LectureCard(
    lecture: Lecture,
    isHappeningNow: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val is24Hour = LocalIs24HourFormat.current
    val border = if (isHappeningNow) {
        BorderStroke(1.5.dp, colors.indicator)
    } else {
        BorderStroke(1.dp, colors.line)
    }

    val roomLabel = when {
        lecture.room.isNullOrBlank() -> "TBA"
        lecture.room.equals("CL", ignoreCase = true) -> "CL"
        else -> lecture.room
    }
    val hasRoom = !lecture.room.isNullOrBlank()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 72.dp)
            .testTag("lecture_card_${lecture.code ?: lecture.subject.replace(" ", "_")}"),
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = border
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: start and end time stacked
            Column(
                modifier = Modifier.width(if (is24Hour) 48.dp else 66.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = FormatUtils.formatDisplayTime(lecture.start, is24Hour),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isHappeningNow) colors.accentText else colors.text,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = FormatUtils.formatDisplayTime(lecture.end, is24Hour),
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
                    .height(40.dp)
                    .background(if (isHappeningNow) colors.indicator else colors.line)
            )

            // Middle: subject, code + tags, teacher
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = lecture.subject,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (!lecture.code.isNullOrBlank()) {
                        Text(
                            text = lecture.code,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = colors.muted,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                    if (!lecture.type.isNullOrBlank()) {
                        val isLab = lecture.type.equals("Lab", ignoreCase = true)
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isLab) Color.Transparent else colors.surface2,
                            border = if (isLab) BorderStroke(1.dp, colors.outlineBorder) else null,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Text(
                                text = lecture.type,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isLab) colors.accentText else colors.muted,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (lecture.frequency.equals("alternate", ignoreCase = true)) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = colors.warningSoft,
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .testTag("alternate_week_badge")
                        ) {
                            Text(
                                text = "Alternate week",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.warning,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (isHappeningNow) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = colors.badgeBg,
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .testTag("happening_now_badge")
                        ) {
                            Text(
                                text = "Now",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.badgeText,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                if (!lecture.teacher.isNullOrBlank()) {
                    Text(
                        text = lecture.teacher,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!lecture.note.isNullOrBlank()) {
                    Text(
                        text = lecture.note,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = colors.warning,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("lecture_note")
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            // Right: bold room chip
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (hasRoom) colors.accentSoft else colors.surface2,
                modifier = Modifier.widthIn(max = 120.dp)
            ) {
                Text(
                    text = roomLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (hasRoom) colors.text else colors.muted,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

/**
 * Compact teacher lecture row matching the student lecture row design.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TeacherLectureRow(
    lecture: TeacherLecture,
    isHappeningNow: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val is24Hour = LocalIs24HourFormat.current
    val border = when {
        lecture.clash -> BorderStroke(1.5.dp, colors.warning)
        isHappeningNow -> BorderStroke(1.5.dp, colors.indicator)
        else -> BorderStroke(1.dp, colors.line)
    }
    val roomLabel = when {
        lecture.room.isNullOrBlank() -> "TBA"
        lecture.room.equals("CL", ignoreCase = true) -> "CL"
        else -> lecture.room
    }
    val hasRoom = !lecture.room.isNullOrBlank()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 72.dp),
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = border
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.width(if (is24Hour) 48.dp else 66.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = FormatUtils.formatDisplayTime(lecture.start, is24Hour),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isHappeningNow) colors.accentText else colors.text,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = FormatUtils.formatDisplayTime(lecture.end, is24Hour),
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
                    .height(40.dp)
                    .background(if (isHappeningNow) colors.indicator else colors.line)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = lecture.subject,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (lecture.classLabels.isNotEmpty()) {
                        Text(
                            text = lecture.classLabels.joinToString(", ") { FormatUtils.formatReadableClassLabel(it) },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = colors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                    if (!lecture.type.isNullOrBlank()) {
                        val isLab = lecture.type.equals("Lab", ignoreCase = true)
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isLab) Color.Transparent else colors.surface2,
                            border = if (isLab) BorderStroke(1.dp, colors.outlineBorder) else null,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Text(
                                text = lecture.type,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isLab) colors.accentText else colors.muted,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (isHappeningNow) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = colors.badgeBg,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Text(
                                text = "Now",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.badgeText,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                if (lecture.clash) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = colors.warningSoft
                    ) {
                        Text(
                            text = "Schedule overlap",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.warning,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (hasRoom) colors.accentSoft else colors.surface2,
                modifier = Modifier.widthIn(max = 120.dp)
            ) {
                Text(
                    text = roomLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (hasRoom) colors.text else colors.muted,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}
