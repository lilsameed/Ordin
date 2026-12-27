package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.model.DisplayDateScheduleMode
import com.example.model.ExamDateViewContent
import com.example.model.ExamPaperDisplay
import com.example.model.ExamPhase
import com.example.model.Lecture
import com.example.model.UserProfile
import com.example.model.toFilter
import com.example.ui.components.*
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.ExamScheduleEngine
import com.example.util.FormatUtils
import com.example.util.ScheduleClock
import com.example.viewmodel.TimetableViewModel
import kotlinx.coroutines.delay

private enum class StudentTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.Home),
    WEEK("Week", Icons.Outlined.CalendarMonth),
    TEACHERS("Teachers", Icons.Outlined.Groups),
    MENU("Menu", Icons.Outlined.Menu)
}

@Composable
fun TimetableScreen(viewModel: TimetableViewModel) {
    val currentUser by viewModel.currentUser.collectAsState()
    val isGuest by viewModel.isGuest.collectAsState()
    val isAdmin by viewModel.isAdmin.collectAsState()
    val isAdminViewStudentMode by viewModel.isAdminViewStudentMode.collectAsState()
    val showAdminDashboardScreen by viewModel.showAdminDashboardScreen.collectAsState()
    val showWizard by viewModel.showWizard.collectAsState()
    val showDebugScreen by viewModel.showDebugScreen.collectAsState()
    val showNotificationSettingsScreen by viewModel.showNotificationSettingsScreen.collectAsState()
    val showProfileScreen by viewModel.showProfileScreen.collectAsState()
    val showClassSelectorScreen by viewModel.showClassSelectorScreen.collectAsState()
    val showAdminDialog by viewModel.showAdminDialog.collectAsState()
    val userProfile by viewModel.userProfile.collectAsState()
    val isAuthTransitionInProgress by viewModel.isAuthTransitionInProgress.collectAsState()

    var showAlertsScreen by remember { mutableStateOf(false) }
    var showMyClassScreen by remember { mutableStateOf(false) }
    var showFeedbackScreen by remember { mutableStateOf(false) }
    var showAboutScreen by remember { mutableStateOf(false) }
    var wizardTeacherMode by remember { mutableStateOf(false) }
    var showSignInOverlayForGuest by remember { mutableStateOf(false) }
    var studentTabStack by remember { mutableStateOf(listOf(StudentTab.HOME)) }
    var teacherTabStack by remember { mutableStateOf(listOf(TeacherTab.TODAY)) }
    var openExamDateSheetRequestCount by remember { mutableStateOf(0) }
    var resetTodayRequestCount by remember { mutableStateOf(0) }
    val pendingNotificationTarget by viewModel.pendingNotificationTarget.collectAsState()

    fun pushStudentTab(target: StudentTab) {
        if (studentTabStack.lastOrNull() == target) return
        studentTabStack = if (target == StudentTab.HOME) {
            listOf(StudentTab.HOME)
        } else {
            studentTabStack.filterNot { it == target } + target
        }
    }

    fun popStudentTab() {
        if (studentTabStack.size > 1) {
            studentTabStack = studentTabStack.dropLast(1)
        }
    }

    fun pushTeacherTab(target: TeacherTab) {
        if (teacherTabStack.lastOrNull() == target) return
        teacherTabStack = if (target == TeacherTab.TODAY) {
            listOf(TeacherTab.TODAY)
        } else {
            teacherTabStack.filterNot { it == target } + target
        }
    }

    fun popTeacherTab() {
        if (teacherTabStack.size > 1) {
            teacherTabStack = teacherTabStack.dropLast(1)
        }
    }

    LaunchedEffect(currentUser, isGuest) {
        if (currentUser == null && !isGuest) {
            showMyClassScreen = false
            showFeedbackScreen = false
            showAboutScreen = false
            showAlertsScreen = false
            studentTabStack = listOf(StudentTab.HOME)
            teacherTabStack = listOf(TeacherTab.TODAY)
        }
    }

    LaunchedEffect(pendingNotificationTarget, currentUser, isGuest, userProfile) {
        val target = pendingNotificationTarget ?: return@LaunchedEffect
        if ((currentUser == null && !isGuest) || userProfile == null) return@LaunchedEffect

        showSignInOverlayForGuest = false
        showAlertsScreen = false
        showMyClassScreen = false
        showFeedbackScreen = false
        showAboutScreen = false
        viewModel.showDebug(false)
        viewModel.showNotificationSettings(false)
        viewModel.showProfile(false)
        viewModel.showClassSelector(false)
        viewModel.showWizardScreen(false)
        if (isAdmin && showAdminDashboardScreen && !isAdminViewStudentMode) {
            viewModel.setAdminViewStudentMode(true)
        }

        when (target) {
            com.example.notifications.NotificationHelper.TARGET_EXAM_UPDATED -> {
                studentTabStack = listOf(StudentTab.HOME)
                teacherTabStack = listOf(TeacherTab.TODAY)
                openExamDateSheetRequestCount += 1
            }
            com.example.notifications.NotificationHelper.TARGET_TIMETABLE_UPDATED -> {
                studentTabStack = listOf(StudentTab.HOME)
                teacherTabStack = listOf(TeacherTab.TODAY)
                viewModel.resetSelectedDayToToday()
                resetTodayRequestCount += 1
            }
        }
        viewModel.consumeNotificationTarget()
    }

    // 1. Welcome and sign in (first screen for signed out users who are not guests, or while checking new account setup)
    if ((currentUser == null && !isGuest) || showSignInOverlayForGuest || isAuthTransitionInProgress) {
        BackHandler(enabled = showSignInOverlayForGuest && !isAuthTransitionInProgress) {
            showSignInOverlayForGuest = false
        }
        SignInScreen(
            viewModel = viewModel,
            onContinueSuccess = {
                showSignInOverlayForGuest = false
                if (viewModel.userProfile.value == null) {
                    showMyClassScreen = false
                    showFeedbackScreen = false
                    showAboutScreen = false
                    showAlertsScreen = false
                    viewModel.showClassSelector(false)
                    viewModel.showProfile(false)
                    viewModel.showNotificationSettings(false)
                    studentTabStack = listOf(StudentTab.HOME)
                    teacherTabStack = listOf(TeacherTab.TODAY)
                    wizardTeacherMode = false
                    viewModel.showWizardScreen(true)
                }
            }
        )
        return
    }

    // 2. Admin dashboard (unchanged routing for admin accounts)
    if (isAdmin && showAdminDashboardScreen && !isAdminViewStudentMode) {
        AdminDashboardScreen(
            viewModel = viewModel,
            onSwitchToStudentView = { viewModel.setAdminViewStudentMode(true) },
            onSignOut = { viewModel.signOutUser() },
            onOpenDebug = { viewModel.showDebug(true) }
        )
        if (showDebugScreen) {
            DebugScreen(viewModel = viewModel, onBack = { viewModel.showDebug(false) })
        }
        return
    }

    // 3. Full-screen utility destinations
    if (showDebugScreen) {
        DebugScreen(viewModel = viewModel, onBack = { viewModel.showDebug(false) })
        return
    }

    if (showNotificationSettingsScreen) {
        NotificationSettingsScreen(
            viewModel = viewModel,
            onBack = { viewModel.showNotificationSettings(false) }
        )
        return
    }

    if (showProfileScreen) {
        ProfileScreen(
            viewModel = viewModel,
            onBack = { viewModel.showProfile(false) },
            onAccountDeleted = {
                viewModel.showProfile(false)
            }
        )
        return
    }

    // 3a. Wizard opened from an existing screen (for example My class -> Change teacher or Menu -> Switch)
    if (showWizard && userProfile != null) {
        WelcomeWizardScreen(
            viewModel = viewModel,
            initialTeacherMode = wizardTeacherMode,
            onCompleted = {
                wizardTeacherMode = false
                showMyClassScreen = false
                viewModel.showWizardScreen(false)
            },
            onBack = {
                wizardTeacherMode = false
                viewModel.showWizardScreen(false)
            }
        )
        return
    }

    if (showMyClassScreen && !showClassSelectorScreen) {
        MyClassScreen(
            viewModel = viewModel,
            onBack = { showMyClassScreen = false },
            onChangeClass = {
                if (userProfile is UserProfile.Teacher) {
                    wizardTeacherMode = true
                    viewModel.showWizardScreen(true)
                } else {
                    viewModel.showClassSelector(true)
                }
            }
        )
        return
    }

    if (showFeedbackScreen) {
        FeedbackScreen(
            viewModel = viewModel,
            onBack = { showFeedbackScreen = false },
            onSignInClick = { showSignInOverlayForGuest = true }
        )
        return
    }

    if (showAboutScreen) {
        AboutScreen(
            viewModel = viewModel,
            onBack = { showAboutScreen = false }
        )
        if (showAdminDialog) {
            AdminSourceDialog(
                initialUrl = viewModel.getCustomSourceUrl(),
                onDismiss = { viewModel.showAdminSettings(false) },
                onSave = { viewModel.saveCustomSourceUrl(it) }
            )
        }
        return
    }

    if (showAlertsScreen) {
        AlertsScreen(
            viewModel = viewModel,
            onBack = { showAlertsScreen = false }
        )
        return
    }

    if (showClassSelectorScreen) {
        ClassSelectionScreen(
            viewModel = viewModel,
            onBack = { viewModel.showClassSelector(false) },
            onClassSelected = { viewModel.showClassSelector(false) }
        )
        return
    }

    // 4. Initial onboarding when no class/teacher profile is saved yet
    if (userProfile == null) {
        val canReturnToSignIn = isGuest && currentUser == null
        WelcomeWizardScreen(
            viewModel = viewModel,
            initialTeacherMode = wizardTeacherMode,
            onCompleted = {
                wizardTeacherMode = false
                viewModel.showWizardScreen(false)
            },
            onBack = if (canReturnToSignIn) {
                {
                    wizardTeacherMode = false
                    viewModel.showWizardScreen(false)
                    viewModel.exitGuestMode()
                }
            } else null
        )
        return
    }

    val returnToAdminDashboard: (() -> Unit)? = if (isAdmin && isAdminViewStudentMode) {
        { viewModel.setAdminViewStudentMode(false) }
    } else null

    // 5. Teacher Home (with Today, Week, Classes, Menu tabs)
    val teacherProfile = userProfile as? UserProfile.Teacher
    if (teacherProfile != null) {
        TeacherTimetableScreen(
            viewModel = viewModel,
            profile = teacherProfile,
            tabStack = teacherTabStack,
            openExamDateSheetRequestCount = openExamDateSheetRequestCount,
            resetTodayRequestCount = resetTodayRequestCount,
            onSelectTab = ::pushTeacherTab,
            onPopTab = ::popTeacherTab,
            onBackAtRoot = returnToAdminDashboard,
            onOpenAlerts = { showAlertsScreen = true },
            onOpenReminders = { viewModel.showNotificationSettings(true) },
            onOpenProfile = { viewModel.showProfile(true) },
            onOpenMyClass = { showMyClassScreen = true },
            onOpenFeedback = { showFeedbackScreen = true },
            onOpenAbout = { showAboutScreen = true },
            onSwitchTeacher = {
                wizardTeacherMode = true
                viewModel.showWizardScreen(true)
            },
            onSwitchToStudent = {
                wizardTeacherMode = false
                viewModel.showWizardScreen(true)
            },
            onSignInClick = { showSignInOverlayForGuest = true }
        )
        if (showAdminDialog) {
            AdminSourceDialog(
                initialUrl = viewModel.getCustomSourceUrl(),
                onDismiss = { viewModel.showAdminSettings(false) },
                onSave = { viewModel.saveCustomSourceUrl(it) }
            )
        }
        return
    }

    // 6. Student Home (4 tabs: Home, Week, Teachers, Menu)
    val studentProfile = userProfile as UserProfile.Student
    StudentMainShell(
        viewModel = viewModel,
        student = studentProfile,
        tabStack = studentTabStack,
        openExamDateSheetRequestCount = openExamDateSheetRequestCount,
        resetTodayRequestCount = resetTodayRequestCount,
        onSelectTab = ::pushStudentTab,
        onPopTab = ::popStudentTab,
        onBackAtRoot = returnToAdminDashboard,
        onOpenSwitchClass = { viewModel.showClassSelector(true) },
        onOpenMyClass = { showMyClassScreen = true },
        onOpenAlerts = { showAlertsScreen = true },
        onOpenReminders = { viewModel.showNotificationSettings(true) },
        onOpenFeedback = { showFeedbackScreen = true },
        onOpenAbout = { showAboutScreen = true },
        onOpenProfile = { viewModel.showProfile(true) },
        onSwitchToTeacher = {
            wizardTeacherMode = true
            viewModel.showWizardScreen(true)
        },
        onSignInClick = { showSignInOverlayForGuest = true }
    )

    if (showAdminDialog) {
        AdminSourceDialog(
            initialUrl = viewModel.getCustomSourceUrl(),
            onDismiss = { viewModel.showAdminSettings(false) },
            onSave = { viewModel.saveCustomSourceUrl(it) }
        )
    }
}

@Composable
private fun StudentMainShell(
    viewModel: TimetableViewModel,
    student: UserProfile.Student,
    tabStack: List<StudentTab>,
    openExamDateSheetRequestCount: Int = 0,
    resetTodayRequestCount: Int = 0,
    onSelectTab: (StudentTab) -> Unit,
    onPopTab: () -> Unit,
    onBackAtRoot: (() -> Unit)? = null,
    onOpenSwitchClass: () -> Unit,
    onOpenMyClass: () -> Unit,
    onOpenAlerts: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenFeedback: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenProfile: () -> Unit,
    onSwitchToTeacher: () -> Unit,
    onSignInClick: () -> Unit
) {
    val colors = AppTheme.colors
    val activeTab = tabStack.lastOrNull() ?: StudentTab.HOME
    val snackbarHostState = remember { SnackbarHostState() }

    val syncMessage by viewModel.syncMessage.collectAsState()
    val nonAdminNotice by viewModel.nonAdminNotice.collectAsState()
    val notifSettings by viewModel.notificationSettings.collectAsState()

    // Live Asia/Karachi clock ticking every 30 seconds and refreshing immediately on app resume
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

    // Auto-switch between exam mode and class mode when the date changes (midnight rollover or reopen)
    val liveDateKey = remember(nowMillis) { ScheduleClock.getKarachiDateKey(nowMillis) }
    var lastObservedDateKey by remember { mutableStateOf(liveDateKey) }
    LaunchedEffect(liveDateKey) {
        if (liveDateKey != lastObservedDateKey) {
            lastObservedDateKey = liveDateKey
            viewModel.resetSelectedDayToToday()
            viewModel.rescheduleNotifications()
        }
    }

    // Reset Home date selection to today when switching to another tab so returning to Home selects today
    LaunchedEffect(activeTab) {
        if (activeTab != StudentTab.HOME) {
            viewModel.resetSelectedDayToToday()
        }
    }

    // Walk back through previously visited tabs before exiting at root Home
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
        val isRetryable = msg.contains("Could not update", ignoreCase = true) ||
            msg.contains("internet", ignoreCase = true) ||
            msg.contains("busy", ignoreCase = true)
        val result = snackbarHostState.showSnackbar(
            message = msg,
            actionLabel = if (isRetryable) "Retry" else null,
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) {
            viewModel.refreshTimetable()
        }
        viewModel.clearSyncMessage()
    }

    LaunchedEffect(nonAdminNotice) {
        val notice = nonAdminNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = notice, duration = SnackbarDuration.Short)
        viewModel.clearNonAdminNotice()
    }

    // Optional gentle notification permission sheet once for new users
    var showNotifPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(notifSettings.hasAskedPermission) {
        if (!notifSettings.hasAskedPermission) {
            delay(1200L)
            showNotifPrompt = true
        }
    }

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
                items = StudentTab.entries.map { Triple(it.label, it.icon, it == activeTab) },
                onItemClick = { index -> onSelectTab(StudentTab.entries[index]) }
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            when (activeTab) {
                StudentTab.HOME -> StudentHomeContent(
                    viewModel = viewModel,
                    student = student,
                    nowMillis = nowMillis,
                    openExamDateSheetRequestCount = openExamDateSheetRequestCount,
                    resetTodayRequestCount = resetTodayRequestCount,
                    onOpenSwitchClass = onOpenSwitchClass,
                    onOpenAlerts = onOpenAlerts,
                    onOpenProfile = onOpenProfile,
                    onSignInClick = onSignInClick
                )
                StudentTab.WEEK -> WeekScreen(
                    viewModel = viewModel,
                    nowMillis = nowMillis,
                    onChangeClass = onOpenSwitchClass
                )
                StudentTab.TEACHERS -> TeachersScreen(
                    viewModel = viewModel,
                    nowMillis = nowMillis
                )
                StudentTab.MENU -> MenuScreen(
                    viewModel = viewModel,
                    onOpenSwitchClass = onOpenSwitchClass,
                    onOpenMyClass = onOpenMyClass,
                    onSwitchToTeacher = onSwitchToTeacher,
                    onSwitchToStudent = {},
                    onOpenReminders = onOpenReminders,
                    onOpenFeedback = onOpenFeedback,
                    onOpenAbout = onOpenAbout,
                    onOpenProfile = onOpenProfile,
                    onSignInClick = onSignInClick
                )
            }
        }
    }

    if (showNotifPrompt) {
        NotificationPermissionBottomSheet(
            onTurnOn = {
                showNotifPrompt = false
                viewModel.onNotificationPermissionGranted()
            },
            onNotNow = {
                showNotifPrompt = false
                viewModel.onNotificationPermissionPromptDismissed()
            }
        )
    }
}

@Composable
private fun StudentHomeContent(
    viewModel: TimetableViewModel,
    student: UserProfile.Student,
    nowMillis: Long,
    openExamDateSheetRequestCount: Int = 0,
    resetTodayRequestCount: Int = 0,
    onOpenSwitchClass: () -> Unit,
    onOpenAlerts: () -> Unit,
    onOpenProfile: () -> Unit,
    onSignInClick: () -> Unit
) {
    val colors = AppTheme.colors
    val timetableData by viewModel.timetableData.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val selectedClass by viewModel.selectedClass.collectAsState()
    val selectedDay by viewModel.selectedDay.collectAsState()
    val alerts by viewModel.alerts.collectAsState()
    val currentUser by viewModel.currentUser.collectAsState()
    val customUserName by viewModel.customUserName.collectAsState()
    val customProfileImage by viewModel.customProfileImage.collectAsState()

    val hasUnreadAlerts = remember(alerts) { alerts.any { !it.read } }
    val greeting = remember(nowMillis) { ScheduleClock.getKarachiGreeting(nowMillis) }
    val days = timetableData?.days?.ifEmpty { ScheduleClock.TEACHING_DAYS } ?: ScheduleClock.TEACHING_DAYS

    val activeFilter = remember(selectedClass, student) { selectedClass ?: student.toFilter() }
    val resolvedClass = remember(timetableData, activeFilter) {
        timetableData?.resolveClassInfo(activeFilter)
    }
    val classId = remember(resolvedClass, activeFilter) {
        resolvedClass?.id ?: activeFilter.classId
    }
    val allSevenDays = remember {
        listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
    }
    val classTimetable = remember(timetableData, classId, allSevenDays) {
        resolveClassWeekTimetable(timetableData, classId, allSevenDays)
    }

    val holidays by viewModel.holidays.collectAsState()
    val campusNotice by viewModel.campusNotice.collectAsState()
    val appUpdateUiState by viewModel.appUpdateUiState.collectAsState()
    var dismissedNoticeKey by remember { mutableStateOf<String?>(null) }

    val accountPhotoUrl = customProfileImage.ifBlank { currentUser?.photoUrl.orEmpty() }
    val accountDisplayName = customUserName.ifBlank {
        currentUser?.displayName?.ifBlank { null }
            ?: currentUser?.email?.ifBlank { null }
            ?: "Account"
    }
    val accountInitials = remember(accountDisplayName) {
        accountDisplayName.trim()
            .split(" ", "@", ".")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifBlank { "U" }
    }
    val shiftShort = if (student.shift == "second") {
        student.section ?: "SS"
    } else if (!student.section.isNullOrBlank() && !student.section.equals("R", ignoreCase = true)) {
        "First Time (${student.section})"
    } else {
        "First Time"
    }
    val programDisplayLabel = FormatUtils.formatCompactProgramLabel(student.programCode, student.programName)
    val classChipLabel = "$programDisplayLabel ${student.semester}${FormatUtils.getOrdinal(student.semester)}, $shiftShort"

    val dismissedAllDoneDate by viewModel.dismissedAllDoneDate.collectAsState()
    val todayDateKey = remember(nowMillis) { ScheduleClock.getKarachiDateKey(nowMillis) }
    val isAllDoneDismissed = dismissedAllDoneDate == todayDateKey
    val reducedMotion = AppTheme.reducedMotion

    val examDateSheet by viewModel.examDateSheet.collectAsState()
    val classesContinueDuringExams by viewModel.classesContinueDuringExams.collectAsState()
    val examState = remember(examDateSheet, student, nowMillis, classesContinueDuringExams) {
        ExamScheduleEngine.evaluate(
            dateSheet = examDateSheet,
            student = student,
            nowMillis = nowMillis,
            classesContinueDuringExams = classesContinueDuringExams
        )
    }
    var showFullDateSheet by remember { mutableStateOf(false) }
    var lastHandledExamRequestCount by remember { mutableStateOf(0) }
    var selectedDateKey by remember(classId, todayDateKey, resetTodayRequestCount) {
        mutableStateOf<String?>(null)
    }

    val paperDateKeys = remember(examState.allClassPapers) {
        examState.allClassPapers.map { it.paper.date }.toSet()
    }
    val homeWeekStrip = remember(
        todayDateKey,
        selectedDateKey,
        examState.firstExamDate,
        examState.lastExamDate,
        paperDateKeys,
        classTimetable,
        holidays,
        student,
        resolvedClass
    ) {
        ExamScheduleEngine.buildHomeWeekStrip(
            todayDateKey = todayDateKey,
            selectedDateKey = selectedDateKey,
            firstExamDate = examState.firstExamDate,
            lastExamDate = examState.lastExamDate,
            paperDateKeys = paperDateKeys,
            hasLectureOnDay = { dayName -> classTimetable[dayName]?.isNotEmpty() == true },
            isHolidayOnDate = { dateKey ->
                com.example.util.HolidayEngine.findHolidaysForStudentOnDate(
                    holidays = holidays,
                    student = student,
                    classInfo = resolvedClass,
                    dateKey = dateKey
                ).isNotEmpty()
            }
        )
    }
    val effectiveDateKey = remember(selectedDateKey, homeWeekStrip) {
        selectedDateKey?.takeIf { key -> homeWeekStrip.items.any { it.dateKey == key } }
            ?: homeWeekStrip.defaultSelectedDateKey
    }

    LaunchedEffect(openExamDateSheetRequestCount, examState.allClassPapers.size) {
        if (openExamDateSheetRequestCount > lastHandledExamRequestCount) {
            lastHandledExamRequestCount = openExamDateSheetRequestCount
            selectedDateKey = null
            if (examState.allClassPapers.isNotEmpty()) {
                showFullDateSheet = true
            }
        }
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
                                viewModel.setSelectedDay(nextSlot.dayName)
                            }
                        }
                        dragAccumulated = 0f
                    }
                )
            }
    ) {
        // Compact header: avatar + greeting + tappable class chip + single outlined bell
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
                        .testTag("home_profile_avatar_button"),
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
                                text = accountInitials,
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
                            .clickable(onClick = onOpenSwitchClass)
                            .testTag("header_class_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = classChipLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Outlined.KeyboardArrowDown,
                                contentDescription = "Switch class",
                                tint = colors.muted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            IconButton(
                onClick = onOpenAlerts,
                modifier = Modifier.testTag("header_alerts_button")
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

        // Fixed single-week date strip — identical layout, size, and behavior on normal & exam days
        HomeDateStripCard(
            items = homeWeekStrip.items,
            selectedDateKey = effectiveDateKey,
            onDateSelected = { slot ->
                selectedDateKey = if (slot.dateKey == homeWeekStrip.defaultSelectedDateKey) {
                    null
                } else {
                    slot.dateKey
                }
                viewModel.setSelectedDay(slot.dayName)
            }
        )

        Spacer(modifier = Modifier.height(10.dp))

        val studentFacultyId = remember(resolvedClass, student) {
            com.example.data.DepartmentsData.getFacultyByNameOrAlias(resolvedClass?.faculty)?.id
                ?: com.example.data.DepartmentsData.getFacultyByNameOrAlias(student.department)?.id
        }
        val visibleNotice = remember(campusNotice, todayDateKey, studentFacultyId, dismissedNoticeKey) {
            val n = campusNotice ?: return@remember null
            val key = "${n.updatedAtMillis}_${n.text}"
            if (dismissedNoticeKey == key) return@remember null
            if (n.isVisibleForFaculty(setOfNotNull(studentFacultyId), todayDateKey)) n else null
        }
        if (visibleNotice != null) {
            CampusNoticeBanner(
                notice = visibleNotice,
                onDismiss = { dismissedNoticeKey = "${visibleNotice.updatedAtMillis}_${visibleNotice.text}" }
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

        val showHomeUpdateCard = when (val updateState = appUpdateUiState) {
            is com.example.storage.AppUpdateUiState.Downloading -> !updateState.showDialog
            is com.example.storage.AppUpdateUiState.Available -> !updateState.showDialog
            is com.example.storage.AppUpdateUiState.Failed -> updateState.info != null && !updateState.showDialog
            else -> false
        }
        if (showHomeUpdateCard) {
            AppUpdateHomeCard(
                state = appUpdateUiState,
                onOpenDialog = { viewModel.openUpdateDialog() },
                onUpdateClick = { viewModel.onUpdateNowClicked() },
                onCancelDownloadClick = { viewModel.cancelAppUpdateDownload() },
                onRetryClick = { viewModel.retryAppUpdate() }
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

        if (timetableData == null || (timetableData!!.classes.isEmpty() && isRefreshing)) {
            TimetableLoadingSkeleton()
        } else if (resolvedClass == null && examState.phase != ExamPhase.ACTIVE) {
            val allEmpty = timetableData!!.classes.isEmpty()
            Surface(
                shape = RoundedCornerShape(AppRadius.card),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("timetable_not_available_card")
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
                        text = if (allEmpty) {
                            "No timetable is published right now. Choose another class or check again later."
                        } else {
                            "Your selected class is no longer in the published timetable."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onOpenSwitchClass,
                            shape = RoundedCornerShape(AppRadius.input),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.badgeBg,
                                contentColor = colors.badgeText
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("choose_another_class_button")
                        ) {
                            Text("Choose another class")
                        }
                        OutlinedButton(
                            onClick = { viewModel.refreshTimetable() },
                            shape = RoundedCornerShape(AppRadius.input),
                            border = BorderStroke(1.dp, colors.outlineBorder),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("refresh_empty_timetable_button")
                        ) {
                            Text("Check for updates", color = colors.text)
                        }
                    }
                }
            }
        } else if (examState.phase == ExamPhase.ACTIVE) {
            // Active Exam Mode Home view:
            // - Any selected date inside the exam period shows that date's exam papers (or "No paper today"),
            //   followed by "Remaining papers (n)".
            // - Any selected date after the last exam paper displays the normal class timetable for that weekday.
            AnimatedContent(
                targetState = effectiveDateKey,
                transitionSpec = { homeDateContentTransitionSpec(reducedMotion) },
                modifier = Modifier.fillMaxSize(),
                label = "student_exam_day_transition"
            ) { targetDateKey ->
                val dateView = remember(examState, targetDateKey, nowMillis) {
                    ExamScheduleEngine.resolveDateView(
                        state = examState,
                        selectedDateKey = targetDateKey,
                        nowMillis = nowMillis
                    )
                }

                when (dateView) {
                    is ExamDateViewContent.PostExamClassDay -> {
                        val postExamHolidays = remember(holidays, student, resolvedClass, dateView.dateKey) {
                            com.example.util.HolidayEngine.findHolidaysForStudentOnDate(
                                holidays = holidays,
                                student = student,
                                classInfo = resolvedClass,
                                dateKey = dateView.dateKey
                            )
                        }
                        val dayLectures: List<Lecture> = remember(classTimetable, dateView.dayName, postExamHolidays) {
                            if (postExamHolidays.isNotEmpty()) {
                                emptyList()
                            } else {
                                classTimetable[dateView.dayName].orEmpty()
                                    .sortedBy { ScheduleClock.parseMinutes(it.start) }
                            }
                        }
                        val dayHeroState = remember(dateView.dayName, dayLectures, classTimetable, nowMillis, dateView.isToday, postExamHolidays) {
                            if (dateView.isToday && postExamHolidays.isEmpty()) {
                                ScheduleClock.computeStudentHeroState(
                                    selectedDay = dateView.dayName,
                                    lecturesToday = dayLectures,
                                    timetableByDay = classTimetable,
                                    nowMillis = nowMillis
                                )
                            } else {
                                com.example.util.StudentHeroState.Hidden
                            }
                        }

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("post_exam_class_home_list"),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 28.dp)
                        ) {
                            if (postExamHolidays.isNotEmpty()) {
                                item(key = "post_exam_holiday_${dateView.dateKey}") {
                                    HolidayDayCard(holidays = postExamHolidays)
                                }
                            } else {
                                classDayScheduleItems(
                                    targetDay = dateView.dayName,
                                    dayLectures = dayLectures,
                                    dayIsToday = dateView.isToday,
                                    dayHeroState = dayHeroState,
                                    isAllDoneDismissed = isAllDoneDismissed,
                                    nowMillis = nowMillis,
                                    onDismissAllDone = { viewModel.dismissAllDoneForDate(todayDateKey) },
                                    mutedColor = colors.muted
                                )
                            }
                        }
                    }

                    is ExamDateViewContent.ExamDay -> {
                        val dayNameForLectures = remember(dateView.dateKey) {
                            ExamScheduleEngine.dayNameForDate(dateView.dateKey)
                        }
                        val examDayHolidays = remember(holidays, student, resolvedClass, dateView.dateKey) {
                            com.example.util.HolidayEngine.findHolidaysForStudentOnDate(
                                holidays = holidays,
                                student = student,
                                classInfo = resolvedClass,
                                dateKey = dateView.dateKey
                            )
                        }
                        val lecturesForExamDay = remember(classTimetable, dayNameForLectures, classesContinueDuringExams, examDayHolidays) {
                            if (!classesContinueDuringExams || examDayHolidays.isNotEmpty()) {
                                emptyList()
                            } else {
                                classTimetable[dayNameForLectures].orEmpty()
                                    .sortedBy { ScheduleClock.parseMinutes(it.start) }
                            }
                        }

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("exam_home_list"),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 28.dp)
                        ) {
                            if (dateView.featuredPapers.isEmpty()) {
                                item(key = "exam_no_paper_${dateView.dateKey}") {
                                    NoPaperOnDayCard(
                                        dateLabel = ExamScheduleEngine.formatDateLabel(dateView.dateKey),
                                        isToday = dateView.isToday,
                                        title = "No paper today",
                                        nextPaper = dateView.remainingPapers.firstOrNull(),
                                        onViewFullDateSheet = { showFullDateSheet = true }
                                    )
                                }
                            } else {
                                dateView.featuredPapers.forEachIndexed { idx, paperDisplay ->
                                    item(
                                        key = "exam_featured_${dateView.dateKey}_${idx}_${paperDisplay.paper.start}_${paperDisplay.paper.code}"
                                    ) {
                                        NextExamHeroCard(
                                            paperDisplay = paperDisplay,
                                            nowMillis = nowMillis,
                                            onViewFullDateSheet = { showFullDateSheet = true },
                                            showViewFullDateSheetFooter = (idx == dateView.featuredPapers.lastIndex)
                                        )
                                    }
                                }
                            }

                            if (classesContinueDuringExams && lecturesForExamDay.isNotEmpty()) {
                                item(key = "exam_day_lectures_header_${dateView.dateKey}") {
                                    Text(
                                        text = if (dateView.isToday) "Today's lectures" else "Lectures on $dayNameForLectures",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.muted,
                                        modifier = Modifier
                                            .padding(start = 2.dp, top = 4.dp)
                                            .testTag("exam_today_lectures_header")
                                    )
                                }
                                lecturesForExamDay.forEachIndexed { idx, lecture ->
                                    val isNow = dateView.isToday && ScheduleClock.isLectureRunningNow(
                                        lecture.start,
                                        lecture.end,
                                        dayNameForLectures,
                                        nowMillis
                                    )
                                    item(key = "exam_day_lec_${dateView.dateKey}_${idx}_${lecture.start}_${lecture.subject}") {
                                        LectureCard(lecture = lecture, isHappeningNow = isNow)
                                    }
                                }
                            }

                            if (dateView.remainingPapers.isNotEmpty()) {
                                item(key = "exam_remaining_header_${dateView.dateKey}") {
                                    Text(
                                        text = "Remaining papers (${dateView.remainingPapers.size})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.muted,
                                        modifier = Modifier
                                            .padding(start = 2.dp, top = 4.dp)
                                            .testTag("exam_remaining_papers_header")
                                    )
                                }
                                dateView.remainingPapers.forEachIndexed { idx, paperDisplay ->
                                    item(
                                        key = "remaining_paper_${dateView.dateKey}_${idx}_${paperDisplay.paper.date}_${paperDisplay.paper.start}_${paperDisplay.paper.code}"
                                    ) {
                                        ExamPaperRowCard(paperDisplay = paperDisplay, showDateBadge = true)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            AnimatedContent(
                targetState = effectiveDateKey,
                transitionSpec = { homeDateContentTransitionSpec(reducedMotion) },
                modifier = Modifier.fillMaxSize(),
                label = "student_home_day_transition"
            ) { targetDateKey ->
                val targetDay = remember(targetDateKey) { ExamScheduleEngine.dayNameForDate(targetDateKey) }
                val displayMode = remember(
                    targetDateKey,
                    examState.firstExamDate,
                    examState.lastExamDate,
                    examState.allClassPapers,
                    nowMillis
                ) {
                    ExamScheduleEngine.resolveDisplayDateMode(
                        displayDateKey = targetDateKey,
                        firstExamDate = examState.firstExamDate,
                        lastExamDate = examState.lastExamDate,
                        allPapers = examState.allClassPapers,
                        nowMillis = nowMillis
                    )
                }

                when (displayMode) {
                    is DisplayDateScheduleMode.ExamMode -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("displayed_date_exam_home_list"),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 20.dp)
                        ) {
                            if (examState.phase == ExamPhase.COUNTDOWN && examState.countdownLabel != null) {
                                item(key = "exam_countdown_card") {
                                    ExamCountdownCard(
                                        countdownLabel = examState.countdownLabel,
                                        firstPaperDateLabel = examState.allClassPapers.firstOrNull()?.dateLabel,
                                        totalPapers = examState.allClassPapers.size,
                                        onClick = { showFullDateSheet = true }
                                    )
                                }
                            }

                            if (displayMode.papersOnDate.isEmpty()) {
                                item(key = "displayed_exam_no_paper_${displayMode.dateKey}") {
                                    NoPaperOnDayCard(
                                        dateLabel = ExamScheduleEngine.formatDateLabel(displayMode.dateKey),
                                        isToday = displayMode.isToday,
                                        title = "No paper today",
                                        nextPaper = displayMode.nextPaper,
                                        onViewFullDateSheet = { showFullDateSheet = true }
                                    )
                                }
                            } else {
                                displayMode.papersOnDate.forEachIndexed { idx, paperDisplay ->
                                    item(
                                        key = "displayed_exam_featured_${displayMode.dateKey}_${idx}_${paperDisplay.paper.start}_${paperDisplay.paper.code}"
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
                                item(key = "displayed_exam_remaining_header_${displayMode.dateKey}") {
                                    Text(
                                        text = "Remaining papers (${displayMode.remainingPapers.size})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.muted,
                                        modifier = Modifier
                                            .padding(start = 2.dp, top = 4.dp)
                                            .testTag("exam_remaining_papers_header")
                                    )
                                }
                                displayMode.remainingPapers.forEachIndexed { idx, paperDisplay ->
                                    item(
                                        key = "displayed_remaining_paper_${displayMode.dateKey}_${idx}_${paperDisplay.paper.date}_${paperDisplay.paper.start}_${paperDisplay.paper.code}"
                                    ) {
                                        ExamPaperRowCard(paperDisplay = paperDisplay, showDateBadge = true)
                                    }
                                }
                            }
                        }
                    }

                    is DisplayDateScheduleMode.ClassMode -> {
                        val activeHolidays = remember(holidays, student, resolvedClass, targetDateKey) {
                            com.example.util.HolidayEngine.findHolidaysForStudentOnDate(
                                holidays = holidays,
                                student = student,
                                classInfo = resolvedClass,
                                dateKey = targetDateKey
                            )
                        }
                        val dayLectures: List<Lecture> = remember(classTimetable, targetDay, activeHolidays) {
                            if (activeHolidays.isNotEmpty()) {
                                emptyList()
                            } else {
                                classTimetable[targetDay].orEmpty().sortedBy { ScheduleClock.parseMinutes(it.start) }
                            }
                        }
                        val dayIsToday = displayMode.isToday
                        val dayHeroState = remember(
                            targetDay,
                            dayLectures,
                            classTimetable,
                            nowMillis,
                            activeHolidays,
                            dayIsToday,
                            examState.firstExamDate,
                            examState.lastExamDate,
                            examState.allClassPapers
                        ) {
                            if (!dayIsToday || activeHolidays.isNotEmpty()) {
                                com.example.util.StudentHeroState.Hidden
                            } else {
                                ScheduleClock.computeStudentHeroState(
                                    selectedDay = targetDay,
                                    lecturesToday = dayLectures,
                                    timetableByDay = classTimetable,
                                    nowMillis = nowMillis,
                                    firstExamDate = examState.firstExamDate,
                                    lastExamDate = examState.lastExamDate,
                                    allExamPapers = examState.allClassPapers
                                )
                            }
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 20.dp)
                        ) {
                            // Countdown card (1 to 14 days before exams) — shown only when this class has exams
                            if (examState.phase == ExamPhase.COUNTDOWN && examState.countdownLabel != null) {
                                item(key = "exam_countdown_card") {
                                    ExamCountdownCard(
                                        countdownLabel = examState.countdownLabel,
                                        firstPaperDateLabel = examState.allClassPapers.firstOrNull()?.dateLabel,
                                        totalPapers = examState.allClassPapers.size,
                                        onClick = { showFullDateSheet = true }
                                    )
                                }
                            }

                            // Weekend bridge right after the last exam paper: "Classes resume Monday, [date]"
                            if (examState.phase == ExamPhase.NORMAL && !examState.classesResumeLabel.isNullOrBlank()) {
                                item(key = "classes_resume_banner") {
                                    ClassesResumeBannerCard(label = examState.classesResumeLabel)
                                }
                            }

                            if (activeHolidays.isNotEmpty()) {
                                item(key = "holiday_day_card_$targetDateKey") {
                                    HolidayDayCard(holidays = activeHolidays)
                                }
                            } else {
                                classDayScheduleItems(
                                    targetDay = targetDay,
                                    dayLectures = dayLectures,
                                    dayIsToday = dayIsToday,
                                    dayHeroState = dayHeroState,
                                    isAllDoneDismissed = isAllDoneDismissed,
                                    nowMillis = nowMillis,
                                    onDismissAllDone = { viewModel.dismissAllDoneForDate(todayDateKey) },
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

    if (showFullDateSheet && examState.allClassPapers.isNotEmpty()) {
        FullExamDateSheetModal(
            examState = examState,
            classLabel = classChipLabel,
            onDismiss = { showFullDateSheet = false }
        )
    }
}

private fun LazyListScope.classDayScheduleItems(
    targetDay: String,
    dayLectures: List<Lecture>,
    dayIsToday: Boolean,
    dayHeroState: com.example.util.StudentHeroState,
    isAllDoneDismissed: Boolean,
    nowMillis: Long,
    onDismissAllDone: () -> Unit,
    mutedColor: androidx.compose.ui.graphics.Color,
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

    // Live hero card (ONLY for today, dismissible when All done)
    val showHeroCard = dayIsToday &&
        !(dayLectures.isEmpty() && nextUpcomingExamPaper != null) &&
        !(dayHeroState is com.example.util.StudentHeroState.AllDone && isAllDoneDismissed)
    if (showHeroCard) {
        item(key = "hero_card_$targetDay") {
            HeroLectureCard(
                state = dayHeroState,
                onDismissAllDone = onDismissAllDone
            )
        }
    }

    // Single quiet summary line
    item(key = "summary_line_$targetDay") {
        Text(
            text = daySummaryText,
            style = MaterialTheme.typography.bodySmall,
            color = mutedColor,
            modifier = Modifier
                .padding(start = 2.dp, top = 2.dp)
                .testTag("day_summary_line")
        )
    }

    if (dayLectures.isEmpty()) {
        item(key = "empty_day_$targetDay") {
            EmptyDayCard(
                dayName = targetDay,
                titleOverride = if (dayIsToday) "No classes today" else null,
                subtitleOverride = if (nextUpcomingExamPaper != null) "First upcoming exam below" else null
            )
        }
        if (nextUpcomingExamPaper != null) {
            item(key = "empty_day_next_exam_${nextUpcomingExamPaper.paper.date}_${nextUpcomingExamPaper.paper.code}") {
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
            val lecStartMin = ScheduleClock.parseMinutes(lecture.start)
            val lecEndMin = ScheduleClock.parseMinutes(lecture.end)

            if (index > 0) {
                val prev = dayLectures[index - 1]
                val prevEndMin = ScheduleClock.parseMinutes(prev.end)
                val gapMinutes = lecStartMin - prevEndMin

                // Show quiet prayer break if gap covers 12:50..13:10
                if (!prayerShown && prevEndMin <= 12 * 60 + 50 && lecStartMin >= 13 * 60 + 10) {
                    prayerShown = true
                    item(key = "prayer_break_${targetDay}_$index") {
                        PrayerBreakCard()
                    }
                } else if (gapMinutes > 30) {
                    // Only show free gaps longer than 30 minutes
                    item(key = "gap_${targetDay}_$index") {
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
            item(key = "lec_${targetDay}_${index}_${lecture.start}_${lecture.subject}") {
                LectureCard(
                    lecture = lecture,
                    isHappeningNow = isNow
                )
            }

            if (!prayerShown && lecEndMin == 12 * 60 + 50 && index == dayLectures.lastIndex) {
                prayerShown = true
            }
        }
    }
}

@Composable
fun TimetableLoadingSkeleton() {
    val colors = AppTheme.colors
    val reducedMotion = AppTheme.reducedMotion
    val shimmerAlpha = if (reducedMotion) {
        0.75f
    } else {
        val transition = rememberInfiniteTransition(label = "skeleton_shimmer")
        transition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse
            ),
            label = "skeleton_alpha"
        ).value
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            shape = RoundedCornerShape(AppRadius.card),
            color = colors.surface2.copy(alpha = shimmerAlpha),
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
        ) {}
        repeat(4) {
            Surface(
                shape = RoundedCornerShape(AppRadius.card),
                color = colors.surface2.copy(alpha = shimmerAlpha),
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
            ) {}
        }
    }
}

/**
 * Clean 4-tab bottom navigation bar shared by Student Home and Teacher Home.
 * Active tab: bold primary text/icon color with no background pill or hover color overlay.
 * Inactive items in secondary muted text. Top border is a hairline.
 */
@Composable
fun AppBottomNavBar(
    items: List<Triple<String, ImageVector, Boolean>>,
    onItemClick: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Surface(
        color = colors.surface,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 1.dp, color = colors.line)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .height(64.dp)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { index, (label, icon, isSelected) ->
                    val interactionSource = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null,
                                role = Role.Tab
                            ) { onItemClick(index) }
                            .semantics { selected = isSelected }
                            .testTag("bottom_nav_${label.lowercase()}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .height(28.dp)
                                .width(52.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = label,
                                tint = if (isSelected) colors.text else colors.navInactive,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isSelected) colors.text else colors.navInactive,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
