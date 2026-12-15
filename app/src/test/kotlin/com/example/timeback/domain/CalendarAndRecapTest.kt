package com.example.timeback.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

class CalendarAndRecapTest {

    @Test
    fun annualReleaseDate_decemberStartingWednesdayOrThursdayOrTuesday() {
        // Dec 1, 2021 was Wednesday -> release on Dec 1
        assertEquals(LocalDate.of(2021, 12, 1), RecapCalendarEngine.annualReleaseDate(2021))
        // Dec 1, 2022 was Thursday -> release on Dec 7
        assertEquals(LocalDate.of(2022, 12, 7), RecapCalendarEngine.annualReleaseDate(2022))
        // Dec 1, 2026 is Tuesday -> release on Dec 2, covering Dec 1, 2025..Nov 30, 2026
        val spec2026 = RecapCalendarEngine.annualEditionSpec(2026)
        assertEquals(LocalDate.of(2026, 12, 2), spec2026.releaseDate)
        assertEquals(LocalDate.of(2025, 12, 1), spec2026.periodStartDate)
        assertEquals(LocalDate.of(2026, 11, 30), spec2026.periodEndDate)
    }

    @Test
    fun leapDay_february29IncludedAndClosesMarch1() {
        val zone = ZoneId.of("America/New_York")
        val clock = ReportingClock(listOf(TimeZoneRule(LocalDate.of(2024, 1, 1), zone)))
        val febStart = ZonedDateTime.of(2024, 2, 29, 23, 50, 0, 0, zone).toInstant().toEpochMilli()
        val marEnd = ZonedDateTime.of(2024, 3, 1, 0, 10, 0, 0, zone).toInstant().toEpochMilli()

        val result = UsageSessionBuilder.build(
            rawEvents = listOf(
                RawUsageEvent(febStart, RawEventType.ACTIVITY_RESUMED, "com.app.read", "Main"),
                RawUsageEvent(marEnd, RawEventType.ACTIVITY_PAUSED, "com.app.read", "Main"),
            ),
            clock = clock,
            config = SessionBuildConfig(
                windowStartMs = febStart,
                windowEndMs = marEnd,
                consentStartMs = febStart,
                excludedPackages = emptySet(),
                pausedIntervals = emptyList(),
            ),
        )

        assertEquals(2, result.visits.size)
        assertEquals("2024-02-29", result.visits[0].reportingDate)
        assertEquals(600_000L, result.visits[0].durationMs)
        assertEquals("2024-03-01", result.visits[1].reportingDate)
        assertEquals(600_000L, result.visits[1].durationMs)

        val febSpec = RecapCalendarEngine.monthlyEditionSpec(YearMonth.of(2024, 2))
        assertEquals(LocalDate.of(2024, 2, 29), febSpec.periodEndDate)
        assertEquals(LocalDate.of(2024, 3, 1), febSpec.releaseDate)
    }

    @Test
    fun daylightSavingSpringForwardAndFallBack_exactHourBuckets() {
        val nyZone = ZoneId.of("America/New_York")
        val clock = ReportingClock(listOf(TimeZoneRule(LocalDate.of(2026, 1, 1), nyZone)))

        // Spring forward 2026-03-08: 01:30 EST -> 03:30 EDT is 1 real elapsed hour (02:00-03:00 skipped)
        val springStart = ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, nyZone).toInstant().toEpochMilli()
        val springEnd = ZonedDateTime.of(2026, 3, 8, 3, 30, 0, 0, nyZone).toInstant().toEpochMilli()
        assertEquals(3_600_000L, springEnd - springStart)
        val springBuckets = clock.hourOverlapMs(LocalDate.of(2026, 3, 8), springStart, springEnd)
        assertEquals(3_600_000L, springBuckets.sum())
        assertEquals(1_800_000L, springBuckets[1])
        assertEquals(0L, springBuckets[2])
        assertEquals(1_800_000L, springBuckets[3])

        // Fall back 2026-11-01: 00:30 EDT -> 02:30 EST is 3 real elapsed hours (01:00 occurs twice)
        val fallStart = ZonedDateTime.of(2026, 11, 1, 0, 30, 0, 0, nyZone).toInstant().toEpochMilli()
        val fallEnd = ZonedDateTime.of(2026, 11, 1, 2, 30, 0, 0, nyZone).toInstant().toEpochMilli()
        assertEquals(10_800_000L, fallEnd - fallStart)
        val fallBuckets = clock.hourOverlapMs(LocalDate.of(2026, 11, 1), fallStart, fallEnd)
        assertEquals(10_800_000L, fallBuckets.sum())
        assertEquals(1_800_000L, fallBuckets[0])
        assertEquals(7_200_000L, fallBuckets[1]) // Two 1am hours!
        assertEquals(1_800_000L, fallBuckets[2])
    }

    @Test
    fun prospectiveTimeZoneChange_appliesAtNextDayBoundary() {
        val ny = ZoneId.of("America/New_York")
        val ist = ZoneId.of("Asia/Kolkata")
        val initialClock = ReportingClock(listOf(TimeZoneRule(LocalDate.of(2026, 12, 1), ny)))
        val changeAtMs = ZonedDateTime.of(2026, 12, 15, 14, 0, 0, 0, ny).toInstant().toEpochMilli()
        val pendingRule = initialClock.scheduleProspectiveChange(ist, changeAtMs)

        assertEquals(LocalDate.of(2026, 12, 16), pendingRule.effectiveDate)
        val updatedClock = ReportingClock(
            listOf(
                TimeZoneRule(LocalDate.of(2026, 12, 1), ny),
                pendingRule,
            )
        )
        // Dec 15 remains NY; Dec 16+ uses IST
        assertEquals(ny, updatedClock.zoneForDate(LocalDate.of(2026, 12, 15)))
        assertEquals(ist, updatedClock.zoneForDate(LocalDate.of(2026, 12, 16)))
        assertEquals(LocalDate.of(2026, 12, 15), updatedClock.dateForInstant(changeAtMs))
    }

    @Test
    fun partialRecap_skipsComparisonsAndOmitsDistractionClaimsWhenUnclassified() {
        val zone = ZoneId.of("UTC")
        val clock = ReportingClock(listOf(TimeZoneRule(LocalDate.of(2026, 1, 1), zone)))
        val consentStartMs = ZonedDateTime.of(2026, 4, 15, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        val nowMs = ZonedDateTime.of(2026, 5, 1, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

        val visitStart = ZonedDateTime.of(2026, 4, 20, 22, 0, 0, 0, zone).toInstant().toEpochMilli()
        val visits = listOf(
            EffectiveVisit(
                id = "v1",
                packageName = "com.demo.app",
                startMs = visitStart,
                endMs = visitStart + 7_200_000L,
                reportingDate = "2026-04-20",
                zoneId = "UTC",
                appliedAppLabel = AppLabel.UNCLASSIFIED,
                sessionOverrideLabel = null,
            )
        )

        val payload = RecapStoryGenerator.generate(
            spec = RecapCalendarEngine.monthlyEditionSpec(YearMonth.of(2026, 4)),
            visits = visits,
            appLabels = mapOf("com.demo.app" to ("Demo App" to AppLabel.UNCLASSIFIED)),
            gaps = emptyList(),
            clock = clock,
            consentStartMs = consentStartMs,
            nowMs = nowMs,
            currentBudgetMinutes = null,
        )

        assertFalse(payload.isComplete)
        assertFalse(payload.hasClassifications)
        assertTrue(payload.coverageLabel.contains("Partial"))
        assertNull(payload.comparisonHeadline)
        assertEquals(0L, payload.distractionMs)
        assertEquals(7_200_000L, payload.totalMs)
    }

    @Test
    fun recapReminder_firesOnceAtOrAfterNineAmEvenIfDelayed() {
        val zone = ZoneId.of("UTC")
        val clock = ReportingClock(listOf(TimeZoneRule(LocalDate.of(2026, 1, 1), zone)))
        val spec = RecapCalendarEngine.monthlyEditionSpec(YearMonth.of(2026, 11))
        val dec1At0859 = ZonedDateTime.of(2026, 12, 1, 8, 59, 0, 0, zone).toInstant().toEpochMilli()
        val dec1At0900 = ZonedDateTime.of(2026, 12, 1, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val dec3Delayed = ZonedDateTime.of(2026, 12, 3, 15, 0, 0, 0, zone).toInstant().toEpochMilli()

        assertFalse(RecapCalendarEngine.isReminderDue(spec, dec1At0859, clock))
        assertTrue(RecapCalendarEngine.isReminderDue(spec, dec1At0900, clock))
        assertTrue(RecapCalendarEngine.isReminderDue(spec, dec3Delayed, clock))
    }
}
