package com.example.timeback.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.timeback.domain.AppLabel
import com.example.timeback.domain.EffectiveVisit
import com.example.timeback.domain.GapReason
import com.example.timeback.domain.LockEventType
import com.example.timeback.domain.RecapKind
import com.example.timeback.domain.SocialUsageInterval

@Entity(tableName = "app_classifications")
data class AppClassificationEntity(
    @PrimaryKey val packageName: String,
    val displayName: String,
    val label: AppLabel,
    val labelUpdatedAtMs: Long,
)

@Entity(
    tableName = "app_visits",
    indices = [
        Index(value = ["reportingDate"]),
        Index(value = ["packageName"]),
        Index(value = ["startMs"]),
    ],
)
data class AppVisitEntity(
    @PrimaryKey val id: String,
    val packageName: String,
    val startMs: Long,
    val endMs: Long,
    val durationMs: Long,
    val reportingDate: String,
    val zoneId: String,
    val appliedAppLabel: AppLabel,
    val sessionOverrideLabel: AppLabel? = null,
) {
    fun toEffectiveVisit(): EffectiveVisit = EffectiveVisit(
        id = id,
        packageName = packageName,
        startMs = startMs,
        endMs = endMs,
        reportingDate = reportingDate,
        zoneId = zoneId,
        appliedAppLabel = appliedAppLabel,
        sessionOverrideLabel = sessionOverrideLabel,
    )
}

@Entity(tableName = "paused_intervals")
data class PausedIntervalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val startMs: Long,
    val endMs: Long? = null,
)

@Entity(tableName = "sync_gaps")
data class SyncGapEntity(
    @PrimaryKey val id: String,
    val startMs: Long,
    val endMs: Long,
    val reportingStartDate: String,
    val reportingEndDate: String,
    val reason: GapReason,
)

@Entity(tableName = "timezone_rules")
data class TimeZoneRuleEntity(
    @PrimaryKey val effectiveDate: String,
    val zoneId: String,
    val createdAtMs: Long,
)

@Entity(tableName = "recaps")
data class RecapEntity(
    @PrimaryKey val editionKey: String,
    val kind: RecapKind,
    val title: String,
    val periodStartDate: String,
    val periodEndDate: String,
    val releaseDate: String,
    val generatedAtMs: Long,
    val notificationSentAtMs: Long? = null,
    val notificationId: Int,
    val storyJson: String,
)

@Entity(
    tableName = "social_lock_windows",
    indices = [
        Index(value = ["startMs"]),
        Index(value = ["endMs"]),
    ],
)
data class SocialLockWindowEntity(
    @PrimaryKey val id: String,
    val packageName: String,
    val startMs: Long,
    val endMs: Long,
) {
    fun toDomainInterval(): SocialUsageInterval = SocialUsageInterval(
        id = id,
        packageName = packageName,
        startMs = startMs,
        endMs = endMs,
    )
}

@Entity(
    tableName = "social_lock_events",
    indices = [
        Index(value = ["timestampMs"]),
    ],
)
data class SocialLockEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val packageName: String,
    val eventType: LockEventType,
    val timestampMs: Long,
    val selectedMinutes: Int = 0,
)
