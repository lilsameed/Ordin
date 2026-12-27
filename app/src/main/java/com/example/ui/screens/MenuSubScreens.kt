package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.config.AppConfig
import com.example.data.DepartmentsData
import com.example.model.UserProfile
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.FormatUtils
import com.example.util.LocalIs24HourFormat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.viewmodel.TimetableViewModel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 3.2 My class screen: simple label/value list plus primary Change class button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyClassScreen(
    viewModel: TimetableViewModel,
    onBack: () -> Unit,
    onChangeClass: () -> Unit
) {
    BackHandler { onBack() }

    val colors = AppTheme.colors
    val userProfile by viewModel.userProfile.collectAsState()
    val teacherIndex by viewModel.teacherIndex.collectAsState()
    val timetableData by viewModel.timetableData.collectAsState()

    val student = userProfile as? UserProfile.Student
    val teacher = userProfile as? UserProfile.Teacher

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "My class",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.text
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("my_class_back_button")) {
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
        },
        bottomBar = {
            Surface(color = colors.bg) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Button(
                        onClick = onChangeClass,
                        shape = RoundedCornerShape(AppRadius.input),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("my_class_change_button")
                    ) {
                        Text(
                            text = if (teacher != null) "Change teacher" else "Change class",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            MenuGroupCard {
                if (student != null) {
                    val resolvedClass = timetableData?.resolveClassInfo(student)
                    val rawProgramName = resolvedClass?.program?.takeIf { it.isNotBlank() }
                        ?: student.programName.takeIf { it.isNotBlank() }
                        ?: DepartmentsData.getProgramName(student.programCode)
                    val programFullName = FormatUtils.formatReadableProgramName(rawProgramName, student.programCode)
                    val compactCode = FormatUtils.formatCompactProgramLabel(student.programCode, rawProgramName)
                    val programDisplay = if (
                        compactCode.equals(programFullName, ignoreCase = true) ||
                        student.programCode.contains('_')
                    ) {
                        programFullName
                    } else {
                        "$programFullName ($compactCode)"
                    }
                    val shiftDisplay = if (student.shift == "second") "Second Time" else "First Time"
                    val deptDisplay = resolvedClass?.department?.takeIf { it.isNotBlank() }
                        ?: student.department.takeIf { it.isNotBlank() }
                    val facDisplay = resolvedClass?.faculty?.takeIf { it.isNotBlank() }
                        ?: DepartmentsData.getFacultyByNameOrAlias(student.department)?.name
                    val rows = buildList {
                        add("Program" to programDisplay)
                        add("Semester" to "${student.semester}${FormatUtils.getOrdinal(student.semester)} semester")
                        add("Shift" to shiftDisplay)
                        if (!student.section.isNullOrBlank()) {
                            add("Section" to student.section)
                        }
                        if (!deptDisplay.isNullOrBlank()) {
                            add("Department" to deptDisplay)
                        }
                        if (!facDisplay.isNullOrBlank() && !facDisplay.equals(deptDisplay, ignoreCase = true)) {
                            add("Faculty" to facDisplay)
                        }
                    }
                    rows.forEachIndexed { index, (label, value) ->
                        LabelValueRow(label = label, value = value)
                        if (index < rows.lastIndex) {
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = colors.line,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    }
                } else if (teacher != null) {
                    val teacherEntry = teacherIndex?.teachers?.firstOrNull { it.key == teacher.teacherKey }
                    val lectureCount = teacherEntry?.lectureCount
                    val teacherDept = teacherEntry?.department?.takeIf { it.isNotBlank() }
                        ?: teacher.department.takeIf { it.isNotBlank() }
                        ?: DepartmentsData.FACULTY_COMPUTING.name
                    val rows = buildList {
                        add("Teacher" to teacher.teacherName)
                        add("Faculty" to teacherDept)
                        if (lectureCount != null) {
                            val word = if (lectureCount == 1) "lecture" else "lectures"
                            add("Weekly schedule" to "$lectureCount $word a week")
                        }
                    }
                    rows.forEachIndexed { index, (label, value) ->
                        LabelValueRow(label = label, value = value)
                        if (index < rows.lastIndex) {
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = colors.line,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 3.3 Timetable updates screen:
 * Big version text, term name if available, clear status line,
 * last updated/checked timestamps, Check for updates CTA with snackbar feedback,
 * and technical details for admin accounts only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetableUpdatesScreen(
    viewModel: TimetableViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val colors = AppTheme.colors
    val context = LocalContext.current
    val is24Hour = LocalIs24HourFormat.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val timetableData by viewModel.timetableData.collectAsStateWithLifecycle()
    val lastCheckedTime by viewModel.lastCheckedTime.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val syncMessage by viewModel.syncMessage.collectAsStateWithLifecycle()
    val isAdmin by viewModel.isAdmin.collectAsStateWithLifecycle()
    val offlineCacheInfo by viewModel.offlineCacheInfo.collectAsStateWithLifecycle()

    var manualCheckRequested by remember { mutableStateOf(false) }
    var localLastChecked by remember { mutableStateOf<String?>(null) }

    val version = timetableData?.meta?.version?.ifBlank { "V1.6" } ?: "V1.6"
    val termName = remember(timetableData?.meta?.sheetName) {
        val sheet = timetableData?.meta?.sheetName.orEmpty()
        Regex("""(Fall|Spring|Summer)\s+\d{4}""", RegexOption.IGNORE_CASE).find(sheet)?.value
    }

    val isOnline = remember(context, isRefreshing, localLastChecked) { isDeviceOnline(context) }

    LaunchedEffect(isRefreshing, syncMessage) {
        if (manualCheckRequested && !isRefreshing) {
            manualCheckRequested = false
            val timePattern = if (is24Hour) "HH:mm" else "h:mm a"
            val nowText = SimpleDateFormat(timePattern, Locale.US).format(Date())
            localLastChecked = "today, $nowText"
            val msg = when {
                !syncMessage.isNullOrBlank() -> syncMessage!!
                !isOnline -> "No internet. Showing your saved timetable."
                else -> "Timetable is up to date"
            }
            viewModel.clearSyncMessage()
            snackbarHostState.showSnackbar(message = msg, duration = SnackbarDuration.Short)
        }
    }

    val cleanLastChecked = when {
        !localLastChecked.isNullOrBlank() -> localLastChecked!!
        lastCheckedTime.isNotBlank() && !lastCheckedTime.equals("Offline copy", ignoreCase = true) -> lastCheckedTime
        else -> "Not checked yet"
    }

    val cleanLastUpdated = when {
        lastCheckedTime.isNotBlank() && !lastCheckedTime.equals("Offline copy", ignoreCase = true) -> lastCheckedTime
        !termName.isNullOrBlank() -> "$termName schedule"
        else -> "Current release"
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
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Timetable updates",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.text
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("timetable_updates_back_button")) {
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Big version hero card
            MenuGroupCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = version,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = 32.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = colors.text,
                        modifier = Modifier.testTag("timetable_updates_version")
                    )

                    if (!termName.isNullOrBlank()) {
                        Text(
                            text = termName,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.muted
                        )
                    }

                    HorizontalDivider(thickness = 1.dp, color = colors.line)

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isOnline) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = colors.success,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "You are up to date",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = colors.text
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.CloudOff,
                                contentDescription = null,
                                tint = colors.muted,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "No internet. Showing your saved timetable.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.muted
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Updated $cleanLastUpdated",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted
                        )
                        Text(
                            text = "Last checked: $cleanLastChecked",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted
                        )
                        if (offlineCacheInfo.isAvailable) {
                            Text(
                                text = "Saved offline: ${offlineCacheInfo.classCount} classes, ${offlineCacheInfo.lectureCount} lectures",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted,
                                modifier = Modifier.testTag("timetable_updates_offline_cache_summary")
                            )
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    if (isRefreshing) return@OutlinedButton
                    val currentlyOnline = isDeviceOnline(context)
                    if (!currentlyOnline) {
                        val timePattern = if (is24Hour) "HH:mm" else "h:mm a"
                        val nowText = SimpleDateFormat(timePattern, Locale.US).format(Date())
                        localLastChecked = "today, $nowText"
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                message = "No internet. Showing your saved timetable.",
                                duration = SnackbarDuration.Short
                            )
                        }
                        return@OutlinedButton
                    }
                    manualCheckRequested = true
                    viewModel.refreshTimetable()
                },
                enabled = !isRefreshing,
                shape = RoundedCornerShape(AppRadius.input),
                border = BorderStroke(1.dp, colors.outlineBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = colors.text,
                    disabledContentColor = colors.disabled
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("check_for_updates_button")
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(
                        color = colors.indicator,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Checking...", style = MaterialTheme.typography.labelLarge)
                } else {
                    Text("Check for updates", style = MaterialTheme.typography.labelLarge)
                }
            }

            Text(
                text = "The app checks for a new timetable automatically every time you open it.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 4.dp)
            )

            // Technical details shown only for admin accounts
            if (isAdmin) {
                MenuSectionGroup(caption = "Admin details") {
                    val customUrl = viewModel.getCustomSourceUrl().ifBlank { "Default source" }
                    LabelValueRow(label = "Classes loaded", value = "${timetableData?.classes?.size ?: 0}")
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = colors.line,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    LabelValueRow(
                        label = "Offline database",
                        value = if (offlineCacheInfo.isAvailable) {
                            "${offlineCacheInfo.lectureCount} lectures cached"
                        } else {
                            "Empty"
                        }
                    )
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = colors.line,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    LabelValueRow(label = "Source", value = customUrl)
                }
            }
        }
    }
}

/**
 * About screen: professional overview of Ordin, its core capabilities,
 * live version details, and optional legal links.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    viewModel: TimetableViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val colors = AppTheme.colors
    val context = LocalContext.current
    val updateUiState by viewModel.appUpdateUiState.collectAsState()
    val updateCheckStatus by viewModel.appUpdateCheckStatus.collectAsState()
    val isCheckingUpdate = updateUiState is com.example.storage.AppUpdateUiState.Checking
    val availableState = updateUiState as? com.example.storage.AppUpdateUiState.Available
    val downloadingState = updateUiState as? com.example.storage.AppUpdateUiState.Downloading
    val failedState = updateUiState as? com.example.storage.AppUpdateUiState.Failed

    DisposableEffect(Unit) {
        onDispose { viewModel.clearAppUpdateCheckStatus() }
    }

    val hasPrivacy = AppConfig.PRIVACY_POLICY_URL.isNotBlank()
    val hasTerms = AppConfig.TERMS_URL.isNotBlank()

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "About",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.text
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("about_back_button")) {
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Brand header
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = 6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier.size(76.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(14.dp)) {
                        Image(
                            painter = painterResource(id = R.drawable.logo_white_transparent),
                            contentDescription = "Ordin logo",
                            colorFilter = ColorFilter.tint(colors.text),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("about_brand_logo")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Ordin",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.text
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Your academic schedule, organized.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                    textAlign = TextAlign.Center
                )
            }

            // What Ordin is about
            MenuSectionGroup(caption = "What Ordin does") {
                Text(
                    text = "Ordin brings your class timetable, exam date sheets, and teacher schedules into one clean, distraction-free workspace. Whenever a new schedule or date sheet is published, Ordin syncs automatically so you always know where you need to be and when.",
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                    color = colors.text,
                    modifier = Modifier.padding(16.dp)
                )
            }

            // Key features
            MenuSectionGroup(caption = "Highlights") {
                AboutFeatureRow(
                    icon = Icons.Outlined.CalendarMonth,
                    title = "Live timetables",
                    description = "Always see today's classes, next lecture countdowns, and your full weekly grid."
                )
                MenuRowDivider()
                AboutFeatureRow(
                    icon = Icons.Outlined.Assignment,
                    title = "Exam mode",
                    description = "Automatic countdowns, exam rooms, and paper schedules directly on Home."
                )
                MenuRowDivider()
                AboutFeatureRow(
                    icon = Icons.Outlined.Notifications,
                    title = "Timely reminders",
                    description = "Smart alerts before lectures and exams, plus instant notices for schedule updates."
                )
                MenuRowDivider()
                AboutFeatureRow(
                    icon = Icons.Outlined.Groups,
                    title = "Teachers & rooms",
                    description = "Quickly look up instructors, lecture timings, and assigned classrooms."
                )
            }

            // Version details
            MenuSectionGroup(caption = "Details") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.onVersionTapped() }
                        .testTag("about_app_version_row")
                ) {
                    LabelValueRow(label = "App version", value = BuildConfig.VERSION_NAME)
                }
            }

            val isBusy = isCheckingUpdate || downloadingState != null
            OutlinedButton(
                onClick = {
                    when {
                        failedState != null -> viewModel.retryAppUpdate()
                        availableState != null -> viewModel.openUpdateDialog()
                        else -> viewModel.checkForAppUpdate(manual = true)
                    }
                },
                enabled = !isBusy,
                shape = RoundedCornerShape(AppRadius.input),
                border = BorderStroke(1.dp, colors.outlineBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = colors.text
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("about_check_updates_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = colors.primary
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Update,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                val buttonLabel = when {
                    isCheckingUpdate -> "Checking for updates..."
                    downloadingState != null -> {
                        if (downloadingState.verifying) {
                            "Verifying update..."
                        } else {
                            "Downloading update (${downloadingState.progressPercent}%)..."
                        }
                    }
                    availableState != null -> {
                        if (!availableState.verifiedApkPath.isNullOrBlank()) {
                            "Install Ordin v${availableState.info.latestVersionName}"
                        } else {
                            "Update available (v${availableState.info.latestVersionName})"
                        }
                    }
                    failedState != null -> "Retry update"
                    else -> "Check for updates"
                }
                Text(
                    text = buttonLabel,
                    style = MaterialTheme.typography.labelLarge
                )
            }

            if (downloadingState != null) {
                val pct = (downloadingState.progressPercent / 100f).coerceIn(0f, 1f)
                val downMb = com.example.storage.AppUpdateRepository.formatMegabytes(downloadingState.downloadedBytes)
                val totalMb = com.example.storage.AppUpdateRepository.formatMegabytes(downloadingState.totalBytes)
                val speedLabel = com.example.storage.AppUpdateRepository.formatSpeed(downloadingState.speedBytesPerSec)

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (downloadingState.verifying) {
                        LinearProgressIndicator(
                            color = colors.primary,
                            trackColor = colors.line,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .testTag("about_update_progress_bar")
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { pct },
                            color = colors.primary,
                            trackColor = colors.line,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .testTag("about_update_progress_bar")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                downloadingState.verifying -> "Verifying checksum..."
                                speedLabel.isNotBlank() -> "${downloadingState.progressPercent}% · $downMb / $totalMb · $speedLabel"
                                else -> "${downloadingState.progressPercent}% · $downMb / $totalMb"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted
                        )
                        if (!downloadingState.verifying) {
                            TextButton(
                                onClick = { viewModel.cancelAppUpdateDownload() },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("about_cancel_update_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.update_dialog_cancel),
                                    color = colors.primary
                                )
                            }
                        }
                    }
                }
            }

            updateCheckStatus?.let { status ->
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("about_update_status_text")
                )
            }

            // Privacy policy and Terms links (hidden if empty)
            if (hasPrivacy || hasTerms) {
                MenuSectionGroup(caption = "Legal") {
                    if (hasPrivacy) {
                        MenuOneLineRow(
                            icon = Icons.Outlined.PrivacyTip,
                            title = "Privacy policy",
                            onClick = {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppConfig.PRIVACY_POLICY_URL)))
                                } catch (_: Exception) {}
                            },
                            modifier = Modifier.testTag("about_privacy_row")
                        )
                    }
                    if (hasPrivacy && hasTerms) {
                        MenuRowDivider()
                    }
                    if (hasTerms) {
                        MenuOneLineRow(
                            icon = Icons.Outlined.Description,
                            title = "Terms",
                            onClick = {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppConfig.TERMS_URL)))
                                } catch (_: Exception) {}
                            },
                            modifier = Modifier.testTag("about_terms_row")
                        )
                    }
                }
            }

            Text(
                text = "Schedules may change. Always confirm with official announcements when in doubt.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun AboutFeatureRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        MenuIconTile(icon = icon)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = colors.text
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                color = colors.muted
            )
        }
    }
}

@Composable
private fun LabelValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = colors.text,
            textAlign = TextAlign.End
        )
    }
}
