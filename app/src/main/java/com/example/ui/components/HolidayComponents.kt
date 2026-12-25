package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.HolidayItem
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.HolidayEngine

/**
 * Clean Holiday card matching Ordin's card hierarchy and theme tokens.
 * Displays the "Holiday" badge, holiday title(s), date or date range, scope,
 * and a quiet note that lectures are off for the day.
 */
@Composable
fun HolidayDayCard(
    holidays: List<HolidayItem>,
    modifier: Modifier = Modifier
) {
    if (holidays.isEmpty()) return
    val colors = AppTheme.colors
    val primary = holidays.first()
    val extraHolidays = holidays.drop(1)

    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.holidayBg,
        border = BorderStroke(1.dp, colors.holidayBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("holiday_day_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.chip),
                    color = colors.primary
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.EventBusy,
                            contentDescription = "Holiday",
                            tint = colors.onPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Holiday",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onPrimary
                        )
                    }
                }

                val scopeCaption = HolidayEngine.formatHolidayScopeCaption(primary)
                if (scopeCaption.isNotBlank()) {
                    Text(
                        text = scopeCaption,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = primary.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.text,
                    modifier = Modifier.testTag("holiday_card_title")
                )
                Text(
                    text = HolidayEngine.formatHolidayDateRange(primary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.text,
                    modifier = Modifier.testTag("holiday_card_date_range")
                )
            }

            if (extraHolidays.isNotEmpty()) {
                HorizontalDivider(thickness = 1.dp, color = colors.line)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    extraHolidays.forEach { extra ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = extra.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.text
                            )
                            Text(
                                text = HolidayEngine.formatHolidayDateRange(extra),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted
                            )
                        }
                    }
                }
            }

            Text(
                text = "No lectures scheduled",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted
            )
        }
    }
}
