package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.DepartmentsData
import com.example.model.UserProfile
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.FormatUtils
import com.example.viewmodel.TimetableViewModel

/**
 * Bottom sheet "Switch class" with up to 3 recent class chips
 * and the exact same Choose your class controls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwitchClassSheet(
    viewModel: TimetableViewModel,
    onDismiss: () -> Unit
) {
    val colors = AppTheme.colors
    val recentClasses by viewModel.recentClasses.collectAsState()
    val currentProfile by viewModel.userProfile.collectAsState()
    val currentStudent = currentProfile as? UserProfile.Student

    var selection by remember {
        mutableStateOf(
            ClassPickerSelection(
                facultyName = DepartmentsData.FACULTY_COMPUTING.name,
                program = null,
                semester = null,
                shift = null,
                section = null,
                requiresSection = false
            )
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        scrimColor = colors.text.copy(alpha = 0.28f),
        shape = RoundedCornerShape(topStart = AppRadius.sheet, topEnd = AppRadius.sheet),
        modifier = Modifier.testTag("switch_class_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
        ) {
            Text(
                text = "Switch class",
                style = MaterialTheme.typography.headlineMedium,
                color = colors.text
            )
            Spacer(modifier = Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (recentClasses.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Recent classes",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = colors.muted
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(recentClasses.take(3)) { rc ->
                                val shiftShort = if (rc.shift == "second") {
                                    rc.section ?: "SS"
                                } else if (!rc.section.isNullOrBlank() && !rc.section.equals("R", ignoreCase = true)) {
                                    "First Time (${rc.section})"
                                } else {
                                    "First Time"
                                }
                                val progLabel = FormatUtils.formatCompactProgramLabel(rc.programCode, rc.programName)
                                val label = "$progLabel ${rc.semester}${FormatUtils.getOrdinal(rc.semester)}, $shiftShort"
                                Surface(
                                    shape = RoundedCornerShape(AppRadius.chip),
                                    color = colors.accentSoft,
                                    border = BorderStroke(1.dp, colors.line),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(AppRadius.chip))
                                        .clickable {
                                            viewModel.saveStudentProfile(
                                                department = rc.department.ifBlank { DepartmentsData.FACULTY_COMPUTING.departments.first() },
                                                programCode = rc.programCode,
                                                programName = rc.programName.ifBlank { DepartmentsData.getProgramName(rc.programCode) },
                                                semester = rc.semester,
                                                shift = rc.shift,
                                                section = rc.section
                                            )
                                            onDismiss()
                                        }
                                        .testTag("recent_class_chip_$label")
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 14.dp)
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.text
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                ClassPickerForm(
                    viewModel = viewModel,
                    initialStudent = currentStudent,
                    onSelectionChanged = { selection = it }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    val prog = selection.program ?: return@Button
                    val sem = selection.semester ?: return@Button
                    val shift = selection.shift ?: return@Button
                    viewModel.saveStudentProfile(
                        department = selection.facultyName,
                        programCode = prog.sheetCode ?: prog.code,
                        programName = prog.name,
                        semester = sem,
                        shift = shift,
                        section = selection.section
                    )
                    onDismiss()
                },
                enabled = selection.isComplete,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("apply_switch_class_button"),
                shape = RoundedCornerShape(AppRadius.input),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                    disabledContainerColor = colors.surface2,
                    disabledContentColor = colors.disabled
                )
            ) {
                Text(
                    text = selection.buttonLabel,
                    style = MaterialTheme.typography.labelLarge
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
