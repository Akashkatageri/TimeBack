package com.example.timeback.domain

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Serializable
data class RecapRankedApp(
    val rank: Int,
    val packageName: String,
    val displayName: String,
    val durationMs: Long,
    val sharePercent: Int,
)

@Serializable
data class DailyHourStat(
    val date: String,
    val durationMs: Long,
)

@Serializable
data class MonthlyBarPoint(
    val yearMonth: String,
    val label: String,
    val totalMs: Long,
    val distractionMs: Long,
    val dailyAverageMinutes: Long,
    val isComplete: Boolean,
)

@Serializable
data class RecapStoryPayload(
    val editionKey: String,
    val kind: RecapKind,
    val title: String,
    val periodLabel: String,
    val periodStartDate: String,
    val periodEndDate: String,
    val releaseDate: String,
    val hasData: Boolean,
    val hasClassifications: Boolean,
    val isComplete: Boolean,
    val coverageLabel: String,
    val trackedDaysCount: Int,
    val totalDaysInPeriod: Int,
    // Card 1: Opening
    val totalMs: Long,
    val equivalentFullDaysText: String,
    val openingHeadline: String,
    // Card 2: Distractions or Top Apps
    val distractionMs: Long,
    val distractionSharePercent: Int,
    val distractionHeadline: String,
    val topThreeApps: List<RecapRankedApp>,
    // Card 3: Busiest hour
    val busiestHour: Int?,
    val busiestHourLabel: String,
    val busiestHourHeadline: String,
    val busiestHourDurationMs: Long,
    val busiestHourDailyBreakdown: List<DailyHourStat>,
    // Card 4: Comparison & Annual Month-by-Month
    val comparisonHeadline: String?,
    val comparisonDetail: String?,
    val monthlyBreakdown: List<MonthlyBarPoint>,
    val lowestCompleteMonthLabel: String?,
    val lowestCompleteMonthDailyAvgMin: Long?,
    // Card 5: Next Goal & Share
    val suggestedGoalMinutes: Int,
    val goalHeadline: String,
)

object RecapStoryGenerator {

    private val shortDateFmt = DateTimeFormatter.ofPattern("MMM d, yyyy")
    private val monthDayFmt = DateTimeFormatter.ofPattern("MMM d")

    fun generate(
        spec: RecapEditionSpec,
        visits: List<EffectiveVisit>,
        appLabels: Map<String, Pair<String, AppLabel>>,
        gaps: List<ComputedGap>,
        clock: ReportingClock,
        consentStartMs: Long?,
        nowMs: Long,
        currentBudgetMinutes: Int?,
        hasClassifiedAppsOverride: Boolean? = null,
    ): RecapStoryPayload {
        val summary = UsageAggregator.summarizePeriod(
            visits = visits,
            appLabels = appLabels,
            gaps = gaps,
            clock = clock,
            startDate = spec.periodStartDate,
            endDate = spec.periodEndDate,
            consentStartMs = consentStartMs,
            nowMs = nowMs,
            hasClassifiedAppsOverride = hasClassifiedAppsOverride,
        )

        val periodLabel = when (spec.kind) {
            RecapKind.MONTHLY -> {
                val m = spec.periodStartDate.month.name.lowercase().replaceFirstChar { it.uppercase() }
                "$m ${spec.periodStartDate.year}"
            }
            RecapKind.ANNUAL -> {
                "${spec.periodStartDate.format(shortDateFmt)} – ${spec.periodEndDate.format(shortDateFmt)}"
            }
        }

        val coverageLabel = buildCoverageLabel(summary)
        val hasData = summary.totalMs > 0L

        if (!hasData) {
            return RecapStoryPayload(
                editionKey = spec.editionKey,
                kind = spec.kind,
                title = spec.title,
                periodLabel = periodLabel,
                periodStartDate = spec.periodStartDate.toString(),
                periodEndDate = spec.periodEndDate.toString(),
                releaseDate = spec.releaseDate.toString(),
                hasData = false,
                hasClassifications = summary.hasClassifiedApps,
                isComplete = summary.isComplete,
                coverageLabel = coverageLabel,
                trackedDaysCount = summary.trackedDaysCount,
                totalDaysInPeriod = summary.totalDaysInPeriod,
                totalMs = 0L,
                equivalentFullDaysText = "0 days",
                openingHeadline = "No tracked usage recorded for $periodLabel.",
                distractionMs = 0L,
                distractionSharePercent = 0,
                distractionHeadline = "Connect Usage Access to start tracking.",
                topThreeApps = emptyList(),
                busiestHour = null,
                busiestHourLabel = "",
                busiestHourHeadline = "No busiest hour recorded yet.",
                busiestHourDurationMs = 0L,
                busiestHourDailyBreakdown = emptyList(),
                comparisonHeadline = null,
                comparisonDetail = "Skipped because this period has no recorded history.",
                monthlyBreakdown = emptyList(),
                lowestCompleteMonthLabel = null,
                lowestCompleteMonthDailyAvgMin = null,
                suggestedGoalMinutes = (currentBudgetMinutes ?: 60).coerceIn(1, 1440),
                goalHeadline = "Want to try ${(currentBudgetMinutes ?: 60).coerceIn(1, 1440)} minutes a day?",
            )
        }

        // Card 1
        val fullDays = summary.totalMs / TimeFormatting.MILLIS_PER_DAY.toDouble()
        val roundedDays = (fullDays * 10.0).roundToLong() / 10.0
        val equivalentFullDaysText = if (abs(roundedDays - roundedDays.roundToLong()) < 0.05) {
            val whole = roundedDays.roundToLong()
            if (whole == 1L) "1 full day" else "$whole full days"
        } else {
            "$roundedDays full days"
        }
        val hoursText = TimeFormatting.formatHoursDecimalOrWhole(summary.totalMs)
        val openingHeadline = when (spec.kind) {
            RecapKind.MONTHLY -> {
                val monthName = spec.periodStartDate.month.name.lowercase().replaceFirstChar { it.uppercase() }
                "You spent $hoursText on your phone in $monthName."
            }
            RecapKind.ANNUAL -> "You spent $hoursText on your phone."
        }

        // Card 2: If no classifications, use total app time and omit distraction claims
        val useDistractions = summary.hasClassifiedApps
        val card2Headline: String
        val topThreeApps: List<RecapRankedApp>
        if (useDistractions) {
            val distHoursText = TimeFormatting.formatHoursDecimalOrWhole(summary.distractionMs)
            card2Headline = "$distHoursText went to distractions."
            topThreeApps = summary.topDistractions.mapIndexed { idx, app ->
                val pct = if (summary.distractionMs > 0L) {
                    ((app.distractionMs * 100.0) / summary.distractionMs).roundToInt()
                } else 0
                RecapRankedApp(
                    rank = idx + 1,
                    packageName = app.packageName,
                    displayName = app.displayName,
                    durationMs = app.distractionMs,
                    sharePercent = pct,
                )
            }
        } else {
            card2Headline = "Your top apps accounted for $hoursText of total time."
            topThreeApps = summary.appSummaries.take(3).mapIndexed { idx, app ->
                val pct = if (summary.totalMs > 0L) {
                    ((app.totalMs * 100.0) / summary.totalMs).roundToInt()
                } else 0
                RecapRankedApp(
                    rank = idx + 1,
                    packageName = app.packageName,
                    displayName = app.displayName,
                    durationMs = app.totalMs,
                    sharePercent = pct,
                )
            }
        }

        // Card 3: Busiest hour (by distraction ms if classified, else total ms)
        val peakBucket = summary.hourlyBuckets.maxByOrNull { bucket ->
            if (useDistractions && summary.distractionMs > 0L) bucket.distractionMs else bucket.totalMs
        }
        val busiestHour = peakBucket?.hour
        val busiestHourLabel = busiestHour?.let { TimeFormatting.formatHourWindow(it) } ?: ""
        val busiestHourDurationMs = peakBucket?.let {
            if (useDistractions && summary.distractionMs > 0L) it.distractionMs else it.totalMs
        } ?: 0L
        val busiestHourHeadline = if (busiestHour != null && busiestHourDurationMs > 0L) {
            "Your busiest hour was $busiestHourLabel."
        } else {
            "No standout busy hour in this period."
        }
        val busiestDailyBreakdown = if (busiestHour != null) {
            buildBusiestHourDailyBreakdown(
                visits = visits,
                startDate = spec.periodStartDate,
                endDate = spec.periodEndDate,
                hour = busiestHour,
                clock = clock,
                onlyDistractions = useDistractions && summary.distractionMs > 0L,
            )
        } else emptyList()

        // Card 4: Comparisons (ONLY when both periods are complete and classified) + Annual month-by-month
        var comparisonHeadline: String? = null
        var comparisonDetail: String? = null
        var monthlyBreakdown: List<MonthlyBarPoint> = emptyList()
        var lowestMonthLabel: String? = null
        var lowestMonthAvgMin: Long? = null

        if (spec.kind == RecapKind.MONTHLY) {
            val prevMonth = YearMonth.from(spec.periodStartDate).minusMonths(1)
            val prevSpec = RecapCalendarEngine.monthlyEditionSpec(prevMonth)
            val prevSummary = UsageAggregator.summarizePeriod(
                visits = visits,
                appLabels = appLabels,
                gaps = gaps,
                clock = clock,
                startDate = prevSpec.periodStartDate,
                endDate = prevSpec.periodEndDate,
                consentStartMs = consentStartMs,
                nowMs = nowMs,
                hasClassifiedAppsOverride = hasClassifiedAppsOverride,
            )
            if (useDistractions && summary.isComplete && prevSummary.isComplete && prevSummary.hasClassifiedApps) {
                val curDailyAvgMin = TimeFormatting.roundMsToMinutes(summary.distractionMs / summary.totalDaysInPeriod.coerceAtLeast(1))
                val prevDailyAvgMin = TimeFormatting.roundMsToMinutes(prevSummary.distractionMs / prevSummary.totalDaysInPeriod.coerceAtLeast(1))
                val diff = prevDailyAvgMin - curDailyAvgMin
                val prevMonthName = prevMonth.month.name.lowercase().replaceFirstChar { it.uppercase() }
                comparisonHeadline = when {
                    diff > 0L -> "You spent $diff fewer minutes a day on distractions than in $prevMonthName."
                    diff < 0L -> "You spent ${abs(diff)} more minutes a day on distractions than in $prevMonthName."
                    else -> "You averaged the same daily distraction time as in $prevMonthName."
                }
                comparisonDetail = "$curDailyAvgMin min/day vs $prevDailyAvgMin min/day in $prevMonthName"
            } else if (!useDistractions) {
                comparisonDetail = "Classify apps as distractions to unlock daily distraction comparisons."
            } else {
                comparisonDetail = "Comparison skipped because one or both months have partial coverage."
            }
        } else {
            // Annual: Dec (year-1) through Nov (year)
            val points = mutableListOf<MonthlyBarPoint>()
            var ym = YearMonth.from(spec.periodStartDate)
            val endYm = YearMonth.from(spec.periodEndDate)
            while (!ym.isAfter(endYm)) {
                val mSummary = UsageAggregator.summarizePeriod(
                    visits = visits,
                    appLabels = appLabels,
                    gaps = gaps,
                    clock = clock,
                    startDate = ym.atDay(1),
                    endDate = ym.atEndOfMonth(),
                    consentStartMs = consentStartMs,
                    nowMs = nowMs,
                    hasClassifiedAppsOverride = hasClassifiedAppsOverride,
                )
                val days = mSummary.totalDaysInPeriod.coerceAtLeast(1)
                val metricMs = if (useDistractions) mSummary.distractionMs else mSummary.totalMs
                val dailyAvg = TimeFormatting.roundMsToMinutes(metricMs / days)
                val shortM = ym.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }
                points.add(
                    MonthlyBarPoint(
                        yearMonth = ym.toString(),
                        label = shortM,
                        totalMs = mSummary.totalMs,
                        distractionMs = mSummary.distractionMs,
                        dailyAverageMinutes = dailyAvg,
                        isComplete = mSummary.isComplete,
                    )
                )
                ym = ym.plusMonths(1)
            }
            monthlyBreakdown = points
            val lowestComplete = points.filter { it.isComplete && (if (useDistractions) it.distractionMs > 0L else it.totalMs > 0L) }
                .minByOrNull { it.dailyAverageMinutes }
            if (lowestComplete != null) {
                lowestMonthLabel = lowestComplete.label
                lowestMonthAvgMin = lowestComplete.dailyAverageMinutes
            }

            val prevAnnual = RecapCalendarEngine.annualEditionSpec(spec.releaseDate.year - 1)
            val prevSummary = UsageAggregator.summarizePeriod(
                visits = visits,
                appLabels = appLabels,
                gaps = gaps,
                clock = clock,
                startDate = prevAnnual.periodStartDate,
                endDate = prevAnnual.periodEndDate,
                consentStartMs = consentStartMs,
                nowMs = nowMs,
                hasClassifiedAppsOverride = hasClassifiedAppsOverride,
            )
            if (useDistractions && summary.isComplete && prevSummary.isComplete && prevSummary.hasClassifiedApps) {
                val curDailyAvgMin = TimeFormatting.roundMsToMinutes(summary.distractionMs / summary.totalDaysInPeriod.coerceAtLeast(1))
                val prevDailyAvgMin = TimeFormatting.roundMsToMinutes(prevSummary.distractionMs / prevSummary.totalDaysInPeriod.coerceAtLeast(1))
                val diff = prevDailyAvgMin - curDailyAvgMin
                comparisonHeadline = when {
                    diff > 0L -> "You spent $diff fewer minutes a day on distractions than last year."
                    diff < 0L -> "You spent ${abs(diff)} more minutes a day on distractions than last year."
                    else -> "You averaged the same daily distraction time as last year."
                }
                comparisonDetail = "$curDailyAvgMin min/day vs $prevDailyAvgMin min/day previously"
            } else if (lowestComplete != null && useDistractions) {
                comparisonHeadline = "Lowest complete month: ${lowestComplete.label} (${lowestComplete.dailyAverageMinutes} min/day)."
                comparisonDetail = if (!summary.isComplete) {
                    "Year-over-year comparison skipped because full-year coverage is incomplete."
                } else null
            } else if (lowestComplete != null) {
                comparisonHeadline = "Lightest complete month: ${lowestComplete.label} (${lowestComplete.dailyAverageMinutes} min/day total)."
            } else {
                comparisonDetail = "Comparison skipped because full-period coverage is incomplete."
            }
        }

        // Card 5: Goal suggestion
        val activeDays = summary.trackedDaysCount.coerceAtLeast(1)
        val dailyAvgMin = if (useDistractions) {
            TimeFormatting.roundMsToMinutes(summary.distractionMs / activeDays)
        } else {
            TimeFormatting.roundMsToMinutes(summary.totalMs / activeDays)
        }
        val suggested = when {
            currentBudgetMinutes != null -> currentBudgetMinutes.coerceIn(1, 1440)
            dailyAvgMin >= 20L -> ((dailyAvgMin * 0.85) / 5.0).roundToInt().times(5).coerceIn(15, 1440)
            else -> 60
        }

        return RecapStoryPayload(
            editionKey = spec.editionKey,
            kind = spec.kind,
            title = spec.title,
            periodLabel = periodLabel,
            periodStartDate = spec.periodStartDate.toString(),
            periodEndDate = spec.periodEndDate.toString(),
            releaseDate = spec.releaseDate.toString(),
            hasData = true,
            hasClassifications = useDistractions,
            isComplete = summary.isComplete,
            coverageLabel = coverageLabel,
            trackedDaysCount = summary.trackedDaysCount,
            totalDaysInPeriod = summary.totalDaysInPeriod,
            totalMs = summary.totalMs,
            equivalentFullDaysText = equivalentFullDaysText,
            openingHeadline = openingHeadline,
            distractionMs = if (useDistractions) summary.distractionMs else 0L,
            distractionSharePercent = if (useDistractions) summary.distractionSharePercent else 0,
            distractionHeadline = card2Headline,
            topThreeApps = topThreeApps,
            busiestHour = busiestHour,
            busiestHourLabel = busiestHourLabel,
            busiestHourHeadline = busiestHourHeadline,
            busiestHourDurationMs = busiestHourDurationMs,
            busiestHourDailyBreakdown = busiestDailyBreakdown,
            comparisonHeadline = comparisonHeadline,
            comparisonDetail = comparisonDetail,
            monthlyBreakdown = monthlyBreakdown,
            lowestCompleteMonthLabel = lowestMonthLabel,
            lowestCompleteMonthDailyAvgMin = lowestMonthAvgMin,
            suggestedGoalMinutes = suggested,
            goalHeadline = "Want to try $suggested minutes a day?",
        )
    }

    private fun buildCoverageLabel(summary: PeriodSummary): String {
        if (summary.isComplete) {
            return "Complete period · ${summary.totalDaysInPeriod} of ${summary.totalDaysInPeriod} days"
        }
        val start = summary.coveredStartDate ?: summary.startDate
        val end = summary.coveredEndDate ?: summary.endDate
        return if (end.isBefore(start)) {
            "Partial coverage · 0 of ${summary.totalDaysInPeriod} days"
        } else {
            "Partial · Covers ${start.format(monthDayFmt)}–${end.format(monthDayFmt)} · ${summary.trackedDaysCount} of ${summary.totalDaysInPeriod} days"
        }
    }

    private fun buildBusiestHourDailyBreakdown(
        visits: List<EffectiveVisit>,
        startDate: LocalDate,
        endDate: LocalDate,
        hour: Int,
        clock: ReportingClock,
        onlyDistractions: Boolean,
    ): List<DailyHourStat> {
        val byDate = mutableMapOf<String, Long>()
        for (visit in visits) {
            if (onlyDistractions && visit.effectiveLabel != AppLabel.DISTRACTION) continue
            val d = LocalDate.parse(visit.reportingDate)
            if (d.isBefore(startDate) || d.isAfter(endDate)) continue
            val ms = clock.hourOverlapMs(d, visit.startMs, visit.endMs)[hour]
            if (ms > 0L) {
                byDate[visit.reportingDate] = (byDate[visit.reportingDate] ?: 0L) + ms
            }
        }
        return byDate.entries
            .sortedBy { it.key }
            .map { DailyHourStat(date = it.key, durationMs = it.value) }
    }
}
