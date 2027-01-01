package com.example.timeback.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundWindowTrackerTest {

    @Test
    fun normalCloseRemovesPreviousPackageOnceStopped() {
        val tracker = ForegroundWindowTracker(pipGraceMs = 1_500L)
        val t0 = 1_000_000L

        tracker.processEvents(
            listOf(
                RawUsageEvent(t0, RawEventType.ACTIVITY_RESUMED, "com.google.android.youtube", "WatchActivity"),
                RawUsageEvent(t0 + 1_000L, RawEventType.ACTIVITY_PAUSED, "com.google.android.youtube", "WatchActivity"),
                RawUsageEvent(t0 + 1_050L, RawEventType.ACTIVITY_RESUMED, "com.android.launcher3", "Launcher"),
            )
        )

        // Mid-transition (< 1500ms paused), closing animation doesn't falsely flag YouTube as PiP
        assertEquals(listOf("com.android.launcher3"), tracker.visiblePackages(t0 + 1_400L))

        // Once Android calls onStop, YouTube is completely gone even after 1500ms
        tracker.processEvent(
            RawUsageEvent(t0 + 1_500L, RawEventType.ACTIVITY_STOPPED, "com.google.android.youtube", "WatchActivity")
        )
        assertEquals(listOf("com.android.launcher3"), tracker.visiblePackages(t0 + 5_000L))
    }

    @Test
    fun pipWindowRemainsVisibleWhenPausedWithoutStoppedOrDestroyed() {
        val tracker = ForegroundWindowTracker(pipGraceMs = 1_500L)
        val t0 = 2_000_000L

        tracker.processEvents(
            listOf(
                RawUsageEvent(t0, RawEventType.ACTIVITY_RESUMED, "com.google.android.youtube", "WatchActivity"),
                RawUsageEvent(t0 + 2_000L, RawEventType.ACTIVITY_PAUSED, "com.google.android.youtube", "WatchActivity"),
                RawUsageEvent(t0 + 2_050L, RawEventType.ACTIVITY_RESUMED, "com.android.launcher3", "Launcher"),
            )
        )

        // After 1500ms without STOPPED/DESTROYED, PiP window stays visible alongside Launcher
        val visibleInPip = tracker.visiblePackages(t0 + 3_500L)
        assertTrue("com.android.launcher3" in visibleInPip)
        assertTrue("com.google.android.youtube" in visibleInPip)

        // Re-expanding PiP back to full screen keeps YouTube resumed first
        tracker.processEvent(
            RawUsageEvent(t0 + 4_000L, RawEventType.ACTIVITY_RESUMED, "com.google.android.youtube", "WatchActivity")
        )
        assertEquals("com.google.android.youtube", tracker.visiblePackages(t0 + 4_100L).first())

        // Dismissing PiP emits ACTIVITY_DESTROYED and clears YouTube cleanly
        tracker.processEvent(
            RawUsageEvent(t0 + 5_000L, RawEventType.ACTIVITY_DESTROYED, "com.google.android.youtube", "WatchActivity")
        )
        assertEquals(listOf("com.android.launcher3"), tracker.visiblePackages(t0 + 7_000L))
    }

    @Test
    fun splitScreenAndMultiResumeFloatingWindowsExposeAllResumedPackages() {
        val tracker = ForegroundWindowTracker()
        val t0 = 3_000_000L

        tracker.processEvents(
            listOf(
                RawUsageEvent(t0, RawEventType.ACTIVITY_RESUMED, "com.instagram.android", "MainActivity"),
                RawUsageEvent(t0 + 200L, RawEventType.ACTIVITY_RESUMED, "com.whatsapp", "HomeActivity"),
            )
        )

        val visible = tracker.visiblePackages(t0 + 500L)
        assertTrue("com.instagram.android" in visible)
        assertTrue("com.whatsapp" in visible)
    }

    @Test
    fun blankClassNameStopsAllComponentsForPackageAndScreenOffClearsVisibility() {
        val tracker = ForegroundWindowTracker()
        val t0 = 4_000_000L

        tracker.processEvents(
            listOf(
                RawUsageEvent(t0, RawEventType.ACTIVITY_RESUMED, "com.instagram.android", "FeedActivity"),
                RawUsageEvent(t0 + 100L, RawEventType.SCREEN_NON_INTERACTIVE),
            )
        )
        assertTrue(tracker.visiblePackages(t0 + 200L).isEmpty())

        tracker.processEvent(RawUsageEvent(t0 + 300L, RawEventType.SCREEN_INTERACTIVE))
        assertFalse(tracker.visiblePackages(t0 + 400L).isEmpty())

        tracker.processEvent(RawUsageEvent(t0 + 500L, RawEventType.ACTIVITY_STOPPED, "com.instagram.android", ""))
        assertTrue(tracker.visiblePackages(t0 + 600L).isEmpty())
    }

    @Test
    fun colorOsRecentsDragIntoFloatingWindowRemainsDetectedAlongsideLauncher() {
        val tracker = ForegroundWindowTracker(pipGraceMs = 1_500L)
        val t0 = 5_000_000L

        // User opens Instagram, swipes up to Recents ("Release to open in floating window"), drops it open
        tracker.processEvents(
            listOf(
                RawUsageEvent(t0, RawEventType.ACTIVITY_RESUMED, "com.instagram.android", "MainActivity"),
                RawUsageEvent(t0 + 800L, RawEventType.ACTIVITY_PAUSED, "com.instagram.android", "MainActivity"),
                RawUsageEvent(t0 + 820L, RawEventType.ACTIVITY_RESUMED, "com.android.launcher", "Launcher"),
                RawUsageEvent(t0 + 1_100L, RawEventType.ACTIVITY_STOPPED, "com.instagram.android", "MainActivity"),
                // User drops Instagram into floating window over Launcher
                RawUsageEvent(t0 + 1_600L, RawEventType.ACTIVITY_RESUMED, "com.instagram.android", "MainActivity"),
            )
        )

        val visible = tracker.visiblePackages(t0 + 1_700L)
        assertTrue("com.instagram.android" in visible)
        assertTrue("com.android.launcher" in visible)
        assertEquals(t0 + 1_600L, tracker.latestResumedByPackage()["com.instagram.android"])
    }
}
