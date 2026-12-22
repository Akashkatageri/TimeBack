package com.example.timeback.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class HourBucket(
    val hour: Int,
    val totalMs: Long,
    val distractionMs: Long,
    val intentionalMs: Long,
    val unclassifiedMs: Long,
) {
    val totalMinutes: Long get() = TimeFormatting.roundMsToMinutes(totalMs)
    val distractionMinutes: Long get() = TimeFormatting.roundMsToMinutes(distractionMs)
}

data class AppPeriodSummary(
    val packageName: String,
    val displayName: String,
    val appLabel: AppLabel,
    val totalMs: Long,
    val distractionMs: Long,
    val intentionalMs: Long,
    val unclassifiedMs: Long,
    val visitCount: Int,
    val longestVisitMs: Long,
) {
    val totalMinutes: Long get() = TimeFormatting.roundMsToMinutes(totalMs)
    val distractionMinutes: Long get() = TimeFormatting.roundMsToMinutes(distractionMs)
}

data class TimeRegainedSummary(
    val deltaMinutesPerDay: Long, // positive = regained (fewer min/day), negative = more min/day
    val currentAvgMinutesPerDay: Long,
    val previousAvgMinutesPerDay: Long,
    val headline: String,
)

data class PeriodSummary(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val totalMs: Long,
    val distractionMs: Long,
    val intentionalMs: Long,
    val unclassifiedMs: Long,
    val hasClassifiedApps: Boolean,
    val hourlyBuckets: List<HourBucket>,
    val appSummaries: List<AppPeriodSummary>,
    val topDistractions: List<AppPeriodSummary>,
    val gapsInPeriod: List<ComputedGap>,
    val trackedDaysCount: Int,
    val totalDaysInPeriod: Int,
    val coveredStartDate: LocalDate?,
    val coveredEndDate: LocalDate?,
    val isComplete: Boolean,
) {
    val totalMinutes: Long get() = TimeFormatting.roundMsToMinutes(totalMs)
    val distractionMinutes: Long get() = TimeFormatting.roundMsToMinutes(distractionMs)
    val intentionalMinutes: Long get() = TimeFormatting.roundMsToMinutes(intentionalMs)
    val unclassifiedMinutes: Long get() = TimeFormatting.roundMsToMinutes(unclassifiedMs)

    val distractionSharePercent: Int
        get() = if (totalMs <= 0L) 0 else ((distractionMs * 100.0) / totalMs).roundToInt()

    val hasAnyGap: Boolean get() = gapsInPeriod.isNotEmpty()
}

object UsageAggregator {

    fun dateRangeForFilter(anchorDate: LocalDate, filter: RangeFilter): Pair<LocalDate, LocalDate> {
        return when (filter) {
            RangeFilter.DAY -> anchorDate to anchorDate
            RangeFilter.WEEK -> {
                val start = anchorDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                start to start.plusDays(6)
            }
            RangeFilter.MONTH -> {
                val ym = YearMonth.from(anchorDate)
                ym.atDay(1) to ym.atEndOfMonth()
            }
            RangeFilter.YEAR -> {
                LocalDate.of(anchorDate.year, 1, 1) to LocalDate.of(anchorDate.year, 12, 31)
            }
        }
    }

    fun summarizePeriod(
        visits: List<EffectiveVisit>,
        appLabels: Map<String, Pair<String, AppLabel>>,
        gaps: List<ComputedGap>,
        clock: ReportingClock,
        startDate: LocalDate,
        endDate: LocalDate,
        consentStartMs: Long?,
        nowMs: Long,
        hasClassifiedAppsOverride: Boolean? = null,
    ): PeriodSummary {
        val periodVisits = visits.filter { visit ->
            val d = LocalDate.parse(visit.reportingDate)
            !d.isBefore(startDate) && !d.isAfter(endDate)
        }

        val periodGaps = gaps.filter { gap ->
            val gs = LocalDate.parse(gap.reportingStartDate)
            val ge = LocalDate.parse(gap.reportingEndDate)
            !ge.isBefore(startDate) && !gs.isAfter(endDate)
        }

        var totalMs = 0L
        var distractionMs = 0L
        var intentionalMs = 0L
        var unclassifiedMs = 0L

        val hourTotal = LongArray(24)
        val hourDistraction = LongArray(24)
        val hourIntentional = LongArray(24)
        val hourUnclassified = LongArray(24)

        data class MutableAppAccum(
            var totalMs: Long = 0L,
            var distractionMs: Long = 0L,
            var intentionalMs: Long = 0L,
            var unclassifiedMs: Long = 0L,
            var visitCount: Int = 0,
            var longestVisitMs: Long = 0L,
        )

        val byApp = mutableMapOf<String, MutableAppAccum>()
        val datesWithVisits = mutableSetOf<LocalDate>()

        for (visit in periodVisits) {
            val dur = visit.durationMs
            if (dur <= 0L) continue
            val d = LocalDate.parse(visit.reportingDate)
            datesWithVisits.add(d)

            totalMs += dur
            when (visit.effectiveLabel) {
                AppLabel.DISTRACTION -> distractionMs += dur
                AppLabel.INTENTIONAL -> intentionalMs += dur
                AppLabel.UNCLASSIFIED -> unclassifiedMs += dur
            }

            val acc = byApp.getOrPut(visit.packageName) { MutableAppAccum() }
            acc.totalMs += dur
            when (visit.effectiveLabel) {
                AppLabel.DISTRACTION -> acc.distractionMs += dur
                AppLabel.INTENTIONAL -> acc.intentionalMs += dur
                AppLabel.UNCLASSIFIED -> acc.unclassifiedMs += dur
            }
            acc.visitCount += 1
            acc.longestVisitMs = max(acc.longestVisitMs, dur)

            val overlaps = clock.hourOverlapMs(d, visit.startMs, visit.endMs)
            for (h in 0 until 24) {
                val hMs = overlaps[h]
                if (hMs > 0L) {
                    hourTotal[h] += hMs
                    when (visit.effectiveLabel) {
                        AppLabel.DISTRACTION -> hourDistraction[h] += hMs
                        AppLabel.INTENTIONAL -> hourIntentional[h] += hMs
                        AppLabel.UNCLASSIFIED -> hourUnclassified[h] += hMs
                    }
                }
            }
        }

        val hasClassifiedApps = hasClassifiedAppsOverride ?: (
            appLabels.values.any { it.second != AppLabel.UNCLASSIFIED } ||
                periodVisits.any { it.effectiveLabel != AppLabel.UNCLASSIFIED }
            )

        val hourlyBuckets = (0 until 24).map { h ->
            HourBucket(
                hour = h,
                totalMs = hourTotal[h],
                distractionMs = hourDistraction[h],
                intentionalMs = hourIntentional[h],
                unclassifiedMs = hourUnclassified[h],
            )
        }

        val appSummaries = byApp.entries.map { (pkg, acc) ->
            val info = appLabels[pkg]
            AppPeriodSummary(
                packageName = pkg,
                displayName = info?.first ?: pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() },
                appLabel = info?.second ?: AppLabel.UNCLASSIFIED,
                totalMs = acc.totalMs,
                distractionMs = acc.distractionMs,
                intentionalMs = acc.intentionalMs,
                unclassifiedMs = acc.unclassifiedMs,
                visitCount = acc.visitCount,
                longestVisitMs = acc.longestVisitMs,
            )
        }.sortedByDescending { it.totalMs }

        val topDistractions = appSummaries
            .filter { it.distractionMs > 0L }
            .sortedByDescending { it.distractionMs }
            .take(3)

        val totalDaysInPeriod = ChronoUnit.DAYS.between(startDate, endDate).toInt() + 1
        val consentDate = consentStartMs?.let { clock.dateForInstant(it) }
        val today = clock.dateForInstant(nowMs)
        val periodStartBoundaryMs = clock.dayBoundsMs(startDate).startMs

        val effectiveCoveredStart = when {
            consentDate == null -> datesWithVisits.minOrNull()
            consentDate.isAfter(endDate) -> null
            consentDate.isAfter(startDate) -> consentDate
            else -> startDate
        }
        val effectiveCoveredEnd = when {
            effectiveCoveredStart == null -> null
            today.isBefore(startDate) -> null
            today.isBefore(endDate) -> today
            else -> endDate
        }

        val trackedDaysCount = if (effectiveCoveredStart != null && effectiveCoveredEnd != null && !effectiveCoveredEnd.isBefore(effectiveCoveredStart)) {
            val gapDays = countGapDays(periodGaps, effectiveCoveredStart, effectiveCoveredEnd)
            val spanDays = ChronoUnit.DAYS.between(effectiveCoveredStart, effectiveCoveredEnd).toInt() + 1
            (spanDays - gapDays).coerceAtLeast(datesWithVisits.size).coerceAtMost(totalDaysInPeriod)
        } else {
            datesWithVisits.size
        }

        // A period is complete only if consent started at or before the start of the period (within 60s),
        // there are no unrecoverable gaps, and the full period has elapsed (today > endDate, or we are evaluating closed period).
        val coveredFromStart = consentStartMs != null && consentStartMs <= periodStartBoundaryMs + 60_000L
        val periodEndBoundaryMs = clock.dayBoundsMs(endDate).endMs
        val periodElapsed = nowMs >= periodEndBoundaryMs
        val isComplete = coveredFromStart && periodGaps.isEmpty() && periodElapsed

        return PeriodSummary(
            startDate = startDate,
            endDate = endDate,
            totalMs = totalMs,
            distractionMs = distractionMs,
            intentionalMs = intentionalMs,
            unclassifiedMs = unclassifiedMs,
            hasClassifiedApps = hasClassifiedApps,
            hourlyBuckets = hourlyBuckets,
            appSummaries = appSummaries,
            topDistractions = topDistractions,
            gapsInPeriod = periodGaps,
            trackedDaysCount = trackedDaysCount,
            totalDaysInPeriod = totalDaysInPeriod,
            coveredStartDate = effectiveCoveredStart,
            coveredEndDate = effectiveCoveredEnd,
            isComplete = isComplete,
        )
    }

    /**
     * Computes "Time regained" between this week's daily average (up to today) and the
     * previous complete week's daily average, only when both have clean coverage.
     */
    fun computeWeeklyTimeRegained(
        visits: List<EffectiveVisit>,
        appLabels: Map<String, Pair<String, AppLabel>>,
        gaps: List<ComputedGap>,
        clock: ReportingClock,
        today: LocalDate,
        consentStartMs: Long?,
        nowMs: Long,
    ): TimeRegainedSummary? {
        val (thisWeekStart, _) = dateRangeForFilter(today, RangeFilter.WEEK)
        return computePeriodTimeRegained(
            visits = visits,
            appLabels = appLabels,
            gaps = gaps,
            clock = clock,
            today = today,
            currentStart = thisWeekStart,
            prevStart = thisWeekStart.minusWeeks(1),
            prevEnd = thisWeekStart.minusDays(1),
            prevDays = 7,
            samePaceHeadline = "Same daily pace as last week",
            consentStartMs = consentStartMs,
            nowMs = nowMs,
        )
    }

    /**
     * Computes "Time regained" between this month's daily average (up to today) and the
     * previous complete month's daily average, only when both have clean coverage.
     */
    fun computeMonthlyTimeRegained(
        visits: List<EffectiveVisit>,
        appLabels: Map<String, Pair<String, AppLabel>>,
        gaps: List<ComputedGap>,
        clock: ReportingClock,
        today: LocalDate,
        consentStartMs: Long?,
        nowMs: Long,
    ): TimeRegainedSummary? {
        val currentYm = YearMonth.from(today)
        val prevYm = currentYm.minusMonths(1)
        return computePeriodTimeRegained(
            visits = visits,
            appLabels = appLabels,
            gaps = gaps,
            clock = clock,
            today = today,
            currentStart = currentYm.atDay(1),
            prevStart = prevYm.atDay(1),
            prevEnd = prevYm.atEndOfMonth(),
            prevDays = prevYm.lengthOfMonth(),
            samePaceHeadline = "Same daily pace as last month",
            consentStartMs = consentStartMs,
            nowMs = nowMs,
        )
    }

    private fun computePeriodTimeRegained(
        visits: List<EffectiveVisit>,
        appLabels: Map<String, Pair<String, AppLabel>>,
        gaps: List<ComputedGap>,
        clock: ReportingClock,
        today: LocalDate,
        currentStart: LocalDate,
        prevStart: LocalDate,
        prevEnd: LocalDate,
        prevDays: Int,
        samePaceHeadline: String,
        consentStartMs: Long?,
        nowMs: Long,
    ): TimeRegainedSummary? {
        if (consentStartMs == null) return null

        val prevSummary = summarizePeriod(
            visits = visits,
            appLabels = appLabels,
            gaps = gaps,
            clock = clock,
            startDate = prevStart,
            endDate = prevEnd,
            consentStartMs = consentStartMs,
            nowMs = nowMs,
        )
        if (!prevSummary.isComplete || !prevSummary.hasClassifiedApps) return null

        val thisSummary = summarizePeriod(
            visits = visits,
            appLabels = appLabels,
            gaps = gaps,
            clock = clock,
            startDate = currentStart,
            endDate = today,
            consentStartMs = consentStartMs,
            nowMs = nowMs,
        )
        if (thisSummary.hasAnyGap || !thisSummary.hasClassifiedApps) return null

        val thisDays = (ChronoUnit.DAYS.between(currentStart, today).toInt() + 1).coerceAtLeast(1)

        val prevAvgMs = prevSummary.distractionMs / prevDays.coerceAtLeast(1)
        val thisAvgMs = thisSummary.distractionMs / thisDays
        val prevAvgMin = TimeFormatting.roundMsToMinutes(prevAvgMs)
        val thisAvgMin = TimeFormatting.roundMsToMinutes(thisAvgMs)
        val delta = prevAvgMin - thisAvgMin

        val headline = when {
            delta > 0L -> "$delta min less per day"
            delta < 0L -> "${abs(delta)} min more per day"
            else -> samePaceHeadline
        }

        return TimeRegainedSummary(
            deltaMinutesPerDay = delta,
            currentAvgMinutesPerDay = thisAvgMin,
            previousAvgMinutesPerDay = prevAvgMin,
            headline = headline,
        )
    }

    /**
     * Returns visits overlapping a specific hour (0..23) on [date], sorted chronologically,
     * with their overlap duration inside that hour.
     */
    fun visitsForHour(
        visits: List<EffectiveVisit>,
        date: LocalDate,
        hour: Int,
        clock: ReportingClock,
    ): List<Pair<EffectiveVisit, Long>> {
        val dateStr = date.toString()
        val result = mutableListOf<Pair<EffectiveVisit, Long>>()
        for (visit in visits) {
            if (visit.reportingDate != dateStr) continue
            val overlaps = clock.hourOverlapMs(date, visit.startMs, visit.endMs)
            val ms = overlaps[hour.coerceIn(0, 23)]
            if (ms > 0L) {
                result.add(visit to ms)
            }
        }
        return result.sortedBy { it.first.startMs }
    }

    private fun countGapDays(
        gaps: List<ComputedGap>,
        start: LocalDate,
        end: LocalDate,
    ): Int {
        if (gaps.isEmpty()) return 0
        val affected = mutableSetOf<LocalDate>()
        for (gap in gaps) {
            var d = maxOf(start, LocalDate.parse(gap.reportingStartDate))
            val ge = minOf(end, LocalDate.parse(gap.reportingEndDate))
            while (!d.isAfter(ge)) {
                affected.add(d)
                d = d.plusDays(1)
            }
        }
        return affected.size
    }
}
