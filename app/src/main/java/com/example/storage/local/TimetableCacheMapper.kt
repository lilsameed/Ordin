package com.example.storage.local

import com.example.model.ClassInfo
import com.example.model.Lecture
import com.example.model.MetaData
import com.example.model.TimeSlot
import com.example.model.TimetableData

data class TimetableSnapshotEntities(
    val meta: TimetableMetaEntity,
    val timeSlots: List<TimeSlotEntity>,
    val classes: List<ClassEntity>,
    val lectures: List<LectureEntity>
)

object TimetableCacheMapper {

    private val defaultDays = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday")

    fun toEntities(
        data: TimetableData,
        contentHash: String,
        isLiveSource: Boolean,
        cachedAtMillis: Long
    ): TimetableSnapshotEntities {
        val daysList = data.days.ifEmpty { defaultDays }
        val metaEntity = TimetableMetaEntity(
            id = TimetableMetaEntity.SINGLETON_ID,
            version = data.meta.version,
            sheetName = data.meta.sheetName,
            department = data.meta.department,
            source = data.meta.source,
            note = data.meta.note,
            daysCsv = daysList.joinToString(","),
            contentHash = contentHash,
            isLiveSource = isLiveSource,
            cachedAtMillis = cachedAtMillis
        )

        val timeSlotEntities = data.timeSlots.mapIndexed { index, slot ->
            TimeSlotEntity(
                position = index,
                start = slot.start,
                end = slot.end
            )
        }

        val classLabelById = data.classes.associate { it.id to it.label }
        val classEntities = data.classes.mapIndexed { index, info ->
            ClassEntity(
                id = info.id,
                label = info.label,
                programCode = info.programCode,
                program = info.program,
                semester = info.semester,
                shift = info.shift,
                section = info.section,
                faculty = info.faculty,
                department = info.department,
                sortOrder = index
            )
        }

        val lectureEntities = mutableListOf<LectureEntity>()
        var order = 0
        for ((classId, dayMap) in data.timetable) {
            val classLabel = classLabelById[classId] ?: classId
            for ((day, lectures) in dayMap) {
                for (lecture in lectures) {
                    lectureEntities.add(
                        LectureEntity(
                            classId = classId,
                            classLabel = classLabel,
                            day = day,
                            start = lecture.start,
                            end = lecture.end,
                            subject = lecture.subject,
                            code = lecture.code,
                            type = lecture.type,
                            frequency = lecture.frequency,
                            teacher = lecture.teacher,
                            teacherKey = lecture.teacherKey,
                            room = lecture.room,
                            note = lecture.note,
                            raw = lecture.raw,
                            sortOrder = order++
                        )
                    )
                }
            }
        }

        return TimetableSnapshotEntities(
            meta = metaEntity,
            timeSlots = timeSlotEntities,
            classes = classEntities,
            lectures = lectureEntities
        )
    }

    fun toTimetableData(
        meta: TimetableMetaEntity,
        timeSlots: List<TimeSlotEntity>,
        classes: List<ClassEntity>,
        lectures: List<LectureEntity>
    ): TimetableData {
        val days = meta.daysCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { defaultDays }

        val domainClasses = classes
            .sortedBy { it.sortOrder }
            .map { entity ->
                ClassInfo(
                    id = entity.id,
                    label = entity.label,
                    programCode = entity.programCode,
                    program = entity.program,
                    semester = entity.semester,
                    shift = entity.shift,
                    section = entity.section,
                    faculty = entity.faculty,
                    department = entity.department
                )
            }

        val domainTimeSlots = timeSlots
            .sortedBy { it.position }
            .map { TimeSlot(start = it.start, end = it.end) }

        val timetableMap = LinkedHashMap<String, LinkedHashMap<String, MutableList<Lecture>>>()
        for (classInfo in domainClasses) {
            val dayMap = LinkedHashMap<String, MutableList<Lecture>>()
            for (day in days) {
                dayMap[day] = mutableListOf()
            }
            timetableMap[classInfo.id] = dayMap
        }

        for (entity in lectures.sortedBy { it.sortOrder }) {
            val dayMap = timetableMap.getOrPut(entity.classId) {
                LinkedHashMap<String, MutableList<Lecture>>().apply {
                    for (day in days) {
                        put(day, mutableListOf())
                    }
                }
            }
            val dayLectures = dayMap.getOrPut(entity.day) { mutableListOf() }
            dayLectures.add(entity.toDomainLecture())
        }

        return TimetableData(
            meta = MetaData(
                version = meta.version,
                sheetName = meta.sheetName,
                department = meta.department,
                source = meta.source,
                note = meta.note
            ),
            timeSlots = domainTimeSlots,
            days = days,
            classes = domainClasses,
            timetable = timetableMap.mapValues { (_, dayMap) ->
                dayMap.mapValues { (_, list) -> list.toList() }
            }
        )
    }

    fun LectureEntity.toDomainLecture(): Lecture = Lecture(
        start = start,
        end = end,
        subject = subject,
        code = code,
        type = type,
        frequency = frequency,
        teacher = teacher,
        teacherKey = teacherKey,
        room = room,
        note = note,
        raw = raw
    )
}
