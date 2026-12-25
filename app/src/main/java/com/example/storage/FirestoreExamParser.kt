package com.example.storage

import com.example.model.ExamClassSchedule
import com.example.model.ExamDateSheet
import com.example.model.ExamPaper
import com.example.util.ExamScheduleEngine
import com.google.firebase.firestore.DocumentSnapshot
import org.json.JSONArray
import org.json.JSONObject

data class FirestoreExamPayload(
    val versionLabel: String,
    val updatedAtMillis: Long,
    val classesContinueDuringExams: Boolean?,
    val sourceFileName: String?,
    val dateSheet: ExamDateSheet,
    val serializedJson: String
) {
    val versionKey: String
        get() {
            val paperCount = dateSheet.classes.sumOf { it.papers.size }
            val classKeyHash = dateSheet.classes
                .map { "${it.program}|${it.semester}|${it.section}|${it.papers.size}" }
                .sorted()
                .joinToString(",")
                .hashCode()
            return "${versionLabel}_${updatedAtMillis}_${dateSheet.classes.size}_${paperCount}_$classKeyHash"
        }
}

/**
 * Safely maps a Firestore examDateSheets/latest document into Android's ExamDateSheet
 * and canonical JSON string. Supports the structured `examData` map written by Ordin Admin
 * as well as legacy `rawJson` documents.
 */
object FirestoreExamParser {

    fun parseSnapshot(snapshot: DocumentSnapshot): FirestoreExamPayload? {
        if (!snapshot.exists()) return null
        val data = snapshot.data ?: return null
        return parseDocumentMap(data)
    }

    fun parseDocumentMap(docData: Map<String, Any?>): FirestoreExamPayload? {
        val topVersionLabel = (docData["version"] as? String)?.trim()?.takeIf { it.isNotBlank() }
        val updatedAtMillis = (docData["updatedAtMillis"] as? Number)?.toLong()
            ?.takeIf { it > 0L }
            ?: (docData["updatedAt"] as? com.google.firebase.Timestamp)?.toDate()?.time
                ?.takeIf { it > 0L }
            ?: 0L
        val sourceFileName = (docData["sourceFileName"] as? String)?.trim()?.takeIf { it.isNotBlank() }
        val classesContinue = docData["classesContinueDuringExams"] as? Boolean

        val rawExamData = docData["examData"] as? Map<*, *>
        if (rawExamData != null) {
            val parsedSheet = parseExamDataMap(rawExamData) ?: return null
            val serialized = serializeExamDateSheet(parsedSheet)
            val validation = ExamScheduleEngine.parseAndValidateJson(serialized)
            if (!validation.isValid || validation.dateSheet == null) return null

            val versionLabel = topVersionLabel ?: "Exam V${validation.dateSheet.version}"
            return FirestoreExamPayload(
                versionLabel = versionLabel,
                updatedAtMillis = updatedAtMillis,
                classesContinueDuringExams = classesContinue,
                sourceFileName = sourceFileName,
                dateSheet = validation.dateSheet,
                serializedJson = serialized
            )
        }

        // Legacy fallback if an older document only stored rawJson
        val rawJson = (docData["rawJson"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val validation = ExamScheduleEngine.parseAndValidateJson(rawJson)
        if (!validation.isValid || validation.dateSheet == null) return null

        val versionLabel = topVersionLabel ?: "Exam V${validation.dateSheet.version}"
        return FirestoreExamPayload(
            versionLabel = versionLabel,
            updatedAtMillis = updatedAtMillis,
            classesContinueDuringExams = classesContinue,
            sourceFileName = sourceFileName,
            dateSheet = validation.dateSheet,
            serializedJson = rawJson
        )
    }

    private fun parseExamDataMap(rawExamData: Map<*, *>): ExamDateSheet? {
        val title = (rawExamData["title"] as? String)?.trim()?.takeIf { it.isNotBlank() }
            ?: "Exam Date Sheet"
        val version = (rawExamData["version"] as? Number)?.toInt()
            ?: (rawExamData["version"] as? String)?.toIntOrNull()
            ?: 1

        val rawClasses = rawExamData["classes"] as? List<*> ?: return null
        val classes = rawClasses.mapNotNull { entry ->
            val clsMap = entry as? Map<*, *> ?: return@mapNotNull null
            val program = (clsMap["program"] as? String)?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val semester = (clsMap["semester"] as? String)?.trim()?.takeIf { it.isNotBlank() }
                ?: (clsMap["semester"] as? Number)?.toInt()?.toString()
                ?: return@mapNotNull null
            val section = (clsMap["section"] as? String)?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
                ?: "R"
            val room = (clsMap["room"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: "TBA"

            val rawPapers = clsMap["papers"] as? List<*> ?: return@mapNotNull null
            val papers = rawPapers.mapNotNull { paperEntry ->
                val pMap = paperEntry as? Map<*, *> ?: return@mapNotNull null
                val date = (pMap["date"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val start = (pMap["start"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val end = (pMap["end"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val code = (pMap["code"] as? String)?.trim().orEmpty()
                val paperTitle = (pMap["title"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val teacher = (pMap["teacher"] as? String)?.trim().orEmpty()
                val starred = (pMap["starred"] as? Boolean) ?: false

                val paperRoom = (pMap["room"] as? String)?.trim()?.takeIf { it.isNotBlank() }
                val note = (pMap["note"] as? String)?.trim()?.takeIf { it.isNotBlank() }

                ExamPaper(
                    date = date,
                    start = start,
                    end = end,
                    code = code,
                    title = paperTitle,
                    teacher = teacher,
                    starred = starred,
                    room = paperRoom,
                    note = note
                )
            }
            if (papers.isEmpty()) return@mapNotNull null
            val faculty = (clsMap["faculty"] as? String)?.trim()?.takeIf { it.isNotBlank() }
            val department = (clsMap["department"] as? String)?.trim()?.takeIf { it.isNotBlank() }

            ExamClassSchedule(
                program = program,
                semester = semester,
                section = section,
                room = room,
                papers = papers,
                faculty = faculty,
                department = department
            )
        }

        if (classes.isEmpty()) return null
        return ExamDateSheet(
            title = title,
            version = version,
            classes = classes
        )
    }

    fun serializeExamDateSheet(sheet: ExamDateSheet): String {
        val root = JSONObject()
        root.put("title", sheet.title)
        root.put("version", sheet.version)

        val classesArray = JSONArray()
        for (cls in sheet.classes) {
            val clsObj = JSONObject()
            clsObj.put("program", cls.program)
            clsObj.put("semester", cls.semester)
            clsObj.put("section", cls.section)
            clsObj.put("room", cls.room)
            if (!cls.faculty.isNullOrBlank()) clsObj.put("faculty", cls.faculty)
            if (!cls.department.isNullOrBlank()) clsObj.put("department", cls.department)

            val papersArray = JSONArray()
            for (paper in cls.papers) {
                val pObj = JSONObject()
                pObj.put("date", paper.date)
                pObj.put("start", paper.start)
                pObj.put("end", paper.end)
                pObj.put("code", paper.code)
                pObj.put("title", paper.title)
                pObj.put("teacher", paper.teacher)
                pObj.put("starred", paper.starred)
                if (!paper.room.isNullOrBlank()) pObj.put("room", paper.room)
                if (!paper.note.isNullOrBlank()) pObj.put("note", paper.note)
                papersArray.put(pObj)
            }
            clsObj.put("papers", papersArray)
            classesArray.put(clsObj)
        }
        root.put("classes", classesArray)
        return root.toString()
    }
}
