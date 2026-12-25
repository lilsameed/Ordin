package com.example.storage

import com.example.data.DepartmentsData
import com.example.model.ClassInfo
import com.example.model.Lecture
import com.example.model.MetaData
import com.example.model.TimeSlot
import com.example.model.TimetableData
import com.example.parser.TeacherNormalizer
import com.google.firebase.firestore.DocumentSnapshot

data class FirestoreTimetablePayload(
    val version: String,
    val updatedAtMillis: Long,
    val sourceFileName: String?,
    val timetableData: TimetableData
)

/**
 * Safely maps a Firestore timetableVersions/latest document into Android's TimetableData.
 * Uses defensive Number/Map conversions so Firestore Long/Double values or optional nulls
 * never trigger runtime ClassCastException crashes.
 */
object FirestoreTimetableParser {

    private val defaultDays = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday")

    fun parseSnapshot(snapshot: DocumentSnapshot): FirestoreTimetablePayload? {
        if (!snapshot.exists()) return null
        val data = snapshot.data ?: return null
        return parseDocumentMap(data)
    }

    fun parseDocumentMap(docData: Map<String, Any?>): FirestoreTimetablePayload? {
        val rawTimetable = docData["timetableData"] as? Map<*, *> ?: return null

        val topVersion = (docData["version"] as? String)?.trim()?.takeIf { it.isNotBlank() }
        val updatedAtMillis = (docData["updatedAtMillis"] as? Number)?.toLong()
            ?.takeIf { it > 0L }
            ?: (docData["updatedAt"] as? com.google.firebase.Timestamp)?.toDate()?.time
                ?.takeIf { it > 0L }
            ?: 0L
        val sourceFileName = (docData["sourceFileName"] as? String)?.trim()?.takeIf { it.isNotBlank() }

        val topFacultyName = (docData["facultyName"] as? String)?.trim()?.takeIf { it.isNotBlank() }

        val rawMeta = rawTimetable["meta"] as? Map<*, *>
        val metaVersion = topVersion
            ?: (rawMeta?.get("version") as? String)?.trim()?.takeIf { it.isNotBlank() }
            ?: "V1.0"
        val metaSheetName = (rawMeta?.get("sheetName") as? String)?.trim()?.takeIf { it.isNotBlank() }
            ?: "Timetable ($metaVersion)"
        val metaFaculty = (rawMeta?.get("faculty") as? String)?.trim()?.takeIf { it.isNotBlank() }
            ?: topFacultyName
        val metaDepartment = (rawMeta?.get("department") as? String)?.trim()?.takeIf { it.isNotBlank() }
            ?: topFacultyName
            ?: "Department of Computer Science & IT"
        val metaSource = (rawMeta?.get("source") as? String)?.trim()?.takeIf { it.isNotBlank() }
            ?: sourceFileName
            ?: "Firebase Firestore"
        val metaNote = (rawMeta?.get("note") as? String)?.trim()?.takeIf { it.isNotBlank() }

        val meta = MetaData(
            version = metaVersion,
            sheetName = metaSheetName,
            department = metaDepartment,
            faculty = metaFaculty,
            source = metaSource,
            note = metaNote
        )

        val timeSlots = (rawTimetable["timeSlots"] as? List<*>)
            .orEmpty()
            .mapNotNull { entry ->
                val map = entry as? Map<*, *> ?: return@mapNotNull null
                val start = (map["start"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val end = (map["end"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                TimeSlot(start = start, end = end)
            }

        val days = (rawTimetable["days"] as? List<*>)
            .orEmpty()
            .mapNotNull { (it as? String)?.trim()?.takeIf { d -> d.isNotBlank() } }
            .ifEmpty { defaultDays }

        val classes = (rawTimetable["classes"] as? List<*>)
            .orEmpty()
            .mapNotNull { entry ->
                val map = entry as? Map<*, *> ?: return@mapNotNull null
                val id = (map["id"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val label = (map["label"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: id
                val programCode = (map["programCode"] as? String)?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
                    ?: id.substringBefore("-").uppercase()
                val program = (map["program"] as? String)?.trim()?.takeIf { it.isNotBlank() }
                    ?: DepartmentsData.getProgramName(programCode)
                val semester = (map["semester"] as? Number)?.toInt()
                    ?: (map["semester"] as? String)?.toIntOrNull()
                    ?: return@mapNotNull null
                val shift = (map["shift"] as? String)?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
                    ?: if (id.contains("-SS", ignoreCase = true)) "second" else "regular"
                val section = (map["section"] as? String)?.trim()?.takeIf { it.isNotBlank() }

                val faculty = (map["faculty"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: metaFaculty
                val department = (map["department"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: metaDepartment

                ClassInfo(
                    id = id,
                    label = label,
                    programCode = programCode,
                    program = program,
                    semester = semester,
                    shift = shift,
                    section = section,
                    faculty = faculty,
                    department = department
                )
            }

        if (classes.isEmpty()) return null

        val rawGrid = rawTimetable["timetable"] as? Map<*, *> ?: return null
        val timetableMap = LinkedHashMap<String, Map<String, List<Lecture>>>()

        for (classInfo in classes) {
            val rawClassDays = (rawGrid[classInfo.id] as? Map<*, *>)
                ?: rawGrid.entries.firstOrNull { (k, _) ->
                    (k as? String)?.trim()?.equals(classInfo.id, ignoreCase = true) == true
                }?.value as? Map<*, *>
            val daySchedule = LinkedHashMap<String, List<Lecture>>()
            for (day in days) {
                val rawLectures = (rawClassDays?.get(day) as? List<*>)
                    ?: (rawClassDays?.entries?.firstOrNull { (k, _) ->
                        (k as? String)?.trim()?.equals(day, ignoreCase = true) == true
                    }?.value as? List<*>)
                    ?: emptyList<Any?>()
                val lectures = rawLectures.mapNotNull { item -> parseLectureMap(item as? Map<*, *>) }
                daySchedule[day] = lectures
            }
            timetableMap[classInfo.id] = daySchedule
        }

        val timetableData = TimetableData(
            meta = meta,
            timeSlots = timeSlots,
            days = days,
            classes = classes,
            timetable = timetableMap
        )

        return FirestoreTimetablePayload(
            version = metaVersion,
            updatedAtMillis = updatedAtMillis,
            sourceFileName = sourceFileName,
            timetableData = timetableData
        )
    }

    private fun parseLectureMap(map: Map<*, *>?): Lecture? {
        if (map == null) return null
        val start = (map["start"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val end = (map["end"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val subject = (map["subject"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return null

        val code = (map["code"] as? String)?.trim()?.takeIf { it.isNotBlank() }
        val type = (map["type"] as? String)?.trim()?.takeIf { it.isNotBlank() }
        val rawTeacher = (map["teacher"] as? String)?.trim()?.takeIf { it.isNotBlank() }
        val normalizedTeacher = TeacherNormalizer.normalizeTeacher(rawTeacher) ?: rawTeacher
        val teacherKey = (map["teacherKey"] as? String)?.trim()?.takeIf { it.isNotBlank() }
            ?: TeacherNormalizer.getTeacherKey(normalizedTeacher)
        val room = (map["room"] as? String)?.trim()?.takeIf { it.isNotBlank() }
        val frequency = (map["frequency"] as? String)?.trim()?.takeIf { it.isNotBlank() }
        val note = (map["note"] as? String)?.trim()?.takeIf { it.isNotBlank() }
        val raw = (map["raw"] as? String)?.trim()?.takeIf { it.isNotBlank() }

        return Lecture(
            start = start,
            end = end,
            subject = subject,
            code = code,
            type = type,
            frequency = frequency,
            teacher = normalizedTeacher,
            teacherKey = teacherKey,
            room = room,
            note = note,
            raw = raw
        )
    }
}
