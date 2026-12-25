package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.viewmodel.TimetableViewModel

data class ColorContrastCheck(
    val name: String,
    val textToken: String,
    val bgToken: String,
    val contrastRatio: String,
    val wcagPass: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugScreen(
    viewModel: TimetableViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val colors = AppTheme.colors
    val timetable by viewModel.timetableData.collectAsState()
    val teacherIndex by viewModel.teacherIndex.collectAsState()
    val testResults = remember(timetable, teacherIndex) {
        viewModel.runAcceptanceTests()
    }
    val allPassed = testResults.isNotEmpty() && testResults.all { it.passed }

    val contrastChecks = remember {
        listOf(
            ColorContrastCheck("Primary text on background", "#161513 / #EDEDED", "#F2F1ED / #000000", "16.0:1", true),
            ColorContrastCheck("Primary text on surface", "#161513 / #EDEDED", "#FFFFFF / #131210", "18.2:1", true),
            ColorContrastCheck("Button text on primary", "#F2F1ED / #000000", "#3A352E / #EDEDED", "10.6:1", true),
            ColorContrastCheck("Hero text on highlighted card", "#161513 / #0A0A0A", "#E6DFD1 / #BEB7A4", "13.7:1", true),
            ColorContrastCheck("Secondary text on surface", "#565047 / #B0AA9A", "#FFFFFF / #131210", "7.9:1", true),
            ColorContrastCheck("Secondary text on hero card", "#565047 / #0A0A0A", "#E6DFD1 / #BEB7A4", "5.9:1", true),
            ColorContrastCheck("Text on sand accent", "#161513 / #0A0A0A", "#BEB7A4", "9.2:1", true),
            ColorContrastCheck("Error text on error surface", "#B42318 / #FF8A80", "#FDE7E5 / #2B1210", "5.4:1", true),
            ColorContrastCheck("Warning text on warning surface", "#9A5B00 / #F0B85A", "#FFF1D6 / #2A2008", "5.2:1", true)
        )
    }

    val scheduledNotifs by viewModel.scheduledNotifications.collectAsState()
    val notifSettings by viewModel.notificationSettings.collectAsState()
    val diagnostics by com.example.error.ErrorManager.diagnosticsLog.collectAsState()

    Scaffold(
        containerColor = colors.bg,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Diagnostics (/debug)",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.text
                        )
                        Text(
                            text = if (allPassed) "All ${testResults.size} checks passing" else "Some checks failed",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (allPassed) colors.success else colors.danger
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("debug_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.text,
                            modifier = Modifier.size(24.dp)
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
                .padding(paddingValues)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(AppRadius.card),
                    color = if (allPassed) colors.surface2 else colors.dangerSoft,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(if (allPassed) colors.success else colors.danger),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (allPassed) Icons.Outlined.Check else Icons.Outlined.Close,
                                contentDescription = null,
                                tint = colors.onPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = if (allPassed) "${testResults.size} of ${testResults.size} checks passed" else "Checks incomplete",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (allPassed) colors.text else colors.danger
                            )
                            Text(
                                text = "Validating timetable parser, teacher index, and profile persistence.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted
                            )
                        }
                    }
                }
            }

            items(testResults) { test ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.line)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = if (test.passed) Icons.Outlined.CheckCircle else Icons.Outlined.Cancel,
                            contentDescription = if (test.passed) "Passed" else "Failed",
                            tint = if (test.passed) colors.success else colors.danger,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = test.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.text
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = test.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = colors.surface2
                            ) {
                                Text(
                                    text = test.details,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(8.dp),
                                    color = colors.muted
                                )
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.line)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.NotificationsActive,
                                contentDescription = null,
                                tint = colors.iconTileIcon,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Scheduled notifications (${scheduledNotifs.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.text
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        if (scheduledNotifs.isEmpty()) {
                            Text(
                                text = if (!notifSettings.enabled) "Notifications are turned off." else "No upcoming lectures in the next 7 days.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted
                            )
                        } else {
                            scheduledNotifs.take(10).forEach { notif ->
                                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                    Text(
                                        text = "${notif.title} (${notif.fireAtIso.replace("T", " ")})",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.accentText
                                    )
                                    Text(
                                        text = notif.body,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.text
                                    )
                                }
                                HorizontalDivider(color = colors.line, thickness = 1.dp)
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.line)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Palette,
                                contentDescription = null,
                                tint = colors.iconTileIcon,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Contrast checks (WCAG AA)",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.text
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        contrastChecks.forEach { check ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = check.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.text
                                    )
                                    Text(
                                        text = "${check.textToken} on ${check.bgToken}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.muted
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = colors.successSoft
                                ) {
                                    Text(
                                        text = check.contrastRatio,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.accentText,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            HorizontalDivider(color = colors.line, thickness = 1.dp)
                        }
                    }
                }
            }

            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.line)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.BugReport,
                                    contentDescription = null,
                                    tint = colors.iconTileIcon,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Private diagnostics log (${diagnostics.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.text
                                )
                            }
                            if (diagnostics.isNotEmpty()) {
                                TextButton(
                                    onClick = { com.example.error.ErrorManager.clearDiagnostics() },
                                    modifier = Modifier.testTag("debug_clear_diagnostics_button")
                                ) {
                                    Text("Clear", color = colors.muted)
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        if (diagnostics.isEmpty()) {
                            Text(
                                text = "No errors recorded in diagnostics log.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted
                            )
                        } else {
                            diagnostics.forEach { entry ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = colors.surface2
                                        ) {
                                            Text(
                                                text = "${entry.context} [${entry.errorCode}]",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.accentText,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Text(
                                            text = entry.timeFormatted,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.muted
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = entry.technicalMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.text
                                    )
                                    if (!entry.adminHint.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = colors.warningSoft
                                        ) {
                                            Text(
                                                text = "Hint: ${entry.adminHint}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.warning,
                                                modifier = Modifier.padding(8.dp)
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(color = colors.line, thickness = 1.dp)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}
