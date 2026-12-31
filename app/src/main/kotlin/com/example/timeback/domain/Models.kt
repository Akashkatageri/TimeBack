package com.example.timeback.domain

import kotlinx.serialization.Serializable
import kotlin.math.roundToLong

enum class AppLabel {
    UNCLASSIFIED,
    DISTRACTION,
    INTENTIONAL,
}

enum class GapReason {
    REBOOT,
    REVOKED_ACCESS,
    EXPIRED_EVENTS,
}

enum class RangeFilter {
    DAY,
    WEEK,
    MONTH,
    YEAR,
}

enum class HomePeriod {
    TODAY,
    WEEK,
    MONTH,
}

enum class AppSortOrder {
    TIME_DESC,
    VISITS_DESC,
}

enum class RecapKind {
    MONTHLY,
    ANNUAL,
}

@Serializable
data class TimeRange(
    val startMs: Long,
    val endMs: Long,
) {
    init {
        require(endMs >= startMs) { "TimeRange endMs ($endMs) must be >= startMs ($startMs)" }
    }

    val durationMs: Long get() = endMs - startMs
}

enum class RawEventType {
    ACTIVITY_RESUMED,
    ACTIVITY_PAUSED,
    ACTIVITY_STOPPED,
    ACTIVITY_DESTROYED,
    SCREEN_INTERACTIVE,
    SCREEN_NON_INTERACTIVE,
    KEYGUARD_SHOWN,
    KEYGUARD_HIDDEN,
    DEVICE_SHUTDOWN,
    DEVICE_STARTUP,
}

data class RawUsageEvent(
    val timestampMs: Long,
    val type: RawEventType,
    val packageName: String = "",
    val className: String = "",
)

data class ComputedVisit(
    val id: String,
    val packageName: String,
    val startMs: Long,
    val endMs: Long,
    val reportingDate: String,
    val zoneId: String,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

data class ComputedGap(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val reportingStartDate: String,
    val reportingEndDate: String,
    val reason: GapReason,
)

data class EffectiveVisit(
    val id: String,
    val packageName: String,
    val startMs: Long,
    val endMs: Long,
    val reportingDate: String,
    val zoneId: String,
    val appliedAppLabel: AppLabel,
    val sessionOverrideLabel: AppLabel?,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
    val effectiveLabel: AppLabel get() = sessionOverrideLabel ?: appliedAppLabel
    val isOverridden: Boolean get() = sessionOverrideLabel != null
}

object TimeFormatting {
    const val MILLIS_PER_MINUTE = 60_000L
    const val MILLIS_PER_HOUR = 3_600_000L
    const val MILLIS_PER_DAY = 86_400_000L

    /**
     * Converts accumulated milliseconds into whole minutes AFTER summing.
     * Ensures three 20-second visits (60,000 ms) total exactly 1 minute.
     */
    fun roundMsToMinutes(totalMs: Long): Long {
        if (totalMs <= 0L) return 0L
        return (totalMs + MILLIS_PER_MINUTE / 2L) / MILLIS_PER_MINUTE
    }

    fun formatDurationFromMs(totalMs: Long): String {
        val safeMs = totalMs.coerceAtLeast(0L)
        if (safeMs in 1L until 60_000L) {
            val seconds = ((safeMs + 500L) / 1000L).coerceAtLeast(1L)
            return if (seconds >= 60L) "1 min" else "${seconds}s"
        }
        return formatMinutes(roundMsToMinutes(safeMs))
    }

    fun formatMinutes(totalMinutes: Long): String {
        val safe = totalMinutes.coerceAtLeast(0L)
        val hours = safe / 60L
        val minutes = safe % 60L
        return when {
            hours == 0L -> "$minutes min"
            minutes == 0L -> "${hours} h"
            else -> "${hours} h ${minutes} min"
        }
    }

    fun formatCompactMinutes(totalMinutes: Long): String {
        val safe = totalMinutes.coerceAtLeast(0L)
        val hours = safe / 60L
        val minutes = safe % 60L
        return when {
            hours == 0L -> "${minutes}m"
            minutes == 0L -> "${hours}h"
            else -> "${hours}h ${minutes}m"
        }
    }

    fun formatHoursDecimalOrWhole(totalMs: Long): String {
        val hours = totalMs / MILLIS_PER_HOUR.toDouble()
        return if (hours >= 10.0 || kotlin.math.abs(hours - hours.roundToLong()) < 0.05) {
            "${hours.roundToLong()} hours"
        } else {
            val roundedTenths = (hours * 10.0).roundToLong() / 10.0
            "$roundedTenths hours"
        }
    }

    fun formatHourWindow(hour: Int): String {
        val h = hour.coerceIn(0, 23)
        val start = formatSingleHour(h)
        val end = formatSingleHour((h + 1) % 24)
        return "$start to $end"
    }

    fun formatSingleHour(hour: Int): String {
        val h = ((hour % 24) + 24) % 24
        return when {
            h == 0 -> "12 am"
            h < 12 -> "$h am"
            h == 12 -> "12 pm"
            else -> "${h - 12} pm"
        }
    }
}
