package com.example.timeback.domain

import kotlin.math.max
import kotlin.math.min

data class SessionBuildResult(
    val visits: List<ComputedVisit>,
    val gaps: List<ComputedGap>,
)

data class SessionBuildConfig(
    val windowStartMs: Long,
    val windowEndMs: Long,
    val consentStartMs: Long,
    val excludedPackages: Set<String>,
    val pausedIntervals: List<TimeRange>,
    val initialInteractive: Boolean = true,
    val initialUnlocked: Boolean = true,
    val mergeGapThresholdMs: Long = 500L,
    val lastSyncedMs: Long? = null,
    val permissionRevokedAtMs: Long? = null,
    val permissionRestoredAtMs: Long? = null,
    val bootTimestampMs: Long? = null,
)

private data class ActivityKey(
    val packageName: String,
    val className: String,
)

private data class RawSegment(
    val packageName: String,
    val startMs: Long,
    val endMs: Long,
)

/**
 * Pure Kotlin session engine converting raw Android UsageEvents into millisecond-accurate,
 * non-overlapping foreground visits split at reporting-timezone day boundaries.
 */
object UsageSessionBuilder {

    fun build(
        rawEvents: List<RawUsageEvent>,
        clock: ReportingClock,
        config: SessionBuildConfig,
    ): SessionBuildResult {
        val effectiveStartMs = max(config.windowStartMs, config.consentStartMs)
        val effectiveEndMs = config.windowEndMs
        if (effectiveEndMs <= effectiveStartMs) {
            return SessionBuildResult(emptyList(), detectPermissionGap(clock, config))
        }

        val sortedEvents = rawEvents
            .filter { it.timestampMs <= effectiveEndMs }
            .sortedBy { it.timestampMs }

        val resumedStack = mutableListOf<ActivityKey>()
        var isInteractive = config.initialInteractive
        var isUnlocked = config.initialUnlocked
        var activePackage: String? = null
        var activeStartMs: Long = effectiveStartMs
        var lastEventTimestampBeforeStartup: Long? = null
        var lastShutdownMs: Long? = null

        val rawSegments = mutableListOf<RawSegment>()
        val gaps = mutableListOf<ComputedGap>()
        gaps.addAll(detectPermissionGap(clock, config))

        fun currentTopPackage(): String? {
            if (!isInteractive || !isUnlocked) return null
            val top = resumedStack.lastOrNull()?.packageName ?: return null
            return if (top in config.excludedPackages) null else top
        }

        fun closeOrSwitchActive(atMs: Long) {
            val clippedStart = max(activeStartMs, effectiveStartMs)
            val clippedEnd = min(atMs, effectiveEndMs)
            val pkg = activePackage
            if (pkg != null && clippedEnd > clippedStart) {
                rawSegments.add(RawSegment(pkg, clippedStart, clippedEnd))
            }
            val nextPkg = currentTopPackage()
            activePackage = nextPkg
            activeStartMs = max(atMs, effectiveStartMs)
        }

        for (event in sortedEvents) {
            val ts = event.timestampMs
            when (event.type) {
                RawEventType.ACTIVITY_RESUMED -> {
                    val key = ActivityKey(event.packageName, event.className)
                    resumedStack.removeAll { it == key }
                    resumedStack.add(key)
                    val newTop = currentTopPackage()
                    if (newTop != activePackage) {
                        closeOrSwitchActive(ts)
                    }
                }
                RawEventType.ACTIVITY_PAUSED,
                RawEventType.ACTIVITY_STOPPED,
                RawEventType.ACTIVITY_DESTROYED -> {
                    if (event.className.isBlank()) {
                        resumedStack.removeAll { it.packageName == event.packageName }
                    } else {
                        resumedStack.removeAll {
                            it.packageName == event.packageName && it.className == event.className
                        }
                    }
                    val newTop = currentTopPackage()
                    if (newTop != activePackage) {
                        closeOrSwitchActive(ts)
                    }
                }
                RawEventType.SCREEN_INTERACTIVE -> {
                    isInteractive = true
                    val newTop = currentTopPackage()
                    if (newTop != activePackage) {
                        closeOrSwitchActive(ts)
                    }
                }
                RawEventType.SCREEN_NON_INTERACTIVE -> {
                    isInteractive = false
                    closeOrSwitchActive(ts)
                }
                RawEventType.KEYGUARD_SHOWN -> {
                    isUnlocked = false
                    closeOrSwitchActive(ts)
                }
                RawEventType.KEYGUARD_HIDDEN -> {
                    isUnlocked = true
                    val newTop = currentTopPackage()
                    if (newTop != activePackage) {
                        closeOrSwitchActive(ts)
                    }
                }
                RawEventType.DEVICE_SHUTDOWN -> {
                    resumedStack.clear()
                    closeOrSwitchActive(ts)
                    if (ts >= effectiveStartMs) {
                        lastShutdownMs = ts
                    }
                }
                RawEventType.DEVICE_STARTUP -> {
                    resumedStack.clear()
                    closeOrSwitchActive(ts)
                    if (ts >= effectiveStartMs) {
                        val gapStart = lastShutdownMs
                            ?: lastEventTimestampBeforeStartup?.takeIf { it >= effectiveStartMs }
                            ?: config.lastSyncedMs?.takeIf { it in effectiveStartMs until ts }
                        if (gapStart != null && ts - gapStart >= 1_000L) {
                            gaps.add(buildGap(clock, gapStart, ts, GapReason.REBOOT))
                        }
                        lastShutdownMs = null
                    }
                }
            }
            if (ts >= effectiveStartMs && event.type != RawEventType.DEVICE_STARTUP) {
                lastEventTimestampBeforeStartup = ts
            }
        }

        // Flush any still-open segment at windowEndMs
        closeOrSwitchActive(effectiveEndMs)

        // Detect unrecoverable reboot when Android booted after lastSyncedMs without a SHUTDOWN/STARTUP pair in buffer
        val bootMs = config.bootTimestampMs
        val lastSync = config.lastSyncedMs
        if (bootMs != null && lastSync != null && bootMs in (lastSync + 1L)..effectiveEndMs) {
            val hasRebootGapNearBoot = gaps.any {
                it.reason == GapReason.REBOOT && bootMs in (it.startMs - 60_000L)..(it.endMs + 60_000L)
            }
            if (!hasRebootGapNearBoot && lastShutdownMs == null) {
                gaps.add(buildGap(clock, lastSync, bootMs, GapReason.REBOOT))
            }
        }

        // Detect expired events if lastSyncedMs predates Android's earliest retained event
        if (lastSync != null && sortedEvents.isNotEmpty()) {
            val earliestEventMs = sortedEvents.first().timestampMs
            val gapDuration = earliestEventMs - lastSync
            if (gapDuration > 4L * TimeFormatting.MILLIS_PER_DAY) {
                gaps.add(buildGap(clock, lastSync, earliestEventMs, GapReason.EXPIRED_EVENTS))
            }
        } else if (lastSync != null && sortedEvents.isEmpty() && effectiveEndMs - lastSync > 5L * TimeFormatting.MILLIS_PER_DAY) {
            gaps.add(buildGap(clock, lastSync, effectiveEndMs, GapReason.EXPIRED_EVENTS))
        }

        // Subtract paused intervals from all raw segments
        val unpausedSegments = subtractIntervals(rawSegments, config.pausedIntervals)

        // Merge tiny contiguous same-app transitions (e.g., Activity1 -> Activity2) into continuous visits
        val mergedVisits = mergeSameAppSegments(unpausedSegments, config.mergeGapThresholdMs)

        // Split visits across reporting day boundaries while keeping millisecond precision
        val daySplitVisits = mutableListOf<ComputedVisit>()
        for (segment in mergedVisits) {
            val slices = clock.splitAtDayBoundaries(segment.startMs, segment.endMs)
            for (slice in slices) {
                val dateStr = slice.reportingDate.toString()
                val visitId = "${dateStr}_${segment.packageName}_${slice.startMs}"
                daySplitVisits.add(
                    ComputedVisit(
                        id = visitId,
                        packageName = segment.packageName,
                        startMs = slice.startMs,
                        endMs = slice.endMs,
                        reportingDate = dateStr,
                        zoneId = slice.zoneId.id,
                    )
                )
            }
        }

        return SessionBuildResult(
            visits = daySplitVisits.sortedBy { it.startMs },
            gaps = gaps.distinctBy { it.id }.sortedBy { it.startMs },
        )
    }

    private fun detectPermissionGap(clock: ReportingClock, config: SessionBuildConfig): List<ComputedGap> {
        val lost = config.permissionRevokedAtMs ?: return emptyList()
        val restored = config.permissionRestoredAtMs ?: config.windowEndMs
        if (restored <= lost) return emptyList()
        return listOf(buildGap(clock, lost, restored, GapReason.REVOKED_ACCESS))
    }

    private fun buildGap(
        clock: ReportingClock,
        startMs: Long,
        endMs: Long,
        reason: GapReason,
    ): ComputedGap {
        val startDate = clock.dateForInstant(startMs).toString()
        val endDate = clock.dateForInstant((endMs - 1L).coerceAtLeast(startMs)).toString()
        return ComputedGap(
            id = "${reason.name}_${startMs}",
            startMs = startMs,
            endMs = endMs,
            reportingStartDate = startDate,
            reportingEndDate = endDate,
            reason = reason,
        )
    }

    private fun subtractIntervals(
        segments: List<RawSegment>,
        pausedIntervals: List<TimeRange>,
    ): List<RawSegment> {
        if (pausedIntervals.isEmpty()) return segments
        val sortedPaused = pausedIntervals
            .filter { it.endMs > it.startMs }
            .sortedBy { it.startMs }
        if (sortedPaused.isEmpty()) return segments

        val output = mutableListOf<RawSegment>()
        for (seg in segments) {
            var remaining = listOf(TimeRange(seg.startMs, seg.endMs))
            for (pause in sortedPaused) {
                if (pause.startMs >= seg.endMs) break
                if (pause.endMs <= seg.startMs) continue
                val nextRemaining = mutableListOf<TimeRange>()
                for (piece in remaining) {
                    if (pause.endMs <= piece.startMs || pause.startMs >= piece.endMs) {
                        nextRemaining.add(piece)
                    } else {
                        if (pause.startMs > piece.startMs) {
                            nextRemaining.add(TimeRange(piece.startMs, pause.startMs))
                        }
                        if (pause.endMs < piece.endMs) {
                            nextRemaining.add(TimeRange(pause.endMs, piece.endMs))
                        }
                    }
                }
                remaining = nextRemaining
                if (remaining.isEmpty()) break
            }
            for (piece in remaining) {
                if (piece.durationMs > 0L) {
                    output.add(RawSegment(seg.packageName, piece.startMs, piece.endMs))
                }
            }
        }
        return output
    }

    private fun mergeSameAppSegments(
        segments: List<RawSegment>,
        mergeGapThresholdMs: Long,
    ): List<RawSegment> {
        if (segments.isEmpty()) return emptyList()
        val sorted = segments.sortedBy { it.startMs }
        val result = mutableListOf<RawSegment>()
        var current = sorted.first()
        for (i in 1 until sorted.size) {
            val next = sorted[i]
            val gap = next.startMs - current.endMs
            if (next.packageName == current.packageName && gap in 0L..mergeGapThresholdMs) {
                current = current.copy(endMs = max(current.endMs, next.endMs))
            } else {
                result.add(current)
                current = next
            }
        }
        result.add(current)
        return result
    }
}
