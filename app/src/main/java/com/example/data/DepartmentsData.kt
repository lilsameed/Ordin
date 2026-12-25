package com.example.data

import com.example.model.DegreeProgram
import com.example.model.Department
import com.example.model.DeptStatus
import com.example.model.Faculty

/**
 * Canonical catalog of the 5 faculties and 17 departments at Thal University Bhakkar,
 * matching the Ordin Admin portal configuration (admin-web/faculties.js).
 */
object DepartmentsData {

    val PROGRAM_NAME_MAPPINGS = mapOf(
        "BSCS" to "BS Computer Science",
        "BSIT" to "BS Information Technology",
        "BSSE" to "BS Software Engineering",
        "BSAI" to "BS Artificial Intelligence"
    )

    // 1. Computing
    val FACULTY_COMPUTING = Faculty(
        id = "computing",
        name = "Computing",
        status = DeptStatus.LIVE,
        departments = listOf("Computer Science & Information Technology"),
        programs = listOf(
            DegreeProgram(name = "BS Artificial Intelligence", sheetCode = "BSAI", code = "BSAI"),
            DegreeProgram(name = "BS Computer Science", sheetCode = "BSCS", code = "BSCS"),
            DegreeProgram(name = "BS Information Technology", sheetCode = "BSIT", code = "BSIT"),
            DegreeProgram(name = "BS Software Engineering", sheetCode = "BSSE", code = "BSSE")
        )
    )

    // 2. Sciences
    val FACULTY_SCIENCES = Faculty(
        id = "sciences",
        name = "Sciences",
        status = DeptStatus.COMING_SOON,
        departments = listOf(
            "Chemistry",
            "Biological Sciences",
            "Mathematics",
            "Statistics",
            "Physics"
        ),
        programs = listOf(
            DegreeProgram(name = "BS Chemistry", sheetCode = "BS_CHEMISTRY", code = "BS Chemistry"),
            DegreeProgram(name = "BS Biological Sciences", sheetCode = "BS_BIOLOGICAL_SCIENCES", code = "BS Biological Sciences"),
            DegreeProgram(name = "BS Mathematics", sheetCode = "BS_MATHEMATICS", code = "BS Mathematics"),
            DegreeProgram(name = "BS Statistics", sheetCode = "BS_STATISTICS", code = "BS Statistics"),
            DegreeProgram(name = "BS Physics", sheetCode = "BS_PHYSICS", code = "BS Physics")
        )
    )

    // 3. Management & Administrative Sciences
    val FACULTY_MANAGEMENT = Faculty(
        id = "management",
        name = "Management & Administrative Sciences",
        status = DeptStatus.COMING_SOON,
        departments = listOf(
            "Business Administration",
            "Commerce",
            "Economics"
        ),
        programs = listOf(
            DegreeProgram(name = "BBA", sheetCode = "BBA", code = "BBA"),
            DegreeProgram(name = "BS Commerce", sheetCode = "BS_COMMERCE", code = "BS Commerce"),
            DegreeProgram(name = "BS Economics", sheetCode = "BS_ECONOMICS", code = "BS Economics")
        )
    )

    // 4. Arts & Humanities
    val FACULTY_ARTS = Faculty(
        id = "arts",
        name = "Arts & Humanities",
        status = DeptStatus.COMING_SOON,
        departments = listOf(
            "Communication & Media Studies",
            "English",
            "Islamic Studies",
            "Sports Sciences",
            "Urdu"
        ),
        programs = listOf(
            DegreeProgram(name = "BS Communication & Media Studies", sheetCode = "BS_COMMUNICATION_MEDIA_STUDIES", code = "BS Media Studies"),
            DegreeProgram(name = "BS English", sheetCode = "BS_ENGLISH", code = "BS English"),
            DegreeProgram(name = "BS Islamic Studies", sheetCode = "BS_ISLAMIC_STUDIES", code = "BS Islamic Studies"),
            DegreeProgram(name = "BS Sports Sciences", sheetCode = "BS_SPORTS_SCIENCES", code = "BS Sports Sciences"),
            DegreeProgram(name = "BS Urdu", sheetCode = "BS_URDU", code = "BS Urdu")
        )
    )

    // 5. Social Sciences
    val FACULTY_SOCIAL = Faculty(
        id = "social",
        name = "Social Sciences",
        status = DeptStatus.COMING_SOON,
        departments = listOf(
            "Education",
            "International Relations",
            "Psychology"
        ),
        programs = listOf(
            DegreeProgram(name = "BS Education", sheetCode = "BS_EDUCATION", code = "BS Education"),
            DegreeProgram(name = "BS International Relations", sheetCode = "BS_INTERNATIONAL_RELATIONS", code = "BS IR"),
            DegreeProgram(name = "BS Psychology", sheetCode = "BS_PSYCHOLOGY", code = "BS Psychology")
        )
    )

    val ALL_FACULTIES: List<Faculty> = listOf(
        FACULTY_COMPUTING,
        FACULTY_SCIENCES,
        FACULTY_MANAGEMENT,
        FACULTY_ARTS,
        FACULTY_SOCIAL
    )

    val ALL_DEPARTMENTS: List<Department> = ALL_FACULTIES.map { fac ->
        Department(
            name = fac.name,
            status = fac.status,
            programs = fac.programs
        )
    }

    val LIVE_DEPARTMENT = ALL_DEPARTMENTS.first { it.isLive }

    fun getFacultyByNameOrAlias(raw: String?): Faculty? {
        val clean = raw?.trim()?.replace("\\s+".toRegex(), " ")?.lowercase() ?: return null
        if (clean.isBlank()) return null
        return ALL_FACULTIES.firstOrNull { fac ->
            val facLower = fac.name.lowercase()
            clean == fac.id ||
                clean == facLower ||
                clean == "faculty of $facLower" ||
                (fac.id == "management" && clean == "faculty of management sciences")
        }
    }

    fun normalizeFacultyName(raw: String?): String {
        val trimmed = raw?.trim()?.replace("\\s+".toRegex(), " ")
        if (trimmed.isNullOrBlank()) return FACULTY_COMPUTING.name
        return getFacultyByNameOrAlias(trimmed)?.name ?: trimmed
    }

    fun normalizeDepartmentName(facultyName: String, rawDept: String?): String {
        val trimmed = rawDept?.trim()?.replace("\\s+".toRegex(), " ")
        val fac = getFacultyByNameOrAlias(facultyName)
        if (trimmed.isNullOrBlank()) {
            return fac?.departments?.firstOrNull() ?: FACULTY_COMPUTING.departments.first()
        }
        val lower = trimmed.lowercase()
        if (fac != null) {
            if (fac.id == "computing" && (
                    lower.contains("computer science") ||
                        lower.contains("cs & it") ||
                        lower.contains("dcsit")
                    )
            ) {
                return fac.departments.first()
            }
            val stripped = lower.removePrefix("department of ").trim()
            val match = fac.departments.firstOrNull {
                it.lowercase() == lower || it.lowercase() == stripped
            }
            if (match != null) return match
        }
        return trimmed
    }

    fun getProgramName(code: String): String {
        val normalized = code.trim().uppercase().removeSuffix("-5TH")
        return PROGRAM_NAME_MAPPINGS[normalized]
            ?: ALL_FACULTIES.flatMap { it.programs }.firstOrNull {
                it.code.equals(normalized, ignoreCase = true) || it.sheetCode.equals(normalized, ignoreCase = true)
            }?.name
            ?: com.example.util.FormatUtils.formatUnderscoreCode(code)
    }
}
