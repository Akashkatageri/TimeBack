package com.example.timeback.domain

/**
 * Pure Kotlin engine for shared rolling 60-minute social media quota accounting,
 * crashed-session reconciliation, mandatory budget selection, and tamper checks.
 */
object SocialLockEngine {

    const val ROLLING_WINDOW_MS = TimeFormatting.MILLIS_PER_HOUR
    const val PASS_EXPIRATION_WINDOW_MS = TimeFormatting.MILLIS_PER_HOUR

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
            val segStart = activeLease?.currentSegmentStartMs
            if (activeLease != null && segStart != null && segStart < nowMs) {
                val segEnd = segmentEndMs(activeLease, segStart, nowMs)
                if (segEnd > segStart) {
                    add(
                        SocialUsageInterval(
                            id = "active_lease_${activeLease.activePackageName}_$segStart",
                            packageName = activeLease.activePackageName,
                            startMs = segStart,
                            endMs = segEnd,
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

    fun startNewLease(
        activePackageName: String,
        allocatedDurationMs: Long,
        selectedMinutes: Int,
        nowMs: Long,
        isYouTubeShortsOnly: Boolean = false,
    ): ActiveSessionLease {
        return ActiveSessionLease(
            activePackageName = activePackageName,
            grantedAtMs = nowMs,
            allocatedDurationMs = allocatedDurationMs.coerceAtLeast(0L),
            consumedBeforeSegmentMs = 0L,
            currentSegmentStartMs = nowMs,
            expiresAtWallMs = nowMs + PASS_EXPIRATION_WINDOW_MS,
            lastHeartbeatMs = nowMs,
            selectedMinutes = selectedMinutes,
            isYouTubeShortsOnly = isYouTubeShortsOnly,
        )
    }

    /**
     * Returns the wall-clock timestamp when the current active foreground segment must stop,
     * or null if the pass is currently paused.
     */
    fun currentSegmentMaxEndMs(lease: ActiveSessionLease): Long? {
        val segStart = lease.currentSegmentStartMs ?: return null
        val remainingAtSegStart = (lease.allocatedDurationMs - lease.consumedBeforeSegmentMs).coerceAtLeast(0L)
        return minOf(segStart + remainingAtSegStart, lease.expiresAtWallMs)
    }

    /**
     * Returns total active milliseconds consumed across completed segments plus any running segment.
     */
    fun totalConsumedMs(lease: ActiveSessionLease, nowMs: Long): Long {
        val base = lease.consumedBeforeSegmentMs.coerceAtLeast(0L)
        val segStart = lease.currentSegmentStartMs ?: return base.coerceAtMost(lease.allocatedDurationMs)
        val segEnd = segmentEndMs(lease, segStart, nowMs)
        return (base + (segEnd - segStart)).coerceAtMost(lease.allocatedDurationMs)
    }

    /**
     * Returns active pass milliseconds left at [nowMs], or 0 when exhausted or past [expiresAtWallMs].
     */
    fun remainingLeaseMs(lease: ActiveSessionLease, nowMs: Long): Long {
        if (nowMs >= lease.expiresAtWallMs) return 0L
        val consumed = totalConsumedMs(lease, nowMs)
        return (lease.allocatedDurationMs - consumed).coerceAtLeast(0L)
    }

    /**
     * Commits any active foreground slice up to [nowMs] and pauses the shared pass with leftover
     * active time preserved, returning null for the updated lease once exhausted or past 60 min.
     */
    fun pauseLease(
        lease: ActiveSessionLease,
        nowMs: Long,
    ): Pair<ActiveSessionLease?, SocialUsageInterval?> {
        val segStart = lease.currentSegmentStartMs
        var slice: SocialUsageInterval? = null
        val newConsumed = if (segStart != null) {
            val segEnd = segmentEndMs(lease, segStart, nowMs)
            if (segEnd > segStart) {
                slice = SocialUsageInterval(
                    id = "lease_${lease.activePackageName}_$segStart",
                    packageName = lease.activePackageName,
                    startMs = segStart,
                    endMs = segEnd,
                )
            }
            (lease.consumedBeforeSegmentMs + (segEnd - segStart)).coerceAtMost(lease.allocatedDurationMs)
        } else {
            lease.consumedBeforeSegmentMs.coerceAtMost(lease.allocatedDurationMs)
        }

        val remaining = (lease.allocatedDurationMs - newConsumed).coerceAtLeast(0L)
        if (remaining <= 0L || nowMs >= lease.expiresAtWallMs) {
            return null to slice
        }

        val paused = lease.copy(
            consumedBeforeSegmentMs = newConsumed,
            currentSegmentStartMs = null,
            lastHeartbeatMs = maxOf(lease.lastHeartbeatMs, nowMs),
        )
        return paused to slice
    }

    /**
     * Resumes a paused pass (or transfers a running pass when switching between locked apps),
     * committing the outgoing app slice first and bounding leftover time by [rollingQuotaRemainingMs].
     */
    fun resumeOrSwitchLease(
        lease: ActiveSessionLease,
        activePackageName: String,
        rollingQuotaRemainingMs: Long,
        nowMs: Long,
        isYouTubeShortsOnly: Boolean = lease.isYouTubeShortsOnly,
    ): Pair<ActiveSessionLease?, SocialUsageInterval?> {
        if (nowMs >= lease.expiresAtWallMs) {
            val (_, slice) = pauseLease(lease, nowMs)
            return null to slice
        }

        val segStart = lease.currentSegmentStartMs
        if (segStart != null && lease.activePackageName == activePackageName) {
            val remaining = remainingLeaseMs(lease, nowMs)
            if (remaining <= 0L) {
                val (_, slice) = pauseLease(lease, nowMs)
                return null to slice
            }
            return lease.copy(lastHeartbeatMs = maxOf(lease.lastHeartbeatMs, nowMs)) to null
        }

        val (pausedOrNull, slice) = pauseLease(lease, nowMs)
        if (pausedOrNull == null) return null to slice

        val remainingAfterPause = (pausedOrNull.allocatedDurationMs - pausedOrNull.consumedBeforeSegmentMs)
            .coerceAtLeast(0L)
        val boundedRemaining = minOf(remainingAfterPause, rollingQuotaRemainingMs.coerceAtLeast(0L))
        if (boundedRemaining <= 0L) {
            return null to slice
        }

        val resumed = pausedOrNull.copy(
            activePackageName = activePackageName,
            allocatedDurationMs = pausedOrNull.consumedBeforeSegmentMs + boundedRemaining,
            currentSegmentStartMs = nowMs,
            lastHeartbeatMs = nowMs,
            isYouTubeShortsOnly = isYouTubeShortsOnly,
        )
        return resumed to slice
    }

    /**
     * Reconciles a persisted [ActiveSessionLease] when Timeback restarts after an OS kill or reboot.
     * Commits any interrupted running segment bounded by budget and [expiresAtWallMs], and returns
     * the surviving paused lease (or null if expired/exhausted) plus the active interval to persist.
     */
    fun reconcileInterruptedLease(
        lease: ActiveSessionLease,
        nowMs: Long,
    ): Pair<ActiveSessionLease?, SocialUsageInterval?> {
        return pauseLease(lease, nowMs)
    }

    private fun segmentEndMs(
        lease: ActiveSessionLease,
        segStart: Long,
        nowMs: Long,
    ): Long {
        val remainingAtSegStart = (lease.allocatedDurationMs - lease.consumedBeforeSegmentMs).coerceAtLeast(0L)
        val maxEnd = minOf(segStart + remainingAtSegStart, lease.expiresAtWallMs)
        return maxOf(segStart, minOf(nowMs, maxEnd))
    }

    const val DEFAULT_LAUNCH_GRACE_MS = 5_000L

    /**
     * Keeps a newly unlocked session lease alive during the short transition window right after
     * tapping "Open", so transient launcher/activity finishes don't pause the pass before the
     * target app settles in the foreground.
     */
    fun shouldPreserveLeaseDuringLaunchTransition(
        lease: ActiveSessionLease,
        nowMs: Long,
        graceMs: Long = DEFAULT_LAUNCH_GRACE_MS,
    ): Boolean {
        if (lease.consumedBeforeSegmentMs > 0L) return false
        val elapsed = nowMs - lease.grantedAtMs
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
    const val DEFAULT_GATE_STOP_GRACE_MS = 1_200L

    /**
     * Detects when an un-unlocked locked app stays visible in an OEM floating window,
     * split-screen, or PiP alongside another app or floating over the full-screen unlock Gate.
     */
    fun isFloatingOrMultiWindowLockedTarget(
        otherNonSystemAppsVisible: Boolean,
        isGateOpenFullScreen: Boolean,
        selfVisible: Boolean,
        gateResumedAtMs: Long,
        hasGateFocus: Boolean,
        hadGateFocusSinceResume: Boolean,
        nowMs: Long,
        stopGraceMs: Long = DEFAULT_GATE_STOP_GRACE_MS,
    ): Boolean {
        if (otherNonSystemAppsVisible) return true
        if (!isGateOpenFullScreen || !selfVisible || gateResumedAtMs <= 0L) return false
        if (hadGateFocusSinceResume && !hasGateFocus) return true
        return (nowMs - gateResumedAtMs) >= stopGraceMs
    }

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
