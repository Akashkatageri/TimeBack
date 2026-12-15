package com.example.timeback.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.max
import kotlin.math.min

data class TimeZoneRule(
    val effectiveDate: LocalDate,
    val zoneId: ZoneId,
)

data class DaySlice(
    val reportingDate: LocalDate,
    val zoneId: ZoneId,
    val startMs: Long,
    val endMs: Long,
)

/**
 * Manages prospective reporting time-zone changes at local day boundaries and
 * splits millisecond intervals across midnight & DST transitions accurately.
 */
class ReportingClock(rules: List<TimeZoneRule>) {

    private val sortedRules: List<TimeZoneRule> = if (rules.isEmpty()) {
        listOf(TimeZoneRule(LocalDate.of(1970, 1, 1), ZoneId.systemDefault()))
    } else {
        rules.sortedBy { it.effectiveDate }
            .fold(mutableListOf<TimeZoneRule>()) { acc, rule ->
                if (acc.isNotEmpty() && acc.last().effectiveDate == rule.effectiveDate) {
                    acc[acc.lastIndex] = rule
                } else {
                    acc.add(rule)
                }
                acc
            }
    }

    /**
     * Precomputes exact UTC transition instants for prospective timezone changes.
     * A change effective on [effectiveDate] begins at midnight of [effectiveDate] in the
     * previously active zone, ensuring prior days keep their exact boundary intact.
     */
    private data class RuleTransition(
        val transitionInstantMs: Long,
        val effectiveDate: LocalDate,
        val zoneId: ZoneId,
    )

    private val transitions: List<RuleTransition> = buildList {
        var prevZone = sortedRules.first().zoneId
        add(
            RuleTransition(
                transitionInstantMs = Long.MIN_VALUE,
                effectiveDate = sortedRules.first().effectiveDate,
                zoneId = prevZone,
            )
        )
        for (i in 1 until sortedRules.size) {
            val rule = sortedRules[i]
            val boundaryMs = rule.effectiveDate.atStartOfDay(prevZone).toInstant().toEpochMilli()
            add(
                RuleTransition(
                    transitionInstantMs = boundaryMs,
                    effectiveDate = rule.effectiveDate,
                    zoneId = rule.zoneId,
                )
            )
            prevZone = rule.zoneId
        }
    }

    fun zoneForDate(date: LocalDate): ZoneId {
        var active = sortedRules.first().zoneId
        for (rule in sortedRules) {
            if (!date.isBefore(rule.effectiveDate)) {
                active = rule.zoneId
            } else {
                break
            }
        }
        return active
    }

    fun currentZone(nowMs: Long): ZoneId {
        var active = transitions.first()
        for (t in transitions) {
            if (nowMs >= t.transitionInstantMs) {
                active = t
            } else {
                break
            }
        }
        return active.zoneId
    }

    fun pendingRule(nowMs: Long): TimeZoneRule? {
        val today = dateForInstant(nowMs)
        return sortedRules.lastOrNull { it.effectiveDate.isAfter(today) }
    }

    /**
     * Schedules a prospective time zone change starting at the next local day boundary.
     */
    fun scheduleProspectiveChange(newZone: ZoneId, nowMs: Long): TimeZoneRule {
        val currentDate = dateForInstant(nowMs)
        return TimeZoneRule(
            effectiveDate = currentDate.plusDays(1),
            zoneId = newZone,
        )
    }

    fun dateForInstant(instantMs: Long): LocalDate {
        var activeIdx = 0
        for (i in transitions.indices) {
            if (instantMs >= transitions[i].transitionInstantMs) {
                activeIdx = i
            } else {
                break
            }
        }
        val active = transitions[activeIdx]
        val zonedDate = Instant.ofEpochMilli(instantMs).atZone(active.zoneId).toLocalDate()
        return if (activeIdx > 0 && zonedDate.isBefore(active.effectiveDate)) {
            active.effectiveDate
        } else {
            zonedDate
        }
    }

    fun dayBoundsMs(date: LocalDate): TimeRange {
        val ruleIdx = sortedRules.indexOfLast { !date.isBefore(it.effectiveDate) }.coerceAtLeast(0)
        val rule = sortedRules[ruleIdx]
        val startMs = if (ruleIdx > 0 && date == rule.effectiveDate) {
            transitions[ruleIdx].transitionInstantMs
        } else {
            date.atStartOfDay(rule.zoneId).toInstant().toEpochMilli()
        }

        val nextDate = date.plusDays(1)
        val nextRuleIdx = sortedRules.indexOfLast { !nextDate.isBefore(it.effectiveDate) }.coerceAtLeast(0)
        val nextRule = sortedRules[nextRuleIdx]
        val endMs = if (nextRuleIdx > 0 && nextDate == nextRule.effectiveDate) {
            transitions[nextRuleIdx].transitionInstantMs
        } else {
            nextDate.atStartOfDay(nextRule.zoneId).toInstant().toEpochMilli()
        }
        return TimeRange(startMs = startMs, endMs = max(startMs, endMs))
    }

    fun splitAtDayBoundaries(startMs: Long, endMs: Long): List<DaySlice> {
        if (endMs <= startMs) return emptyList()
        val result = mutableListOf<DaySlice>()
        var cursorDate = dateForInstant(startMs)
        var cursorMs = startMs
        while (cursorMs < endMs) {
            val bounds = dayBoundsMs(cursorDate)
            val sliceStart = max(cursorMs, bounds.startMs)
            val sliceEnd = min(endMs, bounds.endMs)
            if (sliceEnd > sliceStart) {
                result.add(
                    DaySlice(
                        reportingDate = cursorDate,
                        zoneId = zoneForDate(cursorDate),
                        startMs = sliceStart,
                        endMs = sliceEnd,
                    )
                )
            }
            cursorDate = cursorDate.plusDays(1)
            cursorMs = max(cursorMs + 1L, bounds.endMs)
        }
        return result
    }

    /**
     * Derives millisecond overlap per clock hour (0..23) for a given reporting date.
     * Accurately handles 23-hour spring-forward and 25-hour fall-back DST days.
     */
    fun hourOverlapMs(date: LocalDate, intervalStartMs: Long, intervalEndMs: Long): LongArray {
        val buckets = LongArray(24)
        if (intervalEndMs <= intervalStartMs) return buckets
        val bounds = dayBoundsMs(date)
        val clippedStart = max(intervalStartMs, bounds.startMs)
        val clippedEnd = min(intervalEndMs, bounds.endMs)
        if (clippedEnd <= clippedStart) return buckets

        val zone = zoneForDate(date)
        var hourStart: ZonedDateTime = Instant.ofEpochMilli(bounds.startMs).atZone(zone)
        // Walk each real hour interval inside [bounds.startMs, bounds.endMs) so DST repeated/skipped hours sum seamlessly
        while (hourStart.toInstant().toEpochMilli() < bounds.endMs) {
            val nextHour = hourStart.plusHours(1)
            val hStartMs = max(bounds.startMs, hourStart.toInstant().toEpochMilli())
            val hEndMs = min(bounds.endMs, nextHour.toInstant().toEpochMilli())
            if (hEndMs > hStartMs) {
                val overlap = min(clippedEnd, hEndMs) - max(clippedStart, hStartMs)
                if (overlap > 0L) {
                    val hourIndex = hourStart.hour.coerceIn(0, 23)
                    buckets[hourIndex] += overlap
                }
            }
            hourStart = nextHour
        }
        return buckets
    }
}
