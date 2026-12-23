package com.example.timeback.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AppClassificationEntity::class,
        AppVisitEntity::class,
        PausedIntervalEntity::class,
        SyncGapEntity::class,
        TimeZoneRuleEntity::class,
        RecapEntity::class,
        SocialLockWindowEntity::class,
        SocialLockEventEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
@TypeConverters(TimebackConverters::class)
abstract class TimebackDatabase : RoomDatabase() {
    abstract fun dao(): TimebackDao

    companion object {
        @Volatile
        private var INSTANCE: TimebackDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS social_lock_windows (
                        id TEXT NOT NULL PRIMARY KEY,
                        packageName TEXT NOT NULL,
                        startMs INTEGER NOT NULL,
                        endMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_social_lock_windows_startMs ON social_lock_windows(startMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_social_lock_windows_endMs ON social_lock_windows(endMs)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS social_lock_events (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        packageName TEXT NOT NULL,
                        eventType TEXT NOT NULL,
                        timestampMs INTEGER NOT NULL,
                        selectedMinutes INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_social_lock_events_timestampMs ON social_lock_events(timestampMs)")
            }
        }

        fun getInstance(context: Context): TimebackDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TimebackDatabase::class.java,
                    "timeback.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
