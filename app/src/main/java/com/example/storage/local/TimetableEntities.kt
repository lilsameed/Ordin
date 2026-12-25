package com.example.storage.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "timetable_meta")
data class TimetableMetaEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val version: String,
    val sheetName: String,
    val department: String,
    val source: String?,
    val note: String?,
    val daysCsv: String,
    val contentHash: String,
    val isLiveSource: Boolean,
    val cachedAtMillis: Long
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}

@Entity(tableName = "timetable_time_slots")
data class TimeSlotEntity(
    @PrimaryKey val position: Int,
    val start: String,
    val end: String
)

@Entity(tableName = "timetable_classes")
data class ClassEntity(
    @PrimaryKey val id: String,
    val label: String,
    val programCode: String,
    val program: String,
    val semester: Int,
    val shift: String,
    val section: String?,
    val faculty: String? = null,
    val department: String? = null,
    val sortOrder: Int
)

@Entity(
    tableName = "timetable_lectures",
    indices = [
        Index(value = ["classId", "day"]),
        Index(value = ["teacherKey", "day"])
    ]
)
data class LectureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val classId: String,
    val classLabel: String,
    val day: String,
    val start: String,
    val end: String,
    val subject: String,
    val code: String?,
    val type: String?,
    val frequency: String? = null,
    val teacher: String?,
    val teacherKey: String?,
    val room: String?,
    val note: String? = null,
    val raw: String?,
    val sortOrder: Int
)

data class OfflineCacheInfo(
    val isAvailable: Boolean = false,
    val version: String = "",
    val classCount: Int = 0,
    val lectureCount: Int = 0,
    val isLiveSource: Boolean = false,
    val cachedAtMillis: Long = 0L
)
