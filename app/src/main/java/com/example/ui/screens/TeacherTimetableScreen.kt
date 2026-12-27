package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import com.example.ui.components.DissolveSearchField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.model.ClassInfo
import com.example.model.DisplayDateScheduleMode
import com.example.model.ExamDateViewContent
import com.example.model.ExamPaperDisplay
import com.example.model.ExamPhase
import com.example.model.HolidayItem
import com.example.model.HolidayScopeType
import com.example.model.TeacherExamUiState
import com.example.model.TeacherLecture
import com.example.model.UserProfile
import com.example.ui.components.*
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.ExamScheduleEngine
import com.example.util.FormatUtils
import com.example.util.HolidayEngine
import com.example.util.ScheduleClock
import com.example.viewmodel.TimetableViewModel
import kotlinx.coroutines.delay

enum class TeacherTab(val label: String, val icon: ImageVector) {
    TODAY("Today", Icons.Outlined.Today),
    WEEK("Week", Icons.Outlined.CalendarMonth),
    CLASSES("Classes", Icons.Outlined.School),
    MENU("Menu", Icons.Outlined.Menu)
}

/**
 * Teacher Home shell with 4 tabs: Today, Week, Classes, Menu.
 * Uses the exact same clean light-first design system as Student Home.
 */
@Composable
fun TeacherTimetableScreen(
    viewModel: TimetableViewModel,
    profile: UserProfile.Teacher,
    tabStack: List<TeacherTab>,
    openExamDateSheetRequestCount: Int = 0,
    resetTodayRequestCount: Int = 0,
    onSelectTab: (TeacherTab) -> Unit,
    onPopTab: () -> Unit,
    onBackAtRoot: (() -> Unit)? = null,
    onOpenAlerts: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenMyClass: () -> Unit,
    onOpenFeedback: () -> Unit,
    onOpenAbout: () -> Unit,
    onSwitchTeacher: () -> Unit,
    onSwitchToStudent: () -> Unit,
    onSignInClick: () -> Unit
) {
    val colors = AppTheme.colors
    val activeTab = tabStack.lastOrNull() ?: TeacherTab.TODAY
    val snackbarHostState = remember { SnackbarHostState() }

    val teacherIndex by viewModel.teacherIndex.collectAsState()
    val timetableData by viewModel.timetableData.collectAsState()
    val examDateSheet by viewModel.examDateSheet.collectAsState()
    val holidays by viewModel.holidays.collectAsState()
    val campusNotice by viewModel.campusNotice.collectAsState()
    val appUpdateUiState by viewModel.appUpdateUiState.collectAsState()
    val selectedDay by viewModel.selectedDay.collectAsState()
    val alerts by viewModel.alerts.collectAsState()
    val syncMessage by viewModel.syncMessage.collectAsState()
    val dismissedAllDoneDate by viewModel.dismissedAllDoneDate.collectAsState()

    // Live Asia/Karachi clock ticking every 30 seconds and refreshing immediately on resume
    var nowMillis by remember { mutableStateOf(ExamScheduleEngine.nowMillis()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nowMillis = ExamScheduleEngine.nowMillis()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMillis = ExamScheduleEngine.nowMillis()
        }
    }

    // Auto-switch between exam mode and normal classes on midnight rollover or app reopen
    val liveDateKey = remember(nowMillis) { ScheduleClock.getKarachiDateKey(nowMillis) }
    var lastObservedDateKey by remember { mutableStateOf(liveDateKey) }
    LaunchedEffect(liveDateKey) {
        if (liveDateKey != lastObservedDateKey) {
            lastObservedDateKey = liveDateKey
            viewModel.resetSelectedDayToToday()
            viewModel.rescheduleNotifications()
        }
    }

    // Reset Today tab date selection to today when leaving to another tab
    LaunchedEffect(activeTab) {
        if (activeTab != TeacherTab.TODAY) {
            viewModel.resetSelectedDayToToday()
        }
    }

    val canGoBack = tabStack.size > 1 || onBackAtRoot != null
    BackHandler(enabled = canGoBack) {
        if (tabStack.size > 1) {
            onPopTab()
        } else {
            onBackAtRoot?.invoke()
        }
    }

    LaunchedEffect(syncMessage) {
        val msg = syncMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = msg, duration = SnackbarDuration.Short)
        viewModel.clearSyncMessage()
    }

    val scheduleByDay = remember(teacherIndex, profile.teacherKey) {
        teacherIndex?.byTeacher?.get(profile.teacherKey).orEmpty()
    }
    val teacherInfo = remember(teacherIndex, profile.teacherKey) {
        teacherIndex?.teachers?.firstOrNull { it.key == profile.teacherKey }
    }
    val teacherFaculties = remember(teacherInfo, profile.department) {
        ExamScheduleEngine.resolveFacultiesFromNames(
            faculties = teacherInfo?.faculties.orEmpty(),
            department = teacherInfo?.department ?: profile.department
        )
    }
    val teacherExamState = remember(examDateSheet, profile.teacherName, teacherFaculties, nowMillis) {
        ExamScheduleEngine.evaluateForTeacher(
            dateSheet = examDateSheet,
            teacherName = profile.teacherName,
            teacherFaculties = teacherFaculties,
            nowMillis = nowMillis
        )
    }
    val days = timetableData?.days?.ifEmpty { ScheduleClock.TEACHING_DAYS } ?: ScheduleClock.TEACHING_DAYS
    val hasUnreadAlerts = remember(alerts) { alerts.any { !it.read } }

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = colors.inverseSurface,
                    contentColor = colors.onInverseSurface,
                    actionColor = colors.inverseAccent
                )
            }
        },
        bottomBar = {
            AppBottomNavBar(
                items = TeacherTab.entries.map { Triple(it.label, it.icon, it == activeTab) },
                onItemClick = { idx -> onSelectTab(TeacherTab.entries[idx]) }
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            when (activeTab) {
                TeacherTab.TODAY -> {
                    val todayDateKey = remember(nowMillis) { ScheduleClock.getKarachiDateKey(nowMillis) }
                    val currentUser by viewModel.currentUser.collectAsState()
                    val customUserName by viewModel.customUserName.collectAsState()
                    val customProfileImage by viewModel.customProfileImage.collectAsState()
                    val isRefreshing by viewModel.isRefreshing.collectAsState()
                    TeacherTodayContent(
                        profile = profile,
                        currentUser = currentUser,
                        customUserName = customUserName,
                        customProfileImage = customProfileImage,
                        scheduleByDay = scheduleByDay,
                        teacherExamState = teacherExamState,
                        holidays = holidays,
                        campusNotice = campusNotice,
                        appUpdateUiState = appUpdateUiState,
                        onOpenUpdateDialog = { viewModel.openUpdateDialog() },
                        onUpdateAppClick = { viewModel.onUpdateNowClicked() },
                        onCancelAppUpdateClick = { viewModel.cancelAppUpdateDownload() },
                        onRetryAppUpdateClick = { viewModel.retryAppUpdate() },
                        allClasses = timetableData?.classes.orEmpty(),
                        openExamDateSheetRequestCount = openExamDateSheetRequestCount,
                        resetTodayRequestCount = resetTodayRequestCount,
                        days = days,
                        selectedDay = selectedDay,
                        nowMillis = nowMillis,
                        hasUnreadAlerts = hasUnreadAlerts,
                        isTimetableLoaded = timetableData != null && !isRefreshing,
                        isAllDoneDismissed = dismissedAllDoneDate == todayDateKey,
                        onDismissAllDone = { viewModel.dismissAllDoneForDate(todayDateKey) },
                        onDaySelected = { viewModel.setSelectedDay(it) },
                        onSwitchTeacher = onSwitchTeacher,
                        onOpenAlerts = onOpenAlerts,
                        onOpenProfile = onOpenProfile,
                        onSignInClick = onSignInClick
                    )
                }
                TeacherTab.WEEK -> TeacherWeekScreen(
                    teacherName = profile.teacherName,
                    scheduleByDay = scheduleByDay,
                    teacherExamState = teacherExamState,
                    holidays = holidays,
                    allClasses = timetableData?.classes.orEmpty(),
                    days = days,
                    nowMillis = nowMillis,
                    viewModel = viewModel,
                    isLoading = timetableData == null,
                    onChangeTeacher = onSwitchTeacher
                )
                TeacherTab.CLASSES -> TeacherClassesTab(
                    scheduleByDay = scheduleByDay,
                    allClasses = timetableData?.classes.orEmpty(),
                    timetableByClass = timetableData?.timetable.orEmpty(),
                    holidays = holidays,
                    nowMillis = nowMillis
                )
                TeacherTab.MENU -> MenuScreen(
                    viewModel = viewModel,
                    onOpenSwitchClass = onSwitchTeacher,
                    onOpenMyClass = onOpenMyClass,
                    onSwitchToTeacher = onSwitchTeacher,
                    onSwitchToStudent = onSwitchToStudent,
                    onOpenReminders = onOpenReminders,
                    onOpenFeedback = onOpenFeedback,
                    onOpenAbout = onOpenAbout,
                    onOpenProfile = onOpenProfile,
                    onSignInClick = onSignInClick
                )
            }
        }
    }
}

@Composable
private fun TeacherTodayContent(
    profile: UserProfile.Teacher,
    currentUser: com.example.model.AuthUser?,
    customUserName: String,
    customProfileImage: String,
    scheduleByDay: Map<String, List<TeacherLecture>>,
    teacherExamState: TeacherExamUiState,
    holidays: List<HolidayItem> = emptyList(),
    campusNotice: com.example.model.CampusNotice? = null,
    appUpdateUiState: com.example.storage.AppUpdateUiState = com.example.storage.AppUpdateUiState.Idle,
    onOpenUpdateDialog: () -> Unit = {},
    onUpdateAppClick: () -> Unit = {},
    onCancelAppUpdateClick: () -> Unit = {},
    onRetryAppUpdateClick: () -> Unit = {},
    allClasses: List<ClassInfo> = emptyList(),
    openExamDateSheetRequestCount: Int = 0,
    resetTodayRequestCount: Int = 0,
    days: List<String>,
    selectedDay: String,
    nowMillis: Long,
    hasUnreadAlerts: Boolean,
    isTimetableLoaded: Boolean,
    isAllDoneDismissed: Boolean,
    onDismissAllDone: () -> Unit,
    onDaySelected: (String) -> Unit,
    onSwitchTeacher: () -> Unit,
    onOpenAlerts: () -> Unit,
    onOpenProfile: () -> Unit,
    onSignInClick: () -> Unit
) {
    val colors = AppTheme.colors
    val reducedMotion = AppTheme.reducedMotion
    val greeting = remember(nowMillis) { ScheduleClock.getKarachiGreeting(nowMillis) }
    val todayDateKey = remember(nowMillis) { ScheduleClock.getKarachiDateKey(nowMillis) }

    var showFullDateSheet by remember { mutableStateOf(false) }
    var lastHandledExamRequestCount by remember { mutableStateOf(0) }
    var selectedDateKey by remember(profile.teacherKey, todayDateKey, resetTodayRequestCount) {
        mutableStateOf<String?>(null)
    }

    val teacherPaperDateKeys = remember(teacherExamState.allTeacherPapers) {
        teacherExamState.allTeacherPapers.map { it.paper.date }.toSet()
    }
    val homeWeekStrip = remember(
        todayDateKey,
        selectedDateKey,
        teacherExamState.firstExamDate,
        teacherExamState.lastExamDate,
        teacherPaperDateKeys,
        scheduleByDay,
        holidays,
        allClasses
    ) {
        ExamScheduleEngine.buildHomeWeekStrip(
            todayDateKey = todayDateKey,
            selectedDateKey = selectedDateKey,
            firstExamDate = teacherExamState.firstExamDate,
            lastExamDate = teacherExamState.lastExamDate,
            paperDateKeys = teacherPaperDateKeys,
            hasLectureOnDay = { dayName ->
                scheduleByDay.entries.firstOrNull { it.key.equals(dayName, ignoreCase = true) }
                    ?.value?.isNotEmpty() == true
            },
            isHolidayOnDate = { dateKey ->
                val dayName = ExamScheduleEngine.dayNameForDate(dateKey)
                val rawLecs = scheduleByDay.entries
                    .firstOrNull { it.key.equals(dayName, ignoreCase = true) }?.value.orEmpty()
                val res = HolidayEngine.filterTeacherLecturesForDate(holidays, rawLecs, allClasses, dateKey)
                res.allHiddenByHoliday || (rawLecs.isEmpty() && holidays.any {
                    HolidayEngine.isDateInHoliday(dateKey, it) && it.parsedScope == HolidayScopeType.UNIVERSITY
                })
            }
        )
    }
    val effectiveDateKey = remember(selectedDateKey, homeWeekStrip) {
        selectedDateKey?.takeIf { key -> homeWeekStrip.items.any { it.dateKey == key } }
            ?: homeWeekStrip.defaultSelectedDateKey
    }

    LaunchedEffect(openExamDateSheetRequestCount, teacherExamState.allTeacherPapers.size) {
        if (openExamDateSheetRequestCount > lastHandledExamRequestCount) {
            lastHandledExamRequestCount = openExamDateSheetRequestCount
            selectedDateKey = null
            if (teacherExamState.allTeacherPapers.isNotEmpty()) {
                showFullDateSheet = true
            }
        }
    }

    val accountPhotoUrl = customProfileImage.ifBlank { currentUser?.photoUrl.orEmpty() }
    val accountDisplayName = customUserName.ifBlank {
        currentUser?.displayName?.ifBlank { null }
            ?: currentUser?.email?.ifBlank { null }
            ?: profile.teacherName
    }
    val initials = remember(accountDisplayName) {
        val clean = ScheduleClock.stripTitleForSort(accountDisplayName)
        clean.split(" ", "@", ".").filter { it.isNotBlank() }.take(2)
            .joinToString("") { it.first().uppercase() }
            .ifBlank { "U" }
    }

    var dragAccumulated by remember { mutableStateOf(0f) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .pointerInput(homeWeekStrip, effectiveDateKey) {
                detectHorizontalDragGestures(
                    onDragStart = { dragAccumulated = 0f },
                    onHorizontalDrag = { _, dragAmount -> dragAccumulated += dragAmount },
                    onDragEnd = {
                        val stripItems = homeWeekStrip.items
                        val currentIdx = stripItems.indexOfFirst { it.dateKey == effectiveDateKey }
                        if (currentIdx >= 0) {
                            val nextSlot = when {
                                dragAccumulated < -90f && currentIdx < stripItems.lastIndex ->
                                    stripItems[currentIdx + 1]
                                dragAccumulated > 90f && currentIdx > 0 ->
                                    stripItems[currentIdx - 1]
                                else -> null
                            }
                            if (nextSlot != null) {
                                selectedDateKey = if (nextSlot.dateKey == homeWeekStrip.defaultSelectedDateKey) {
                                    null
                                } else {
                                    nextSlot.dateKey
                                }
                                onDaySelected(nextSlot.dayName)
                            }
                        }
                        dragAccumulated = 0f
                    }
                )
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = if (currentUser != null) "Open account settings" else "Sign in"
                        ) {
                            if (currentUser != null) {
                                onOpenProfile()
                            } else {
                                onSignInClick()
                            }
                        }
                        .testTag("teacher_home_profile_avatar_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(colors.accentSoft)
                            .border(1.dp, colors.line, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (currentUser == null) {
                            Icon(
                                imageVector = Icons.Outlined.Person,
                                contentDescription = "Sign in to account",
                                tint = colors.iconTileIcon,
                                modifier = Modifier.size(22.dp)
                            )
                        } else if (accountPhotoUrl.isNotBlank()) {
                            AsyncImage(
                                model = accountPhotoUrl,
                                contentDescription = "Account profile photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text(
                                text = initials,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.text
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = greeting,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                        modifier = Modifier.padding(start = 10.dp)
                    )
                    Surface(
                        shape = RoundedCornerShape(AppRadius.chip),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.outlineBorder),
                        modifier = Modifier
                            .heightIn(min = 32.dp)
                            .clip(RoundedCornerShape(AppRadius.chip))
                            .clickable(onClick = onSwitchTeacher)
                            .testTag("teacher_header_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = profile.teacherName,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Outlined.KeyboardArrowDown,
                                contentDescription = "Switch teacher",
                                tint = colors.muted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            IconButton(
                onClick = onOpenAlerts,
                modifier = Modifier.testTag("teacher_alerts_button")
            ) {
                Box(contentAlignment = Alignment.TopEnd) {
                    Icon(
                        imageVector = Icons.Outlined.Notifications,
                        contentDescription = "Alerts",
                        tint = colors.text,
                        modifier = Modifier.size(24.dp)
                    )
                    if (hasUnreadAlerts) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(colors.indicator)
                        )
                    }
                }
            }
        }

        HomeDateStripCard(
            items = homeWeekStrip.items,
            selectedDateKey = effectiveDateKey,
            onDateSelected = { slot ->
                selectedDateKey = if (slot.dateKey == homeWeekStrip.defaultSelectedDateKey) {
                    null
                } else {
                    slot.dateKey
                }
                onDaySelected(slot.dayName)
            }
        )

        Spacer(modifier = Modifier.height(10.dp))

        var dismissedNoticeKey by remember { mutableStateOf<String?>(null) }
        val teacherFacultyId = remember(profile.department) {
            com.example.data.DepartmentsData.getFacultyByNameOrAlias(profile.department)?.id
        }
        val visibleNotice = remember(campusNotice, todayDateKey, teacherFacultyId, dismissedNoticeKey) {
            val n = campusNotice ?: return@remember null
            val key = "${n.updatedAtMillis}_${n.text}"
            if (dismissedNoticeKey == key) return@remember null
            if (n.isVisibleForFaculty(setOfNotNull(teacherFacultyId), todayDateKey)) n else null
        }
        if (visibleNotice != null) {
            CampusNoticeBanner(
                notice = visibleNotice,
                onDismiss = { dismissedNoticeKey = "${visibleNotice.updatedAtMillis}_${visibleNotice.text}" }
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

        val showHomeUpdateCard = when (appUpdateUiState) {
            is com.example.storage.AppUpdateUiState.Downloading -> !appUpdateUiState.showDialog
            is com.example.storage.AppUpdateUiState.Available -> !appUpdateUiState.showDialog
            is com.example.storage.AppUpdateUiState.Failed -> appUpdateUiState.info != null && !appUpdateUiState.showDialog
            else -> false
        }
        if (showHomeUpdateCard) {
            AppUpdateHomeCard(
                state = appUpdateUiState,
                onOpenDialog = onOpenUpdateDialog,
                onUpdateClick = onUpdateAppClick,
                onCancelDownloadClick = onCancelAppUpdateClick,
                onRetryClick = onRetryAppUpdateClick
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

        val teacherHasAnyLectures = remember(scheduleByDay) {
            scheduleByDay.values.any { it.isNotEmpty() }
        }
        if (teacherExamState.phase == ExamPhase.ACTIVE) {
            TeacherActiveExamBody(
                teacherExamState = teacherExamState,
                selectedExamDateKey = effectiveDateKey,
                todayDateKey = todayDateKey,
                nowMillis = nowMillis,
                scheduleByDay = scheduleByDay,
                holidays = holidays,
                allClasses = allClasses,
                isAllDoneDismissed = isAllDoneDismissed,
                onDismissAllDone = onDismissAllDone,
                onOpenFullDateSheet = { showFullDateSheet = true }
            )
        } else if (isTimetableLoaded && !teacherHasAnyLectures) {
            Surface(
                shape = RoundedCornerShape(AppRadius.card),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("teacher_timetable_not_available_card")
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        text = "Timetable not available",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.text
                    )
                    Text(
                        text = "No lectures are currently published for this teacher.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = onSwitchTeacher,
                        shape = RoundedCornerShape(AppRadius.input),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.badgeBg,
                            contentColor = colors.badgeText
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("teacher_choose_another_button")
                    ) {
                        Text("Choose another class")
                    }
                }
            }
        } else {
            AnimatedContent(
                targetState = effectiveDateKey,
                transitionSpec = { homeDateContentTransitionSpec(reducedMotion) },
                modifier = Modifier.fillMaxSize(),
                label = "teacher_today_day_transition"
            ) { targetDateKey ->
                val targetDay = remember(targetDateKey) { ExamScheduleEngine.dayNameForDate(targetDateKey) }
                val displayMode = remember(
                    targetDateKey,
                    teacherExamState.firstExamDate,
                    teacherExamState.lastExamDate,
                    teacherExamState.allTeacherPapers,
                    nowMillis
                ) {
                    ExamScheduleEngine.resolveDisplayDateMode(
                        displayDateKey = targetDateKey,
                        firstExamDate = teacherExamState.firstExamDate,
                        lastExamDate = teacherExamState.lastExamDate,
                        allPapers = teacherExamState.allTeacherPapers,
                        nowMillis = nowMillis
                    )
                }

                when (displayMode) {
                    is DisplayDateScheduleMode.ExamMode -> {
                        val hasAnyTeacherPapers = teacherExamState.allTeacherPapers.isNotEmpty()
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("teacher_displayed_exam_home_list"),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 20.dp)
                        ) {
                            if (teacherExamState.phase == ExamPhase.COUNTDOWN &&
                                teacherExamState.countdownLabel != null &&
                                hasAnyTeacherPapers
                            ) {
                                item(key = "teacher_exam_countdown_card") {
                                    ExamCountdownCard(
                                        countdownLabel = teacherExamState.countdownLabel,
                                        firstPaperDateLabel = teacherExamState.allTeacherPapers.firstOrNull()?.dateLabel,
                                        totalPapers = teacherExamState.allTeacherPapers.size,
                                        onClick = { showFullDateSheet = true }
                                    )
                                }
                            }

                            if (!hasAnyTeacherPapers) {
                                item(key = "teacher_displayed_exam_no_classes_${displayMode.dateKey}") {
                                    NoPaperOnDayCard(
                                        dateLabel = ExamScheduleEngine.formatDateLabel(displayMode.dateKey),
                                        isToday = displayMode.isToday,
                                        title = "No classes",
                                        showViewFullDateSheet = false,
                                        onViewFullDateSheet = {}
                                    )
                                }
                            } else {
                                if (displayMode.papersOnDate.isEmpty()) {
                                    item(key = "teacher_displayed_exam_no_paper_${displayMode.dateKey}") {
                                        NoPaperOnDayCard(
                                            dateLabel = ExamScheduleEngine.formatDateLabel(displayMode.dateKey),
                                            isToday = displayMode.isToday,
                                            title = "No paper today",
                                            nextPaper = displayMode.nextPaper,
                                            showViewFullDateSheet = true,
                                            onViewFullDateSheet = { showFullDateSheet = true }
                                        )
                                    }
                                } else {
                                    displayMode.papersOnDate.forEachIndexed { idx, paperDisplay ->
                                        item(
                                            key = "teacher_displayed_exam_featured_${displayMode.dateKey}_${idx}_${paperDisplay.paper.start}_${paperDisplay.paper.code}_${paperDisplay.room}"
                                        ) {
                                            NextExamHeroCard(
                                                paperDisplay = paperDisplay,
                                                nowMillis = nowMillis,
                                                onViewFullDateSheet = { showFullDateSheet = true },
                                                showViewFullDateSheetFooter = (idx == displayMode.papersOnDate.lastIndex)
                                            )
                                        }
                                    }
                                }

                                if (displayMode.remainingPapers.isNotEmpty()) {
                                    item(key = "teacher_displayed_exam_remaining_header_${displayMode.dateKey}") {
                                        Text(
                                            text = "Remaining papers (${displayMode.remainingPapers.size})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.muted,
                                            modifier = Modifier
                                                .padding(start = 2.dp, top = 4.dp)
                                                .testTag("teacher_exam_remaining_papers_header")
                                        )
                                    }
                                    displayMode.remainingPapers.forEachIndexed { idx, paperDisplay ->
                                        item(
                                            key = "teacher_displayed_remaining_paper_${displayMode.dateKey}_${idx}_${paperDisplay.paper.date}_${paperDisplay.paper.start}_${paperDisplay.paper.code}_${paperDisplay.room}"
                                        ) {
                                            ExamPaperRowCard(paperDisplay = paperDisplay, showDateBadge = true)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    is DisplayDateScheduleMode.ClassMode -> {
                        val dayIsToday = displayMode.isToday
                        val rawDayLectures = remember(scheduleByDay, targetDay) {
                            scheduleByDay.entries
                                .firstOrNull { it.key.equals(targetDay, ignoreCase = true) }
                                ?.value.orEmpty()
                                .sortedBy { ScheduleClock.parseMinutes(it.start) }
                        }
                        val holidayResult = remember(holidays, rawDayLectures, allClasses, targetDateKey) {
                            HolidayEngine.filterTeacherLecturesForDate(
                                holidays = holidays,
                                lectures = rawDayLectures,
                                allClasses = allClasses,
                                dateKey = targetDateKey
                            )
                        }
                        val universityHolidaysOnDate = remember(holidays, targetDateKey) {
                            holidays.filter {
                                HolidayEngine.isDateInHoliday(targetDateKey, it) &&
                                    it.parsedScope == HolidayScopeType.UNIVERSITY
                            }
                        }
                        val dayLectures = holidayResult.visibleLectures
                        val showFullDayHolidayCard = holidayResult.allHiddenByHoliday ||
                            (rawDayLectures.isEmpty() && universityHolidaysOnDate.isNotEmpty())
                        val fullDayHolidays = if (holidayResult.allHiddenByHoliday) {
                            holidayResult.coveringHolidays
                        } else {
                            universityHolidaysOnDate
                        }
                        val dayHeroState = remember(
                            targetDay,
                            dayLectures,
                            scheduleByDay,
                            nowMillis,
                            showFullDayHolidayCard,
                            dayIsToday,
                            teacherExamState.firstExamDate,
                            teacherExamState.lastExamDate,
                            teacherExamState.allTeacherPapers
                        ) {
                            if (!dayIsToday || showFullDayHolidayCard) {
                                com.example.util.TeacherHeroState.Hidden
                            } else {
                                ScheduleClock.computeTeacherHeroState(
                                    selectedDay = targetDay,
                                    lecturesToday = dayLectures,
                                    scheduleByDay = scheduleByDay,
                                    nowMillis = nowMillis,
                                    firstExamDate = teacherExamState.firstExamDate,
                                    lastExamDate = teacherExamState.lastExamDate,
                                    allExamPapers = teacherExamState.allTeacherPapers
                                )
                            }
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 20.dp)
                        ) {
                            if (teacherExamState.phase == ExamPhase.COUNTDOWN &&
                                teacherExamState.countdownLabel != null &&
                                teacherExamState.allTeacherPapers.isNotEmpty()
                            ) {
                                item(key = "teacher_exam_countdown_card") {
                                    ExamCountdownCard(
                                        countdownLabel = teacherExamState.countdownLabel,
                                        firstPaperDateLabel = teacherExamState.allTeacherPapers.firstOrNull()?.dateLabel,
                                        totalPapers = teacherExamState.allTeacherPapers.size,
                                        onClick = { showFullDateSheet = true }
                                    )
                                }
                            }

                            if (teacherExamState.phase == ExamPhase.NORMAL && !teacherExamState.classesResumeLabel.isNullOrBlank()) {
                                item(key = "teacher_classes_resume_banner") {
                                    ClassesResumeBannerCard(label = teacherExamState.classesResumeLabel)
                                }
                            }

                            if (showFullDayHolidayCard && fullDayHolidays.isNotEmpty()) {
                                item(key = "teacher_holiday_day_card_$targetDateKey") {
                                    HolidayDayCard(holidays = fullDayHolidays)
                                }
                            } else {
                                teacherClassDayItems(
                                    targetDay = targetDay,
                                    dayLectures = dayLectures,
                                    dayIsToday = dayIsToday,
                                    dayHeroState = dayHeroState,
                                    isAllDoneDismissed = isAllDoneDismissed,
                                    nowMillis = nowMillis,
                                    onDismissAllDone = onDismissAllDone,
                                    mutedColor = colors.muted,
                                    nextUpcomingExamPaper = if (dayLectures.isEmpty() && dayIsToday && displayMode.examStartsNext) {
                                        displayMode.nextUpcomingExamPaper
                                    } else {
                                        null
                                    },
                                    onViewFullDateSheet = { showFullDateSheet = true }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFullDateSheet && teacherExamState.allTeacherPapers.isNotEmpty()) {
        FullTeacherExamDateSheetModal(
            teacherName = profile.teacherName,
            dateSheetTitle = teacherExamState.dateSheetTitle,
            papers = teacherExamState.allTeacherPapers,
            onDismiss = { showFullDateSheet = false }
        )
    }
}

/**
 * Shared active-exam body used by both Teacher Home (Today) and the teacher timetable opened from
 * the Teachers tab. Never shows class lectures on exam dates; transitions seamlessly to normal
 * Monday-Friday classes when a date after the last paper is selected.
 */
@Composable
internal fun TeacherActiveExamBody(
    teacherExamState: TeacherExamUiState,
    selectedExamDateKey: String?,
    todayDateKey: String,
    nowMillis: Long,
    scheduleByDay: Map<String, List<TeacherLecture>>,
    holidays: List<HolidayItem> = emptyList(),
    allClasses: List<ClassInfo> = emptyList(),
    isAllDoneDismissed: Boolean,
    onDismissAllDone: () -> Unit,
    onOpenFullDateSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val reducedMotion = AppTheme.reducedMotion
    val defaultDateKey = remember(teacherExamState.dayStripItems, todayDateKey) {
        teacherExamState.dayStripItems.firstOrNull { it.isToday }?.dateKey
            ?: teacherExamState.dayStripItems.firstOrNull()?.dateKey
            ?: todayDateKey
    }
    val effectiveDateKey = selectedExamDateKey ?: defaultDateKey

    AnimatedContent(
        targetState = effectiveDateKey,
        transitionSpec = { homeDateContentTransitionSpec(reducedMotion) },
        modifier = modifier.fillMaxSize(),
        label = "teacher_exam_day_transition"
    ) { targetDateKey ->
        val dateView = remember(teacherExamState, targetDateKey, nowMillis) {
            ExamScheduleEngine.resolveTeacherDateView(
                state = teacherExamState,
                selectedDateKey = targetDateKey,
                nowMillis = nowMillis
            )
        }

        when (dateView) {
            is ExamDateViewContent.PostExamClassDay -> {
                val rawDayLectures = remember(scheduleByDay, dateView.dayName) {
                    scheduleByDay[dateView.dayName].orEmpty()
                        .sortedBy { ScheduleClock.parseMinutes(it.start) }
                }
                val holidayResult = remember(holidays, rawDayLectures, allClasses, dateView.dateKey) {
                    HolidayEngine.filterTeacherLecturesForDate(
                        holidays = holidays,
                        lectures = rawDayLectures,
                        allClasses = allClasses,
                        dateKey = dateView.dateKey
                    )
                }
                val uniHolidays = remember(holidays, dateView.dateKey) {
                    holidays.filter {
                        HolidayEngine.isDateInHoliday(dateView.dateKey, it) &&
                            it.parsedScope == HolidayScopeType.UNIVERSITY
                    }
                }
                val dayLectures = holidayResult.visibleLectures
                val showFullDayHoliday = holidayResult.allHiddenByHoliday ||
                    (rawDayLectures.isEmpty() && uniHolidays.isNotEmpty())
                val fullDayHolidays = if (holidayResult.allHiddenByHoliday) {
                    holidayResult.coveringHolidays
                } else {
                    uniHolidays
                }
                val dayHeroState = remember(dateView.dayName, dayLectures, scheduleByDay, nowMillis, dateView.isToday, showFullDayHoliday) {
                    if (dateView.isToday && !showFullDayHoliday) {
                        ScheduleClock.computeTeacherHeroState(
                            selectedDay = dateView.dayName,
                            lecturesToday = dayLectures,
                            scheduleByDay = scheduleByDay,
                            nowMillis = nowMillis
                        )
                    } else {
                        com.example.util.TeacherHeroState.Hidden
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("teacher_post_exam_class_list"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 28.dp)
                ) {
                    if (showFullDayHoliday && fullDayHolidays.isNotEmpty()) {
                        item(key = "teacher_post_exam_holiday_${dateView.dateKey}") {
                            HolidayDayCard(holidays = fullDayHolidays)
                        }
                    } else {
                        teacherClassDayItems(
                            targetDay = dateView.dayName,
                            dayLectures = dayLectures,
                            dayIsToday = dateView.isToday,
                            dayHeroState = dayHeroState,
                            isAllDoneDismissed = isAllDoneDismissed,
                            nowMillis = nowMillis,
                            onDismissAllDone = onDismissAllDone,
                            mutedColor = colors.muted
                        )
                    }
                }
            }

            is ExamDateViewContent.ExamDay -> {
                val hasAnyTeacherPapers = teacherExamState.allTeacherPapers.isNotEmpty()
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("teacher_exam_home_list"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 28.dp)
                ) {
                    if (!hasAnyTeacherPapers) {
                        // Teacher has no papers at all in this date sheet -> show "No classes" only
                        item(key = "teacher_exam_no_classes_only_${dateView.dateKey}") {
                            NoPaperOnDayCard(
                                dateLabel = ExamScheduleEngine.formatDateLabel(dateView.dateKey),
                                isToday = dateView.isToday,
                                title = "No classes",
                                showViewFullDateSheet = false,
                                onViewFullDateSheet = {}
                            )
                        }
                    } else {
                        if (dateView.featuredPapers.isEmpty()) {
                            item(key = "teacher_exam_no_classes_${dateView.dateKey}") {
                                NoPaperOnDayCard(
                                    dateLabel = ExamScheduleEngine.formatDateLabel(dateView.dateKey),
                                    isToday = dateView.isToday,
                                    title = "No paper today",
                                    nextPaper = dateView.remainingPapers.firstOrNull(),
                                    showViewFullDateSheet = true,
                                    onViewFullDateSheet = onOpenFullDateSheet
                                )
                            }
                        } else {
                            dateView.featuredPapers.forEachIndexed { idx, paperDisplay ->
                                item(
                                    key = "teacher_exam_featured_${dateView.dateKey}_${idx}_${paperDisplay.paper.start}_${paperDisplay.paper.code}_${paperDisplay.room}"
                                ) {
                                    NextExamHeroCard(
                                        paperDisplay = paperDisplay,
                                        nowMillis = nowMillis,
                                        onViewFullDateSheet = onOpenFullDateSheet,
                                        showViewFullDateSheetFooter = (idx == dateView.featuredPapers.lastIndex)
                                    )
                                }
                            }
                        }

                        if (dateView.remainingPapers.isNotEmpty()) {
                            item(key = "teacher_exam_remaining_header_${dateView.dateKey}") {
                                Text(
                                    text = "Remaining papers (${dateView.remainingPapers.size})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.muted,
                                    modifier = Modifier
                                        .padding(start = 2.dp, top = 4.dp)
                                        .testTag("teacher_exam_remaining_papers_header")
                                )
                            }
                            dateView.remainingPapers.forEachIndexed { idx, paperDisplay ->
                                item(
                                    key = "teacher_remaining_paper_${dateView.dateKey}_${idx}_${paperDisplay.paper.date}_${paperDisplay.paper.start}_${paperDisplay.paper.code}_${paperDisplay.room}"
                                ) {
                                    ExamPaperRowCard(paperDisplay = paperDisplay, showDateBadge = true)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun LazyListScope.teacherClassDayItems(
    targetDay: String,
    dayLectures: List<TeacherLecture>,
    dayIsToday: Boolean,
    dayHeroState: com.example.util.TeacherHeroState,
    isAllDoneDismissed: Boolean,
    nowMillis: Long,
    onDismissAllDone: () -> Unit,
    mutedColor: Color,
    nextUpcomingExamPaper: ExamPaperDisplay? = null,
    onViewFullDateSheet: () -> Unit = {}
) {
    val count = dayLectures.size
    val dayWord = if (dayIsToday) "today" else "on $targetDay"
    val daySummaryText = if (count == 0) {
        "No lectures $dayWord"
    } else {
        val firstStart = dayLectures.first().start
        val lectureWord = if (count == 1) "lecture" else "lectures"
        "$count $lectureWord $dayWord, first at $firstStart"
    }

    val showHeroCard = dayIsToday &&
        !(dayLectures.isEmpty() && nextUpcomingExamPaper != null) &&
        !(dayHeroState is com.example.util.TeacherHeroState.AllDone && isAllDoneDismissed)
    if (showHeroCard) {
        item(key = "teacher_hero_$targetDay") {
            TeacherHeroLectureCard(
                state = dayHeroState,
                onDismissAllDone = onDismissAllDone
            )
        }
    }

    item(key = "teacher_summary_$targetDay") {
        Text(
            text = daySummaryText,
            style = MaterialTheme.typography.bodySmall,
            color = mutedColor,
            modifier = Modifier.padding(start = 2.dp, top = 2.dp)
        )
    }

    if (dayLectures.isEmpty()) {
        item(key = "teacher_empty_day_$targetDay") {
            EmptyDayCard(
                dayName = targetDay,
                titleOverride = if (dayIsToday) "No classes today" else null,
                subtitleOverride = if (nextUpcomingExamPaper != null) "First upcoming exam below" else null
            )
        }
        if (nextUpcomingExamPaper != null) {
            item(key = "teacher_empty_day_next_exam_${nextUpcomingExamPaper.paper.date}_${nextUpcomingExamPaper.paper.code}_${nextUpcomingExamPaper.room}") {
                NextExamHeroCard(
                    paperDisplay = nextUpcomingExamPaper,
                    nowMillis = nowMillis,
                    onViewFullDateSheet = onViewFullDateSheet
                )
            }
        }
    } else {
        var prayerShown = false
        dayLectures.forEachIndexed { index, lecture ->
            val startMin = ScheduleClock.parseMinutes(lecture.start)
            if (index > 0) {
                val prev = dayLectures[index - 1]
                val prevEndMin = ScheduleClock.parseMinutes(prev.end)
                val gapMinutes = startMin - prevEndMin
                if (!prayerShown && prevEndMin <= 12 * 60 + 50 && startMin >= 13 * 60 + 10) {
                    prayerShown = true
                    item(key = "teacher_prayer_${targetDay}_$index") { PrayerBreakCard() }
                } else if (gapMinutes > 30) {
                    item(key = "teacher_gap_${targetDay}_$index") {
                        FreeGapCard(start = prev.end, end = lecture.start)
                    }
                }
            }

            val isNow = dayIsToday && ScheduleClock.isLectureRunningNow(
                start = lecture.start,
                end = lecture.end,
                dayName = targetDay,
                nowMillis = nowMillis
            )
            item(key = "tlec_${targetDay}_${index}_${lecture.start}_${lecture.subject}") {
                TeacherLectureRow(
                    lecture = lecture,
                    isHappeningNow = isNow
                )
            }
        }
    }
}

@Composable
private fun TeacherClassesTab(
    scheduleByDay: Map<String, List<com.example.model.TeacherLecture>>,
    allClasses: List<ClassInfo>,
    timetableByClass: Map<String, Map<String, List<com.example.model.Lecture>>>,
    holidays: List<HolidayItem> = emptyList(),
    nowMillis: Long
) {
    val colors = AppTheme.colors
    val context = LocalContext.current
    var selectedClassInfo by remember { mutableStateOf<ClassInfo?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    val taughtLabels = remember(scheduleByDay) {
        scheduleByDay.values.flatten().flatMap { it.classLabels }.distinct().toSet()
    }
    val myClasses = remember(allClasses, taughtLabels) {
        allClasses.filter { cls ->
            taughtLabels.any { lbl -> lbl.equals(cls.label, ignoreCase = true) }
        }
    }
    val displayClasses = if (myClasses.isNotEmpty()) myClasses else allClasses
    val filteredClasses = remember(displayClasses, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) displayClasses
        else displayClasses.filter { cls ->
            cls.label.contains(q, ignoreCase = true) ||
                FormatUtils.formatReadableClassLabel(cls.label).contains(q, ignoreCase = true) ||
                cls.program.contains(q, ignoreCase = true) ||
                cls.programCode.contains(q, ignoreCase = true)
        }
    }

    BackHandler(enabled = selectedClassInfo != null) {
        selectedClassInfo = null
    }

    if (selectedClassInfo != null) {
        val cls = selectedClassInfo!!
        val clsMap = timetableByClass[cls.id].orEmpty()
        val days = ScheduleClock.TEACHING_DAYS
        val totalLectures = remember(clsMap) { clsMap.values.sumOf { it.size } }
        var detailViewMode by remember(cls.id) { mutableStateOf("list") }
        var detailPeriodMode by remember(cls.id) { mutableStateOf("week") }

        val mappedSchedule: Map<String, List<WeekLectureItem>> = remember(clsMap, days) {
            days.associateWith { day ->
                clsMap[day].orEmpty()
                    .sortedBy { ScheduleClock.parseMinutes(it.start) }
                    .map { it.toWeekItem(day) }
            }
        }

        fun buildClassShareText(): String {
            val sb = StringBuilder()
            sb.append("Weekly timetable: ${FormatUtils.formatReadableClassLabel(cls.label)}\n\n")
            for (day in days) {
                val lecs = clsMap[day].orEmpty()
                sb.append("$day:\n")
                if (lecs.isEmpty()) {
                    sb.append("  No classes\n")
                } else {
                    for (lec in lecs) {
                        sb.append("  ${lec.start} to ${lec.end}  ${lec.subject}")
                        if (!lec.room.isNullOrBlank()) sb.append(" (${lec.room})")
                        sb.append("\n")
                    }
                }
                sb.append("\n")
            }
            return sb.toString().trim()
        }

        WeekScheduleShell(
            days = days,
            scheduleByDay = mappedSchedule,
            isLoading = false,
            viewMode = detailViewMode,
            onViewModeChange = { detailViewMode = it },
            periodMode = detailPeriodMode,
            onPeriodModeChange = { detailPeriodMode = it },
            nowMillis = nowMillis,
            emptyTitle = "No lectures scheduled for ${FormatUtils.formatReadableClassLabel(cls.label)} yet",
            shareTestTag = "teacher_class_detail_share_button",
            onShareClick = {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, buildClassShareText())
                }
                context.startActivity(Intent.createChooser(intent, "Share class timetable"))
            },
            holidayTitleForDate = { dateKey ->
                HolidayEngine.findHolidaysForClassOnDate(holidays, cls, cls.label, dateKey)
                    .joinToString(" · ") { it.title }
                    .takeIf { it.isNotBlank() }
            },
            topBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { selectedClassInfo = null },
                        modifier = Modifier.testTag("teacher_class_detail_back")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back to classes",
                            tint = colors.text,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = FormatUtils.formatReadableClassLabel(cls.label),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val word = if (totalLectures == 1) "lecture" else "lectures"
                        Text(
                            text = "$totalLectures $word a week",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted
                        )
                    }
                }
            }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Text(
            text = "Classes",
            style = MaterialTheme.typography.headlineMedium,
            color = colors.text,
            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
        )
        Text(
            text = if (myClasses.isNotEmpty()) "Classes you teach this week" else "Published classes",
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
            modifier = Modifier.padding(bottom = 10.dp)
        )

        DissolveSearchField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = "Search classes",
            inputTestTag = "teacher_classes_search_input"
        )

        Spacer(modifier = Modifier.height(12.dp))

        if (filteredClasses.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (searchQuery.isBlank()) "No classes available yet." else "No classes match \"$searchQuery\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("teacher_classes_list_view"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filteredClasses, key = { it.id }) { cls ->
                    val totalLectures = timetableByClass[cls.id]?.values?.sumOf { it.size } ?: 0
                    val word = if (totalLectures == 1) "lecture" else "lectures"
                    Surface(
                        shape = RoundedCornerShape(AppRadius.card),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 60.dp)
                            .clip(RoundedCornerShape(AppRadius.card))
                            .clickable { selectedClassInfo = cls }
                            .testTag("teacher_class_row_${cls.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = FormatUtils.formatReadableClassLabel(cls.label),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.text
                                )
                                Text(
                                    text = "$totalLectures $word a week",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.muted
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = null,
                                tint = colors.muted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
