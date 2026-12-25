package com.example.storage.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        TimetableMetaEntity::class,
        TimeSlotEntity::class,
        ClassEntity::class,
        LectureEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class TimetableDatabase : RoomDatabase() {

    abstract fun timetableCacheDao(): TimetableCacheDao

    companion object {
        private const val DATABASE_NAME = "ordin_timetable_cache.db"

        @Volatile
        private var instance: TimetableDatabase? = null

        fun getInstance(context: Context): TimetableDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TimetableDatabase::class.java,
                    DATABASE_NAME
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
