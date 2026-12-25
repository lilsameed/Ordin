package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.DepartmentsData
import com.example.model.DegreeProgram
import com.example.model.UserProfile
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.FormatUtils
import com.example.viewmodel.TimetableViewModel

data class ClassPickerSelection(
    val facultyName: String,
    val program: DegreeProgram?,
    val semester: Int?,
    val shift: String?,
    val section: String?,
    val requiresSection: Boolean
) {
    val isComplete: Boolean
        get() = program != null && semester != null && shift != null && (!requiresSection || !section.isNullOrBlank())

    val buttonLabel: String
        get() = when {
            program == null -> "Choose a program"
            semester == null -> "Choose a semester"
            shift == null -> "Choose a shift"
            requiresSection && section.isNullOrBlank() -> "Choose a section"
            else -> "Show my timetable"
        }

    val summaryLine: String?
        get() {
            if (!isComplete) return null
            val prog = program ?: return null
            val sem = semester ?: return null
            val shiftLabel = if (shift == "second") {
                if (!section.isNullOrBlank()) "Second Time ($section)" else "Second Time (SS)"
            } else {
                if (!section.isNullOrBlank() && !section.equals("R", ignoreCase = true)) {
                    "First Time ($section)"
                } else {
                    "First Time"
                }
            }
            return "${prog.code}, ${sem}${FormatUtils.getOrdinal(sem)} semester, $shiftLabel"
        }
}

private fun findInitialClassMatch(
    classes: List<com.example.model.ClassInfo>,
    init: UserProfile.Student?,
    defaultFaculty: String,
    defaultDepartment: String
): com.example.model.ClassInfo? {
    if (init == null || classes.isEmpty()) return null
    return classes.firstOrNull { cls ->
        val fac = DepartmentsData.normalizeFacultyName(cls.faculty ?: defaultFaculty)
        val dept = DepartmentsData.normalizeDepartmentName(fac, cls.department ?: defaultDepartment)
        val initDept = DepartmentsData.normalizeDepartmentName(fac, init.department)
        cls.programCode.equals(init.programCode, ignoreCase = true) &&
            (dept.equals(initDept, ignoreCase = true) || fac.equals(init.department, ignoreCase = true))
    } ?: classes.firstOrNull { cls ->
        cls.programCode.equals(init.programCode, ignoreCase = true)
    }
}

/**
 * Unified single-screen class picker driven dynamically from published timetable data:
 * Faculty -> Department -> Program -> Semester -> Section.
 * Any faculty/department that has published classes is automatically LIVE (not "Coming soon").
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClassPickerForm(
    viewModel: TimetableViewModel,
    initialStudent: UserProfile.Student?,
    onSelectionChanged: (ClassPickerSelection) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val reducedMotion = AppTheme.reducedMotion
    val animMs = if (reducedMotion) 0 else 180
    val timetableData by viewModel.timetableData.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()

    val publishedClasses = remember(timetableData) { timetableData?.classes.orEmpty() }
    val defaultFaculty = DepartmentsData.FACULTY_COMPUTING.name
    val defaultDepartment = DepartmentsData.FACULTY_COMPUTING.departments.first()

    val liveFaculties = remember(publishedClasses, defaultFaculty) {
        val fromData = publishedClasses
            .map { DepartmentsData.normalizeFacultyName(it.faculty ?: defaultFaculty) }
            .distinct()
        val ordered = DepartmentsData.ALL_FACULTIES.map { it.name }.filter { it in fromData }
        val extras = fromData.filter { it !in ordered }.sorted()
        val combined = ordered + extras
        if (combined.isNotEmpty()) combined else listOf(defaultFaculty)
    }

    val comingSoonFaculties = remember(liveFaculties) {
        DepartmentsData.ALL_FACULTIES.filter { fac ->
            liveFaculties.none { live ->
                DepartmentsData.normalizeFacultyName(live).equals(fac.name, ignoreCase = true)
            }
        }
    }

    var showComingSoon by remember { mutableStateOf(false) }
    var hasUserEdited by remember(initialStudent) { mutableStateOf(false) }

    var selectedFaculty by remember(initialStudent) {
        val match = findInitialClassMatch(publishedClasses, initialStudent, defaultFaculty, defaultDepartment)
            ?.faculty?.let { DepartmentsData.normalizeFacultyName(it) }
        mutableStateOf(match ?: liveFaculties.first())
    }

    val liveDepartments = remember(publishedClasses, selectedFaculty, defaultDepartment, defaultFaculty) {
        val fromData = publishedClasses
            .filter {
                DepartmentsData.normalizeFacultyName(it.faculty ?: defaultFaculty)
                    .equals(selectedFaculty, ignoreCase = true)
            }
            .map {
                DepartmentsData.normalizeDepartmentName(
                    selectedFaculty,
                    it.department ?: timetableData?.meta?.department ?: defaultDepartment
                )
            }
            .distinct()
            .sorted()
        if (fromData.isNotEmpty()) {
            fromData
        } else {
            listOf(
                DepartmentsData.getFacultyByNameOrAlias(selectedFaculty)?.departments?.firstOrNull()
                    ?: defaultDepartment
            )
        }
    }

    val pendingDepartmentsInFaculty = remember(selectedFaculty, liveDepartments) {
        val facDef = DepartmentsData.getFacultyByNameOrAlias(selectedFaculty)
        facDef?.departments?.filter { dept ->
            liveDepartments.none { live -> live.equals(dept, ignoreCase = true) }
        }.orEmpty()
    }

    var selectedDepartment by remember(initialStudent) {
        val normalizedInit = initialStudent?.department?.let {
            DepartmentsData.normalizeDepartmentName(selectedFaculty, it)
        }
        val fromInit = normalizedInit?.takeIf { d -> liveDepartments.any { it.equals(d, ignoreCase = true) } }
        mutableStateOf(fromInit ?: liveDepartments.first())
    }

    val livePrograms = remember(publishedClasses, selectedFaculty, selectedDepartment, defaultFaculty, defaultDepartment) {
        val filtered = publishedClasses.filter { cls ->
            val f = DepartmentsData.normalizeFacultyName(cls.faculty ?: defaultFaculty)
            val d = DepartmentsData.normalizeDepartmentName(f, cls.department ?: defaultDepartment)
            f.equals(selectedFaculty, ignoreCase = true) && d.equals(selectedDepartment, ignoreCase = true)
        }
        if (filtered.isNotEmpty()) {
            filtered
                .distinctBy { it.programCode.uppercase() }
                .map { cls ->
                    DegreeProgram(
                        name = cls.program.ifBlank { DepartmentsData.getProgramName(cls.programCode) },
                        sheetCode = cls.programCode,
                        code = cls.programCode
                    )
                }
                .sortedBy { it.code }
        } else {
            emptyList()
        }
    }

    var selectedProgram by remember(initialStudent) {
        mutableStateOf<DegreeProgram?>(
            if (initialStudent == null) null
            else livePrograms.firstOrNull {
                it.code.equals(initialStudent.programCode, ignoreCase = true) ||
                    it.sheetCode.equals(initialStudent.programCode, ignoreCase = true)
            }
        )
    }

    var selectedSemester by remember(initialStudent) {
        mutableStateOf<Int?>(initialStudent?.semester)
    }
    var selectedShift by remember(initialStudent) {
        mutableStateOf<String?>(initialStudent?.shift)
    }
    var selectedSection by remember(initialStudent) {
        mutableStateOf<String?>(initialStudent?.section)
    }

    // Reconcile selections cleanly when live data arrives without overriding user edits
    LaunchedEffect(liveFaculties, publishedClasses) {
        if (!hasUserEdited && initialStudent != null && publishedClasses.isNotEmpty()) {
            val match = findInitialClassMatch(publishedClasses, initialStudent, defaultFaculty, defaultDepartment)
            if (match != null) {
                val fac = DepartmentsData.normalizeFacultyName(match.faculty ?: defaultFaculty)
                val dept = DepartmentsData.normalizeDepartmentName(fac, match.department ?: defaultDepartment)
                if (!selectedFaculty.equals(fac, ignoreCase = true)) {
                    selectedFaculty = fac
                }
                if (!selectedDepartment.equals(dept, ignoreCase = true)) {
                    selectedDepartment = dept
                }
            }
        }
        if (liveFaculties.none { it.equals(selectedFaculty, ignoreCase = true) }) {
            selectedFaculty = liveFaculties.first()
        }
    }

    LaunchedEffect(liveDepartments) {
        if (liveDepartments.none { it.equals(selectedDepartment, ignoreCase = true) }) {
            val normalizedInit = initialStudent?.department?.let {
                DepartmentsData.normalizeDepartmentName(selectedFaculty, it)
            }
            val initMatch = if (!hasUserEdited && normalizedInit != null) {
                liveDepartments.firstOrNull { it.equals(normalizedInit, ignoreCase = true) }
            } else {
                null
            }
            selectedDepartment = initMatch ?: liveDepartments.first()
        }
    }

    LaunchedEffect(livePrograms) {
        val current = selectedProgram
        if (current != null && livePrograms.none { it.code.equals(current.code, ignoreCase = true) }) {
            selectedProgram = null
        } else if (!hasUserEdited && current == null && initialStudent != null) {
            selectedProgram = livePrograms.firstOrNull {
                it.code.equals(initialStudent.programCode, ignoreCase = true) ||
                    it.sheetCode.equals(initialStudent.programCode, ignoreCase = true)
            }
        }
    }

    val availableSemesters = remember(selectedProgram, publishedClasses, selectedFaculty, selectedDepartment) {
        val prog = selectedProgram ?: return@remember (1..8).toList()
        val sems = publishedClasses
            .filter { cls ->
                val f = DepartmentsData.normalizeFacultyName(cls.faculty ?: defaultFaculty)
                val d = DepartmentsData.normalizeDepartmentName(f, cls.department ?: defaultDepartment)
                f.equals(selectedFaculty, ignoreCase = true) &&
                    d.equals(selectedDepartment, ignoreCase = true) &&
                    cls.programCode.equals(prog.code, ignoreCase = true)
            }
            .map { it.semester }
            .distinct()
            .sorted()
        if (sems.isNotEmpty()) sems else viewModel.getAvailableSemesters(prog.code, prog.sheetCode ?: prog.code)
    }

    val availableShifts = remember(selectedProgram, selectedSemester, publishedClasses, selectedFaculty, selectedDepartment) {
        val prog = selectedProgram
        val sem = selectedSemester
        if (prog == null || sem == null) listOf("regular", "second")
        else {
            val shifts = publishedClasses
                .filter { cls ->
                    val f = DepartmentsData.normalizeFacultyName(cls.faculty ?: defaultFaculty)
                    val d = DepartmentsData.normalizeDepartmentName(f, cls.department ?: defaultDepartment)
                    f.equals(selectedFaculty, ignoreCase = true) &&
                        d.equals(selectedDepartment, ignoreCase = true) &&
                        cls.programCode.equals(prog.code, ignoreCase = true) &&
                        cls.semester == sem
                }
                .map { it.shift }
                .distinct()
            if (shifts.isNotEmpty()) shifts else viewModel.getAvailableShifts(prog.code, sem, prog.sheetCode ?: prog.code)
        }
    }

    val availableSections = remember(selectedProgram, selectedSemester, selectedShift, publishedClasses, selectedFaculty, selectedDepartment) {
        val prog = selectedProgram
        val sem = selectedSemester
        val shift = selectedShift
        if (prog == null || sem == null || shift == null) emptyList()
        else {
            val secs = publishedClasses
                .filter { cls ->
                    val f = DepartmentsData.normalizeFacultyName(cls.faculty ?: defaultFaculty)
                    val d = DepartmentsData.normalizeDepartmentName(f, cls.department ?: defaultDepartment)
                    f.equals(selectedFaculty, ignoreCase = true) &&
                        d.equals(selectedDepartment, ignoreCase = true) &&
                        cls.programCode.equals(prog.code, ignoreCase = true) &&
                        cls.semester == sem &&
                        cls.shift.equals(shift, ignoreCase = true) &&
                        !cls.section.isNullOrBlank()
                }
                .mapNotNull { it.section?.trim()?.takeIf { s -> s.isNotBlank() } }
                .distinct()
                .sorted()
            if (secs.isNotEmpty()) secs else viewModel.getAvailableSections(prog.code, sem, shift, prog.sheetCode ?: prog.code)
        }
    }

    LaunchedEffect(availableSections, selectedShift) {
        if (selectedShift == null) {
            if (selectedSection != null) selectedSection = null
        } else if (availableSections.size == 1) {
            selectedSection = availableSections.first()
        } else if (availableSections.isEmpty()) {
            if (selectedSection != null) selectedSection = null
        } else if (selectedSection != null && selectedSection !in availableSections) {
            selectedSection = null
        }
    }

    val selection = ClassPickerSelection(
        facultyName = selectedDepartment,
        program = selectedProgram,
        semester = selectedSemester,
        shift = selectedShift,
        section = selectedSection,
        requiresSection = selectedShift != null && availableSections.size > 1
    )

    LaunchedEffect(selection) {
        onSelectionChanged(selection)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Faculty selector (built dynamically from published data)
        Surface(
            shape = RoundedCornerShape(AppRadius.card),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Faculty",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.text
                    )
                    Surface(
                        shape = RoundedCornerShape(AppRadius.chip),
                        color = colors.accentSoft
                    ) {
                        Text(
                            text = when {
                                publishedClasses.isEmpty() && isRefreshing -> "Syncing..."
                                publishedClasses.isEmpty() -> "0 Live"
                                else -> "${liveFaculties.size} Live"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.text,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                if (publishedClasses.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isRefreshing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.primary
                                )
                            }
                            Text(
                                text = if (isRefreshing) {
                                    "Loading published faculties and departments..."
                                } else {
                                    "No published timetables loaded yet."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted
                            )
                        }
                        if (!isRefreshing) {
                            TextButton(
                                onClick = { viewModel.refreshTimetable() },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("picker_refresh_button")
                            ) {
                                Text("Refresh", color = colors.linkText)
                            }
                        }
                    }
                } else {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        liveFaculties.forEach { facName ->
                            val isSelected = selectedFaculty.equals(facName, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(AppRadius.chip),
                                color = if (isSelected) colors.primary else colors.surface2,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(AppRadius.chip))
                                    .clickable(role = Role.RadioButton) {
                                        hasUserEdited = true
                                        selectedFaculty = facName
                                        selectedProgram = null
                                        selectedSemester = null
                                        selectedShift = null
                                        selectedSection = null
                                    }
                                    .semantics { selected = isSelected }
                                    .testTag("faculty_chip_${facName.replace(" ", "_")}")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = facName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isSelected) colors.onPrimary else colors.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Department selector (shown when 1+ published departments exist)
                    Text(
                        text = "Department",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.muted
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        liveDepartments.forEach { deptName ->
                            val isSelected = selectedDepartment.equals(deptName, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(AppRadius.chip),
                                color = if (isSelected) colors.badgeBg else colors.surface,
                                border = if (isSelected) null else BorderStroke(1.dp, colors.line),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(AppRadius.chip))
                                    .clickable(role = Role.RadioButton) {
                                        hasUserEdited = true
                                        selectedDepartment = deptName
                                        selectedProgram = null
                                        selectedSemester = null
                                        selectedShift = null
                                        selectedSection = null
                                    }
                                    .semantics { selected = isSelected }
                                    .testTag("department_chip_${deptName.replace(" ", "_")}")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = deptName,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isSelected) colors.badgeText else colors.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    if (pendingDepartmentsInFaculty.isNotEmpty()) {
                        Text(
                            text = "Not published yet in $selectedFaculty: ${pendingDepartmentsInFaculty.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted
                        )
                    }
                }

                if (comingSoonFaculties.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showComingSoon = !showComingSoon }
                            .padding(vertical = 4.dp)
                            .testTag("coming_soon_faculties_toggle"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Coming soon (${comingSoonFaculties.size} faculties)",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = colors.muted
                        )
                        Icon(
                            imageVector = if (showComingSoon) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (showComingSoon) "Hide coming soon faculties" else "Show coming soon faculties",
                            tint = colors.muted,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    AnimatedVisibility(
                        visible = showComingSoon,
                        enter = expandVertically(tween(animMs)) + fadeIn(tween(animMs)),
                        exit = shrinkVertically(tween(animMs)) + fadeOut(tween(animMs))
                    ) {
                        Column(
                            modifier = Modifier.padding(top = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HorizontalDivider(thickness = 1.dp, color = colors.line)
                            comingSoonFaculties.forEach { other ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Lock,
                                        contentDescription = "Coming soon",
                                        tint = colors.muted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Column {
                                        Text(
                                            text = other.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.muted
                                        )
                                        if (other.departments.isNotEmpty()) {
                                            Text(
                                                text = other.departments.joinToString(", "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.muted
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

        // 2. Program chips (FlowRow supports any number of programs from published data)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Program",
                style = MaterialTheme.typography.titleSmall,
                color = colors.text
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                livePrograms.forEach { prog ->
                    val isSelected = selectedProgram?.code.equals(prog.code, ignoreCase = true)
                    Surface(
                        shape = RoundedCornerShape(AppRadius.chip),
                        color = if (isSelected) colors.primary else colors.surface,
                        border = if (isSelected) null else BorderStroke(1.dp, colors.line),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(AppRadius.chip))
                            .clickable(role = Role.RadioButton) {
                                hasUserEdited = true
                                selectedProgram = prog
                                selectedSemester = null
                                selectedShift = null
                                selectedSection = null
                            }
                            .semantics { selected = isSelected }
                            .testTag("program_chip_${prog.code}")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = prog.code,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (isSelected) colors.onPrimary else colors.text,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            if (selectedProgram != null) {
                Text(
                    text = selectedProgram!!.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.accentText,
                    modifier = Modifier.testTag("selected_program_caption")
                )
            }
        }

        // 3. Semester grid (dynamic from published semesters, defaulting to 1..8)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Semester",
                style = MaterialTheme.typography.titleSmall,
                color = colors.text
            )
            val allSemButtons = remember(availableSemesters) {
                if (availableSemesters.maxOrNull() ?: 8 > 8) availableSemesters else (1..8).toList()
            }
            val rows = allSemButtons.chunked(4)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rows.forEach { rowSems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowSems.forEach { sem ->
                            val isAvailable = selectedProgram == null || sem in availableSemesters
                            val isSelected = selectedSemester == sem && isAvailable
                            val bg = when {
                                isSelected -> colors.primary
                                !isAvailable -> colors.surface2
                                else -> colors.surface
                            }
                            val border = if (isSelected) null else BorderStroke(1.dp, colors.line)
                            val textColor = when {
                                isSelected -> colors.onPrimary
                                !isAvailable -> colors.disabled
                                else -> colors.text
                            }
                            Surface(
                                shape = RoundedCornerShape(AppRadius.input),
                                color = bg,
                                border = border,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(AppRadius.input))
                                    .clickable(enabled = isAvailable, role = Role.RadioButton) {
                                        hasUserEdited = true
                                        selectedSemester = sem
                                        selectedShift = null
                                        selectedSection = null
                                    }
                                    .semantics { selected = isSelected }
                                    .testTag("semester_cell_$sem")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "${sem}${FormatUtils.getOrdinal(sem)}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = textColor,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        repeat(4 - rowSems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // 4. Shift: side-by-side selectable cards
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Shift",
                style = MaterialTheme.typography.titleSmall,
                color = colors.text
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val regularAvailable = "regular" in availableShifts
                val secondAvailable = "second" in availableShifts

                ShiftSelectableCard(
                    title = "First Time",
                    caption = "Regular classes",
                    selected = selectedShift == "regular" && regularAvailable,
                    enabled = regularAvailable,
                    onClick = {
                        hasUserEdited = true
                        selectedShift = "regular"
                        selectedSection = null
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("shift_card_regular")
                )

                ShiftSelectableCard(
                    title = "Second Time (SS)",
                    caption = "Evening or self support",
                    selected = selectedShift == "second" && secondAvailable,
                    enabled = secondAvailable,
                    onClick = {
                        hasUserEdited = true
                        selectedShift = "second"
                        selectedSection = null
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("shift_card_second")
                )
            }

            if (selectedShift != null && availableSections.size > 1) {
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Section",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = colors.muted,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    availableSections.forEach { sec ->
                        val isSecSelected = selectedSection == sec
                        Surface(
                            shape = RoundedCornerShape(AppRadius.chip),
                            color = if (isSecSelected) colors.primary else colors.surface,
                            border = if (isSecSelected) null else BorderStroke(1.dp, colors.line),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(AppRadius.chip))
                                .clickable(role = Role.RadioButton) {
                                    hasUserEdited = true
                                    selectedSection = sec
                                }
                                .semantics { selected = isSecSelected }
                                .testTag("section_chip_$sec")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            ) {
                                Text(
                                    text = sec,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isSecSelected) colors.onPrimary else colors.text
                                )
                            }
                        }
                    }
                }
            }
        }

        if (selection.summaryLine != null) {
            Surface(
                shape = RoundedCornerShape(AppRadius.input),
                color = colors.surface2,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("class_selection_summary")
            ) {
                Text(
                    text = selection.summaryLine!!,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = colors.text,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun ShiftSelectableCard(
    title: String,
    caption: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val bg = when {
        selected -> colors.primary
        !enabled -> colors.surface2
        else -> colors.surface
    }
    val border = if (selected) null else BorderStroke(1.dp, colors.line)

    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = bg,
        border = border,
        modifier = modifier
            .defaultMinSize(minHeight = 64.dp)
            .clip(RoundedCornerShape(AppRadius.card))
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = when {
                    selected -> colors.onPrimary
                    !enabled -> colors.disabled
                    else -> colors.text
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    selected -> colors.onPrimary.copy(alpha = 0.78f)
                    !enabled -> colors.disabled
                    else -> colors.muted
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
