package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AddToHomeScreen
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.ExamScheduleEngine
import com.example.viewmodel.TimetableViewModel
import com.example.widget.OrdinWidgetSnapshot
import com.example.widget.OrdinWidgetUpdater
import com.example.widget.WidgetStateBuilder

/**
 * Menu -> Preferences -> Home screen widget.
 * Displays an authentic live preview of the user's resizable Ordin widget (4x2 and 4x4)
 * and provides a one-tap "Add to Home Screen" button using AppWidgetManager.requestPinAppWidget.
 */
@Composable
fun WidgetSetupScreen(
    viewModel: TimetableViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val colors = AppTheme.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val timetableData by viewModel.timetableData.collectAsState()
    val teacherIndex by viewModel.teacherIndex.collectAsState()
    val userProfile by viewModel.userProfile.collectAsState()
    val examDateSheet by viewModel.examDateSheet.collectAsState()
    val classesContinue by viewModel.classesContinueDuringExams.collectAsState()
    val holidays by viewModel.holidays.collectAsState()
    val campusNotice by viewModel.campusNotice.collectAsState()
    val themeOverride by viewModel.themeOverride.collectAsState()

    var previewExpanded by remember { mutableStateOf(false) }
    var isPinned by remember { mutableStateOf(OrdinWidgetUpdater.hasPinnedWidgets(context)) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var nowMillis by remember { mutableStateOf(ExamScheduleEngine.nowMillis()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nowMillis = ExamScheduleEngine.nowMillis()
                isPinned = OrdinWidgetUpdater.hasPinnedWidgets(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val snapshot = remember(
        timetableData,
        teacherIndex,
        userProfile,
        examDateSheet,
        classesContinue,
        holidays,
        campusNotice,
        nowMillis
    ) {
        WidgetStateBuilder.build(
            timetable = timetableData,
            teacherIndex = teacherIndex,
            profile = userProfile,
            examDateSheet = examDateSheet,
            classesContinueDuringExams = classesContinue,
            holidays = holidays,
            campusNotice = campusNotice,
            nowMillis = nowMillis
        )
    }

    val themeLabel = when (themeOverride) {
        "light" -> "Light"
        "system" -> "System"
        else -> "Dark"
    }

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("widget_setup_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = colors.text
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Home screen widget",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.text
                    )
                    Text(
                        text = "Live classes, exams, holidays & notices",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 16.dp)
                    .testTag("widget_setup_list"),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp)
            ) {
                // Size selector: 4x2 Compact vs 4x4 Full Day
                item(key = "widget_size_toggle") {
                    Surface(
                        shape = RoundedCornerShape(AppRadius.card),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            WidgetSizeToggleChip(
                                label = "4×2 Next up",
                                selected = !previewExpanded,
                                onClick = { previewExpanded = false },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("widget_preview_compact")
                            )
                            WidgetSizeToggleChip(
                                label = "4×4 Full day",
                                selected = previewExpanded,
                                onClick = { previewExpanded = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("widget_preview_expanded")
                            )
                        }
                    }
                }

                // Authentic Live Widget Preview Card
                item(key = "widget_live_preview") {
                    OrdinLiveWidgetPreviewCard(
                        snapshot = snapshot,
                        expanded = previewExpanded,
                        modifier = Modifier.testTag("widget_live_preview_card")
                    )
                }

                // Pin & Refresh Actions
                item(key = "widget_actions") {
                    Surface(
                        shape = RoundedCornerShape(AppRadius.card),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (isPinned) Icons.Outlined.CheckCircle else Icons.Outlined.Widgets,
                                    contentDescription = if (isPinned) "Widget active" else "Widget not added",
                                    tint = colors.accent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isPinned) "Active on your home screen" else "Ready to add to home screen",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.text
                                    )
                                    Text(
                                        text = "Follows your Ordin appearance ($themeLabel) and resizes from 4×2 to 4×4.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.muted
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    val supported = OrdinWidgetUpdater.isPinSupported(context)
                                    val requested = if (supported) OrdinWidgetUpdater.requestPinWidget(context) else false
                                    statusMessage = if (requested) {
                                        "Confirm on your home screen prompt to place the Ordin widget."
                                    } else {
                                        "Touch and hold an empty space on your home screen, choose Widgets, and drag Ordin Live Schedule."
                                    }
                                    viewModel.refreshWidget()
                                    isPinned = OrdinWidgetUpdater.hasPinnedWidgets(context)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.accent,
                                    contentColor = colors.onAccent
                                ),
                                shape = RoundedCornerShape(AppRadius.input),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .testTag("pin_widget_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.AddToHomeScreen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    text = if (isPinned) "Add another widget" else "Add to Home Screen",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    nowMillis = ExamScheduleEngine.nowMillis()
                                    viewModel.refreshWidget()
                                    isPinned = OrdinWidgetUpdater.hasPinnedWidgets(context)
                                    statusMessage = "Widget updated with your latest schedule."
                                },
                                shape = RoundedCornerShape(AppRadius.input),
                                border = BorderStroke(1.dp, colors.outlineBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("refresh_widget_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    tint = colors.text,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    text = "Refresh widget now",
                                    color = colors.text,
                                    fontWeight = FontWeight.Medium
                                )
                            }

                            if (!statusMessage.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.surface2,
                                    border = BorderStroke(1.dp, colors.line),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = statusMessage.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.text,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetSizeToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.accent else colors.surface,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (selected) colors.onAccent else colors.muted
            )
        }
    }
}

@Composable
private fun OrdinLiveWidgetPreviewCard(
    snapshot: OrdinWidgetSnapshot,
    expanded: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = snapshot.headerTitle,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = snapshot.dateLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = colors.surface2,
                    border = BorderStroke(1.dp, colors.outlineBorder)
                ) {
                    Text(
                        text = "ORDIN",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.7.sp
                        ),
                        color = colors.accent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Optional campus notice strip
            if (!snapshot.campusNoticeText.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surface2,
                    border = BorderStroke(1.dp, colors.outlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(colors.accent)
                        )
                        Text(
                            text = snapshot.campusNoticeText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.text,
                            maxLines = if (expanded) 2 else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Hero card (Warm Sand highlighted when live class or exam paper)
            val heroBg = if (snapshot.isHeroHighlighted) colors.accent else colors.surface2
            val heroTitleColor = if (snapshot.isHeroHighlighted) colors.onAccent else colors.text
            val heroSubColor = if (snapshot.isHeroHighlighted) colors.onAccent.copy(alpha = 0.8f) else colors.muted
            val badgeBg = if (snapshot.isHeroHighlighted) colors.onAccent else colors.bg
            val badgeText = if (snapshot.isHeroHighlighted) colors.surface else colors.accent

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = heroBg,
                border = if (snapshot.isHeroHighlighted) null else BorderStroke(1.dp, colors.outlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = badgeBg
                        ) {
                            Text(
                                text = snapshot.badge,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.6.sp
                                ),
                                color = badgeText,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                        if (snapshot.statusText.isNotBlank()) {
                            Text(
                                text = snapshot.statusText,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = heroSubColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Text(
                        text = snapshot.heroTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = heroTitleColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (snapshot.heroSubtitle.isNotBlank()) {
                        Text(
                            text = snapshot.heroSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = heroSubColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (snapshot.heroTime.isNotBlank() || snapshot.heroRoom.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = snapshot.heroTime,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = heroTitleColor
                            )
                            Text(
                                text = snapshot.heroRoom,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = heroTitleColor
                            )
                        }
                    }
                }
            }

            // Expanded 4x4 upcoming rows
            if (expanded && snapshot.upcomingRows.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = snapshot.upcomingHeading.ifBlank { "UP NEXT" }.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        ),
                        color = colors.muted,
                        modifier = Modifier.padding(start = 2.dp, top = 2.dp)
                    )
                    snapshot.upcomingRows.forEach { row ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.bg,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = row.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (row.meta.isNotBlank()) {
                                        Text(
                                            text = row.meta,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Text(
                                    text = row.time,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.accent
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
