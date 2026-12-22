package com.example.timeback.domain

import com.example.timeback.widget.WidgetSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class AggregationAndHistoryTest {

    private val zone = ZoneId.of("UTC")
    private val clock = ReportingClock(listOf(TimeZoneRule(LocalDate.of(2026, 1, 1), zone)))

    @Test
    fun timeRegained_weeklyAverageComparison() {
        val mondayThisWeek = LocalDate.of(2026, 12, 14)
        val mondayLastWeek = mondayThisWeek.minusWeeks(1)
        val consentStartMs = mondayLastWeek.atStartOfDay(zone).toInstant().toEpochMilli() - 10_000L
        val nowMs = mondayThisWeek.plusDays(1).atTime(20, 0).atZone(zone).toInstant().toEpochMilli()

        val visits = mutableListOf<EffectiveVisit>()
        // Previous complete week: 110 min/day distractions
        for (i in 0 until 7) {
            val d = mondayLastWeek.plusDays(i.toLong())
            val start = d.atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
            visits.add(
                EffectiveVisit(
                    id = "prev_$i",
                    packageName = "com.scroll",
                    startMs = start,
                    endMs = start + 110L * 60_000L,
                    reportingDate = d.toString(),
                    zoneId = "UTC",
                    appliedAppLabel = AppLabel.DISTRACTION,
                    sessionOverrideLabel = null,
                )
            )
        }
        // Current week (Mon, Tue): 95 min/day distractions
        for (i in 0 until 2) {
            val d = mondayThisWeek.plusDays(i.toLong())
            val start = d.atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
            visits.add(
                EffectiveVisit(
                    id = "cur_$i",
                    packageName = "com.scroll",
                    startMs = start,
                    endMs = start + 95L * 60_000L,
                    reportingDate = d.toString(),
                    zoneId = "UTC",
                    appliedAppLabel = AppLabel.DISTRACTION,
                    sessionOverrideLabel = null,
                )
            )
        }

        val regained = UsageAggregator.computeWeeklyTimeRegained(
            visits = visits,
            appLabels = mapOf("com.scroll" to ("Scroll" to AppLabel.DISTRACTION)),
            gaps = emptyList(),
            clock = clock,
            today = mondayThisWeek.plusDays(1),
            consentStartMs = consentStartMs,
            nowMs = nowMs,
        )

        assertEquals(15L, regained?.deltaMinutesPerDay)
        assertEquals("15 min less per day", regained?.headline)
    }

    @Test
    fun timeRegained_monthlyAverageComparison() {
        val novStart = LocalDate.of(2026, 11, 1)
        val decStart = LocalDate.of(2026, 12, 1)
        val today = LocalDate.of(2026, 12, 10)
        val consentStartMs = novStart.atStartOfDay(zone).toInstant().toEpochMilli() - 10_000L
        val nowMs = today.atTime(20, 0).atZone(zone).toInstant().toEpochMilli()

        val visits = mutableListOf<EffectiveVisit>()
        // Complete November (30 days): 100 min/day distractions
        for (i in 0 until 30) {
            val d = novStart.plusDays(i.toLong())
            val start = d.atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
            visits.add(
                EffectiveVisit(
                    id = "nov_$i",
                    packageName = "com.scroll",
                    startMs = start,
                    endMs = start + 100L * 60_000L,
                    reportingDate = d.toString(),
                    zoneId = "UTC",
                    appliedAppLabel = AppLabel.DISTRACTION,
                    sessionOverrideLabel = null,
                )
            )
        }
        // December days 1..10: 80 min/day distractions
        for (i in 0 until 10) {
            val d = decStart.plusDays(i.toLong())
            val start = d.atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
            visits.add(
                EffectiveVisit(
                    id = "dec_$i",
                    packageName = "com.scroll",
                    startMs = start,
                    endMs = start + 80L * 60_000L,
                    reportingDate = d.toString(),
                    zoneId = "UTC",
                    appliedAppLabel = AppLabel.DISTRACTION,
                    sessionOverrideLabel = null,
                )
            )
        }

        val regained = UsageAggregator.computeMonthlyTimeRegained(
            visits = visits,
            appLabels = mapOf("com.scroll" to ("Scroll" to AppLabel.DISTRACTION)),
            gaps = emptyList(),
            clock = clock,
            today = today,
            consentStartMs = consentStartMs,
            nowMs = nowMs,
        )

        assertEquals(20L, regained?.deltaMinutesPerDay)
        assertEquals(80L, regained?.currentAvgMinutesPerDay)
        assertEquals(100L, regained?.previousAvgMinutesPerDay)
        assertEquals("20 min less per day", regained?.headline)
    }

    @Test
    fun widgetSnapshot_neverShowsYesterdaysTotalAsTodays() {
        val yesterdaySnapshot = WidgetSnapshot(
            reportingDate = "2026-12-14",
            zoneId = "UTC",
            hasConsent = true,
            hasClassifiedApps = true,
            budgetMinutes = 60,
            distractionMinutes = 48L,
            totalMinutes = 120L,
        )
        val todayView = yesterdaySnapshot.forCurrentDay("2026-12-15")
        assertEquals("2026-12-15", todayView.reportingDate)
        assertEquals(0L, todayView.distractionMinutes)
        assertEquals(0L, todayView.totalMinutes)
        assertTrue(todayView.topDistractions.isEmpty())
    }

    @Test
    fun pdfDayExample_measuresConsistentAcrossSummary() {
        val date = LocalDate.of(2026, 12, 15)
        val start = ZonedDateTime.of(2026, 12, 15, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val visits = listOf(
            // 1 h 35 min = 95 min distraction (37% of 260 min = 4 h 20 min)
            EffectiveVisit("v1", "com.social", start, start + 95L * 60_000L, "2026-12-15", "UTC", AppLabel.DISTRACTION, null),
            // 2 h 45 min = 165 min intentional/unclassified
            EffectiveVisit("v2", "com.work", start + 100L * 60_000L, start + 265L * 60_000L, "2026-12-15", "UTC", AppLabel.INTENTIONAL, null),
        )
        val summary = UsageAggregator.summarizePeriod(
            visits = visits,
            appLabels = mapOf(
                "com.social" to ("Social" to AppLabel.DISTRACTION),
                "com.work" to ("Work" to AppLabel.INTENTIONAL),
            ),
            gaps = emptyList(),
            clock = clock,
            startDate = date,
            endDate = date,
            consentStartMs = start,
            nowMs = start + 300L * 60_000L,
        )

        assertEquals(260L, summary.totalMinutes)
        assertEquals(95L, summary.distractionMinutes)
        assertEquals(37, summary.distractionSharePercent)
    }
}
