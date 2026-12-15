package com.example.timeback.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        AppClassificationEntity::class,
        AppVisitEntity::class,
        PausedIntervalEntity::class,
        SyncGapEntity::class,
        TimeZoneRuleEntity::class,
        RecapEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
@TypeConverters(TimebackConverters::class)
abstract class TimebackDatabase : RoomDatabase() {
    abstract fun dao(): TimebackDao

    companion object {
        @Volatile
        private var INSTANCE: TimebackDatabase? = null

        fun getInstance(context: Context): TimebackDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TimebackDatabase::class.java,
                    "timeback.db",
                ).build().also { INSTANCE = it }
            }
        }
    }
}
