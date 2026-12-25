package com.example.storage.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TimetableCacheDao {

    @Query("SELECT * FROM timetable_meta WHERE id = :id LIMIT 1")
    fun observeMeta(id: Int = TimetableMetaEntity.SINGLETON_ID): Flow<TimetableMetaEntity?>

    @Query("SELECT * FROM timetable_time_slots ORDER BY position ASC")
    fun observeTimeSlots(): Flow<List<TimeSlotEntity>>

    @Query("SELECT * FROM timetable_classes ORDER BY sortOrder ASC")
    fun observeClasses(): Flow<List<ClassEntity>>

    @Query("SELECT * FROM timetable_lectures ORDER BY sortOrder ASC")
    fun observeAllLectures(): Flow<List<LectureEntity>>

    @Query("SELECT * FROM timetable_lectures WHERE classId = :classId ORDER BY sortOrder ASC")
    fun observeLecturesForClass(classId: String): Flow<List<LectureEntity>>

    @Query("SELECT * FROM timetable_lectures WHERE classId = :classId AND day = :day ORDER BY sortOrder ASC")
    fun observeLecturesForClassDay(classId: String, day: String): Flow<List<LectureEntity>>

    @Query("SELECT * FROM timetable_lectures WHERE teacherKey = :teacherKey ORDER BY sortOrder ASC")
    fun observeLecturesForTeacher(teacherKey: String): Flow<List<LectureEntity>>

    @Query("SELECT * FROM timetable_lectures WHERE teacherKey = :teacherKey AND day = :day ORDER BY sortOrder ASC")
    fun observeLecturesForTeacherDay(teacherKey: String, day: String): Flow<List<LectureEntity>>

    @Query("SELECT COUNT(*) FROM timetable_classes")
    fun observeClassCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM timetable_lectures")
    fun observeLectureCount(): Flow<Int>

    @Query("SELECT * FROM timetable_meta WHERE id = :id LIMIT 1")
    suspend fun getMeta(id: Int = TimetableMetaEntity.SINGLETON_ID): TimetableMetaEntity?

    @Query("SELECT * FROM timetable_time_slots ORDER BY position ASC")
    suspend fun getTimeSlots(): List<TimeSlotEntity>

    @Query("SELECT * FROM timetable_classes ORDER BY sortOrder ASC")
    suspend fun getClasses(): List<ClassEntity>

    @Query("SELECT * FROM timetable_lectures ORDER BY sortOrder ASC")
    suspend fun getAllLectures(): List<LectureEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMeta(meta: TimetableMetaEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTimeSlots(slots: List<TimeSlotEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClasses(classes: List<ClassEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLectures(lectures: List<LectureEntity>)

    @Query("DELETE FROM timetable_meta")
    suspend fun clearMeta()

    @Query("DELETE FROM timetable_time_slots")
    suspend fun clearTimeSlots()

    @Query("DELETE FROM timetable_classes")
    suspend fun clearClasses()

    @Query("DELETE FROM timetable_lectures")
    suspend fun clearLectures()

    @Transaction
    suspend fun clearAll() {
        clearLectures()
        clearClasses()
        clearTimeSlots()
        clearMeta()
    }

    @Transaction
    suspend fun replaceSnapshot(
        meta: TimetableMetaEntity,
        timeSlots: List<TimeSlotEntity>,
        classes: List<ClassEntity>,
        lectures: List<LectureEntity>
    ) {
        clearLectures()
        clearClasses()
        clearTimeSlots()
        clearMeta()
        insertMeta(meta)
        if (timeSlots.isNotEmpty()) {
            insertTimeSlots(timeSlots)
        }
        if (classes.isNotEmpty()) {
            insertClasses(classes)
        }
        if (lectures.isNotEmpty()) {
            insertLectures(lectures)
        }
    }
}
