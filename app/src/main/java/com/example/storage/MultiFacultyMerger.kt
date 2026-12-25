package com.example.storage

import com.example.model.ClassInfo
import com.example.model.ExamClassSchedule
import com.example.model.ExamDateSheet
import com.example.model.Lecture
import com.example.model.MetaData
import com.example.model.TimeSlot
import com.example.model.TimetableData

/**
 * Merges separate per-faculty Firestore documents (plus legacy CS & IT fallback for Computing)
 * into a single unified TimetableData or ExamDateSheet for the Android app.
 */
object MultiFacultyMerger {

    val FACULTY_IDS = listOf("computing", "sciences", "management", "arts", "social")

    private val DAY_ORDER = listOf(
        "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"
    )

    fun wrapLegacyTimetableAsComputing(payload: FirestoreTimetablePayload): FirestoreTimetablePayload {
        val td = payload.timetableData
        val updatedClasses = td.classes.map { cls ->
            if (cls.faculty.isNullOrBlank()) {
                cls.copy(
                    faculty = "Computing",
                    department = "Computer Science & Information Technology"
                )
            } else {
                cls
            }
        }
        return payload.copy(
            timetableData = td.copy(
                meta = td.meta.copy(
                    faculty = "Computing",
                    department = td.meta.department.ifBlank { "Computer Science & Information Technology" }
                ),
                classes = updatedClasses
            )
        )
    }

    fun mergeTimetablePayloads(
        facultyPayloads: Map<String, FirestoreTimetablePayload>,
        legacyComputing: FirestoreTimetablePayload?
    ): FirestoreTimetablePayload? {
        val effective = LinkedHashMap<String, FirestoreTimetablePayload>()
        for (id in FACULTY_IDS) {
            val p = facultyPayloads[id]
            if (p != null) {
                effective[id] = p
            } else if (id == "computing" && legacyComputing != null) {
                effective[id] = wrapLegacyTimetableAsComputing(legacyComputing)
            }
        }
        if (effective.isEmpty()) return null

        // Single faculty fast-path keeps exact version & class IDs intact
        if (effective.size == 1) {
            return effective.values.first()
        }

        val usedIds = HashSet<String>()
        val mergedClasses = ArrayList<ClassInfo>()
        val mergedTimetable = LinkedHashMap<String, Map<String, List<Lecture>>>()
        val daysSet = HashSet<String>()
        val slotsMap = LinkedHashMap<String, TimeSlot>()
        var latestMillis = 0L
        val versionParts = ArrayList<String>()

        for ((facId, payload) in effective) {
            if (payload.updatedAtMillis > latestMillis) latestMillis = payload.updatedAtMillis
            versionParts.add("$facId:${payload.version}")

            val td = payload.timetableData
            daysSet.addAll(td.days)
            for (slot in td.timeSlots) {
                slotsMap["${slot.start}-${slot.end}"] = slot
            }

            for (cls in td.classes) {
                val finalId = if (usedIds.add(cls.id)) cls.id else "${facId}_${cls.id}".also { usedIds.add(it) }
                val finalCls = if (finalId == cls.id) cls else cls.copy(id = finalId)
                mergedClasses.add(finalCls)
                val dayMap = td.timetable[cls.id] ?: emptyMap()
                mergedTimetable[finalId] = dayMap
            }
        }

        val orderedDays = DAY_ORDER.filter { it in daysSet }.ifEmpty {
            listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday")
        }
        val sortedSlots = slotsMap.values.sortedBy { it.start }
        val combinedVersion = if (effective.size == 1) {
            effective.values.first().version
        } else {
            versionParts.joinToString(" | ")
        }

        return FirestoreTimetablePayload(
            version = combinedVersion,
            updatedAtMillis = latestMillis,
            sourceFileName = "Multi-Faculty (${effective.size})",
            timetableData = TimetableData(
                meta = MetaData(
                    version = "${effective.size} faculties",
                    sheetName = "Ordin Timetable",
                    department = "${effective.size} faculties",
                    faculty = "Multiple Faculties",
                    source = "Firebase Firestore"
                ),
                timeSlots = sortedSlots,
                days = orderedDays,
                classes = mergedClasses,
                timetable = mergedTimetable
            )
        )
    }

    fun mergeExamPayloads(
        facultyPayloads: Map<String, FirestoreExamPayload>,
        legacyComputing: FirestoreExamPayload?
    ): FirestoreExamPayload? {
        val effective = LinkedHashMap<String, FirestoreExamPayload>()
        for (id in FACULTY_IDS) {
            val p = facultyPayloads[id]
            if (p != null) {
                effective[id] = p
            } else if (id == "computing" && legacyComputing != null) {
                val wrappedClasses = legacyComputing.dateSheet.classes.map { cls ->
                    if (cls.faculty.isNullOrBlank()) {
                        cls.copy(
                            faculty = "Computing",
                            department = cls.department ?: "Computer Science & Information Technology"
                        )
                    } else {
                        cls
                    }
                }
                effective[id] = legacyComputing.copy(
                    dateSheet = legacyComputing.dateSheet.copy(classes = wrappedClasses)
                )
            }
        }
        if (effective.isEmpty()) return null

        if (effective.size == 1) {
            return effective.values.first()
        }

        val mergedClasses = ArrayList<ExamClassSchedule>()
        var latestMillis = 0L
        var maxVersion = 1
        var classesContinue: Boolean? = null
        val versionParts = ArrayList<String>()

        for ((facId, payload) in effective) {
            if (payload.updatedAtMillis > latestMillis) latestMillis = payload.updatedAtMillis
            if (payload.dateSheet.version > maxVersion) maxVersion = payload.dateSheet.version
            if (payload.classesContinueDuringExams == true) classesContinue = true
            else if (classesContinue == null && payload.classesContinueDuringExams != null) {
                classesContinue = payload.classesContinueDuringExams
            }
            versionParts.add("$facId:${payload.versionLabel}")
            mergedClasses.addAll(payload.dateSheet.classes)
        }

        val combinedSheet = ExamDateSheet(
            title = "Ordin Exam Date Sheets (${effective.size} faculties)",
            version = maxVersion,
            classes = mergedClasses
        )
        val serialized = FirestoreExamParser.serializeExamDateSheet(combinedSheet)

        return FirestoreExamPayload(
            versionLabel = versionParts.joinToString(" | "),
            updatedAtMillis = latestMillis,
            classesContinueDuringExams = classesContinue,
            sourceFileName = "Multi-Faculty (${effective.size})",
            dateSheet = combinedSheet,
            serializedJson = serialized
        )
    }
}
