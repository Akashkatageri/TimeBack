package com.example.timeback.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.TypeConverter
import com.example.timeback.domain.AppLabel
import com.example.timeback.domain.GapReason
import com.example.timeback.domain.LockEventType
import com.example.timeback.domain.RecapKind
import kotlinx.coroutines.flow.Flow
import kotlin.math.abs

class TimebackConverters {
    @TypeConverter
    fun fromAppLabel(value: AppLabel): String = value.name

    @TypeConverter
    fun toAppLabel(value: String): AppLabel = AppLabel.valueOf(value)

    @TypeConverter
    fun fromGapReason(value: GapReason): String = value.name

    @TypeConverter
    fun toGapReason(value: String): GapReason = GapReason.valueOf(value)

    @TypeConverter
    fun fromRecapKind(value: RecapKind): String = value.name

    @TypeConverter
    fun toRecapKind(value: String): RecapKind = RecapKind.valueOf(value)

    @TypeConverter
    fun fromLockEventType(value: LockEventType): String = value.name

    @TypeConverter
    fun toLockEventType(value: String): LockEventType = LockEventType.valueOf(value)
}

@Dao
interface TimebackDao {

    // App classifications
    @Query("SELECT * FROM app_classifications ORDER BY displayName ASC")
    fun observeApps(): Flow<List<AppClassificationEntity>>

    @Query("SELECT * FROM app_classifications")
    suspend fun getAllApps(): List<AppClassificationEntity>

    @Query("SELECT * FROM app_classifications WHERE packageName = :packageName")
    suspend fun getApp(packageName: String): AppClassificationEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAppsIgnore(apps: List<AppClassificationEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertApp(app: AppClassificationEntity)

    @Query("UPDATE app_classifications SET label = :label, labelUpdatedAtMs = :updatedAtMs WHERE packageName = :packageName")
    suspend fun updateAppLabel(packageName: String, label: AppLabel, updatedAtMs: Long)

    // Visits
    @Query("SELECT * FROM app_visits ORDER BY startMs ASC")
    fun observeAllVisits(): Flow<List<AppVisitEntity>>

    @Query("SELECT * FROM app_visits ORDER BY startMs ASC")
    suspend fun getAllVisits(): List<AppVisitEntity>

    @Query("SELECT * FROM app_visits WHERE reportingDate = :date ORDER BY startMs ASC")
    suspend fun getVisitsForDate(date: String): List<AppVisitEntity>

    @Query("SELECT * FROM app_visits WHERE reportingDate >= :startDate AND reportingDate <= :endDate ORDER BY startMs ASC")
    suspend fun getVisitsInDateRange(startDate: String, endDate: String): List<AppVisitEntity>

    @Query("SELECT * FROM app_visits WHERE startMs >= :windowStartMs AND startMs <= :windowEndMs")
    suspend fun getVisitsStartingInWindow(windowStartMs: Long, windowEndMs: Long): List<AppVisitEntity>

    @Query("DELETE FROM app_visits WHERE startMs >= :windowStartMs AND startMs <= :windowEndMs")
    suspend fun deleteVisitsStartingInWindow(windowStartMs: Long, windowEndMs: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVisits(visits: List<AppVisitEntity>)

    @Query("UPDATE app_visits SET sessionOverrideLabel = :overrideLabel WHERE id = :visitId")
    suspend fun updateVisitOverride(visitId: String, overrideLabel: AppLabel?)

    @Query("UPDATE app_visits SET appliedAppLabel = :newLabel WHERE packageName = :packageName")
    suspend fun updateRetainedVisitsAppliedLabel(packageName: String, newLabel: AppLabel)

    /**
     * Transactionally replaces all visits in [windowStartMs, windowEndMs] while preserving any
     * existing session overrides and prior applied app labels for matching continuous intervals.
     */
    @Transaction
    suspend fun replaceWindowVisitsPreservingOverrides(
        windowStartMs: Long,
        windowEndMs: Long,
        recomputedVisits: List<AppVisitEntity>,
        currentAppLabels: Map<String, AppLabel>,
    ) {
        val existing = getVisitsStartingInWindow(windowStartMs, windowEndMs)
        val matchedExistingIds = mutableSetOf<String>()

        val merged = recomputedVisits
            .filter { it.startMs in windowStartMs..windowEndMs }
            .map { fresh ->
                val prior = existing.firstOrNull { old ->
                    old.id !in matchedExistingIds &&
                        old.packageName == fresh.packageName &&
                        old.reportingDate == fresh.reportingDate &&
                        abs(old.startMs - fresh.startMs) <= 5_000L
                }
                if (prior != null) {
                    matchedExistingIds.add(prior.id)
                    fresh.copy(
                        appliedAppLabel = prior.appliedAppLabel,
                        sessionOverrideLabel = prior.sessionOverrideLabel,
                    )
                } else {
                    fresh.copy(
                        appliedAppLabel = currentAppLabels[fresh.packageName] ?: AppLabel.UNCLASSIFIED,
                        sessionOverrideLabel = null,
                    )
                }
            }

        deleteVisitsStartingInWindow(windowStartMs, windowEndMs)
        if (merged.isNotEmpty()) {
            upsertVisits(merged)
        }
    }

    // Paused intervals
    @Query("SELECT * FROM paused_intervals ORDER BY startMs ASC")
    suspend fun getAllPausedIntervals(): List<PausedIntervalEntity>

    @Query("SELECT * FROM paused_intervals WHERE endMs IS NULL ORDER BY startMs DESC LIMIT 1")
    suspend fun getOpenPausedInterval(): PausedIntervalEntity?

    @Insert
    suspend fun insertPausedInterval(interval: PausedIntervalEntity): Long

    @Query("UPDATE paused_intervals SET endMs = :endMs WHERE id = :id")
    suspend fun closePausedInterval(id: Long, endMs: Long)

    // Gaps
    @Query("SELECT * FROM sync_gaps ORDER BY startMs DESC")
    fun observeAllGaps(): Flow<List<SyncGapEntity>>

    @Query("SELECT * FROM sync_gaps ORDER BY startMs ASC")
    suspend fun getAllGaps(): List<SyncGapEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGaps(gaps: List<SyncGapEntity>)

    // TimeZone rules
    @Query("SELECT * FROM timezone_rules ORDER BY effectiveDate ASC")
    fun observeTimeZoneRules(): Flow<List<TimeZoneRuleEntity>>

    @Query("SELECT * FROM timezone_rules ORDER BY effectiveDate ASC")
    suspend fun getTimeZoneRules(): List<TimeZoneRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTimeZoneRule(rule: TimeZoneRuleEntity)

    // Recaps
    @Query("SELECT * FROM recaps ORDER BY releaseDate DESC")
    fun observeRecaps(): Flow<List<RecapEntity>>

    @Query("SELECT * FROM recaps ORDER BY releaseDate DESC")
    suspend fun getAllRecaps(): List<RecapEntity>

    @Query("SELECT * FROM recaps WHERE editionKey = :editionKey")
    suspend fun getRecap(editionKey: String): RecapEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRecapIfAbsent(recap: RecapEntity): Long

    @Query("UPDATE recaps SET title = :title, generatedAtMs = :generatedAtMs, storyJson = :storyJson WHERE editionKey = :editionKey")
    suspend fun updateRecapContent(editionKey: String, title: String, generatedAtMs: Long, storyJson: String)

    @Query("UPDATE recaps SET notificationSentAtMs = :sentAtMs WHERE editionKey = :editionKey")
    suspend fun markRecapNotificationSent(editionKey: String, sentAtMs: Long)

    // Social Lock rolling windows & events
    @Query("SELECT * FROM social_lock_windows WHERE endMs > :sinceMs ORDER BY startMs ASC")
    fun observeLockWindowsSince(sinceMs: Long): Flow<List<SocialLockWindowEntity>>

    @Query("SELECT * FROM social_lock_windows WHERE endMs > :sinceMs ORDER BY startMs ASC")
    suspend fun getLockWindowsSince(sinceMs: Long): List<SocialLockWindowEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLockWindow(window: SocialLockWindowEntity)

    @Query("DELETE FROM social_lock_windows WHERE endMs < :cutoffMs")
    suspend fun pruneLockWindowsBefore(cutoffMs: Long)

    @Query("SELECT * FROM social_lock_events WHERE timestampMs >= :sinceMs ORDER BY timestampMs DESC")
    fun observeLockEventsSince(sinceMs: Long): Flow<List<SocialLockEventEntity>>

    @Insert
    suspend fun insertLockEvent(event: SocialLockEventEntity)

    @Query("DELETE FROM social_lock_events WHERE timestampMs < :cutoffMs")
    suspend fun pruneLockEventsBefore(cutoffMs: Long)

    // Delete all user data
    @Query("DELETE FROM app_visits")
    suspend fun deleteAllVisits()

    @Query("DELETE FROM app_classifications")
    suspend fun deleteAllApps()

    @Query("DELETE FROM paused_intervals")
    suspend fun deleteAllPausedIntervals()

    @Query("DELETE FROM sync_gaps")
    suspend fun deleteAllGaps()

    @Query("DELETE FROM timezone_rules")
    suspend fun deleteAllTimeZoneRules()

    @Query("DELETE FROM recaps")
    suspend fun deleteAllRecaps()

    @Query("DELETE FROM social_lock_windows")
    suspend fun deleteAllLockWindows()

    @Query("DELETE FROM social_lock_events")
    suspend fun deleteAllLockEvents()

    @Transaction
    suspend fun deleteAllTrackingData() {
        deleteAllVisits()
        deleteAllApps()
        deleteAllPausedIntervals()
        deleteAllGaps()
        deleteAllRecaps()
        deleteAllTimeZoneRules()
        deleteAllLockWindows()
        deleteAllLockEvents()
    }
}
