package com.example.model

import com.squareup.moshi.JsonClass

enum class HolidayScopeType(val wireValue: String) {
    UNIVERSITY("university"),
    FACULTY("faculty"),
    DEPARTMENT("department"),
    PROGRAM("program");

    companion object {
        fun fromWireValue(raw: String?): HolidayScopeType? {
            val clean = raw?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.wireValue == clean }
        }
    }
}

@JsonClass(generateAdapter = true)
data class HolidayItem(
    val id: String,
    val title: String,
    val startDate: String, // YYYY-MM-DD (inclusive)
    val endDate: String,   // YYYY-MM-DD (inclusive, >= startDate)
    val scopeType: String, // "university" | "faculty" | "department" | "program"
    val facultyId: String? = null,
    val facultyName: String? = null,
    val department: String? = null,
    val program: String? = null,
    val createdByName: String? = null,
    val createdByUid: String? = null,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
) {
    val parsedScope: HolidayScopeType?
        get() = HolidayScopeType.fromWireValue(scopeType)

    val isMultiDay: Boolean
        get() = endDate.isNotBlank() && endDate != startDate
}
