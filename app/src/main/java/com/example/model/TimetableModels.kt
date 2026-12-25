package com.example.model

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class TimetableData(
    val meta: MetaData,
    val timeSlots: List<TimeSlot>,
    val days: List<String>,
    val classes: List<ClassInfo>,
    val timetable: Map<String, Map<String, List<Lecture>>>
) {
    fun resolveClassInfo(filter: SelectedClassFilter): ClassInfo? {
        if (classes.isEmpty()) return null
        val preResolved = filter.resolvedClassId?.takeIf { it.isNotBlank() }
        if (preResolved != null) {
            classes.firstOrNull { it.id == preResolved }?.let { return it }
        }

        val targetProg = filter.programCode.trim()
        val targetProgName = filter.programName.trim()
        val targetShift = filter.shift.trim()
        val targetSection = filter.section?.trim()?.takeIf { it.isNotBlank() }
        val normFilterDept = filter.departmentName.trim()

        fun matchesProgram(c: ClassInfo): Boolean {
            if (c.programCode.equals(targetProg, ignoreCase = true)) return true
            if (targetProgName.isNotBlank() && c.program.equals(targetProgName, ignoreCase = true)) return true
            val codeAsName = targetProg.replace("_", " ")
            if (c.program.equals(codeAsName, ignoreCase = true)) return true
            return false
        }

        fun matchesDepartment(c: ClassInfo): Boolean {
            if (normFilterDept.isBlank()) return true
            val cDept = c.department?.trim().orEmpty()
            val cFac = c.faculty?.trim().orEmpty()
            if (cDept.equals(normFilterDept, ignoreCase = true) || cFac.equals(normFilterDept, ignoreCase = true)) {
                return true
            }
            val normDept = com.example.data.DepartmentsData.normalizeDepartmentName(cFac.ifBlank { normFilterDept }, cDept)
            val normTarget = com.example.data.DepartmentsData.normalizeDepartmentName(cFac.ifBlank { normFilterDept }, normFilterDept)
            return normDept.equals(normTarget, ignoreCase = true)
        }

        fun matchesSection(c: ClassInfo): Boolean {
            val cSec = c.section?.trim().orEmpty()
            if (targetSection == null) {
                return cSec.isBlank() ||
                    (targetShift.equals("regular", ignoreCase = true) && cSec.equals("R", ignoreCase = true)) ||
                    (targetShift.equals("second", ignoreCase = true) && cSec.equals("SS", ignoreCase = true))
            }
            return cSec.equals(targetSection, ignoreCase = true)
        }

        val baseMatches = classes.filter { c ->
            matchesProgram(c) &&
                c.semester == filter.semester &&
                c.shift.equals(targetShift, ignoreCase = true)
        }

        // 1. Exact department + section match
        baseMatches.firstOrNull { matchesDepartment(it) && matchesSection(it) }?.let { return it }
        // 2. Exact section match across departments
        baseMatches.firstOrNull { matchesSection(it) }?.let { return it }
        // 3. Exact department match (first available section if unique or default)
        baseMatches.firstOrNull { matchesDepartment(it) }?.let { return it }
        // 4. First base match
        return baseMatches.firstOrNull()
    }

    fun resolveClassInfo(student: UserProfile.Student): ClassInfo? =
        resolveClassInfo(student.toFilter())

    fun resolveClassId(filter: SelectedClassFilter): String =
        resolveClassInfo(filter)?.id ?: filter.classId
}

@JsonClass(generateAdapter = true)
data class MetaData(
    val version: String = "V1.6",
    val sheetName: String = "Timetable Fall 2026 (V1.6)",
    val department: String = "Department of Computer Science & IT",
    val faculty: String? = null,
    val source: String? = null,
    val note: String? = null
)

@JsonClass(generateAdapter = true)
data class TimeSlot(
    val start: String,
    val end: String
)

@JsonClass(generateAdapter = true)
data class ClassInfo(
    val id: String,            // e.g., "BSCS-1-R"
    val label: String,         // e.g., "BSCS 1ST R"
    val programCode: String,   // e.g., "BSCS"
    val program: String,       // e.g., "BS Computer Science"
    val semester: Int,         // e.g., 1
    val shift: String,         // "regular" or "second"
    val section: String? = null, // "SS1", "SS2", "R", "A", or null
    val faculty: String? = null,
    val department: String? = null
)

@JsonClass(generateAdapter = true)
data class Lecture(
    val start: String,
    val end: String,
    val subject: String,
    val code: String? = null,
    val type: String? = null,    // "lecture" | "lab" | "practical" | "tutorial" | "Theory" | "Lab" | null
    val frequency: String? = null, // "weekly" | "alternate" | null
    val teacher: String? = null, // normalized display name
    val teacherKey: String? = null, // grouping key
    val room: String? = null,
    val note: String? = null,
    val raw: String? = null
)

enum class Shift(val code: String, val label: String, val sheetCode: String) {
    REGULAR("regular", "Morning (Regular - R)", "R"),
    SECOND("second", "Afternoon (Self Study - SS)", "SS")
}

enum class DeptStatus {
    LIVE,
    COMING_SOON
}

data class Department(
    val name: String,
    val status: DeptStatus = DeptStatus.COMING_SOON,
    val programs: List<DegreeProgram>
) {
    val isLive: Boolean get() = status == DeptStatus.LIVE
}

data class Faculty(
    val id: String,
    val name: String,
    val status: DeptStatus = DeptStatus.COMING_SOON,
    val departments: List<String> = emptyList(),
    val programs: List<DegreeProgram>
) {
    val isLive: Boolean get() = status == DeptStatus.LIVE
}

data class DegreeProgram(
    val name: String,
    val sheetCode: String? = null,
    val code: String = sheetCode ?: name,
    val isFifthSemesterEntry: Boolean = false
) {
    val defaultSemesters: List<Int>
        get() = if (isFifthSemesterEntry) listOf(5, 6, 7, 8) else listOf(1, 2, 3, 4, 5, 6, 7, 8)
}

data class SelectedClassFilter(
    val departmentName: String,
    val programCode: String,
    val programName: String,
    val semester: Int,
    val shift: String, // "regular" or "second"
    val section: String? = null,
    val resolvedClassId: String? = null
) {
    val classId: String
        get() = resolvedClassId?.takeIf { it.isNotBlank() }
            ?: if (!section.isNullOrBlank()) {
                "$programCode-$semester-$section"
            } else if (shift == "second") {
                "$programCode-$semester-SS"
            } else {
                "$programCode-$semester-R"
            }
}

// Teacher Index & Models
data class TeacherInfo(
    val key: String,
    val name: String,
    val department: String,
    val lectureCount: Int,
    val faculties: Set<String> = emptySet()
)

data class TeacherLecture(
    val start: String,
    val end: String,
    val subject: String,
    val code: String? = null,
    val type: String? = null,
    val room: String? = null,
    val classLabels: List<String>,
    val clash: Boolean = false
)

data class TeacherIndex(
    val byTeacher: Map<String, Map<String, List<TeacherLecture>>>,
    val teachers: List<TeacherInfo>
)

// User Profile (persisted across sessions)
sealed class UserProfile {
    data class Student(
        val department: String,
        val programCode: String,
        val programName: String,
        val semester: Int,
        val shift: String, // "regular" or "second"
        val section: String? = null
    ) : UserProfile()

    data class Teacher(
        val department: String,
        val teacherName: String,
        val teacherKey: String
    ) : UserProfile()
}

fun UserProfile.Student.toFilter(): SelectedClassFilter = SelectedClassFilter(
    departmentName = department,
    programCode = programCode,
    programName = programName,
    semester = semester,
    shift = shift,
    section = section
)

@JsonClass(generateAdapter = true)
data class AlertItem(
    val id: String,
    val title: String,
    val body: String,
    val timestamp: Long,
    val read: Boolean = false
)

