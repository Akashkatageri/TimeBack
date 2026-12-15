package com.example.timeback.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

data class RecapEditionSpec(
    val editionKey: String,
    val kind: RecapKind,
    val title: String,
    val periodStartDate: LocalDate,
    val periodEndDate: LocalDate,
    val releaseDate: LocalDate,
    val notificationId: Int,
)

/**
 * Pure calendar & release rules for Monthly and Annual Timeback recaps.
 */
object RecapCalendarEngine {

    /**
     * Monthly edition closes at midnight after its last day and releases on the first day of
     * the following month (with optional reminder at/after 09:00 on that day).
     */
    fun monthlyEditionSpec(month: YearMonth): RecapEditionSpec {
        val start = month.atDay(1)
        val end = month.atEndOfMonth()
        val release = month.plusMonths(1).atDay(1)
        val key = "MONTHLY_${month.year}_${month.monthValue.toString().padStart(2, '0')}"
        val monthName = month.month.name.lowercase().replaceFirstChar { it.uppercase() }
        return RecapEditionSpec(
            editionKey = key,
            kind = RecapKind.MONTHLY,
            title = "$monthName ${month.year} Recap",
            periodStartDate = start,
            periodEndDate = end,
            releaseDate = release,
            notificationId = notificationIdForKey(key),
        )
    }

    /**
     * Annual edition releases on the first Wednesday of December (always between Dec 1 and Dec 7).
     * It covers Dec 1 of (year - 1) through Nov 30 of (year).
     * Example: Dec 2, 2026 covers Dec 1, 2025 through Nov 30, 2026.
     */
    fun annualReleaseDate(releaseYear: Int): LocalDate {
        val decFirst = LocalDate.of(releaseYear, 12, 1)
        return decFirst.with(TemporalAdjusters.firstInMonth(DayOfWeek.WEDNESDAY))
    }

    fun annualEditionSpec(releaseYear: Int): RecapEditionSpec {
        val start = LocalDate.of(releaseYear - 1, 12, 1)
        val end = LocalDate.of(releaseYear, 11, 30)
        val release = annualReleaseDate(releaseYear)
        val key = "ANNUAL_$releaseYear"
        return RecapEditionSpec(
            editionKey = key,
            kind = RecapKind.ANNUAL,
            title = "$releaseYear Annual Recap",
            periodStartDate = start,
            periodEndDate = end,
            releaseDate = release,
            notificationId = notificationIdForKey(key),
        )
    }

    /**
     * Returns all due monthly and annual editions whose release moment has passed
     * as of [nowMs] in the reporting time zone, bounded since [consentStartMs].
     */
    fun dueEditions(
        consentStartMs: Long,
        nowMs: Long,
        clock: ReportingClock,
    ): List<RecapEditionSpec> {
        if (nowMs <= consentStartMs) return emptyList()
        val consentDate = clock.dateForInstant(consentStartMs)
        val today = clock.dateForInstant(nowMs)
        val due = mutableListOf<RecapEditionSpec>()

        // Monthly editions from consent month up to previous month
        var cursorMonth = YearMonth.from(consentDate)
        val currentMonth = YearMonth.from(today)
        while (cursorMonth.isBefore(currentMonth)) {
            val spec = monthlyEditionSpec(cursorMonth)
            val closeMs = clock.dayBoundsMs(spec.releaseDate).startMs
            if (nowMs >= closeMs && !spec.periodEndDate.isBefore(consentDate)) {
                due.add(spec)
            }
            cursorMonth = cursorMonth.plusMonths(1)
        }

        // Annual editions from consent year through current year
        for (year in consentDate.year..(today.year)) {
            val spec = annualEditionSpec(year)
            val releaseStartMs = clock.dayBoundsMs(spec.releaseDate).startMs
            if (nowMs >= releaseStartMs && !spec.periodEndDate.isBefore(consentDate)) {
                due.add(spec)
            }
        }

        return due.sortedBy { it.releaseDate }
    }

    /**
     * Checks whether the optional reminder can fire (>= 09:00 on or after releaseDate).
     * If WorkManager delayed work, catches up once when now >= 09:00 on releaseDate or any later day.
     */
    fun isReminderDue(
        spec: RecapEditionSpec,
        nowMs: Long,
        clock: ReportingClock,
    ): Boolean {
        val zone = clock.zoneForDate(spec.releaseDate)
        val reminderAtMs = spec.releaseDate
            .atTime(LocalTime.of(9, 0))
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
        return nowMs >= reminderAtMs
    }

    fun notificationIdForKey(editionKey: String): Int {
        // Deterministic positive Int per editionKey so repeated checks never emit duplicate notifications
        return (editionKey.hashCode() and 0x7FFFFFFF).coerceAtLeast(1000)
    }
}
