package com.example.timeback.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import com.example.timeback.domain.ReportingClock
import com.example.timeback.domain.TimeZoneRule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZoneId

@Serializable
data class WidgetAppRow(
    val packageName: String,
    val displayName: String,
    val distractionMinutes: Long,
)

@Serializable
data class WidgetSnapshot(
    val reportingDate: String = "",
    val zoneId: String = ZoneId.systemDefault().id,
    val hasConsent: Boolean = false,
    val permissionLost: Boolean = false,
    val trackingPaused: Boolean = false,
    val demoModeActive: Boolean = false,
    val hasClassifiedApps: Boolean = false,
    val budgetMinutes: Int? = null,
    val distractionMinutes: Long = 0L,
    val totalMinutes: Long = 0L,
    val topDistractions: List<WidgetAppRow> = emptyList(),
    val lastSyncMs: Long? = null,
    val privacyHideNames: Boolean = false,
) {
    /**
     * Enforces "Never show yesterday's total as today's" at render time, even before the next sync runs.
     */
    fun forCurrentDay(todayDate: String): WidgetSnapshot {
        if (reportingDate == todayDate) return this
        return copy(
            reportingDate = todayDate,
            distractionMinutes = 0L,
            totalMinutes = 0L,
            topDistractions = emptyList(),
        )
    }
}

object WidgetSnapshotStore {
    private const val PREFS_NAME = "timeback_widget_snapshot"
    private const val KEY_JSON = "snapshot_json"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _snapshotFlow = MutableStateFlow<WidgetSnapshot?>(null)

    fun snapshotFlow(context: Context): StateFlow<WidgetSnapshot?> {
        if (_snapshotFlow.value == null) {
            _snapshotFlow.value = load(context)
        }
        return _snapshotFlow.asStateFlow()
    }

    fun save(context: Context, snapshot: WidgetSnapshot) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, json.encodeToString(snapshot))
            .apply()
        _snapshotFlow.value = snapshot
    }

    fun load(context: Context, activeTodayDate: String? = null): WidgetSnapshot {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null)
        val parsed = if (raw != null) {
            runCatching { json.decodeFromString<WidgetSnapshot>(raw) }.getOrNull()
        } else null
        val base = parsed ?: WidgetSnapshot()
        val today = activeTodayDate ?: runCatching {
            val z = ZoneId.of(base.zoneId)
            ReportingClock(listOf(TimeZoneRule(LocalDate.of(1970, 1, 1), z)))
                .dateForInstant(System.currentTimeMillis())
                .toString()
        }.getOrElse { LocalDate.now().toString() }
        return base.forCurrentDay(today)
    }

    fun clear(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
        _snapshotFlow.value = WidgetSnapshot()
    }
}

object TimebackWidgetUpdater {
    suspend fun refreshAll(context: Context) {
        runCatching { SmallBudgetWidget().updateAll(context.applicationContext) }
        runCatching { WideDistractionsWidget().updateAll(context.applicationContext) }
    }
}
