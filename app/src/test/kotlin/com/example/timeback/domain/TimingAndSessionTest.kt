package com.example.timeback.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TimingAndSessionTest {

    private val utcZone = ZoneId.of("UTC")
    private val clock = ReportingClock(listOf(TimeZoneRule(LocalDate.of(2026, 1, 1), utcZone)))
    private val excluded = setOf("com.android.launcher3", "com.android.systemui")

    @Test
    fun threeTwentySecondVisits_sumBeforeRounding_totalOneMinute() {
        val base = 1_770_000_000_000L
        val events = listOf(
            // Visit 1: 20s
            RawUsageEvent(base, RawEventType.ACTIVITY_RESUMED, "com.social.app", "Main"),
            RawUsageEvent(base + 20_000L, RawEventType.ACTIVITY_PAUSED, "com.social.app", "Main"),
            RawUsageEvent(base + 20_000L, RawEventType.ACTIVITY_RESUMED, "com.android.launcher3", "Launcher"),
            // Visit 2: 20s
            RawUsageEvent(base + 30_000L, RawEventType.ACTIVITY_PAUSED, "com.android.launcher3", "Launcher"),
            RawUsageEvent(base + 30_000L, RawEventType.ACTIVITY_RESUMED, "com.social.app", "Main"),
            RawUsageEvent(base + 50_000L, RawEventType.ACTIVITY_PAUSED, "com.social.app", "Main"),
            RawUsageEvent(base + 50_000L, RawEventType.ACTIVITY_RESUMED, "com.android.launcher3", "Launcher"),
            // Visit 3: 20s
            RawUsageEvent(base + 70_000L, RawEventType.ACTIVITY_PAUSED, "com.android.launcher3", "Launcher"),
            RawUsageEvent(base + 70_000L, RawEventType.ACTIVITY_RESUMED, "com.social.app", "Main"),
            RawUsageEvent(base + 90_000L, RawEventType.ACTIVITY_PAUSED, "com.social.app", "Main"),
        )

        val result = UsageSessionBuilder.build(
            rawEvents = events,
            clock = clock,
            config = SessionBuildConfig(
                windowStartMs = base,
                windowEndMs = base + 120_000L,
                consentStartMs = base,
                excludedPackages = excluded,
                pausedIntervals = emptyList(),
            ),
        )

        assertEquals(3, result.visits.size)
        val totalMs = result.visits.sumOf { it.durationMs }
        assertEquals(60_000L, totalMs)
        assertEquals(1L, TimeFormatting.roundMsToMinutes(totalMs))
    }

    @Test
    fun lockingScreenEndsCountedTimeImmediately() {
        val base = 1_770_000_000_000L
        val events = listOf(
            RawUsageEvent(base, RawEventType.ACTIVITY_RESUMED, "com.video.app", "Player"),
            // User locks device at 60s; activity pause lags 30s later
            RawUsageEvent(base + 60_000L, RawEventType.KEYGUARD_SHOWN),
            RawUsageEvent(base + 60_500L, RawEventType.SCREEN_NON_INTERACTIVE),
            RawUsageEvent(base + 90_000L, RawEventType.ACTIVITY_PAUSED, "com.video.app", "Player"),
            // Unlocks at 300s and resumes for 30s
            RawUsageEvent(base + 300_000L, RawEventType.SCREEN_INTERACTIVE),
            RawUsageEvent(base + 302_000L, RawEventType.KEYGUARD_HIDDEN),
            RawUsageEvent(base + 302_000L, RawEventType.ACTIVITY_RESUMED, "com.video.app", "Player"),
            RawUsageEvent(base + 332_000L, RawEventType.ACTIVITY_PAUSED, "com.video.app", "Player"),
        )

        val result = UsageSessionBuilder.build(
            rawEvents = events,
            clock = clock,
            config = SessionBuildConfig(
                windowStartMs = base,
                windowEndMs = base + 400_000L,
                consentStartMs = base,
                excludedPackages = excluded,
                pausedIntervals = emptyList(),
            ),
        )

        val totalMs = result.visits.sumOf { it.durationMs }
        assertEquals(90_000L, totalMs)
    }

    @Test
    fun simultaneousResumedApps_assignTimeToMostRecentlyResumedOnly() {
        val base = 1_770_000_000_000L
        val events = listOf(
            RawUsageEvent(base, RawEventType.ACTIVITY_RESUMED, "com.app.a", "MainA"),
            // App B resumes in split screen at 60s while App A never paused
            RawUsageEvent(base + 60_000L, RawEventType.ACTIVITY_RESUMED, "com.app.b", "MainB"),
            // App B pauses at 180s -> focus returns to App A until 240s
            RawUsageEvent(base + 180_000L, RawEventType.ACTIVITY_PAUSED, "com.app.b", "MainB"),
            RawUsageEvent(base + 240_000L, RawEventType.ACTIVITY_PAUSED, "com.app.a", "MainA"),
        )

        val result = UsageSessionBuilder.build(
            rawEvents = events,
            clock = clock,
            config = SessionBuildConfig(
                windowStartMs = base,
                windowEndMs = base + 300_000L,
                consentStartMs = base,
                excludedPackages = excluded,
                pausedIntervals = emptyList(),
            ),
        )

        val appAMs = result.visits.filter { it.packageName == "com.app.a" }.sumOf { it.durationMs }
        val appBMs = result.visits.filter { it.packageName == "com.app.b" }.sumOf { it.durationMs }
        assertEquals(120_000L, appAMs)
        assertEquals(120_000L, appBMs)
        assertEquals(240_000L, appAMs + appBMs) // Each second counted once
    }

    @Test
    fun pausedIntervalsExcludedDuringLaterImports() {
        val base = 1_770_000_000_000L
        val events = listOf(
            RawUsageEvent(base, RawEventType.ACTIVITY_RESUMED, "com.social.app", "Feed"),
            RawUsageEvent(base + 300_000L, RawEventType.ACTIVITY_PAUSED, "com.social.app", "Feed"),
        )
        val paused = listOf(TimeRange(base + 60_000L, base + 180_000L))

        val result = UsageSessionBuilder.build(
            rawEvents = events,
            clock = clock,
            config = SessionBuildConfig(
                windowStartMs = base,
                windowEndMs = base + 300_000L,
                consentStartMs = base,
                excludedPackages = excluded,
                pausedIntervals = paused,
            ),
        )

        assertEquals(2, result.visits.size)
        assertEquals(180_000L, result.visits.sumOf { it.durationMs })
    }

    @Test
    fun rebootAndRevokedAccessAndExpiredEvents_flagUnrecoverableGaps() {
        val base = 1_770_000_000_000L
        val events = listOf(
            RawUsageEvent(base + 10_000L, RawEventType.DEVICE_SHUTDOWN),
            RawUsageEvent(base + 120_000L, RawEventType.DEVICE_STARTUP),
        )

        val result = UsageSessionBuilder.build(
            rawEvents = events,
            clock = clock,
            config = SessionBuildConfig(
                windowStartMs = base,
                windowEndMs = base + 300_000L,
                consentStartMs = base,
                excludedPackages = excluded,
                pausedIntervals = emptyList(),
                permissionRevokedAtMs = base + 150_000L,
                permissionRestoredAtMs = base + 250_000L,
            ),
        )

        assertTrue(result.gaps.any { it.reason == GapReason.REBOOT })
        assertTrue(result.gaps.any { it.reason == GapReason.REVOKED_ACCESS })
    }

    @Test
    fun tenMinuteScriptedSession_exactWithinOneMinute() {
        val base = 1_770_000_000_000L
        val events = listOf(
            RawUsageEvent(base + 5_000L, RawEventType.ACTIVITY_RESUMED, "com.example.video", "Watch"),
            RawUsageEvent(base + 605_000L, RawEventType.ACTIVITY_PAUSED, "com.example.video", "Watch"),
        )
        val result = UsageSessionBuilder.build(
            rawEvents = events,
            clock = clock,
            config = SessionBuildConfig(
                windowStartMs = base,
                windowEndMs = base + 610_000L,
                consentStartMs = base,
                excludedPackages = excluded,
                pausedIntervals = emptyList(),
            ),
        )
        val minutes = TimeFormatting.roundMsToMinutes(result.visits.sumOf { it.durationMs })
        assertEquals(10L, minutes)
    }
}
