package com.example.timeback.domain

import kotlinx.serialization.Serializable

/**
 * Shared hourly cap options across all locked social media apps combined.
 */
enum class SocialHourlyCap(val minutes: Int) {
    FIVE_MINUTES(5),
    TEN_MINUTES(10),
    ;

    companion object {
        fun fromMinutes(minutes: Int): SocialHourlyCap {
            return if (minutes <= 5) FIVE_MINUTES else TEN_MINUTES
        }
    }
}

/**
 * Lock behavior specifically for YouTube so users can block addictive Shorts while keeping
 * regular long-form search/learning videos open, or lock the whole app.
 */
enum class YouTubeLockMode(val strictnessRank: Int) {
    OFF(0),
    SHORTS_ONLY(1),
    FULL_APP(2),
}

enum class LockEventType {
    INTERCEPTED,
    OPENED_CHROME,
    LEFT_TO_HOME,
    UNLOCKED_NATIVE,
    EXPIRED_AUTO_CLOSED,
    BLOCKED_QUOTA_EXHAUSTED,
}

data class SocialUsageInterval(
    val id: String,
    val packageName: String,
    val startMs: Long,
    val endMs: Long,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

/**
 * Persisted lease representing an active unlocked pass so process kills or reboots
 * can reconcile elapsed social usage from disk rather than resetting timers.
 */
@Serializable
data class ActiveSessionLease(
    val activePackageName: String,
    val grantedAtMs: Long,
    val allocatedDurationMs: Long,
    val consumedBeforeSegmentMs: Long = 0L,
    val currentSegmentStartMs: Long? = null,
    val expiresAtWallMs: Long,
    val lastHeartbeatMs: Long,
    val selectedMinutes: Int,
    val isYouTubeShortsOnly: Boolean = false,
) {
    val isRunning: Boolean
        get() = currentSegmentStartMs != null
}

data class SessionDurationOption(
    val requestedMinutes: Int,
    val effectiveDurationMs: Long,
    val label: String,
)

data class RollingQuotaResult(
    val capMinutes: Int,
    val capMs: Long,
    val usedMs: Long,
    val remainingMs: Long,
    val nextRefillDelayMs: Long,
    val nextRefillAtMs: Long?,
) {
    val hasAtLeastOneMinuteLeft: Boolean get() = remainingMs >= TimeFormatting.MILLIS_PER_MINUTE
}

data class SocialLockConfig(
    val enabled: Boolean = true,
    val hourlyCapMinutes: Int = 10,
    val lockedPackages: Set<String> = SocialLockPolicy.DEFAULT_LOCKED_PACKAGES,
    val youtubeLockMode: YouTubeLockMode = YouTubeLockMode.SHORTS_ONLY,
    val chromeSocialGuardEnabled: Boolean = true,
)

data class SocialLockStats(
    val interceptedTodayCount: Int = 0,
    val chromeRedirectTodayCount: Int = 0,
    val autoClosedTodayCount: Int = 0,
    val usedLastHourMs: Long = 0L,
    val remainingThisHourMs: Long = 10L * TimeFormatting.MILLIS_PER_MINUTE,
    val nextRefillAtMs: Long? = null,
)
