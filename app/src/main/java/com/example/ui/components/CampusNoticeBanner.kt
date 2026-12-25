package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.CampusNotice
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme

/**
 * Compact live campus notice banner displayed at the top of Student and Teacher Home
 * whenever an active, non-expired notice applies to the user's faculty (or whole university).
 */
@Composable
fun CampusNoticeBanner(
    notice: CampusNotice,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors

    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("campus_notice_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 10.dp, end = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(colors.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Campaign,
                    contentDescription = "Campus notice",
                    tint = colors.iconTileIcon,
                    modifier = Modifier.size(18.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (notice.scopeType.equals("faculty", ignoreCase = true) && !notice.facultyName.isNullOrBlank()) {
                        "CAMPUS NOTICE · ${notice.facultyName.uppercase()}"
                    } else {
                        "CAMPUS NOTICE"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.6.sp
                    ),
                    color = colors.muted
                )
                Text(
                    text = notice.text,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        lineHeight = 19.sp
                    ),
                    color = colors.text
                )
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("dismiss_campus_notice_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Dismiss campus notice",
                    tint = colors.muted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
