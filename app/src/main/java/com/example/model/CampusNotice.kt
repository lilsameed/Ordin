package com.example.model

import com.example.data.DepartmentsData
import com.example.util.HolidayEngine
import com.squareup.moshi.JsonClass
import java.util.Locale

/**
 * Short live campus notice published from Ordin Admin (`campusNotices/current`)
 * and displayed on the Ordin Home screen and Android Home Screen Widget.
 */
@JsonClass(generateAdapter = true)
data class CampusNotice(
    val active: Boolean = false,
    val text: String = "",
    val scopeType: String = "university", // "university" or "faculty"
    val facultyId: String? = null,
    val facultyName: String? = null,
    val expiresOn: String? = null,        // Optional inclusive YYYY-MM-DD expiry
    val updatedByName: String? = null,
    val updatedByUid: String? = null,
    val updatedAtMillis: Long = 0L
) {
    fun isExpiredOn(todayDateKey: String): Boolean {
        val exp = expiresOn?.trim().orEmpty()
        if (exp.isBlank() || !HolidayEngine.isValidDateKey(exp)) return false
        if (!HolidayEngine.isValidDateKey(todayDateKey)) return false
        return todayDateKey > exp
    }

    fun isVisibleForFaculty(userFacultyIds: Set<String>, todayDateKey: String): Boolean {
        if (!active || text.isBlank()) return false
        if (isExpiredOn(todayDateKey)) return false
        val normalizedScope = scopeType.trim().lowercase(Locale.US)
        if (normalizedScope == "university") return true
        if (normalizedScope != "faculty") return false

        val targetFac = DepartmentsData.getFacultyByNameOrAlias(facultyId)?.id
            ?: DepartmentsData.getFacultyByNameOrAlias(facultyName)?.id
            ?: facultyId?.trim()?.lowercase(Locale.US).orEmpty()
        if (targetFac.isBlank()) return false

        val normalizedUserFaculties = userFacultyIds.mapNotNull { raw ->
            DepartmentsData.getFacultyByNameOrAlias(raw)?.id
                ?: raw.trim().lowercase(Locale.US).takeIf { it.isNotBlank() }
        }.toSet()

        return targetFac in normalizedUserFaculties
    }

    fun scopeCaption(): String {
        return if (scopeType.equals("faculty", ignoreCase = true)) {
            val fac = facultyName?.takeIf { it.isNotBlank() }
                ?: DepartmentsData.getFacultyByNameOrAlias(facultyId)?.name
                ?: facultyId
                ?: "Faculty"
            "Faculty of $fac"
        } else {
            "Campus notice"
        }
    }
}
