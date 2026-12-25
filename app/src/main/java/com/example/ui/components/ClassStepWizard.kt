package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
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
import com.example.model.ClassInfo
import com.example.model.UserProfile
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.FormatUtils
import com.example.viewmodel.TimetableViewModel
import java.util.Locale

enum class ClassWizardStep {
    FACULTY,
    DEPARTMENT,
    PROGRAM,
    SEMESTER,
    SHIFT
}

internal data class FacultyOption(
    val name: String,
    val departmentsPreview: String,
    val isLive: Boolean
)

internal data class DepartmentOption(
    val name: String,
    val isLive: Boolean
)

internal data class ProgramOption(
    val programCode: String,
    val displayName: String,
    val shortCodeCaption: String?
)

internal data class ShiftOption(
    val shift: String,
    val section: String?,
    val title: String,
    val caption: String
)

internal fun formatReadableProgramName(rawName: String?, programCode: String): String =
    FormatUtils.formatReadableProgramName(rawName, programCode)

internal fun buildShiftOptionsForClasses(matchingClasses: List<ClassInfo>): List<ShiftOption> {
    if (matchingClasses.isEmpty()) return emptyList()

    val shiftOrder = listOf("regular", "second")
    val distinctShifts = matchingClasses
        .map { it.shift.trim().lowercase(Locale.ROOT).ifBlank { "regular" } }
        .distinct()
        .sortedBy { s ->
            val idx = shiftOrder.indexOf(s)
            if (idx >= 0) idx else 100
        }

    val options = mutableListOf<ShiftOption>()
    for (shift in distinctShifts) {
        val classesInShift = matchingClasses.filter {
            it.shift.trim().lowercase(Locale.ROOT).ifBlank { "regular" } == shift
        }
        val sections = classesInShift
            .mapNotNull { it.section?.trim()?.takeIf { s -> s.isNotBlank() } }
            .distinct()
            .sorted()

        val baseTitle = if (shift == "second") "Second Time" else "First Time"
        val baseCaption = if (shift == "second") "Evening or self support" else "Regular classes"

        if (sections.size > 1) {
            sections.forEach { sec ->
                options.add(
                    ShiftOption(
                        shift = shift,
                        section = sec,
                        title = "$baseTitle ($sec)",
                        caption = "$baseCaption, Section $sec"
                    )
                )
            }
        } else {
            val soleSection = sections.firstOrNull()
            val title = when {
                shift == "second" -> "$baseTitle (${soleSection ?: "SS"})"
                !soleSection.isNullOrBlank() && !soleSection.equals("R", ignoreCase = true) ->
                    "$baseTitle ($soleSection)"
                else -> baseTitle
            }
            options.add(
                ShiftOption(
                    shift = shift,
                    section = soleSection,
                    title = title,
                    caption = baseCaption
                )
            )
        }
    }
    return options
}

private fun findInitialStudentClass(
    classes: List<ClassInfo>,
    student: UserProfile.Student?,
    defaultFaculty: String,
    defaultDepartment: String
): ClassInfo? {
    if (student == null || classes.isEmpty()) return null
    return classes.firstOrNull { cls ->
        val fac = DepartmentsData.normalizeFacultyName(cls.faculty ?: defaultFaculty)
        val dept = DepartmentsData.normalizeDepartmentName(fac, cls.department ?: defaultDepartment)
        val initDept = DepartmentsData.normalizeDepartmentName(fac, student.department)
        cls.programCode.equals(student.programCode, ignoreCase = true) &&
            (dept.equals(initDept, ignoreCase = true) || fac.equals(student.department, ignoreCase = true))
    } ?: classes.firstOrNull { cls ->
        cls.programCode.equals(student.programCode, ignoreCase = true)
    }
}

/**
 * Step-by-step class picker:
 * 1. Faculty -> 2. Department -> 3. Program -> 4. Semester -> 5. Shift (only when needed).
 * Tapping an option saves it and advances automatically with a short horizontal slide transition.
 */
@Composable
fun ClassStepWizard(
    viewModel: TimetableViewModel,
    initialStudent: UserProfile.Student? = null,
    subtitleOnFirstStep: String? = null,
    recentClasses: List<UserProfile.Student> = emptyList(),
    onTeacherClick: (() -> Unit)? = null,
    onExitBack: (() -> Unit)? = null,
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val reducedMotion = AppTheme.reducedMotion
    val timetableData by viewModel.timetableData.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()

    val publishedClasses = remember(timetableData) { timetableData?.classes.orEmpty() }
    val defaultFaculty = DepartmentsData.FACULTY_COMPUTING.name
    val defaultDepartment = DepartmentsData.FACULTY_COMPUTING.departments.first()

    val initialMatch = remember(publishedClasses, initialStudent) {
        findInitialStudentClass(publishedClasses, initialStudent, defaultFaculty, defaultDepartment)
    }

    var currentStep by remember { mutableStateOf(ClassWizardStep.FACULTY) }
    var slideDirection by remember { mutableStateOf(1) }
    var hasUserEdited by remember(initialStudent) { mutableStateOf(false) }

    var selectedFaculty by remember(initialStudent) {
        mutableStateOf(
            initialMatch?.faculty?.let { DepartmentsData.normalizeFacultyName(it) }
        )
    }
    var selectedDepartment by remember(initialStudent) {
        mutableStateOf(
            initialMatch?.let { match ->
                val fac = DepartmentsData.normalizeFacultyName(match.faculty ?: defaultFaculty)
                DepartmentsData.normalizeDepartmentName(fac, match.department ?: defaultDepartment)
            }
        )
    }
    var selectedProgram by remember(initialStudent) {
        mutableStateOf(
            initialMatch?.let { match ->
                val readable = formatReadableProgramName(match.program, match.programCode)
                val shortCaption = match.programCode.takeIf {
                    !it.contains('_') && !it.equals(readable, ignoreCase = true)
                }
                ProgramOption(
                    programCode = match.programCode,
                    displayName = readable,
                    shortCodeCaption = shortCaption
                )
            }
        )
    }
    var selectedSemester by remember(initialStudent) {
        mutableStateOf(initialStudent?.semester)
    }
    var selectedShift by remember(initialStudent) {
        mutableStateOf(initialStudent?.shift)
    }
    var selectedSection by remember(initialStudent) {
        mutableStateOf(initialStudent?.section)
    }

    // Sync initial highlights when live data finishes loading (without overwriting manual choices)
    LaunchedEffect(initialMatch) {
        if (!hasUserEdited && initialMatch != null) {
            val fac = DepartmentsData.normalizeFacultyName(initialMatch.faculty ?: defaultFaculty)
            val dept = DepartmentsData.normalizeDepartmentName(fac, initialMatch.department ?: defaultDepartment)
            val readable = formatReadableProgramName(initialMatch.program, initialMatch.programCode)
            val shortCaption = initialMatch.programCode.takeIf {
                !it.contains('_') && !it.equals(readable, ignoreCase = true)
            }
            selectedFaculty = fac
            selectedDepartment = dept
            selectedProgram = ProgramOption(
                programCode = initialMatch.programCode,
                displayName = readable,
                shortCodeCaption = shortCaption
            )
            selectedSemester = initialStudent?.semester
            selectedShift = initialStudent?.shift
            selectedSection = initialStudent?.section
        }
    }

    // 1. Faculty options (live first, then Coming soon)
    val facultyOptions = remember(publishedClasses, defaultFaculty) {
        val liveSet = publishedClasses
            .map { DepartmentsData.normalizeFacultyName(it.faculty ?: defaultFaculty) }
            .toSet()

        val catalogOptions = DepartmentsData.ALL_FACULTIES.map { fac ->
            val isLive = liveSet.any { it.equals(fac.name, ignoreCase = true) }
            FacultyOption(
                name = fac.name,
                departmentsPreview = fac.departments.joinToString(", "),
                isLive = isLive
            )
        }
        val extraLive = liveSet
            .filter { live -> DepartmentsData.ALL_FACULTIES.none { it.name.equals(live, ignoreCase = true) } }
            .sorted()
            .map { extra ->
                val extraDepts = publishedClasses
                    .filter { DepartmentsData.normalizeFacultyName(it.faculty ?: defaultFaculty).equals(extra, ignoreCase = true) }
                    .mapNotNull { it.department?.trim()?.takeIf { d -> d.isNotBlank() } }
                    .distinct()
                    .sorted()
                FacultyOption(
                    name = extra,
                    departmentsPreview = extraDepts.joinToString(", "),
                    isLive = true
                )
            }

        val combined = catalogOptions + extraLive
        combined.filter { it.isLive } + combined.filterNot { it.isLive }
    }

    // 2. Department options for selected faculty (live first, then Coming soon)
    val departmentOptions = remember(publishedClasses, selectedFaculty, defaultFaculty, defaultDepartment) {
        val facName = selectedFaculty ?: return@remember emptyList()
        val liveDepts = publishedClasses
            .filter {
                DepartmentsData.normalizeFacultyName(it.faculty ?: defaultFaculty)
                    .equals(facName, ignoreCase = true)
            }
            .map {
                DepartmentsData.normalizeDepartmentName(
                    facName,
                    it.department ?: timetableData?.meta?.department ?: defaultDepartment
                )
            }
            .distinct()

        val catalogDepts = DepartmentsData.getFacultyByNameOrAlias(facName)?.departments.orEmpty()
        val allNames = (catalogDepts + liveDepts.filter { d ->
            catalogDepts.none { it.equals(d, ignoreCase = true) }
        })

        val mapped = allNames.map { dept ->
            DepartmentOption(
                name = dept,
                isLive = liveDepts.any { it.equals(dept, ignoreCase = true) }
            )
        }
        mapped.filter { it.isLive } + mapped.filterNot { it.isLive }
    }

    // 3. Program options for selected faculty + department
    val programOptions = remember(publishedClasses, selectedFaculty, selectedDepartment, defaultFaculty, defaultDepartment) {
        val facName = selectedFaculty ?: return@remember emptyList()
        val deptName = selectedDepartment ?: return@remember emptyList()

        publishedClasses
            .filter { cls ->
                val f = DepartmentsData.normalizeFacultyName(cls.faculty ?: defaultFaculty)
                val d = DepartmentsData.normalizeDepartmentName(f, cls.department ?: defaultDepartment)
                f.equals(facName, ignoreCase = true) && d.equals(deptName, ignoreCase = true)
            }
            .distinctBy { it.programCode.uppercase(Locale.ROOT) }
            .map { cls ->
                val readable = formatReadableProgramName(cls.program, cls.programCode)
                val shortCaption = cls.programCode.takeIf {
                    !it.contains('_') && !it.equals(readable, ignoreCase = true)
                }
                ProgramOption(
                    programCode = cls.programCode,
                    displayName = readable,
                    shortCodeCaption = shortCaption
                )
            }
            .sortedBy { it.displayName.lowercase(Locale.ROOT) }
    }

    // 4. Published semesters for selected faculty + department + program (no greyed-out semesters)
    val availableSemesters = remember(publishedClasses, selectedFaculty, selectedDepartment, selectedProgram, defaultFaculty, defaultDepartment) {
        val facName = selectedFaculty ?: return@remember emptyList()
        val deptName = selectedDepartment ?: return@remember emptyList()
        val prog = selectedProgram ?: return@remember emptyList()

        publishedClasses
            .filter { cls ->
                val f = DepartmentsData.normalizeFacultyName(cls.faculty ?: defaultFaculty)
                val d = DepartmentsData.normalizeDepartmentName(f, cls.department ?: defaultDepartment)
                f.equals(facName, ignoreCase = true) &&
                    d.equals(deptName, ignoreCase = true) &&
                    cls.programCode.equals(prog.programCode, ignoreCase = true)
            }
            .map { it.semester }
            .distinct()
            .sorted()
    }

    // Helper: matching classes for a specific semester of the chosen faculty + department + program
    fun classesForSemester(semester: Int): List<ClassInfo> {
        val facName = selectedFaculty ?: return emptyList()
        val deptName = selectedDepartment ?: return emptyList()
        val prog = selectedProgram ?: return emptyList()
        return publishedClasses.filter { cls ->
            val f = DepartmentsData.normalizeFacultyName(cls.faculty ?: defaultFaculty)
            val d = DepartmentsData.normalizeDepartmentName(f, cls.department ?: defaultDepartment)
            f.equals(facName, ignoreCase = true) &&
                d.equals(deptName, ignoreCase = true) &&
                cls.programCode.equals(prog.programCode, ignoreCase = true) &&
                cls.semester == semester
        }
    }

    // 5. Shift options for the chosen semester
    val shiftOptions = remember(publishedClasses, selectedFaculty, selectedDepartment, selectedProgram, selectedSemester) {
        val sem = selectedSemester ?: return@remember emptyList()
        buildShiftOptionsForClasses(classesForSemester(sem))
    }

    // Dynamically determine whether the active path can include a Shift step (4 vs 5 total steps)
    val showFiveSteps = remember(
        currentStep,
        publishedClasses,
        selectedFaculty,
        selectedDepartment,
        selectedProgram,
        selectedSemester,
        shiftOptions
    ) {
        when (currentStep) {
            ClassWizardStep.SHIFT -> true
            ClassWizardStep.SEMESTER -> {
                if (selectedSemester != null && shiftOptions.size > 1) {
                    true
                } else {
                    availableSemesters.any { sem ->
                        buildShiftOptionsForClasses(classesForSemester(sem)).size > 1
                    }
                }
            }
            else -> {
                // Before semester is chosen, check if any class in the current scope has multiple shifts
                val scopedClasses = publishedClasses.filter { cls ->
                    val f = DepartmentsData.normalizeFacultyName(cls.faculty ?: defaultFaculty)
                    val d = DepartmentsData.normalizeDepartmentName(f, cls.department ?: defaultDepartment)
                    (selectedFaculty == null || f.equals(selectedFaculty, ignoreCase = true)) &&
                        (selectedDepartment == null || d.equals(selectedDepartment, ignoreCase = true))
                }
                scopedClasses
                    .groupBy { cls ->
                        val f = DepartmentsData.normalizeFacultyName(cls.faculty ?: defaultFaculty)
                        val d = DepartmentsData.normalizeDepartmentName(f, cls.department ?: defaultDepartment)
                        "${f.lowercase(Locale.ROOT)}|${d.lowercase(Locale.ROOT)}|${cls.programCode.uppercase(Locale.ROOT)}|${cls.semester}"
                    }
                    .values
                    .any { group -> buildShiftOptionsForClasses(group).size > 1 }
            }
        }
    }

    val totalSteps = if (showFiveSteps) 5 else 4
    val stepNumber = when (currentStep) {
        ClassWizardStep.FACULTY -> 1
        ClassWizardStep.DEPARTMENT -> 2
        ClassWizardStep.PROGRAM -> 3
        ClassWizardStep.SEMESTER -> 4
        ClassWizardStep.SHIFT -> 5
    }

    val targetProgress = (stepNumber.toFloat() / totalSteps.toFloat()).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 240, easing = FastOutSlowInEasing),
        label = "class_wizard_progress"
    )

    fun goStepBack() {
        slideDirection = -1
        currentStep = when (currentStep) {
            ClassWizardStep.SHIFT -> ClassWizardStep.SEMESTER
            ClassWizardStep.SEMESTER -> ClassWizardStep.PROGRAM
            ClassWizardStep.PROGRAM -> ClassWizardStep.DEPARTMENT
            ClassWizardStep.DEPARTMENT -> ClassWizardStep.FACULTY
            ClassWizardStep.FACULTY -> {
                onExitBack?.invoke()
                ClassWizardStep.FACULTY
            }
        }
    }

    fun finishAndSave(
        department: String,
        program: ProgramOption,
        semester: Int,
        shift: String,
        section: String?
    ) {
        viewModel.saveStudentProfile(
            department = department,
            programCode = program.programCode,
            programName = program.displayName,
            semester = semester,
            shift = shift,
            section = section
        )
        onCompleted()
    }

    // Intercept system back button / back gesture on every step after Faculty (and on Faculty when onExitBack != null)
    BackHandler(enabled = currentStep != ClassWizardStep.FACULTY || onExitBack != null) {
        goStepBack()
    }

    val breadcrumbParts = remember(currentStep, selectedFaculty, selectedDepartment, selectedProgram, selectedSemester) {
        buildList {
            if (currentStep.ordinal >= ClassWizardStep.DEPARTMENT.ordinal && !selectedFaculty.isNullOrBlank()) {
                add(selectedFaculty!!)
            }
            if (currentStep.ordinal >= ClassWizardStep.PROGRAM.ordinal && !selectedDepartment.isNullOrBlank()) {
                add(selectedDepartment!!)
            }
            if (currentStep.ordinal >= ClassWizardStep.SEMESTER.ordinal && selectedProgram != null) {
                add(selectedProgram!!.displayName)
            }
            if (currentStep.ordinal >= ClassWizardStep.SHIFT.ordinal && selectedSemester != null) {
                val sem = selectedSemester!!
                add("${sem}${FormatUtils.getOrdinal(sem)} semester")
            }
        }
    }
    val breadcrumbLine = breadcrumbParts.joinToString(", ")

    val showBackArrow = currentStep != ClassWizardStep.FACULTY || onExitBack != null

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            if (currentStep == ClassWizardStep.FACULTY && onTeacherClick != null) {
                Surface(color = colors.bg) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(thickness = 1.dp, color = colors.line)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            TextButton(
                                onClick = onTeacherClick,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("i_am_a_teacher_link")
                            ) {
                                Text(
                                    text = "I am a teacher",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.linkText
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { paddingValues ->
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    .padding(horizontal = 16.dp)
            ) {
                // Top navigation row + compact step counter
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 8.dp)
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (showBackArrow) {
                        IconButton(
                            onClick = { goStepBack() },
                            modifier = Modifier.testTag("class_wizard_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                                tint = colors.text,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.width(4.dp))
                    }

                    Text(
                        text = "Step $stepNumber of $totalSteps",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.muted,
                        modifier = Modifier.testTag("class_wizard_step_counter")
                    )
                }

                // Slim animated progress bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.surface2)
                        .testTag("class_wizard_progress_bar")
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(animatedProgress)
                            .clip(RoundedCornerShape(999.dp))
                            .background(colors.primary)
                    )
                }

                // Breadcrumb line showing choices made so far
                AnimatedVisibility(
                    visible = breadcrumbLine.isNotBlank(),
                    enter = fadeIn(tween(if (reducedMotion) 0 else 160)),
                    exit = fadeOut(tween(if (reducedMotion) 0 else 120))
                ) {
                    Text(
                        text = breadcrumbLine,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = colors.accentText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                            .testTag("class_wizard_breadcrumb")
                    )
                }

                Spacer(modifier = Modifier.height(if (breadcrumbLine.isNotBlank()) 10.dp else 18.dp))

                // Animated step container
                AnimatedContent(
                    targetState = currentStep,
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn(tween(120)) togetherWith fadeOut(tween(100))
                        } else {
                            val dir = if (slideDirection >= 0) 1 else -1
                            (slideInHorizontally(
                                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                                initialOffsetX = { fullWidth -> (fullWidth * 0.24f).toInt() * dir }
                            ) + fadeIn(
                                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                            )) togetherWith (slideOutHorizontally(
                                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                                targetOffsetX = { fullWidth -> -(fullWidth * 0.18f).toInt() * dir }
                            ) + fadeOut(
                                animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing)
                            )) using SizeTransform(clip = false)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    label = "class_wizard_step_transition"
                ) { step ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when (step) {
                            ClassWizardStep.FACULTY -> {
                                StepHeading(
                                    title = "Choose your faculty",
                                    subtitle = subtitleOnFirstStep
                                )

                                if (recentClasses.isNotEmpty()) {
                                    RecentClassesStrip(
                                        recentClasses = recentClasses,
                                        onRecentClick = { rc ->
                                            viewModel.saveStudentProfile(
                                                department = rc.department.ifBlank { defaultDepartment },
                                                programCode = rc.programCode,
                                                programName = formatReadableProgramName(rc.programName, rc.programCode),
                                                semester = rc.semester,
                                                shift = rc.shift,
                                                section = rc.section
                                            )
                                            onCompleted()
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                }

                                if (publishedClasses.isEmpty() && isRefreshing) {
                                    SyncingStatusCard()
                                } else {
                                    if (publishedClasses.isEmpty()) {
                                        EmptyPublishedBanner(onRefresh = { viewModel.refreshTimetable() })
                                    }
                                    facultyOptions.forEach { fac ->
                                        val isSelected = fac.isLive &&
                                            selectedFaculty.equals(fac.name, ignoreCase = true)
                                        WizardOptionCard(
                                            title = fac.name,
                                            subtitle = fac.departmentsPreview.takeIf { it.isNotBlank() },
                                            selected = isSelected,
                                            comingSoon = !fac.isLive,
                                            onClick = {
                                                hasUserEdited = true
                                                if (!selectedFaculty.equals(fac.name, ignoreCase = true)) {
                                                    selectedFaculty = fac.name
                                                    selectedDepartment = null
                                                    selectedProgram = null
                                                    selectedSemester = null
                                                    selectedShift = null
                                                    selectedSection = null
                                                }
                                                slideDirection = 1
                                                currentStep = ClassWizardStep.DEPARTMENT
                                            },
                                            modifier = Modifier.testTag("wizard_faculty_${fac.name.replace(" ", "_")}")
                                        )
                                    }
                                }
                            }

                            ClassWizardStep.DEPARTMENT -> {
                                StepHeading(
                                    title = "Choose your department",
                                    subtitle = null
                                )

                                departmentOptions.forEach { dept ->
                                    val isSelected = dept.isLive &&
                                        selectedDepartment.equals(dept.name, ignoreCase = true)
                                    WizardOptionCard(
                                        title = dept.name,
                                        subtitle = null,
                                        selected = isSelected,
                                        comingSoon = !dept.isLive,
                                        onClick = {
                                            hasUserEdited = true
                                            if (!selectedDepartment.equals(dept.name, ignoreCase = true)) {
                                                selectedDepartment = dept.name
                                                selectedProgram = null
                                                selectedSemester = null
                                                selectedShift = null
                                                selectedSection = null
                                            }
                                            slideDirection = 1
                                            currentStep = ClassWizardStep.PROGRAM
                                        },
                                        modifier = Modifier.testTag("wizard_department_${dept.name.replace(" ", "_")}")
                                    )
                                }
                            }

                            ClassWizardStep.PROGRAM -> {
                                StepHeading(
                                    title = "Choose your program",
                                    subtitle = null
                                )

                                if (programOptions.isEmpty()) {
                                    EmptyStepMessage("No published programs found in this department yet.")
                                } else {
                                    programOptions.forEach { prog ->
                                        val isSelected = selectedProgram?.programCode
                                            .equals(prog.programCode, ignoreCase = true)
                                        WizardOptionCard(
                                            title = prog.displayName,
                                            subtitle = prog.shortCodeCaption,
                                            selected = isSelected,
                                            comingSoon = false,
                                            onClick = {
                                                hasUserEdited = true
                                                if (!selectedProgram?.programCode.equals(prog.programCode, ignoreCase = true)) {
                                                    selectedProgram = prog
                                                    selectedSemester = null
                                                    selectedShift = null
                                                    selectedSection = null
                                                }
                                                slideDirection = 1
                                                currentStep = ClassWizardStep.SEMESTER
                                            },
                                            modifier = Modifier.testTag("wizard_program_${prog.programCode}")
                                        )
                                    }
                                }
                            }

                            ClassWizardStep.SEMESTER -> {
                                StepHeading(
                                    title = "Choose your semester",
                                    subtitle = null
                                )

                                if (availableSemesters.isEmpty()) {
                                    EmptyStepMessage("No published semesters found for this program yet.")
                                } else {
                                    val rows = availableSemesters.chunked(2)
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        rows.forEach { rowItems ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                rowItems.forEach { sem ->
                                                    val isSelected = selectedSemester == sem
                                                    SemesterOptionCard(
                                                        semester = sem,
                                                        selected = isSelected,
                                                        onClick = {
                                                            hasUserEdited = true
                                                            if (selectedSemester != sem) {
                                                                selectedSemester = sem
                                                                selectedShift = null
                                                                selectedSection = null
                                                            }
                                                            val options = buildShiftOptionsForClasses(classesForSemester(sem))
                                                            val dept = selectedDepartment ?: defaultDepartment
                                                            val prog = selectedProgram ?: return@SemesterOptionCard
                                                            if (options.size == 1) {
                                                                val sole = options.first()
                                                                selectedShift = sole.shift
                                                                selectedSection = sole.section
                                                                finishAndSave(
                                                                    department = dept,
                                                                    program = prog,
                                                                    semester = sem,
                                                                    shift = sole.shift,
                                                                    section = sole.section
                                                                )
                                                            } else if (options.size > 1) {
                                                                slideDirection = 1
                                                                currentStep = ClassWizardStep.SHIFT
                                                            }
                                                        },
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .testTag("wizard_semester_$sem")
                                                    )
                                                }
                                                if (rowItems.size == 1) {
                                                    Spacer(modifier = Modifier.weight(1f))
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            ClassWizardStep.SHIFT -> {
                                StepHeading(
                                    title = "Choose your shift",
                                    subtitle = null
                                )

                                shiftOptions.forEach { option ->
                                    val isSelected = selectedShift.equals(option.shift, ignoreCase = true) &&
                                        (option.section == null || selectedSection.equals(option.section, ignoreCase = true))
                                    WizardOptionCard(
                                        title = option.title,
                                        subtitle = option.caption,
                                        selected = isSelected,
                                        comingSoon = false,
                                        onClick = {
                                            hasUserEdited = true
                                            selectedShift = option.shift
                                            selectedSection = option.section
                                            val dept = selectedDepartment ?: defaultDepartment
                                            val prog = selectedProgram ?: return@WizardOptionCard
                                            val sem = selectedSemester ?: return@WizardOptionCard
                                            finishAndSave(
                                                department = dept,
                                                program = prog,
                                                semester = sem,
                                                shift = option.shift,
                                                section = option.section
                                            )
                                        },
                                        modifier = Modifier.testTag(
                                            "wizard_shift_${option.shift}_${option.section ?: "default"}"
                                        )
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
private fun StepHeading(
    title: String,
    subtitle: String?
) {
    val colors = AppTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = colors.text
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted
            )
        }
    }
}

@Composable
private fun WizardOptionCard(
    title: String,
    subtitle: String?,
    selected: Boolean,
    comingSoon: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val containerColor = when {
        selected -> colors.primary
        comingSoon -> colors.surface2.copy(alpha = 0.55f)
        else -> colors.surface
    }
    val border = when {
        selected -> null
        comingSoon -> BorderStroke(1.dp, colors.line.copy(alpha = 0.6f))
        else -> BorderStroke(1.dp, colors.line)
    }
    val titleColor = when {
        selected -> colors.onPrimary
        comingSoon -> colors.muted
        else -> colors.text
    }
    val subtitleColor = when {
        selected -> colors.onPrimary.copy(alpha = 0.78f)
        comingSoon -> colors.muted.copy(alpha = 0.72f)
        else -> colors.muted
    }

    val interactionModifier = if (comingSoon) {
        Modifier
    } else {
        Modifier
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
    }

    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = containerColor,
        border = border,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clip(RoundedCornerShape(AppRadius.card))
            .then(interactionModifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            when {
                comingSoon -> {
                    Surface(
                        shape = RoundedCornerShape(AppRadius.chip),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line)
                    ) {
                        Text(
                            text = "Coming soon",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                selected -> {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = "Selected",
                        tint = colors.onPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                else -> {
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

@Composable
private fun SemesterOptionCard(
    semester: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val containerColor = if (selected) colors.primary else colors.surface
    val border = if (selected) null else BorderStroke(1.dp, colors.line)
    val titleColor = if (selected) colors.onPrimary else colors.text
    val captionColor = if (selected) colors.onPrimary.copy(alpha = 0.78f) else colors.muted

    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = containerColor,
        border = border,
        modifier = modifier
            .defaultMinSize(minHeight = 68.dp)
            .clip(RoundedCornerShape(AppRadius.card))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${semester}${FormatUtils.getOrdinal(semester)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor,
                    maxLines = 1
                )
                Text(
                    text = "Semester",
                    style = MaterialTheme.typography.bodySmall,
                    color = captionColor,
                    maxLines = 1
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "Selected",
                    tint = colors.onPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun RecentClassesStrip(
    recentClasses: List<UserProfile.Student>,
    onRecentClick: (UserProfile.Student) -> Unit
) {
    val colors = AppTheme.colors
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
                val readableProg = formatReadableProgramName(rc.programName, rc.programCode)
                val label = "$readableProg ${rc.semester}${FormatUtils.getOrdinal(rc.semester)}, $shiftShort"
                Surface(
                    shape = RoundedCornerShape(AppRadius.chip),
                    color = colors.accentSoft,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(AppRadius.chip))
                        .clickable { onRecentClick(rc) }
                        .testTag("recent_class_chip_${rc.programCode}_${rc.semester}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 14.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncingStatusCard() {
    val colors = AppTheme.colors
    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = colors.primary
            )
            Text(
                text = "Loading published timetables...",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted
            )
        }
    }
}

@Composable
private fun EmptyPublishedBanner(onRefresh: () -> Unit) {
    val colors = AppTheme.colors
    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "No published timetables loaded yet.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onRefresh,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("picker_refresh_button")
            ) {
                Text("Refresh", color = colors.linkText)
            }
        }
    }
}

@Composable
private fun EmptyStepMessage(message: String) {
    val colors = AppTheme.colors
    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            modifier = Modifier.padding(16.dp)
        )
    }
}
