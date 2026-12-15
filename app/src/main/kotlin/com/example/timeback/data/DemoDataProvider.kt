package com.example.timeback.data

import com.example.timeback.data.db.AppClassificationEntity
import com.example.timeback.data.db.AppVisitEntity
import com.example.timeback.data.db.RecapEntity
import com.example.timeback.domain.AppLabel
import com.example.timeback.domain.RecapCalendarEngine
import com.example.timeback.domain.RecapStoryGenerator
import com.example.timeback.domain.ReportingClock
import com.example.timeback.domain.TimeZoneRule
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

data class DemoDataset(
    val apps: List<AppClassificationEntity>,
    val visits: List<AppVisitEntity>,
    val recaps: List<RecapEntity>,
    val consentStartMs: Long,
    val suggestedBudgetMinutes: Int,
)

/**
 * Provides isolated, clearly labeled demo data when the user declines Usage Access on first
 * session so they can explore Today, Apps, App Detail, and Story Recaps without inventing real data.
 */
object DemoDataProvider {

    private val json = Json { encodeDefaults = true }

    fun buildDemoDataset(nowMs: Long, zone: ZoneId): DemoDataset {
        val clock = ReportingClock(listOf(TimeZoneRule(LocalDate.of(1970, 1, 1), zone)))
        val today = clock.dateForInstant(nowMs)
        val prevMonth = YearMonth.from(today).minusMonths(1)
        val twoMonthsAgo = YearMonth.from(today).minusMonths(2)
        val consentDate = twoMonthsAgo.atDay(1)
        val consentStartMs = consentDate.atStartOfDay(zone).toInstant().toEpochMilli()

        val apps = listOf(
            AppClassificationEntity("demo.social.scroll", "ReelStream", AppLabel.DISTRACTION, nowMs),
            AppClassificationEntity("demo.video.clips", "ClipBox", AppLabel.DISTRACTION, nowMs),
            AppClassificationEntity("demo.news.feed", "PulseFeed", AppLabel.DISTRACTION, nowMs),
            AppClassificationEntity("demo.chat.friends", "ChatCircle", AppLabel.UNCLASSIFIED, nowMs),
            AppClassificationEntity("demo.maps.nav", "Wayfinder Maps", AppLabel.INTENTIONAL, nowMs),
            AppClassificationEntity("demo.notes.study", "Read & Notes", AppLabel.INTENTIONAL, nowMs),
        )
        val appLabelMap = apps.associate { it.packageName to (it.displayName to it.label) }
        val visits = mutableListOf<AppVisitEntity>()

        fun addVisit(
            date: LocalDate,
            hour: Int,
            minute: Int,
            durationMin: Int,
            pkg: String,
            defaultLabel: AppLabel,
            overrideLabel: AppLabel? = null,
        ) {
            val startZdt = date.atTime(LocalTime.of(hour, minute)).atZone(zone)
            val startMs = startZdt.toInstant().toEpochMilli()
            val endMs = startMs + durationMin * 60_000L
            if (endMs > nowMs) return
            visits.add(
                AppVisitEntity(
                    id = "demo_${date}_${pkg}_$startMs",
                    packageName = pkg,
                    startMs = startMs,
                    endMs = endMs,
                    durationMs = endMs - startMs,
                    reportingDate = date.toString(),
                    zoneId = zone.id,
                    appliedAppLabel = defaultLabel,
                    sessionOverrideLabel = overrideLabel,
                )
            )
        }

        // Populate today with realistic visits (matching PDF example feel: ~95m distraction, ~260m total)
        addVisit(today, 8, 10, 18, "demo.notes.study", AppLabel.INTENTIONAL)
        addVisit(today, 9, 5, 22, "demo.social.scroll", AppLabel.DISTRACTION)
        addVisit(today, 12, 15, 25, "demo.video.clips", AppLabel.DISTRACTION)
        addVisit(today, 12, 45, 20, "demo.chat.friends", AppLabel.UNCLASSIFIED)
        addVisit(today, 14, 10, 35, "demo.maps.nav", AppLabel.INTENTIONAL)
        addVisit(today, 16, 20, 15, "demo.video.clips", AppLabel.INTENTIONAL, overrideLabel = AppLabel.INTENTIONAL) // Tutorial override!
        addVisit(today, 17, 30, 18, "demo.news.feed", AppLabel.DISTRACTION)
        addVisit(today, 18, 5, 30, "demo.chat.friends", AppLabel.UNCLASSIFIED)
        addVisit(today, 21, 15, 30, "demo.social.scroll", AppLabel.DISTRACTION)

        // Populate past 60 days so weekly comparison & monthly recaps are complete and vivid
        var d = consentDate
        while (d.isBefore(today)) {
            val isOlderMonth = YearMonth.from(d) == twoMonthsAgo
            val extra = if (isOlderMonth) 12 else 0
            addVisit(d, 8, 30, 20, "demo.notes.study", AppLabel.INTENTIONAL)
            addVisit(d, 12, 20, 22 + extra, "demo.social.scroll", AppLabel.DISTRACTION)
            addVisit(d, 15, 10, 18, "demo.chat.friends", AppLabel.UNCLASSIFIED)
            addVisit(d, 18, 0, 15, "demo.maps.nav", AppLabel.INTENTIONAL)
            addVisit(d, 22, 10, 32 + extra, "demo.video.clips", AppLabel.DISTRACTION)
            addVisit(d, 22, 48, 16, "demo.news.feed", AppLabel.DISTRACTION)
            d = d.plusDays(1)
        }

        val effectiveVisits = visits.map { it.toEffectiveVisit() }
        val prevSpec = RecapCalendarEngine.monthlyEditionSpec(prevMonth)
        val olderSpec = RecapCalendarEngine.monthlyEditionSpec(twoMonthsAgo)

        val prevStory = RecapStoryGenerator.generate(
            spec = prevSpec,
            visits = effectiveVisits,
            appLabels = appLabelMap,
            gaps = emptyList(),
            clock = clock,
            consentStartMs = consentStartMs,
            nowMs = nowMs,
            currentBudgetMinutes = 60,
        )
        val olderStory = RecapStoryGenerator.generate(
            spec = olderSpec,
            visits = effectiveVisits,
            appLabels = appLabelMap,
            gaps = emptyList(),
            clock = clock,
            consentStartMs = consentStartMs,
            nowMs = nowMs,
            currentBudgetMinutes = 60,
        )

        val recaps = listOf(
            RecapEntity(
                editionKey = prevSpec.editionKey,
                kind = prevSpec.kind,
                title = prevSpec.title,
                periodStartDate = prevSpec.periodStartDate.toString(),
                periodEndDate = prevSpec.periodEndDate.toString(),
                releaseDate = prevSpec.releaseDate.toString(),
                generatedAtMs = nowMs,
                notificationSentAtMs = null,
                notificationId = prevSpec.notificationId,
                storyJson = json.encodeToString(prevStory),
            ),
            RecapEntity(
                editionKey = olderSpec.editionKey,
                kind = olderSpec.kind,
                title = olderSpec.title,
                periodStartDate = olderSpec.periodStartDate.toString(),
                periodEndDate = olderSpec.periodEndDate.toString(),
                releaseDate = olderSpec.releaseDate.toString(),
                generatedAtMs = nowMs,
                notificationSentAtMs = null,
                notificationId = olderSpec.notificationId,
                storyJson = json.encodeToString(olderStory),
            ),
        )

        return DemoDataset(
            apps = apps,
            visits = visits.sortedBy { it.startMs },
            recaps = recaps,
            consentStartMs = consentStartMs,
            suggestedBudgetMinutes = 60,
        )
    }
}
