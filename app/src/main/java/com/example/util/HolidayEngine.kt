package com.example.util

import com.example.data.DepartmentsData
import com.example.model.ClassInfo
import com.example.model.DegreeProgram
import com.example.model.Faculty
import com.example.model.HolidayItem
import com.example.model.HolidayScopeType
import com.example.model.TeacherLecture
import com.example.model.UserProfile
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class TeacherDateHolidayResult(
    val visibleLectures: List<TeacherLecture>,
    val hiddenLectureCount: Int,
    val coveringHolidays: List<HolidayItem>
) {
    val allHiddenByHoliday: Boolean
        get() = visibleLectures.isEmpty() && hiddenLectureCount > 0 && coveringHolidays.isNotEmpty()
}

/**
 * Pure, deterministic holiday matching and formatting engine (Asia/Karachi timezone).
 *
 * Rules:
 * - Date ranges are inclusive: startDate <= dateKey <= endDate.
 * - Four scopes: university, faculty, department, program.
 * - Holidays only cancel lectures and lecture reminders; exam papers and exam reminders stay visible.
 */
object HolidayEngine {

    private val KARACHI_TZ: TimeZone = TimeZone.getTimeZone("Asia/Karachi")
    private val ISO_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    // Exact mapping between catalog program codes and their parent department inside multi-department faculties
    private val PROGRAM_TO_DEPARTMENT_BY_FACULTY: Map<String, Map<String, String>> = mapOf(
        "computing" to mapOf(
            "bsai" to "Computer Science & Information Technology",
            "bscs" to "Computer Science & Information Technology",
            "bsit" to "Computer Science & Information Technology",
            "bsse" to "Computer Science & Information Technology"
        ),
        "sciences" to mapOf(
            "bschemistry" to "Chemistry",
            "bsbiologicalsciences" to "Biological Sciences",
            "bsmathematics" to "Mathematics",
            "bsstatistics" to "Statistics",
            "bsphysics" to "Physics"
        ),
        "management" to mapOf(
            "bba" to "Business Administration",
            "bscommerce" to "Commerce",
            "bseconomics" to "Economics"
        ),
        "arts" to mapOf(
            "bsmediastudies" to "Communication & Media Studies",
            "bscommunicationmediastudies" to "Communication & Media Studies",
            "bsenglish" to "English",
            "bsislamicstudies" to "Islamic Studies",
            "bssportssciences" to "Sports Sciences",
            "bsurdu" to "Urdu"
        ),
        "social" to mapOf(
            "bseducation" to "Education",
            "bsir" to "International Relations",
            "bsinternationalrelations" to "International Relations",
            "bspsychology" to "Psychology"
        )
    )

    fun normalizeCompactKey(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "")
    }

    fun isValidDateKey(dateKey: String?): Boolean {
        val clean = dateKey?.trim().orEmpty()
        return ISO_REGEX.matches(clean)
    }

    fun isDateInHoliday(dateKey: String, holiday: HolidayItem): Boolean {
        val cleanDate = dateKey.trim()
        val start = holiday.startDate.trim()
        val end = holiday.endDate.trim().ifBlank { start }
        if (!isValidDateKey(cleanDate) || !isValidDateKey(start) || !isValidDateKey(end)) return false
        if (end < start) return false
        return cleanDate >= start && cleanDate <= end
    }

    /**
     * Computes the exact YYYY-MM-DD date key for a weekday ("Monday".."Friday") in the active week
     * shown by DayStripCard (Mon-Fri of current week, or next week when today is Saturday/Sunday).
     */
    fun dateKeyForTeachingDayInActiveWeek(dayName: String, nowMillis: Long): String {
        val cal = ScheduleClock.getKarachiCalendar(nowMillis)
        val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
        val daysOffsetToMonday = when (dayOfWeek) {
            Calendar.MONDAY -> 0
            Calendar.TUESDAY -> -1
            Calendar.WEDNESDAY -> -2
            Calendar.THURSDAY -> -3
            Calendar.FRIDAY -> -4
            Calendar.SATURDAY -> 2
            Calendar.SUNDAY -> 1
            else -> 0
        }
        cal.add(Calendar.DAY_OF_YEAR, daysOffsetToMonday)
        val offsetFromMonday = when (dayName.trim().lowercase(Locale.US)) {
            "monday" -> 0
            "tuesday" -> 1
            "wednesday" -> 2
            "thursday" -> 3
            "friday" -> 4
            "saturday" -> 5
            "sunday" -> 6
            else -> 0
        }
        cal.add(Calendar.DAY_OF_YEAR, offsetFromMonday)
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    private data class ResolvedClassIdentity(
        val facultyId: String?,
        val facultyName: String?,
        val department: String?,
        val programKeys: Set<String>
    )

    private fun findCatalogProgramMatch(vararg candidates: String?): Pair<Faculty, DegreeProgram>? {
        val keys = candidates.mapNotNull { normalizeCompactKey(it).takeIf { k -> k.isNotEmpty() } }
        if (keys.isEmpty()) return null
        for (fac in DepartmentsData.ALL_FACULTIES) {
            for (prog in fac.programs) {
                val progKeys = setOfNotNull(
                    normalizeCompactKey(prog.code).takeIf { it.isNotEmpty() },
                    normalizeCompactKey(prog.name).takeIf { it.isNotEmpty() },
                    normalizeCompactKey(prog.sheetCode).takeIf { it.isNotEmpty() }
                )
                if (keys.any { it in progKeys }) {
                    return fac to prog
                }
            }
        }
        return null
    }

    private fun inferDepartmentFromProgram(facultyId: String?, vararg programCandidates: String?): String? {
        val facId = facultyId?.trim()?.lowercase(Locale.US) ?: return null
        val fac = DepartmentsData.ALL_FACULTIES.firstOrNull { it.id == facId }
        if (fac != null && fac.departments.size == 1) {
            return fac.departments.first()
        }
        val map = PROGRAM_TO_DEPARTMENT_BY_FACULTY[facId].orEmpty()
        for (cand in programCandidates) {
            val key = normalizeCompactKey(cand)
            if (key.isNotEmpty()) {
                map[key]?.let { return it }
            }
        }
        return null
    }

    private fun resolveFacultyFromDepartmentName(rawDept: String?): Faculty? {
        val clean = rawDept?.trim()?.lowercase(Locale.US)?.removePrefix("department of ")?.trim() ?: return null
        if (clean.isBlank()) return null
        if (clean.contains("computer science") || clean.contains("cs & it") || clean.contains("dcsit")) {
            return DepartmentsData.FACULTY_COMPUTING
        }
        return DepartmentsData.ALL_FACULTIES.firstOrNull { fac ->
            fac.departments.any { it.equals(clean, ignoreCase = true) }
        }
    }

    private fun expandProgramKeys(facultyId: String?, vararg candidates: String?): Set<String> {
        val result = linkedSetOf<String>()
        for (cand in candidates) {
            val key = normalizeCompactKey(cand)
            if (key.isNotEmpty()) result.add(key)
        }
        val facList = if (!facultyId.isNullOrBlank()) {
            listOfNotNull(DepartmentsData.getFacultyByNameOrAlias(facultyId))
        } else {
            DepartmentsData.ALL_FACULTIES
        }
        for (fac in facList) {
            for (prog in fac.programs) {
                val progKeys = setOfNotNull(
                    normalizeCompactKey(prog.code).takeIf { it.isNotEmpty() },
                    normalizeCompactKey(prog.name).takeIf { it.isNotEmpty() },
                    normalizeCompactKey(prog.sheetCode).takeIf { it.isNotEmpty() }
                )
                if (result.any { it in progKeys }) {
                    result.addAll(progKeys)
                }
            }
        }
        return result
    }

    private fun resolveStudentIdentity(
        student: UserProfile.Student?,
        classInfo: ClassInfo?
    ): ResolvedClassIdentity {
        val catalogMatch = findCatalogProgramMatch(
            classInfo?.programCode,
            classInfo?.program,
            student?.programCode,
            student?.programName
        )

        val faculty: Faculty? = DepartmentsData.getFacultyByNameOrAlias(classInfo?.faculty)
            ?: DepartmentsData.getFacultyByNameOrAlias(student?.department)
            ?: resolveFacultyFromDepartmentName(classInfo?.department)
            ?: resolveFacultyFromDepartmentName(student?.department)
            ?: catalogMatch?.first

        val facultyId = faculty?.id
        val facultyName = faculty?.name ?: classInfo?.faculty?.trim()?.takeIf { it.isNotBlank() }

        // Determine actual academic department (not merely the faculty name)
        val rawDeptCandidates = listOfNotNull(
            classInfo?.department?.trim()?.takeIf { it.isNotBlank() },
            student?.department?.trim()?.takeIf {
                it.isNotBlank() && DepartmentsData.getFacultyByNameOrAlias(it) == null
            }
        )
        val resolvedDept = rawDeptCandidates.firstOrNull()?.let { raw ->
            DepartmentsData.normalizeDepartmentName(facultyName ?: facultyId.orEmpty(), raw)
        } ?: inferDepartmentFromProgram(
            facultyId,
            classInfo?.programCode,
            classInfo?.program,
            student?.programCode,
            student?.programName,
            catalogMatch?.second?.code,
            catalogMatch?.second?.name
        )

        val programKeys = expandProgramKeys(
            facultyId,
            classInfo?.programCode,
            classInfo?.program,
            student?.programCode,
            student?.programName,
            catalogMatch?.second?.code,
            catalogMatch?.second?.name
        )

        return ResolvedClassIdentity(
            facultyId = facultyId,
            facultyName = facultyName,
            department = resolvedDept,
            programKeys = programKeys
        )
    }

    private fun resolveClassIdentity(classInfo: ClassInfo?, fallbackLabel: String?): ResolvedClassIdentity {
        if (classInfo != null) {
            return resolveStudentIdentity(student = null, classInfo = classInfo)
        }
        val cleanLabel = fallbackLabel?.trim().orEmpty()
        if (cleanLabel.isBlank()) {
            return ResolvedClassIdentity(null, null, null, emptySet())
        }
        val labelCompact = normalizeCompactKey(cleanLabel)
        // Find longest matching catalog program prefix (e.g. "BSAI 1ST R" -> BSAI, "BS Chemistry 3rd R" -> BS Chemistry)
        val allCatalog = DepartmentsData.ALL_FACULTIES.flatMap { fac ->
            fac.programs.flatMap { prog ->
                listOfNotNull(
                    prog.code.takeIf { it.isNotBlank() }?.let { Triple(fac, prog, normalizeCompactKey(it)) },
                    prog.name.takeIf { it.isNotBlank() }?.let { Triple(fac, prog, normalizeCompactKey(it)) },
                    prog.sheetCode?.takeIf { it.isNotBlank() }?.let { Triple(fac, prog, normalizeCompactKey(it)) }
                )
            }
        }.sortedByDescending { it.third.length }

        val match = allCatalog.firstOrNull { (_, _, key) ->
            key.isNotEmpty() && labelCompact.startsWith(key)
        }
        if (match != null) {
            val (fac, prog, _) = match
            val dept = inferDepartmentFromProgram(fac.id, prog.code, prog.name)
            return ResolvedClassIdentity(
                facultyId = fac.id,
                facultyName = fac.name,
                department = dept,
                programKeys = expandProgramKeys(fac.id, prog.code, prog.name, prog.sheetCode)
            )
        }
        val firstToken = cleanLabel.split(Regex("[\\s\\-]+")).firstOrNull().orEmpty()
        return ResolvedClassIdentity(
            facultyId = null,
            facultyName = null,
            department = null,
            programKeys = setOfNotNull(normalizeCompactKey(firstToken).takeIf { it.isNotEmpty() })
        )
    }

    private fun matchesIdentity(holiday: HolidayItem, identity: ResolvedClassIdentity): Boolean {
        val scope = holiday.parsedScope ?: return false
        if (scope == HolidayScopeType.UNIVERSITY) return true

        val holidayFac = DepartmentsData.getFacultyByNameOrAlias(holiday.facultyId)
            ?: DepartmentsData.getFacultyByNameOrAlias(holiday.facultyName)
        val holidayFacId = holidayFac?.id ?: holiday.facultyId?.trim()?.lowercase(Locale.US).orEmpty()

        val identityFacId = identity.facultyId?.trim()?.lowercase(Locale.US).orEmpty()
        if (holidayFacId.isBlank() || identityFacId.isBlank() || holidayFacId != identityFacId) {
            return false
        }

        if (scope == HolidayScopeType.FACULTY) return true

        if (scope == HolidayScopeType.DEPARTMENT) {
            val rawTargetDept = holiday.department?.trim().orEmpty()
            val rawIdentityDept = identity.department?.trim().orEmpty()
            if (rawTargetDept.isBlank() || rawIdentityDept.isBlank()) return false
            val normTarget = DepartmentsData.normalizeDepartmentName(holidayFac?.name ?: holidayFacId, rawTargetDept)
            val normIdentity = DepartmentsData.normalizeDepartmentName(holidayFac?.name ?: identityFacId, rawIdentityDept)
            return normTarget.equals(normIdentity, ignoreCase = true)
        }

        if (scope == HolidayScopeType.PROGRAM) {
            val targetProgKeys = expandProgramKeys(holidayFacId, holiday.program)
            if (targetProgKeys.isEmpty() || identity.programKeys.isEmpty()) return false
            return targetProgKeys.any { it in identity.programKeys }
        }

        return false
    }

    fun matchesStudent(
        holiday: HolidayItem,
        student: UserProfile.Student?,
        classInfo: ClassInfo?
    ): Boolean {
        if (student == null && classInfo == null) {
            return holiday.parsedScope == HolidayScopeType.UNIVERSITY
        }
        return matchesIdentity(holiday, resolveStudentIdentity(student, classInfo))
    }

    fun matchesClass(
        holiday: HolidayItem,
        classInfo: ClassInfo?,
        fallbackLabel: String? = null
    ): Boolean {
        return matchesIdentity(holiday, resolveClassIdentity(classInfo, fallbackLabel))
    }

    fun findHolidaysForStudentOnDate(
        holidays: List<HolidayItem>,
        student: UserProfile.Student?,
        classInfo: ClassInfo?,
        dateKey: String
    ): List<HolidayItem> {
        if (holidays.isEmpty() || !isValidDateKey(dateKey)) return emptyList()
        return holidays.filter { h ->
            isDateInHoliday(dateKey, h) && matchesStudent(h, student, classInfo)
        }.sortedWith(compareBy<HolidayItem>({ it.startDate }, { it.title }))
    }

    fun findHolidaysForClassOnDate(
        holidays: List<HolidayItem>,
        classInfo: ClassInfo?,
        fallbackLabel: String? = null,
        dateKey: String
    ): List<HolidayItem> {
        if (holidays.isEmpty() || !isValidDateKey(dateKey)) return emptyList()
        return holidays.filter { h ->
            isDateInHoliday(dateKey, h) && matchesClass(h, classInfo, fallbackLabel)
        }.sortedWith(compareBy<HolidayItem>({ it.startDate }, { it.title }))
    }

    /**
     * Filters a teacher's lectures on [dateKey] against active holidays.
     * - If a lecture teaches multiple classes (e.g. BSAI and BSCS) and only BSAI is on holiday,
     *   BSAI is removed from classLabels while BSCS stays visible.
     * - If all classes of a lecture are covered by a holiday, the lecture is omitted completely.
     */
    fun filterTeacherLecturesForDate(
        holidays: List<HolidayItem>,
        lectures: List<TeacherLecture>,
        allClasses: List<ClassInfo>,
        dateKey: String
    ): TeacherDateHolidayResult {
        if (holidays.isEmpty() || lectures.isEmpty() || !isValidDateKey(dateKey)) {
            return TeacherDateHolidayResult(
                visibleLectures = lectures,
                hiddenLectureCount = 0,
                coveringHolidays = emptyList()
            )
        }

        val activeOnDate = holidays.filter { isDateInHoliday(dateKey, it) }
        if (activeOnDate.isEmpty()) {
            return TeacherDateHolidayResult(
                visibleLectures = lectures,
                hiddenLectureCount = 0,
                coveringHolidays = emptyList()
            )
        }

        val classesByLabel = HashMap<String, ClassInfo>(allClasses.size * 2)
        for (cls in allClasses) {
            classesByLabel[cls.label.trim().lowercase(Locale.US)] = cls
            classesByLabel[cls.id.trim().lowercase(Locale.US)] = cls
        }

        val visible = mutableListOf<TeacherLecture>()
        var hiddenCount = 0
        val matchedHolidays = linkedMapOf<String, HolidayItem>()

        for (lecture in lectures) {
            if (lecture.classLabels.isEmpty()) {
                val uniHolidays = activeOnDate.filter { it.parsedScope == HolidayScopeType.UNIVERSITY }
                if (uniHolidays.isNotEmpty()) {
                    hiddenCount++
                    uniHolidays.forEach { matchedHolidays[it.id] = it }
                } else {
                    visible.add(lecture)
                }
                continue
            }

            val remainingLabels = mutableListOf<String>()
            for (rawLabel in lecture.classLabels) {
                val cls = classesByLabel[rawLabel.trim().lowercase(Locale.US)]
                val covering = activeOnDate.filter { matchesClass(it, cls, rawLabel) }
                if (covering.isNotEmpty()) {
                    covering.forEach { matchedHolidays[it.id] = it }
                } else {
                    remainingLabels.add(rawLabel)
                }
            }

            if (remainingLabels.isEmpty()) {
                hiddenCount++
            } else if (remainingLabels.size == lecture.classLabels.size) {
                visible.add(lecture)
            } else {
                visible.add(lecture.copy(classLabels = remainingLabels))
            }
        }

        return TeacherDateHolidayResult(
            visibleLectures = visible,
            hiddenLectureCount = hiddenCount,
            coveringHolidays = matchedHolidays.values.toList()
        )
    }

    /**
     * Returns the first teaching day after the latest active/upcoming holiday ending within 25 days,
     * so notification scheduling automatically extends across multi-day holidays and resumes on the first day back.
     */
    fun latestHolidayResumeDateWithinWindow(
        holidays: List<HolidayItem>,
        todayDateKey: String,
        maxWindowDays: Int = 25
    ): String? {
        if (holidays.isEmpty() || !isValidDateKey(todayDateKey)) return null
        var latestResume: String? = null
        for (h in holidays) {
            val end = h.endDate.trim().ifBlank { h.startDate.trim() }
            if (!isValidDateKey(end) || end < todayDateKey) continue
            val daysUntilEnd = ExamScheduleEngine.calendarDaysBetween(todayDateKey, end)
            if (daysUntilEnd in 0..maxWindowDays) {
                val resume = ExamScheduleEngine.firstClassDayAfter(end) ?: continue
                if (latestResume == null || resume > latestResume) {
                    latestResume = resume
                }
            }
        }
        return latestResume
    }

    fun formatShortDate(dateKey: String): String {
        if (!isValidDateKey(dateKey)) return dateKey
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = KARACHI_TZ }
            val date = parser.parse(dateKey) ?: return dateKey
            val formatter = SimpleDateFormat("EEE, d MMM yyyy", Locale.US).apply { timeZone = KARACHI_TZ }
            formatter.format(date)
        } catch (_: Exception) {
            dateKey
        }
    }

    fun formatHolidayDateRange(holiday: HolidayItem): String {
        val start = holiday.startDate.trim()
        val end = holiday.endDate.trim().ifBlank { start }
        return if (start == end) {
            formatShortDate(start)
        } else {
            "${formatShortDate(start)} to ${formatShortDate(end)}"
        }
    }

    fun formatHolidayScopeCaption(holiday: HolidayItem): String {
        return when (holiday.parsedScope) {
            HolidayScopeType.UNIVERSITY -> "Whole university"
            HolidayScopeType.FACULTY -> {
                val fac = holiday.facultyName?.takeIf { it.isNotBlank() }
                    ?: DepartmentsData.getFacultyByNameOrAlias(holiday.facultyId)?.name
                    ?: holiday.facultyId
                    ?: "Faculty"
                "Faculty of $fac"
            }
            HolidayScopeType.DEPARTMENT -> {
                val dept = holiday.department?.takeIf { it.isNotBlank() } ?: "Department"
                dept
            }
            HolidayScopeType.PROGRAM -> {
                val prog = holiday.program?.takeIf { it.isNotBlank() } ?: "Program"
                prog
            }
            null -> ""
        }
    }
}
