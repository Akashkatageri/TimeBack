package com.example.timeback.domain

/**
 * Pure Kotlin engine for shared rolling 60-minute social media quota accounting,
 * crashed-session reconciliation, mandatory budget selection, and tamper checks.
 */
object SocialLockEngine {

    const val ROLLING_WINDOW_MS = TimeFormatting.MILLIS_PER_HOUR

    /**
     * Merges overlapping or adjacent usage intervals inside [windowStartMs, nowMs] so
     * clock adjustments or overlapping slices never count the same second twice.
     */
    fun mergeClippedIntervals(
        intervals: List<SocialUsageInterval>,
        windowStartMs: Long,
        windowEndMs: Long,
    ): List<Pair<Long, Long>> {
        if (windowEndMs <= windowStartMs) return emptyList()
        val clipped = intervals.mapNotNull { slice ->
            val s = maxOf(slice.startMs, windowStartMs)
            val e = minOf(slice.endMs, windowEndMs)
            if (e > s) s to e else null
        }.sortedBy { it.first }

        if (clipped.isEmpty()) return emptyList()
        val merged = mutableListOf<Pair<Long, Long>>()
        var curStart = clipped[0].first
        var curEnd = clipped[0].second
        for (i in 1 until clipped.size) {
            val (s, e) = clipped[i]
            if (s <= curEnd) {
                curEnd = maxOf(curEnd, e)
            } else {
                merged.add(curStart to curEnd)
                curStart = s
                curEnd = e
            }
        }
        merged.add(curStart to curEnd)
        return merged
    }

    /**
     * Computes shared remaining quota over the rolling 60-minute window ending at [nowMs],
     * including any active ongoing session lease.
     */
    fun computeRollingQuota(
        persistedIntervals: List<SocialUsageInterval>,
        activeLease: ActiveSessionLease?,
        hourlyCapMinutes: Int,
        nowMs: Long,
    ): RollingQuotaResult {
        val normalizedCapMinutes = hourlyCapMinutes.coerceIn(1, 60)
        val capMs = normalizedCapMinutes * TimeFormatting.MILLIS_PER_MINUTE
        val windowStart = nowMs - ROLLING_WINDOW_MS

        val allIntervals = buildList {
            addAll(persistedIntervals)
            if (activeLease != null && activeLease.startMs < nowMs) {
                val activeEnd = minOf(nowMs, activeLease.maxEndMs)
                if (activeEnd > activeLease.startMs) {
                    add(
                        SocialUsageInterval(
                            id = "active_lease_${activeLease.packageName}_${activeLease.startMs}",
                            packageName = activeLease.packageName,
                            startMs = activeLease.startMs,
                            endMs = activeEnd,
                        )
                    )
                }
            }
        }

        val merged = mergeClippedIntervals(allIntervals, windowStart, nowMs)
        val usedMs = merged.sumOf { (s, e) -> e - s }.coerceAtMost(ROLLING_WINDOW_MS)
        val remainingMs = (capMs - usedMs).coerceAtLeast(0L)

        val refillDelayMs = computeNextRefillDelayMs(
            mergedIntervals = merged,
            capMs = capMs,
            remainingMs = remainingMs,
            windowStartMs = windowStart,
        )
        val refillAtMs = if (refillDelayMs > 0L) nowMs + refillDelayMs else null

        return RollingQuotaResult(
            capMinutes = normalizedCapMinutes,
            capMs = capMs,
            usedMs = usedMs,
            remainingMs = remainingMs,
            nextRefillDelayMs = refillDelayMs,
            nextRefillAtMs = refillAtMs,
        )
    }

    private fun computeNextRefillDelayMs(
        mergedIntervals: List<Pair<Long, Long>>,
        capMs: Long,
        remainingMs: Long,
        windowStartMs: Long,
    ): Long {
        val minimumPlayableMs = minOf(TimeFormatting.MILLIS_PER_MINUTE, capMs)
        if (remainingMs >= minimumPlayableMs) return 0L

        var neededMs = minimumPlayableMs - remainingMs
        for ((start, end) in mergedIntervals) {
            val effectiveStart = maxOf(start, windowStartMs)
            val len = end - effectiveStart
            if (len <= 0L) continue
            if (len >= neededMs) {
                return (effectiveStart + neededMs) - windowStartMs
            }
            neededMs -= len
        }
        return ROLLING_WINDOW_MS
    }

    /**
     * Returns mandatory session duration options (2m / 5m / 10m) bounded by the remaining
     * rolling hourly budget. Users must pick one option after password entry before entering.
     */
    fun allowedSessionDurations(
        remainingMs: Long,
        hourlyCapMinutes: Int,
    ): List<SessionDurationOption> {
        if (remainingMs < TimeFormatting.MILLIS_PER_MINUTE) return emptyList()
        val capMin = SocialHourlyCap.fromMinutes(hourlyCapMinutes).minutes
        val candidates = listOf(2, 5, 10).filter { it <= capMin }
        val options = mutableListOf<SessionDurationOption>()

        for (candidateMin in candidates) {
            val prevCandidateMin = when (candidateMin) {
                5 -> 2
                10 -> 5
                else -> 0
            }
            val candidateMs = candidateMin * TimeFormatting.MILLIS_PER_MINUTE
            val minThresholdMs = if (prevCandidateMin == 0) {
                TimeFormatting.MILLIS_PER_MINUTE
            } else {
                prevCandidateMin * TimeFormatting.MILLIS_PER_MINUTE + 1_000L
            }
            if (remainingMs >= minThresholdMs) {
                val effectiveMs = minOf(candidateMs, remainingMs)
                val effectiveMin = TimeFormatting.roundMsToMinutes(effectiveMs).coerceAtLeast(1L)
                val label = if (effectiveMs < candidateMs) {
                    "Up to ${effectiveMin} min"
                } else {
                    "$candidateMin min"
                }
                options.add(
                    SessionDurationOption(
                        requestedMinutes = candidateMin,
                        effectiveDurationMs = effectiveMs,
                        label = label,
                    )
                )
            }
        }
        return options
    }

    /**
     * Reconciles a persisted [ActiveSessionLease] when Timeback restarts after an OS kill or reboot.
     * Bounds end time to [maxEndMs] so an expired session never grants extra minutes.
     */
    fun reconcileInterruptedLease(
        lease: ActiveSessionLease,
        nowMs: Long,
    ): Pair<SocialUsageInterval?, Boolean> {
        val safeEndMs = maxOf(lease.startMs, minOf(nowMs, lease.maxEndMs))
        val slice = if (safeEndMs > lease.startMs) {
            SocialUsageInterval(
                id = "lease_${lease.packageName}_${lease.startMs}",
                packageName = lease.packageName,
                startMs = lease.startMs,
                endMs = safeEndMs,
            )
        } else null
        val hasExpired = nowMs >= lease.maxEndMs
        return slice to hasExpired
    }

    const val DEFAULT_LAUNCH_GRACE_MS = 5_000L

    /**
     * Keeps a newly unlocked session lease alive during the short transition window right after
     * tapping "Open", so transient launcher/activity finishes don't kill the pass before the
     * target app settles in the foreground.
     */
    fun shouldPreserveLeaseDuringLaunchTransition(
        lease: ActiveSessionLease,
        nowMs: Long,
        graceMs: Long = DEFAULT_LAUNCH_GRACE_MS,
    ): Boolean {
        val elapsed = nowMs - lease.startMs
        return elapsed in 0L until graceMs
    }

    /**
     * Evaluates whether switching from [oldConfig] to [newConfig] weakens protection and therefore
     * requires typing the displayed tamper confirmation sentence without pasting.
     */
    fun requiresTamperChallenge(
        oldConfig: SocialLockConfig,
        newConfig: SocialLockConfig,
    ): Boolean {
        if (!oldConfig.enabled) return false
        if (!newConfig.enabled) return true
        if (newConfig.hourlyCapMinutes > oldConfig.hourlyCapMinutes) return true
        if ((oldConfig.lockedPackages - newConfig.lockedPackages).isNotEmpty()) return true
        if (newConfig.youtubeLockMode.strictnessRank < oldConfig.youtubeLockMode.strictnessRank) return true
        if (oldConfig.chromeSocialGuardEnabled && !newConfig.chromeSocialGuardEnabled) return true
        return false
    }

    fun isTargetLockedPackage(
        packageName: String,
        config: SocialLockConfig,
    ): Boolean {
        if (!config.enabled) return false
        return isPackageSelectedForLock(packageName, config)
    }

    /**
     * Returns true if [packageName] is selected in [config] (independent of whether the master
     * lock switch is currently ON), while always excluding WhatsApp and Timeback itself.
     */
    fun isPackageSelectedForLock(
        packageName: String,
        config: SocialLockConfig,
    ): Boolean {
        if (SocialLockPolicy.isPermanentlyExcluded(packageName)) return false
        if (SocialLockPolicy.isYouTubePackage(packageName)) {
            return config.youtubeLockMode != YouTubeLockMode.OFF
        }
        return packageName in config.lockedPackages
    }

    /**
     * Filters installed launcher apps down to selectable lock candidates (excluding WhatsApp,
     * YouTube, Chrome, and default preset packages which have dedicated controls).
     */
    fun selectableCustomApps(
        installedUserApps: List<Pair<String, String>>,
    ): List<Pair<String, String>> {
        val presetPkgs = SocialLockPolicy.DEFAULT_LOCKED_PACKAGES
        return installedUserApps.filter { (pkg, _) ->
            !SocialLockPolicy.isPermanentlyExcluded(pkg) &&
                !SocialLockPolicy.isYouTubePackage(pkg) &&
                !SocialLockPolicy.isChromePackage(pkg) &&
                pkg !in presetPkgs
        }
    }
}
