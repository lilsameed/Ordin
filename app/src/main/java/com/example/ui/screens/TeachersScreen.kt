package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Share
import com.example.ui.components.DissolveSearchField
import com.example.ui.components.ExamDayStripCard
import com.example.ui.components.FullTeacherExamDateSheetModal
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ExamDateSheet
import com.example.model.ExamPhase
import com.example.model.TeacherInfo
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.ExamScheduleEngine
import com.example.util.ScheduleClock
import com.example.viewmodel.TimetableViewModel
import java.util.Locale

private val FEMALE_TITLE_REGEX = Regex("""^(Ms|Mrs|Miss|Madam|Ma'am)\.?\b""", RegexOption.IGNORE_CASE)
private val STRIP_TITLE_REGEX = Regex("""^(Mr|Mrs|Ms|Miss|Dr|Prof|Engr|Sir|Madam|Ma'am)\.?\s+""", RegexOption.IGNORE_CASE)
private val FEMALE_FIRST_NAMES = setOf(
    "amna", "anum", "aqsa", "areej", "asma", "ayesha", "aymen", "bushra",
    "farah", "fatima", "fiza", "hina", "hira", "humaira", "iqra", "irsa",
    "izza", "khadija", "kinza", "kiran", "madiha", "maham", "maheen", "maria",
    "maryam", "mehrab", "mehwish", "nadia", "nida", "nimra", "noor", "rabia",
    "romaisa", "rubab", "saba", "sadia", "sahar", "saima", "saman", "sana",
    "seemal", "shazia", "shumaila", "sidra", "sumaira", "tahira", "tayyaba",
    "urooj", "uzma", "wara", "zaib", "zainab", "zoya", "zunera"
)

internal fun isFemaleTeacherName(name: String): Boolean {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return false
    if (FEMALE_TITLE_REGEX.containsMatchIn(trimmed)) return true
    val withoutTitle = STRIP_TITLE_REGEX.replaceFirst(trimmed, "").trim()
    val lowerRest = withoutTitle.lowercase(Locale.ROOT)
    if (lowerRest.contains("un nisa") || lowerRest.contains("batool") || lowerRest.contains("bibi") || lowerRest.contains("begum")) {
        return true
    }
    val firstWord = lowerRest.split(Regex("""[\s.]+""")).firstOrNull().orEmpty()
    return firstWord in FEMALE_FIRST_NAMES
}

@Composable
internal fun TeacherAvatarIcon(
    teacherName: String,
    teacherKey: String,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val isFemale = remember(teacherName) { isFemaleTeacherName(teacherName) }
    val avatarRes = if (isFemale) R.drawable.ic_teacher_avatar_female else R.drawable.ic_teacher_avatar_male
    Image(
        painter = painterResource(id = avatarRes),
        contentDescription = if (isFemale) "Female teacher" else "Male teacher",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .testTag(if (isFemale) "teacher_avatar_female_$teacherKey" else "teacher_avatar_male_$teacherKey")
    )
}

internal fun resolveFacultyForTeacher(teacher: TeacherInfo): Set<String> {
    if (teacher.faculties.isNotEmpty()) {
        return teacher.faculties.map { com.example.data.DepartmentsData.normalizeFacultyName(it) }.toSet()
    }
    val dept = teacher.department.trim()
    if (dept.isBlank()) return emptySet()
    com.example.data.DepartmentsData.getFacultyByNameOrAlias(dept)?.let { return setOf(it.name) }
    val stripped = dept.lowercase(Locale.ROOT).removePrefix("department of ").trim()
    com.example.data.DepartmentsData.ALL_FACULTIES.firstOrNull { fac ->
        fac.departments.any { d ->
            d.equals(dept, ignoreCase = true) || d.equals(stripped, ignoreCase = true)
        }
    }?.let { return setOf(it.name) }
    return setOf(com.example.data.DepartmentsData.normalizeFacultyName(dept))
}

internal fun resolveActiveStudentFaculty(
    student: com.example.model.UserProfile.Student?,
    selectedClass: com.example.model.SelectedClassFilter?,
    timetableData: com.example.model.TimetableData?
): String? {
    val activeFilter = selectedClass ?: student?.let {
        com.example.model.SelectedClassFilter(
            departmentName = it.department,
            programCode = it.programCode,
            programName = it.programName,
            semester = it.semester,
            shift = it.shift,
            section = it.section
        )
    } ?: return null

    val resolvedClass = timetableData?.resolveClassInfo(activeFilter)
    val explicitFaculty = resolvedClass?.faculty?.trim()?.takeIf { it.isNotBlank() }
    if (explicitFaculty != null) {
        return com.example.data.DepartmentsData.normalizeFacultyName(explicitFaculty)
    }

    val deptCandidate = resolvedClass?.department?.trim()?.takeIf { it.isNotBlank() }
        ?: activeFilter.departmentName.trim().takeIf { it.isNotBlank() }
    if (deptCandidate != null) {
        com.example.data.DepartmentsData.getFacultyByNameOrAlias(deptCandidate)?.let { return it.name }
        val stripped = deptCandidate.lowercase(Locale.ROOT).removePrefix("department of ").trim()
        com.example.data.DepartmentsData.ALL_FACULTIES.firstOrNull { fac ->
            fac.departments.any { d ->
                d.equals(deptCandidate, ignoreCase = true) || d.equals(stripped, ignoreCase = true)
            }
        }?.let { return it.name }
        if (stripped.contains("computer science") || stripped.contains("cs & it") || stripped.contains("dcsit")) {
            return com.example.data.DepartmentsData.FACULTY_COMPUTING.name
        }
    }
    return null
}

internal fun formatTeacherFacultyLabel(teacher: TeacherInfo): String {
    val faculties = resolveFacultyForTeacher(teacher)
    if (faculties.isEmpty()) return ""
    val ordered = com.example.data.DepartmentsData.ALL_FACULTIES
        .map { it.name }
        .filter { canonical -> faculties.any { it.equals(canonical, ignoreCase = true) } }
    val extras = faculties.filter { f ->
        ordered.none { it.equals(f, ignoreCase = true) }
    }.sorted()
    return (ordered + extras).joinToString(", ")
}

/**
 * Teachers directory showing all teachers sorted alphabetically ignoring titles
 * (Dr., Mr., Ms., etc.) with their faculty name under each name, Search, and a
 * full Week-page-style schedule detail screen whenever any teacher is tapped.
 */
@Composable
fun TeachersScreen(
    viewModel: TimetableViewModel,
    nowMillis: Long = System.currentTimeMillis(),
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val teacherIndex by viewModel.teacherIndex.collectAsState()
    val timetableData by viewModel.timetableData.collectAsState()
    val examDateSheet by viewModel.examDateSheet.collectAsState()
    val holidays by viewModel.holidays.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var selectedTeacher by remember { mutableStateOf<TeacherInfo?>(null) }

    LaunchedEffect(teacherIndex) {
        val current = selectedTeacher ?: return@LaunchedEffect
        val updated = teacherIndex?.teachers?.firstOrNull { it.key == current.key }
        if (updated == null) {
            selectedTeacher = null
        } else if (updated != current) {
            selectedTeacher = updated
        }
    }

    BackHandler(enabled = selectedTeacher != null) {
        selectedTeacher = null
    }

    if (selectedTeacher != null) {
        val days = timetableData?.days?.ifEmpty { ScheduleClock.TEACHING_DAYS } ?: ScheduleClock.TEACHING_DAYS
        TeacherDetailView(
            teacher = selectedTeacher!!,
            scheduleByDay = teacherIndex?.byTeacher?.get(selectedTeacher!!.key).orEmpty(),
            examDateSheet = examDateSheet,
            holidays = holidays,
            allClasses = timetableData?.classes.orEmpty(),
            days = days,
            nowMillis = nowMillis,
            onBack = { selectedTeacher = null },
            modifier = modifier
        )
        return
    }

    val allTeachers = remember(teacherIndex) {
        ScheduleClock.sortTeachersByName(teacherIndex?.teachers.orEmpty())
    }

    val filteredTeachers = remember(allTeachers, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) allTeachers
        else allTeachers.filter { teacher ->
            teacher.name.contains(q, ignoreCase = true) ||
                formatTeacherFacultyLabel(teacher).contains(q, ignoreCase = true) ||
                teacher.department.contains(q, ignoreCase = true)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Text(
            text = "Teachers",
            style = MaterialTheme.typography.headlineMedium,
            color = colors.text,
            modifier = Modifier.padding(top = 12.dp, bottom = 10.dp)
        )

        DissolveSearchField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = "Search by name or faculty",
            inputTestTag = "teachers_search_input"
        )

        Spacer(modifier = Modifier.height(12.dp))

        if (filteredTeachers.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (searchQuery.isBlank()) "No teachers available yet." else "No teachers match \"$searchQuery\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("teachers_list_view"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filteredTeachers, key = { it.key }) { teacher ->
                    val facultyLabel = remember(teacher) { formatTeacherFacultyLabel(teacher) }
                    Surface(
                        shape = RoundedCornerShape(AppRadius.card),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 60.dp)
                            .clip(RoundedCornerShape(AppRadius.card))
                            .clickable { selectedTeacher = teacher }
                            .testTag("teacher_row_${teacher.key}")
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
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TeacherDetailView(
    teacher: TeacherInfo,
    scheduleByDay: Map<String, List<com.example.model.TeacherLecture>>,
    examDateSheet: ExamDateSheet?,
    holidays: List<com.example.model.HolidayItem> = emptyList(),
    allClasses: List<com.example.model.ClassInfo> = emptyList(),
    days: List<String>,
    nowMillis: Long,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val context = LocalContext.current
    val todayDateKey = remember(nowMillis) { ScheduleClock.getKarachiDateKey(nowMillis) }
    val teacherFaculties = remember(teacher) { resolveFacultyForTeacher(teacher) }
    val teacherExamState = remember(examDateSheet, teacher.name, teacherFaculties, nowMillis) {
        ExamScheduleEngine.evaluateForTeacher(
            dateSheet = examDateSheet,
            teacherName = teacher.name,
            teacherFaculties = teacherFaculties,
            nowMillis = nowMillis
        )
    }

    if (teacherExamState.phase == ExamPhase.ACTIVE) {
        var selectedExamDateKey by remember(teacher.key, todayDateKey) { mutableStateOf<String?>(null) }
        var showFullDateSheet by remember(teacher.key) { mutableStateOf(false) }
        var dragAccumulated by remember { mutableStateOf(0f) }
        val defaultExamDateKey = remember(teacherExamState.dayStripItems, todayDateKey) {
            teacherExamState.dayStripItems.firstOrNull { it.isToday }?.dateKey
                ?: teacherExamState.dayStripItems.firstOrNull()?.dateKey
                ?: todayDateKey
        }
        val effectiveExamDateKey = selectedExamDateKey
            ?.takeIf { key -> teacherExamState.dayStripItems.any { it.dateKey == key } }
            ?: defaultExamDateKey

        fun buildTeacherExamShareText(): String {
            val sb = StringBuilder()
            sb.append("Exam schedule: ${teacher.name}\n\n")
            val papers = teacherExamState.allTeacherPapers
            if (papers.isEmpty()) {
                sb.append("No classes\n")
            } else {
                for (item in papers) {
                    val classesText = item.classLabels.joinToString(", ")
                    sb.append("${item.dateLabel}  ${item.paper.start} to ${item.paper.end}  ${item.paper.title}")
                    if (item.paper.code.isNotBlank()) sb.append(" (${item.paper.code})")
                    if (classesText.isNotBlank()) sb.append(" - $classesText")
                    if (item.room.isNotBlank()) sb.append(" [${item.room}]")
                    sb.append("\n")
                }
            }
            return sb.toString().trim()
        }

        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .pointerInput(teacherExamState.dayStripItems, effectiveExamDateKey, defaultExamDateKey) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragAccumulated = 0f },
                        onHorizontalDrag = { _, dragAmount -> dragAccumulated += dragAmount },
                        onDragEnd = {
                            if (teacherExamState.dayStripItems.isNotEmpty()) {
                                val currentIdx = teacherExamState.dayStripItems.indexOfFirst { it.dateKey == effectiveExamDateKey }
                                if (currentIdx >= 0) {
                                    val nextKey = when {
                                        dragAccumulated < -90f && currentIdx < teacherExamState.dayStripItems.lastIndex ->
                                            teacherExamState.dayStripItems[currentIdx + 1].dateKey
                                        dragAccumulated > 90f && currentIdx > 0 ->
                                            teacherExamState.dayStripItems[currentIdx - 1].dateKey
                                        else -> null
                                    }
                                    if (nextKey != null) {
                                        selectedExamDateKey = if (nextKey == defaultExamDateKey) null else nextKey
                                    }
                                }
                            }
                            dragAccumulated = 0f
                        }
                    )
                }
                .testTag("teacher_detail_exam_view")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("teacher_detail_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back to teachers",
                        tint = colors.text,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                TeacherAvatarIcon(
                    teacherName = teacher.name,
                    teacherKey = "detail_${teacher.key}"
                )
                Spacer(modifier = Modifier.width(10.dp))
                val detailFacultyLabel = remember(teacher) { formatTeacherFacultyLabel(teacher) }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = teacher.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (detailFacultyLabel.isNotBlank()) {
                        Text(
                            text = detailFacultyLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (teacherExamState.allTeacherPapers.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, buildTeacherExamShareText())
                            }
                            context.startActivity(Intent.createChooser(intent, "Share teacher exam schedule"))
                        },
                        modifier = Modifier.testTag("teacher_detail_share_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = "Share exam schedule",
                            tint = colors.text,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            ExamDayStripCard(
                items = teacherExamState.dayStripItems,
                selectedDateKey = effectiveExamDateKey,
                onDateSelected = { clickedKey ->
                    selectedExamDateKey = if (clickedKey == defaultExamDateKey) null else clickedKey
                }
            )

            Spacer(modifier = Modifier.height(10.dp))

            TeacherActiveExamBody(
                teacherExamState = teacherExamState,
                selectedExamDateKey = effectiveExamDateKey,
                todayDateKey = todayDateKey,
                nowMillis = nowMillis,
                scheduleByDay = scheduleByDay,
                holidays = holidays,
                allClasses = allClasses,
                isAllDoneDismissed = false,
                onDismissAllDone = {},
                onOpenFullDateSheet = { showFullDateSheet = true }
            )
        }

        if (showFullDateSheet && teacherExamState.allTeacherPapers.isNotEmpty()) {
            FullTeacherExamDateSheetModal(
                teacherName = teacher.name,
                dateSheetTitle = teacherExamState.dateSheetTitle,
                papers = teacherExamState.allTeacherPapers,
                onDismiss = { showFullDateSheet = false }
            )
        }
        return
    }

    var viewMode by remember(teacher.key) { mutableStateOf("list") }
    var periodMode by remember(teacher.key) { mutableStateOf("week") }

    val mappedSchedule: Map<String, List<WeekLectureItem>> = remember(scheduleByDay, days) {
        days.associateWith { day ->
            val raw = scheduleByDay[day]
                ?: scheduleByDay.entries.firstOrNull { it.key.equals(day, ignoreCase = true) }?.value
                ?: emptyList()
            raw.sortedBy { ScheduleClock.parseMinutes(it.start) }.map { it.toWeekItem(day) }
        }
    }

    fun buildTeacherDetailShareText(): String {
        val sb = StringBuilder()
        sb.append("Teaching schedule: ${teacher.name}\n\n")
        for (day in days) {
            val lecs = scheduleByDay[day].orEmpty()
            sb.append("$day:\n")
            if (lecs.isEmpty()) {
                sb.append("  No classes\n")
            } else {
                for (lec in lecs) {
                    sb.append("  ${lec.start} to ${lec.end}  ${lec.subject}")
                    if (lec.classLabels.isNotEmpty()) {
                        sb.append(" (${lec.classLabels.joinToString(", ") { com.example.util.FormatUtils.formatReadableClassLabel(it) }})")
                    }
                    if (!lec.room.isNullOrBlank()) sb.append(" [${lec.room}]")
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
        viewMode = viewMode,
        onViewModeChange = { viewMode = it },
        periodMode = periodMode,
        onPeriodModeChange = { periodMode = it },
        nowMillis = nowMillis,
        emptyTitle = "No lectures scheduled for ${teacher.name} yet",
        shareTestTag = "teacher_detail_share_button",
        onShareClick = {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, buildTeacherDetailShareText())
            }
            context.startActivity(Intent.createChooser(intent, "Share teacher schedule"))
        },
        examBannerText = teacherExamState.classesResumeLabel,
        holidayTitleForDate = { dateKey ->
            val dayName = ExamScheduleEngine.dayNameForDate(dateKey)
            val raw = scheduleByDay[dayName]
                ?: scheduleByDay.entries.firstOrNull { it.key.equals(dayName, ignoreCase = true) }?.value
                ?: emptyList()
            val filtered = com.example.util.HolidayEngine.filterTeacherLecturesForDate(holidays, raw, allClasses, dateKey)
            when {
                filtered.allHiddenByHoliday -> filtered.coveringHolidays.joinToString(" · ") { it.title }
                raw.isEmpty() -> holidays.filter {
                    com.example.util.HolidayEngine.isDateInHoliday(dateKey, it) &&
                        it.parsedScope == com.example.model.HolidayScopeType.UNIVERSITY
                }.joinToString(" · ") { it.title }.takeIf { it.isNotBlank() }
                else -> null
            }
        },
        lecturesForDate = { dateKey, dayName ->
            val raw = scheduleByDay[dayName]
                ?: scheduleByDay.entries.firstOrNull { it.key.equals(dayName, ignoreCase = true) }?.value
                ?: emptyList()
            com.example.util.HolidayEngine.filterTeacherLecturesForDate(holidays, raw, allClasses, dateKey)
                .visibleLectures
                .sortedBy { ScheduleClock.parseMinutes(it.start) }
                .map { it.toWeekItem(dayName) }
        },
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("teacher_detail_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back to teachers",
                        tint = colors.text,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                TeacherAvatarIcon(
                    teacherName = teacher.name,
                    teacherKey = "detail_${teacher.key}"
                )
                Spacer(modifier = Modifier.width(10.dp))
                val detailFacultyLabel = remember(teacher) { formatTeacherFacultyLabel(teacher) }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = teacher.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (detailFacultyLabel.isNotBlank()) {
                        Text(
                            text = detailFacultyLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        modifier = modifier
    )
}
