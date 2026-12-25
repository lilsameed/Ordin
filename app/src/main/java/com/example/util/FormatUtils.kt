package com.example.util

import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Provides the device's current 12-hour / 24-hour time format setting across the Compose tree.
 * Defaults to 24-hour when read outside MainActivity (e.g. previews).
 */
val LocalIs24HourFormat = staticCompositionLocalOf { true }

object FormatUtils {
    fun getOrdinal(number: Int): String {
        return when (number) {
            1 -> "st"
            2 -> "nd"
            3 -> "rd"
            else -> "th"
        }
    }

    fun parseMinutes(time: String): Int {
        return try {
            val parts = time.trim().split(":")
            parts[0].toInt() * 60 + parts[1].toInt()
        } catch (_: Exception) {
            0
        }
    }

    /**
     * Formats an "HH:mm" time string according to the device's 12-hour or 24-hour clock setting.
     */
    fun formatDisplayTime(time24: String, is24Hour: Boolean): String {
        val parts = time24.trim().split(":")
        if (parts.size != 2) return time24
        val hour = parts[0].toIntOrNull() ?: return time24
        val minute = parts[1].toIntOrNull() ?: return time24
        if (hour !in 0..23 || minute !in 0..59) return time24
        return if (is24Hour) {
            String.format(Locale.US, "%02d:%02d", hour, minute)
        } else {
            val suffix = if (hour < 12) "AM" else "PM"
            val hour12 = when {
                hour == 0 -> 12
                hour > 12 -> hour - 12
                else -> hour
            }
            String.format(Locale.US, "%d:%02d %s", hour12, minute, suffix)
        }
    }

    /**
     * Formats an integer hour (0..23) for calendar grid axes according to the device's 12h/24h setting.
     */
    fun formatHourLabel(hour24: Int, is24Hour: Boolean): String {
        val h = hour24.coerceIn(0, 23)
        return if (is24Hour) {
            String.format(Locale.US, "%02d:00", h)
        } else {
            val suffix = if (h < 12) "AM" else "PM"
            val hour12 = when {
                h == 0 -> 12
                h > 12 -> h - 12
                else -> h
            }
            "$hour12 $suffix"
        }
    }

    fun getTomorrowDayName(): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Karachi"))
        cal.add(Calendar.DAY_OF_YEAR, 1)
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "Monday"
            Calendar.TUESDAY -> "Tuesday"
            Calendar.WEDNESDAY -> "Wednesday"
            Calendar.THURSDAY -> "Thursday"
            Calendar.FRIDAY -> "Friday"
            Calendar.SATURDAY -> "Saturday"
            Calendar.SUNDAY -> "Sunday"
            else -> "Monday"
        }
    }

    private val PRESERVED_UPPER_ACRONYMS = setOf(
        "BS", "MS", "BBA", "MBA", "BSCS", "BSIT", "BSSE", "BSAI",
        "CS", "IT", "SE", "AI", "IR", "ADP", "LLB", "LLM", "BA", "MA"
    )

    private val MIXED_CASE_DEGREES = mapOf(
        "MSC" to "MSc",
        "BSC" to "BSc",
        "MPHIL" to "MPhil",
        "PHD" to "PhD",
        "MCOM" to "MCom",
        "BCOM" to "BCom"
    )

    private val UNDERSCORE_TOKEN_REGEX = Regex("""\b[A-Za-z0-9]+(?:_[A-Za-z0-9]+)+\b""")

    /**
     * Converts raw underscore-delimited or all-caps program tokens (e.g. "BS_CHEMISTRY",
     * "MS_CHEMISTRY", "BS_BIOLOGICAL_SCIENCES") into human-readable names ("BS Chemistry",
     * "MS Chemistry", "BS Biological Sciences").
     */
    fun formatUnderscoreCode(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (!trimmed.contains('_') && trimmed != trimmed.uppercase(Locale.ROOT)) {
            return trimmed
        }
        if (!trimmed.contains('_')) {
            val upper = trimmed.uppercase(Locale.ROOT)
            if (upper in PRESERVED_UPPER_ACRONYMS) return upper
            MIXED_CASE_DEGREES[upper]?.let { return it }
        }
        return trimmed
            .replace('_', ' ')
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .joinToString(" ") { token ->
                val upper = token.uppercase(Locale.ROOT)
                when {
                    upper in PRESERVED_UPPER_ACRONYMS -> upper
                    upper in MIXED_CASE_DEGREES -> MIXED_CASE_DEGREES.getValue(upper)
                    upper == "AND" || upper == "OF" || upper == "IN" -> token.lowercase(Locale.ROOT)
                    else -> token.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
                }
            }
            .ifBlank { trimmed }
    }

    /**
     * Formats a program's full human-readable name (e.g. "BS Chemistry", "MS Chemistry",
     * "BS Computer Science"), never leaving raw underscore codes like "BS_CHEMISTRY".
     */
    fun formatReadableProgramName(rawName: String?, programCode: String): String {
        val cleanCode = programCode.trim()
        val cleanRaw = rawName?.trim().orEmpty()
        val catalogName = com.example.data.DepartmentsData.getProgramName(cleanCode).trim()

        val candidate = when {
            cleanRaw.isNotBlank() &&
                !cleanRaw.contains('_') &&
                !cleanRaw.equals(cleanCode, ignoreCase = true) -> cleanRaw
            catalogName.isNotBlank() &&
                !catalogName.contains('_') &&
                !catalogName.equals(cleanCode, ignoreCase = true) -> catalogName
            cleanRaw.isNotBlank() -> cleanRaw
            else -> cleanCode
        }

        return formatUnderscoreCode(candidate).ifBlank { cleanCode }
    }

    /**
     * Formats a compact program label for chips, headers, and list rows.
     * Preserves clean short acronyms like "BSCS", "BSIT", "BBA", while converting
     * underscore codes like "BS_CHEMISTRY" or "MS_CHEMISTRY" to "BS Chemistry" / "MS Chemistry".
     */
    fun formatCompactProgramLabel(programCode: String, programName: String? = null): String {
        val cleanCode = programCode.trim()
        if (cleanCode.isEmpty()) {
            return formatReadableProgramName(programName, "")
        }
        val upper = cleanCode.uppercase(Locale.ROOT)
        if (!cleanCode.contains('_') && !cleanCode.contains(' ') &&
            (upper in PRESERVED_UPPER_ACRONYMS || upper in MIXED_CASE_DEGREES)
        ) {
            return MIXED_CASE_DEGREES[upper] ?: upper
        }
        return formatReadableProgramName(programName, cleanCode)
    }

    /**
     * Cleans any underscore-delimited program codes embedded inside a class label
     * (e.g. "BS_CHEMISTRY 1st R" -> "BS Chemistry 1st R", "MS_CHEMISTRY 2nd" -> "MS Chemistry 2nd"),
     * leaving standard labels like "BSCS 1ST R" untouched.
     */
    fun formatReadableClassLabel(rawLabel: String): String {
        val trimmed = rawLabel.trim()
        if (!trimmed.contains('_')) return trimmed
        return UNDERSCORE_TOKEN_REGEX.replace(trimmed) { match ->
            formatUnderscoreCode(match.value)
        }
    }
}
