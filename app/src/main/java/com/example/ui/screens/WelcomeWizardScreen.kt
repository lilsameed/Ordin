package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import com.example.ui.components.DissolveSearchField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.DepartmentsData
import com.example.ui.components.ClassStepWizard
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.ScheduleClock
import com.example.viewmodel.TimetableViewModel

/**
 * Step-by-step onboarding "Choose your class" flow:
 * Faculty -> Department -> Program -> Semester -> Shift (only when needed).
 * Includes "I am a teacher" on the Faculty screen only, opening "Find your name".
 */
@Composable
fun WelcomeWizardScreen(
    viewModel: TimetableViewModel,
    initialTeacherMode: Boolean = false,
    onCompleted: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    var isTeacherLookup by remember(initialTeacherMode) { mutableStateOf(initialTeacherMode) }

    BackHandler(enabled = isTeacherLookup) {
        if (initialTeacherMode && onBack != null) {
            onBack()
        } else {
            isTeacherLookup = false
        }
    }

    if (isTeacherLookup) {
        FindTeacherNameScreen(
            viewModel = viewModel,
            onBack = {
                if (initialTeacherMode && onBack != null) {
                    onBack()
                } else {
                    isTeacherLookup = false
                }
            },
            onTeacherSelected = { teacherName, teacherKey ->
                val teacherDept = viewModel.teacherIndex.value?.teachers
                    ?.firstOrNull { it.key == teacherKey }
                    ?.department
                    ?.takeIf { it.isNotBlank() }
                    ?: DepartmentsData.FACULTY_COMPUTING.name
                viewModel.saveTeacherProfile(
                    department = teacherDept,
                    teacherName = teacherName,
                    teacherKey = teacherKey
                )
                onCompleted()
            }
        )
        return
    }

    ClassStepWizard(
        viewModel = viewModel,
        initialStudent = null,
        subtitleOnFirstStep = "Takes about 10 seconds",
        onTeacherClick = { isTeacherLookup = true },
        onExitBack = onBack,
        onCompleted = onCompleted
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FindTeacherNameScreen(
    viewModel: TimetableViewModel,
    onBack: () -> Unit,
    onTeacherSelected: (String, String) -> Unit
) {
    val colors = AppTheme.colors
    val teacherIndex by viewModel.teacherIndex.collectAsState()
    var query by remember { mutableStateOf("") }

    val sortedTeachers = remember(teacherIndex, query) {
        val list = ScheduleClock.sortTeachersByName(teacherIndex?.teachers ?: emptyList())
        val q = query.trim()
        if (q.isBlank()) list
        else list.filter {
            it.name.contains(q, ignoreCase = true) ||
                formatTeacherFacultyLabel(it).contains(q, ignoreCase = true)
        }
    }

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Find your name",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.text
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("teacher_lookup_back")) {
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
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = "Select your name to view your teaching schedule for the day and week.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted
            )

            Spacer(modifier = Modifier.height(12.dp))

            DissolveSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search teachers",
                inputTestTag = "teacher_lookup_search_input"
            )

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(sortedTeachers, key = { it.key }) { teacher ->
                    val facultyLabel = remember(teacher) { formatTeacherFacultyLabel(teacher) }
                    Surface(
                        shape = RoundedCornerShape(AppRadius.card),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 60.dp)
                            .clip(RoundedCornerShape(AppRadius.card))
                            .clickable { onTeacherSelected(teacher.name, teacher.key) }
                            .testTag("pick_teacher_${teacher.key}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TeacherAvatarIcon(
                                teacherName = teacher.name,
                                teacherKey = teacher.key
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = teacher.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (facultyLabel.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = facultyLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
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
