package com.example.timeback

import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.timeback.data.AppPreferences
import com.example.timeback.data.TimebackRepository
import com.example.timeback.data.UsageSource
import com.example.timeback.data.db.TimebackDatabase
import com.example.timeback.domain.AppLabel
import com.example.timeback.domain.GapReason
import com.example.timeback.domain.LockEventType
import com.example.timeback.domain.RawEventType
import com.example.timeback.domain.RawUsageEvent
import com.example.timeback.domain.SocialLockConfig
import com.example.timeback.domain.SocialUsageInterval
import com.example.timeback.domain.UsageAggregator
import com.example.timeback.domain.YouTubeLockMode
import com.example.timeback.widget.WidgetSnapshotStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class TimebackRepositoryInstrumentedTest {

    private lateinit var context: Context
    private lateinit var db: TimebackDatabase
    private lateinit var prefs: AppPreferences
    private lateinit var fakeSource: FakeUsageSource
    private var fakeNowMs: Long = 0L
    private var fakeElapsedMs: Long = 100_000L

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TimebackDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = AppPreferences(context)
        prefs.clearAll()
        WidgetSnapshotStore.clear(context)
        fakeSource = FakeUsageSource()
        val zone = ZoneId.systemDefault()
        fakeNowMs = ZonedDateTime.of(2026, 12, 15, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        fakeElapsedMs = 500_000L
    }

    @After
    fun tearDown() {
        prefs.clearAll()
        WidgetSnapshotStore.clear(context)
        db.close()
    }

    private fun createRepo(): TimebackRepository = TimebackRepository(
        appContext = context,
        database = db,
        preferences = prefs,
        usageSource = fakeSource,
        nowProvider = { fakeNowMs },
        elapsedRealtimeProvider = { fakeElapsedMs },
        widgetRefreshHook = { },
        scheduleWorkHook = { },
        cancelWorkHook = { },
    )

    @Test
    fun recovery_repeatSync_reboot_revokeAndRestore_noDuplicatesOrInventedTime() = runTest {
        val repo = createRepo()
        val t0 = fakeNowMs
        fakeSource.hasAccess = true
        repo.onUsageAccessGrantedFromOnboarding(setOf("com.video"), 60, completeOnboarding = true)

        // Add two visits after consent
        fakeSource.events.addAll(
            listOf(
                RawUsageEvent(t0 + 10_000L, RawEventType.ACTIVITY_RESUMED, "com.video", "Main"),
                RawUsageEvent(t0 + 130_000L, RawEventType.ACTIVITY_PAUSED, "com.video", "Main"),
            )
        )
        fakeNowMs = t0 + 180_000L
        fakeElapsedMs += 180_000L
        repo.syncNow(manual = true)
        repo.syncNow(manual = true) // Repeat sync must not duplicate

        val afterRepeat = repo.stateFlow.first()
        assertEquals(1, afterRepeat.visits.size)
        assertEquals(120_000L, afterRepeat.visits.first().durationMs)

        // Revoke access during sync
        fakeSource.hasAccess = false
        fakeNowMs += 300_000L
        repo.syncNow(manual = false)

        // Restore access & reboot happened (elapsedRealtime reset)
        fakeSource.hasAccess = true
        fakeNowMs += 600_000L
        fakeElapsedMs = 30_000L
        repo.syncNow(manual = true)

        val restored = repo.stateFlow.first()
        assertEquals(1, restored.visits.size) // No invented time
        assertTrue(restored.gaps.any { it.reason == GapReason.REVOKED_ACCESS })
        assertTrue(restored.gaps.any { it.reason == GapReason.REBOOT })
    }

    @Test
    fun historyEdits_consistencyAcrossSurfaces_andDeleteAllClearsEverything() = runTest {
        val repo = createRepo()
        val zone = ZoneId.systemDefault()
        // Start in November 2026 so December close produces a saved monthly recap
        val novDay = ZonedDateTime.of(2026, 11, 20, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
        fakeNowMs = novDay
        fakeSource.hasAccess = true
        repo.onUsageAccessGrantedFromOnboarding(emptySet(), 60, completeOnboarding = true)

        // Two visits in Nov: v1 (30 min) and v2 (20 min) for com.tube (starts UNCLASSIFIED)
        val v1Start = novDay + 60_000L
        val v2Start = novDay + 4_000_000L
        fakeSource.events.addAll(
            listOf(
                RawUsageEvent(v1Start, RawEventType.ACTIVITY_RESUMED, "com.tube", "Player"),
                RawUsageEvent(v1Start + 30L * 60_000L, RawEventType.ACTIVITY_PAUSED, "com.tube", "Player"),
                RawUsageEvent(v2Start, RawEventType.ACTIVITY_RESUMED, "com.tube", "Tutorial"),
                RawUsageEvent(v2Start + 20L * 60_000L, RawEventType.ACTIVITY_PAUSED, "com.tube", "Tutorial"),
            )
        )
        fakeNowMs = v2Start + 25L * 60_000L
        repo.syncNow(manual = true)

        // Move into Dec 15, 2026 and add a 15-min visit today
        val decDay = ZonedDateTime.of(2026, 12, 15, 11, 0, 0, 0, zone).toInstant().toEpochMilli()
        fakeNowMs = decDay
        fakeSource.events.addAll(
            listOf(
                RawUsageEvent(decDay - 1_200_000L, RawEventType.ACTIVITY_RESUMED, "com.tube", "Shorts"),
                RawUsageEvent(decDay - 300_000L, RawEventType.ACTIVITY_PAUSED, "com.tube", "Shorts"),
            )
        )
        repo.syncNow(manual = true)

        // Override Nov tutorial visit (v2) to INTENTIONAL
        val stateBeforeEdit = repo.stateFlow.first()
        val novVisit2 = stateBeforeEdit.visits.first { it.startMs == v2Start }
        repo.overrideVisit(novVisit2.id, AppLabel.INTENTIONAL)

        // Default edit (future only) must NOT alter retained Nov visits
        repo.classifyApp("com.tube", AppLabel.DISTRACTION, updateRetainedHistory = false)
        val afterFutureOnly = repo.stateFlow.first()
        val novVisit1AfterFuture = afterFutureOnly.visits.first { it.startMs == v1Start }
        assertEquals(AppLabel.UNCLASSIFIED, novVisit1AfterFuture.effectiveLabel)

        // Explicit retained history update MUST update v1 & today's visit while preserving v2 override
        repo.classifyApp("com.tube", AppLabel.DISTRACTION, updateRetainedHistory = true)
        val afterRetained = repo.stateFlow.first()
        val updatedV1 = afterRetained.visits.first { it.startMs == v1Start }
        val updatedV2 = afterRetained.visits.first { it.startMs == v2Start }
        assertEquals(AppLabel.DISTRACTION, updatedV1.effectiveLabel)
        assertEquals(AppLabel.INTENTIONAL, updatedV2.effectiveLabel) // Session override preserved!

        // Consistency: Today summary, WidgetSnapshot, and Nov Recap match!
        val today = afterRetained.reportingClock.dateForInstant(fakeNowMs)
        val appMap = afterRetained.apps.associate { it.packageName to (it.displayName to it.label) }
        val todaySummary = UsageAggregator.summarizePeriod(
            visits = afterRetained.visits,
            appLabels = appMap,
            gaps = afterRetained.gaps,
            clock = afterRetained.reportingClock,
            startDate = today,
            endDate = today,
            consentStartMs = afterRetained.settings.consentGrantedAtMs,
            nowMs = fakeNowMs,
        )
        val widgetSnap = WidgetSnapshotStore.load(context, today.toString())
        assertEquals(todaySummary.distractionMinutes, widgetSnap.distractionMinutes)
        assertEquals(todaySummary.totalMinutes, widgetSnap.totalMinutes)

        // Nov recap exists with 1 record and updated distractionMs = 30 min (v1 only, since v2 is INTENTIONAL)
        val novRecap = afterRetained.recaps.first { it.editionKey == "MONTHLY_2026_11" }
        assertEquals(30L * 60_000L, novRecap.distractionMs)
        assertEquals(1, afterRetained.recaps.count { it.editionKey == "MONTHLY_2026_11" })

        // Delete all clears every surface and stops tracking
        repo.deleteAllData()
        val cleared = repo.stateFlow.first()
        assertTrue(cleared.visits.isEmpty())
        assertTrue(cleared.apps.isEmpty())
        assertTrue(cleared.recaps.isEmpty())
        assertTrue(cleared.gaps.isEmpty())
        assertTrue(cleared.settings.trackingPaused)
        assertNull(cleared.settings.consentGrantedAtMs)
        assertFalse(cleared.settings.onboardingCompleted)
        val clearedWidget = WidgetSnapshotStore.load(context, LocalDate.of(2026, 12, 15).toString())
        assertEquals(0L, clearedWidget.totalMinutes)
        assertEquals(0L, clearedWidget.distractionMinutes)
    }

    @Test
    fun socialLock_sharedQuota_tamperDeleteProtection_andStats() = runTest {
        val repo = createRepo()
        val password = "stay focused outside infinite feeds"
        repo.saveSocialLockPassword(password)
        repo.updateSocialLockConfig(
            SocialLockConfig(
                enabled = true,
                hasPassword = true,
                hourlyCapMinutes = 10,
                lockedPackages = setOf("com.instagram.android", "com.whatsapp"), // WhatsApp must be filtered out
                youtubeLockMode = YouTubeLockMode.SHORTS_ONLY,
                chromeSocialGuardEnabled = true,
            )
        )

        repo.recordLockEvent("com.instagram.android", LockEventType.INTERCEPTED)
        repo.recordLockEvent("com.instagram.android", LockEventType.OPENED_CHROME)
        repo.recordLockWindow(
            SocialUsageInterval(
                id = "win_1",
                packageName = "com.instagram.android",
                startMs = fakeNowMs - 15L * 60_000L,
                endMs = fakeNowMs - 10L * 60_000L,
            )
        )

        val snap = repo.stateFlow.first()
        assertFalse("com.whatsapp" in snap.settings.socialLockedPackages)
        assertTrue("com.instagram.android" in snap.settings.socialLockedPackages)
        assertEquals(1, snap.socialLockStats.interceptedTodayCount)
        assertEquals(1, snap.socialLockStats.chromeRedirectTodayCount)
        assertEquals(5L * 60_000L, snap.socialLockStats.remainingThisHourMs)

        // Delete all data is blocked without valid App Lock password while enabled
        assertFalse(repo.deleteAllData(verifiedLockPassword = "wrong password attempt!!"))
        assertTrue(prefs.current().socialLockEnabled)

        assertTrue(repo.deleteAllData(verifiedLockPassword = password))
        assertFalse(prefs.current().socialLockEnabled)
    }

    private class FakeUsageSource : UsageSource {
        var hasAccess = true
        val events = mutableListOf<RawUsageEvent>()

        override fun hasUsageAccess(): Boolean = hasAccess
        override fun openUsageAccessSettingsIntent(): Intent = Intent()
        override fun queryRawEvents(startMs: Long, endMs: Long): List<RawUsageEvent> =
            events.filter { it.timestampMs in startMs..endMs }

        override fun getExcludedPackages(): Set<String> = setOf("com.android.launcher3", "com.android.systemui")
        override fun resolveDisplayName(packageName: String): String =
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }

        override fun getInstalledUserApps(): List<Pair<String, String>> = listOf("com.tube" to "Tube")
        override fun isDeviceInteractive(): Boolean = true
        override fun isDeviceLocked(): Boolean = false
    }
}
