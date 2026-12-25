package com.example.ui.screens

import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.error.ErrorManager
import com.example.model.AdminVersionItem
import com.example.model.ExamValidationResult
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.LocalIs24HourFormat
import com.example.viewmodel.TimetableViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminDashboardScreen(
    viewModel: TimetableViewModel,
    onSwitchToStudentView: () -> Unit,
    onSignOut: () -> Unit,
    onOpenDebug: () -> Unit
) {
    val colors = AppTheme.colors
    val context = LocalContext.current

    val dashboard by viewModel.adminDashboard.collectAsState()
    val isLoading by viewModel.adminActionLoading.collectAsState()
    val diagnostics by ErrorManager.diagnosticsLog.collectAsState()
    val currentUser by viewModel.currentUser.collectAsState()
    val examDateSheet by viewModel.examDateSheet.collectAsState()
    val classesContinueDuringExams by viewModel.classesContinueDuringExams.collectAsState()
    val examSourceLabel by viewModel.examSourceLabel.collectAsState()
    val hasLocalExamOverride by viewModel.hasLocalExamOverride.collectAsState()

    var linkInput by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var isActionBusy by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var pendingDeleteVersion by remember { mutableStateOf<AdminVersionItem?>(null) }
    var pendingExamRawJson by remember { mutableStateOf<String?>(null) }
    var pendingExamValidation by remember { mutableStateOf<ExamValidationResult?>(null) }
    var pendingExamFileName by remember { mutableStateOf<String?>(null) }

    val is24Hour = LocalIs24HourFormat.current
    val dateFormat = remember(is24Hour) {
        SimpleDateFormat(if (is24Hour) "dd MMM yyyy, HH:mm" else "dd MMM yyyy, h:mm a", Locale.US)
    }

    LaunchedEffect(Unit) {
        viewModel.fetchAdminDashboard()
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isActionBusy = true
        statusMessage = null
        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (bytes == null || bytes.isEmpty()) {
                isActionBusy = false
                statusIsError = true
                statusMessage = ErrorManager.mapError("invalid-timetable", "admin_upload_excel").message
                return@rememberLauncherForActivityResult
            }
            val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            val fileName = uri.lastPathSegment?.substringAfterLast("/") ?: "timetable.xlsx"
            viewModel.uploadExcelFromAdmin(base64, fileName) { success, msg ->
                isActionBusy = false
                statusIsError = !success
                statusMessage = msg
            }
        } catch (e: Exception) {
            isActionBusy = false
            statusIsError = true
            statusMessage = ErrorManager.mapError(e, "admin_upload_excel").message
        }
    }

    val examJsonPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        statusMessage = null
        try {
            val rawText = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (rawText.isNullOrBlank()) {
                pendingExamRawJson = null
                pendingExamValidation = null
                statusIsError = true
                statusMessage = "The selected exam JSON file is empty."
                return@rememberLauncherForActivityResult
            }
            val validation = viewModel.validateExamDateSheetJson(rawText)
            if (validation.isValid && validation.dateSheet != null) {
                pendingExamRawJson = rawText
                pendingExamValidation = validation
                pendingExamFileName = uri.lastPathSegment?.substringAfterLast("/") ?: "exam.json"
                statusIsError = false
                statusMessage = "Validated exam JSON. Review the preview below, then tap Publish."
            } else {
                pendingExamRawJson = null
                pendingExamValidation = null
                statusIsError = true
                statusMessage = validation.errorMessage ?: "Invalid exam date sheet JSON format."
            }
        } catch (e: Exception) {
            pendingExamRawJson = null
            pendingExamValidation = null
            statusIsError = true
            statusMessage = "Could not read exam JSON file: ${e.message ?: "unknown error"}"
        }
    }

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Admin dashboard",
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.text
                        )
                        Text(
                            text = currentUser?.email ?: "Administrator",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.fetchAdminDashboard() },
                        modifier = Modifier.testTag("admin_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh dashboard",
                            tint = colors.text,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    IconButton(
                        onClick = onOpenDebug,
                        modifier = Modifier.testTag("admin_debug_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BugReport,
                            contentDescription = "Open debug checks",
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
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)
        ) {
            // Quick actions: View student app + Test connection + Sign out
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onSwitchToStudentView,
                        shape = RoundedCornerShape(AppRadius.input),
                        border = BorderStroke(1.dp, colors.outlineBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = colors.text
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("admin_student_view_button")
                    ) {
                        Text("Student view", style = MaterialTheme.typography.labelLarge)
                    }

                    OutlinedButton(
                        onClick = {
                            if (isActionBusy) return@OutlinedButton
                            isActionBusy = true
                            statusMessage = null
                            viewModel.testAdminConnection { success, msg ->
                                isActionBusy = false
                                statusIsError = !success
                                statusMessage = msg
                            }
                        },
                        enabled = !isActionBusy,
                        shape = RoundedCornerShape(AppRadius.input),
                        border = BorderStroke(1.dp, colors.outlineBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = colors.text
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("admin_test_connection_button")
                    ) {
                        Text("Test connection", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // Status banner
            if (statusMessage != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(AppRadius.input),
                        color = if (statusIsError) colors.dangerSoft else colors.successSoft,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_status_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (statusIsError) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = if (statusIsError) colors.danger else colors.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = statusMessage!!,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (statusIsError) colors.danger else colors.text,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Current live version card
            item {
                val latest = dashboard?.latest
                Surface(
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.surface2,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Published timetable",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.muted
                        )
                        if (isLoading && dashboard == null) {
                            Text(
                                text = "Loading status...",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.text
                            )
                        } else if (latest != null) {
                            Text(
                                text = latest.version,
                                style = MaterialTheme.typography.headlineSmall,
                                color = colors.text
                            )
                            Text(
                                text = "${latest.totalClasses} classes, ${latest.totalLectures} lectures",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.text
                            )
                            if (latest.updatedAtMillis > 0L) {
                                Text(
                                    text = "Updated ${dateFormat.format(Date(latest.updatedAtMillis))}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.muted
                                )
                            }
                        } else {
                            Text(
                                text = "No remote version loaded",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.text
                            )
                        }
                    }
                }
            }

            // Publish timetable link or upload Excel
            item {
                Surface(
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Publish new timetable",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.text
                        )
                        OutlinedTextField(
                            value = linkInput,
                            onValueChange = { linkInput = it },
                            label = { Text("Sheet or Drive link") },
                            placeholder = { Text("Paste link or announcement message", color = colors.muted) },
                            maxLines = 3,
                            shape = RoundedCornerShape(AppRadius.input),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.primary,
                                unfocusedBorderColor = colors.outlineBorder,
                                focusedLabelColor = colors.primary,
                                unfocusedLabelColor = colors.muted,
                                cursorColor = colors.primary,
                                focusedTextColor = colors.text,
                                unfocusedTextColor = colors.text
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_publish_link_input")
                        )

                        Button(
                            onClick = {
                                if (isActionBusy || linkInput.isBlank()) return@Button
                                isActionBusy = true
                                statusMessage = null
                                viewModel.publishLinkFromAdmin(linkInput.trim()) { success, msg ->
                                    isActionBusy = false
                                    statusIsError = !success
                                    statusMessage = msg
                                    if (success) linkInput = ""
                                }
                            },
                            enabled = !isActionBusy && linkInput.isNotBlank(),
                            shape = RoundedCornerShape(AppRadius.input),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary,
                                disabledContainerColor = colors.surface2,
                                disabledContentColor = colors.disabled
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("admin_publish_link_button")
                        ) {
                            if (isActionBusy) {
                                CircularProgressIndicator(
                                    color = colors.onPrimary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Text("Publish from link", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                if (!isActionBusy) {
                                    filePicker.launch(
                                        arrayOf(
                                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                            "application/vnd.ms-excel",
                                            "text/csv",
                                            "*/*"
                                        )
                                    )
                                }
                            },
                            enabled = !isActionBusy,
                            shape = RoundedCornerShape(AppRadius.input),
                            border = BorderStroke(1.dp, colors.outlineBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Color.Transparent,
                                contentColor = colors.text
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("admin_upload_excel_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.UploadFile,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Upload Excel or CSV file", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            // Exam date sheet management section
            item {
                val activeSheet = examDateSheet
                val totalActivePapers = remember(activeSheet) {
                    activeSheet?.classes?.sumOf { it.papers.size } ?: 0
                }
                Surface(
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_exam_date_sheet_section")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Exam date sheet",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.text
                            )
                            Surface(
                                shape = RoundedCornerShape(AppRadius.chip),
                                color = colors.surface2
                            ) {
                                Text(
                                    text = examSourceLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.muted,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        if (activeSheet != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = activeSheet.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.text
                                )
                                Text(
                                    text = "Version ${activeSheet.version} · ${activeSheet.classes.size} classes, $totalActivePapers papers",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.muted
                                )
                            }
                        } else {
                            Text(
                                text = "No exam date sheet loaded.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted
                            )
                        }

                        HorizontalDivider(thickness = 1.dp, color = colors.line)

                        // Switch: Classes continue during exams (off by default)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Classes continue during exams",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.text
                                )
                                Text(
                                    text = "Show exam papers first followed by that day's lectures, and keep lecture reminders active.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.muted
                                )
                            }
                            Switch(
                                checked = classesContinueDuringExams,
                                onCheckedChange = { enabled ->
                                    viewModel.setClassesContinueDuringExams(enabled)
                                    statusIsError = false
                                    statusMessage = if (enabled) {
                                        "Classes continue during exams turned on. Lectures and lecture reminders stay active."
                                    } else {
                                        "Classes continue during exams turned off. Lectures are hidden and lecture reminders pause during exams."
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = colors.onPrimary,
                                    checkedTrackColor = colors.primary,
                                    checkedBorderColor = colors.primary,
                                    uncheckedThumbColor = colors.surface,
                                    uncheckedTrackColor = colors.switchOffTrack,
                                    uncheckedBorderColor = colors.outlineBorder
                                ),
                                modifier = Modifier.testTag("admin_classes_continue_switch")
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                if (!isActionBusy) {
                                    examJsonPicker.launch(
                                        arrayOf(
                                            "application/json",
                                            "text/plain",
                                            "*/*"
                                        )
                                    )
                                }
                            },
                            enabled = !isActionBusy,
                            shape = RoundedCornerShape(AppRadius.input),
                            border = BorderStroke(1.dp, colors.outlineBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Color.Transparent,
                                contentColor = colors.text
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("admin_upload_exam_json_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.UploadFile,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Upload exam JSON", style = MaterialTheme.typography.labelLarge)
                        }

                        // Preview validated upload before publishing
                        val preview = pendingExamValidation
                        val previewSheet = preview?.dateSheet
                        if (preview != null && preview.isValid && previewSheet != null && pendingExamRawJson != null) {
                            Surface(
                                shape = RoundedCornerShape(AppRadius.input),
                                color = colors.surface2,
                                border = BorderStroke(1.dp, colors.outlineBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("admin_exam_preview_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Preview: ${pendingExamFileName ?: "exam.json"}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.accentText
                                    )
                                    Text(
                                        text = previewSheet.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.text
                                    )
                                    Text(
                                        text = "Version ${previewSheet.version} · ${preview.totalClasses} classes, ${preview.totalPapers} papers",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.text
                                    )
                                    if (!preview.firstDate.isNullOrBlank() && !preview.lastDate.isNullOrBlank()) {
                                        Text(
                                            text = "Dates: ${preview.firstDate} to ${preview.lastDate}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.muted
                                        )
                                    }
                                    val sampleSummary = previewSheet.classes.take(4).joinToString(" · ") { cls ->
                                        "${cls.program} ${cls.semester} ${cls.section} (${cls.papers.size}, ${cls.room})"
                                    }
                                    if (sampleSummary.isNotBlank()) {
                                        Text(
                                            text = sampleSummary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.muted
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                val raw = pendingExamRawJson ?: return@Button
                                                if (isActionBusy) return@Button
                                                isActionBusy = true
                                                viewModel.publishExamDateSheetFromAdmin(raw) { ok, msg ->
                                                    isActionBusy = false
                                                    statusIsError = !ok
                                                    statusMessage = msg
                                                    if (ok) {
                                                        pendingExamRawJson = null
                                                        pendingExamValidation = null
                                                        pendingExamFileName = null
                                                    }
                                                }
                                            },
                                            enabled = !isActionBusy,
                                            shape = RoundedCornerShape(AppRadius.input),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = colors.primary,
                                                contentColor = colors.onPrimary
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("admin_publish_exam_button")
                                        ) {
                                            Text("Publish", style = MaterialTheme.typography.labelLarge)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                pendingExamRawJson = null
                                                pendingExamValidation = null
                                                pendingExamFileName = null
                                            },
                                            enabled = !isActionBusy,
                                            shape = RoundedCornerShape(AppRadius.input),
                                            border = BorderStroke(1.dp, colors.outlineBorder),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = Color.Transparent,
                                                contentColor = colors.text
                                            ),
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("admin_cancel_exam_preview_button")
                                        ) {
                                            Text("Cancel")
                                        }
                                    }
                                }
                            }
                        }

                        if (hasLocalExamOverride) {
                            TextButton(
                                onClick = {
                                    viewModel.resetExamDateSheetToBundled { ok, msg ->
                                        statusIsError = !ok
                                        statusMessage = msg
                                    }
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_reset_exam_bundled_button")
                            ) {
                                Text("Clear exam date sheet", color = colors.muted)
                            }
                        }
                    }
                }
            }

            // Versions history
            val versions = dashboard?.versions.orEmpty()
            if (versions.isNotEmpty()) {
                item {
                    Text(
                        text = "Versions (${versions.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.text
                    )
                }
                items(versions, key = { it.id }) { ver ->
                    Surface(
                        shape = RoundedCornerShape(AppRadius.card),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ver.version,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.text
                                    )
                                    Text(
                                        text = "${ver.totalClasses} classes, ${ver.totalLectures} lectures",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.muted
                                    )
                                }
                                val normalizedStatus = ver.status.trim().lowercase(Locale.US)
                                val (chipBg, chipFg) = when {
                                    normalizedStatus.contains("fail") || normalizedStatus.contains("error") ->
                                        colors.dangerSoft to colors.danger
                                    normalizedStatus.contains("pending") || normalizedStatus.contains("review") ->
                                        colors.warningSoft to colors.warning
                                    normalizedStatus.contains("publish") || normalizedStatus == "live" || normalizedStatus == "active" ->
                                        colors.primary to colors.onPrimary
                                    else ->
                                        colors.surface2 to colors.text
                                }
                                Surface(
                                    shape = RoundedCornerShape(AppRadius.chip),
                                    color = chipBg
                                ) {
                                    Text(
                                        text = ver.status.replaceFirstChar { it.uppercase() },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = chipFg,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            if (!ver.reviewReason.isNullOrBlank()) {
                                Text(
                                    text = ver.reviewReason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.warning
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (ver.status.equals("pending", ignoreCase = true)) {
                                    Button(
                                        onClick = {
                                            isActionBusy = true
                                            viewModel.approveVersionFromAdmin(ver.id) { ok, msg ->
                                                isActionBusy = false
                                                statusIsError = !ok
                                                statusMessage = msg
                                            }
                                        },
                                        enabled = !isActionBusy,
                                        shape = RoundedCornerShape(AppRadius.input),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = colors.primary,
                                            contentColor = colors.onPrimary
                                        ),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Approve", style = MaterialTheme.typography.labelLarge)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = {
                                            isActionBusy = true
                                            viewModel.rollbackVersionFromAdmin(ver.id) { ok, msg ->
                                                isActionBusy = false
                                                statusIsError = !ok
                                                statusMessage = msg
                                            }
                                        },
                                        enabled = !isActionBusy,
                                        shape = RoundedCornerShape(AppRadius.input),
                                        border = BorderStroke(1.dp, colors.outlineBorder),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = Color.Transparent,
                                            contentColor = colors.text
                                        ),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Restore", color = colors.text)
                                    }
                                }

                                TextButton(
                                    onClick = { pendingDeleteVersion = ver },
                                    enabled = !isActionBusy,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Delete", color = colors.muted)
                                }
                            }
                        }
                    }
                }
            }

            // Diagnostics section (private for admin only)
            item {
                Surface(
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_diagnostics_section")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Diagnostics (${diagnostics.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.text
                            )
                            if (diagnostics.isNotEmpty()) {
                                TextButton(
                                    onClick = { ErrorManager.clearDiagnostics() },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("admin_clear_diagnostics_button")
                                ) {
                                    Text("Clear", color = colors.muted)
                                }
                            }
                        }

                        if (diagnostics.isEmpty()) {
                            Text(
                                text = "No recent diagnostic events recorded.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted
                            )
                        } else {
                            diagnostics.forEach { entry ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "${entry.context} [${entry.errorCode}]",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.accentText
                                        )
                                        Text(
                                            text = entry.timeFormatted,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.muted
                                        )
                                    }
                                    Text(
                                        text = entry.technicalMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.text
                                    )
                                    if (!entry.adminHint.isNullOrBlank()) {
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
                                HorizontalDivider(thickness = 1.dp, color = colors.line)
                            }
                        }
                    }
                }
            }

            // Sign out button
            item {
                OutlinedButton(
                    onClick = { showSignOutConfirm = true },
                    shape = RoundedCornerShape(AppRadius.input),
                    border = BorderStroke(1.dp, colors.outlineBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.Transparent,
                        contentColor = colors.text
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("admin_sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Logout,
                        contentDescription = null,
                        tint = colors.text,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Sign out", style = MaterialTheme.typography.labelLarge, color = colors.text)
                }
            }
        }
    }

    if (pendingDeleteVersion != null) {
        val ver = pendingDeleteVersion!!
        AlertDialog(
            onDismissRequest = { pendingDeleteVersion = null },
            containerColor = colors.surface,
            shape = RoundedCornerShape(AppRadius.card),
            title = { Text("Delete ${ver.version}?", style = MaterialTheme.typography.titleLarge, color = colors.text) },
            text = {
                Text(
                    text = "This removes the saved timetable snapshot from the server history.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteVersion = null
                        isActionBusy = true
                        viewModel.deleteVersionFromAdmin(ver.id) { ok, msg ->
                            isActionBusy = false
                            statusIsError = !ok
                            statusMessage = msg
                        }
                    },
                    shape = RoundedCornerShape(AppRadius.input),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.danger,
                        contentColor = colors.onPrimary
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Delete", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteVersion = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = colors.primary)
                }
            }
        )
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            containerColor = colors.surface,
            shape = RoundedCornerShape(AppRadius.card),
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Logout,
                    contentDescription = null,
                    tint = colors.danger,
                    modifier = Modifier.size(24.dp)
                )
            },
            title = { Text("Sign out?", style = MaterialTheme.typography.titleLarge, color = colors.text) },
            text = {
                Text(
                    text = "You will leave the admin dashboard and return to the sign in screen.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutConfirm = false
                        onSignOut()
                    },
                    shape = RoundedCornerShape(AppRadius.input),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.danger,
                        contentColor = colors.onPrimary
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Sign out", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSignOutConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = colors.primary)
                }
            }
        )
    }
}
