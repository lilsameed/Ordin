package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.FormatUtils
import com.example.util.LocalIs24HourFormat

/**
 * Quiet slim row for gaps longer than 30 minutes.
 */
@Composable
fun FreeGapCard(
    start: String,
    end: String,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val is24Hour = LocalIs24HourFormat.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f), thickness = 1.dp, color = colors.line)
        Text(
            text = "Free until ${FormatUtils.formatDisplayTime(end, is24Hour)}",
            style = MaterialTheme.typography.bodySmall,
            color = colors.sand500
        )
        HorizontalDivider(modifier = Modifier.weight(1f), thickness = 1.dp, color = colors.line)
    }
}

/**
 * Quiet prayer break row.
 */
@Composable
fun PrayerBreakCard(
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val is24Hour = LocalIs24HourFormat.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("prayer_break_card"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f), thickness = 1.dp, color = colors.line)
        Icon(
            imageVector = Icons.Outlined.Schedule,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = colors.sand500
        )
        Text(
            text = "Prayer break, ${FormatUtils.formatDisplayTime("12:50", is24Hour)} to ${FormatUtils.formatDisplayTime("13:10", is24Hour)}",
            style = MaterialTheme.typography.bodySmall,
            color = colors.sand500
        )
        HorizontalDivider(modifier = Modifier.weight(1f), thickness = 1.dp, color = colors.line)
    }
}

/**
 * Calm empty state when a selected day has no classes.
 */
@Composable
fun EmptyDayCard(
    dayName: String,
    titleOverride: String? = null,
    subtitleOverride: String? = null,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("empty_day_card"),
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(colors.surface2),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.EventAvailable,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = colors.sand500
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = titleOverride ?: "No classes on $dayName",
                style = MaterialTheme.typography.titleMedium,
                color = colors.text,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitleOverride ?: "Enjoy the free time",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun EmptyProgramTimetableCard(
    programName: String,
    onPickOtherClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("empty_timetable_card"),
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(colors.surface2),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.EventBusy,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = colors.sand500
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Timetable not published yet",
                style = MaterialTheme.typography.titleMedium,
                color = colors.text,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "The timetable for $programName is not available yet. It will appear automatically once published.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = colors.muted
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onPickOtherClick,
                shape = RoundedCornerShape(AppRadius.input),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("change_class_empty_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary
                )
            ) {
                Text(
                    text = "Choose another class",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}
