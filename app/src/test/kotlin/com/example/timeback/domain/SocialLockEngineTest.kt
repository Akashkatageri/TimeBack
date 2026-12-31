package com.example.timeback.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialLockEngineTest {

    @Test
    fun whatsappPackagesArePermanentlyExcluded() {
        assertTrue(SocialLockPolicy.isPermanentlyExcluded("com.whatsapp"))
        assertTrue(SocialLockPolicy.isPermanentlyExcluded("com.whatsapp.w4b"))

        val filtered = SocialLockPolicy.filterAllowedCustomPackages(
            setOf("com.whatsapp", "com.whatsapp.w4b", "com.instagram.android", "com.example.timeback")
        )
        assertEquals(setOf("com.instagram.android"), filtered)
    }

    @Test
    fun rollingQuotaSharesBudgetAcrossAllSocialAppsAndTracksRefill() {
        val now = 1_000_000_000L
        // Used 4m on Instagram 50m ago + 6m on Reddit 20m ago => 10m used in rolling 60m
        val slices = listOf(
            SocialUsageInterval("1", "com.instagram.android", now - 50L * 60_000L, now - 46L * 60_000L),
            SocialUsageInterval("2", "com.reddit.frontpage", now - 20L * 60_000L, now - 14L * 60_000L),
        )

        val quota = SocialLockEngine.computeRollingQuota(
            persistedIntervals = slices,
            activeLease = null,
            hourlyCapMinutes = 10,
            nowMs = now,
        )

        assertEquals(10L * 60_000L, quota.usedMs)
        assertEquals(0L, quota.remainingMs)
        assertFalse(quota.hasAtLeastOneMinuteLeft)
        // Oldest slice started 50m ago -> first minute rolls off after 11m from window start?
        // Window starts at now - 60m; slice starts 10m into window -> 10m + 1m = 11m until 1m is freed!
        assertEquals(11L * 60_000L, quota.nextRefillDelayMs)
    }

    @Test
    fun allowedSessionDurationsRespectCapAndRemainingMinutes() {
        val fullTen = SocialLockEngine.allowedSessionDurations(
            remainingMs = 10L * 60_000L,
            hourlyCapMinutes = 10,
        )
        assertEquals(listOf(2, 5, 10), fullTen.map { it.requestedMinutes })

        val fiveCapOnly = SocialLockEngine.allowedSessionDurations(
            remainingMs = 10L * 60_000L,
            hourlyCapMinutes = 5,
        )
        assertEquals(listOf(2, 5), fiveCapOnly.map { it.requestedMinutes })

        val partialFourMin = SocialLockEngine.allowedSessionDurations(
            remainingMs = 4L * 60_000L,
            hourlyCapMinutes = 10,
        )
        assertEquals(listOf(2, 5), partialFourMin.map { it.requestedMinutes })
        assertEquals(4L * 60_000L, partialFourMin.last().effectiveDurationMs)

        val underOneMin = SocialLockEngine.allowedSessionDurations(
            remainingMs = 45_000L,
            hourlyCapMinutes = 10,
        )
        assertTrue(underOneMin.isEmpty())
    }

    @Test
    fun reconcileInterruptedLeaseBoundsElapsedTimeToMaxEnd() {
        val start = 10_000_000L
        val lease = SocialLockEngine.startNewLease(
            activePackageName = "com.instagram.android",
            allocatedDurationMs = 5L * 60_000L,
            selectedMinutes = 5,
            nowMs = start,
        )

        // Killed mid-session at +2m -> saves 2m slice and pauses leftover 3m
        val (midPaused, midSlice) = SocialLockEngine.reconcileInterruptedLease(
            lease = lease,
            nowMs = start + 2L * 60_000L,
        )
        assertNotNull(midSlice)
        assertEquals(2L * 60_000L, midSlice?.durationMs)
        assertNotNull(midPaused)
        assertEquals(null, midPaused?.currentSegmentStartMs)
        assertEquals(3L * 60_000L, SocialLockEngine.remainingLeaseMs(midPaused!!, start + 10L * 60_000L))

        // Killed and recovered long after allocated 5m -> bounds to 5m slice and clears lease
        val (afterKillPaused, sliceAfterKill) = SocialLockEngine.reconcileInterruptedLease(
            lease = lease,
            nowMs = start + 45L * 60_000L,
        )
        assertNotNull(sliceAfterKill)
        assertEquals(5L * 60_000L, sliceAfterKill?.durationMs)
        assertEquals(null, afterKillPaused)
    }

    @Test
    fun launchTransitionGracePreservesBrandNewLeaseOnlyDuringLaunchWindow() {
        val start = 20_000_000L
        val lease = SocialLockEngine.startNewLease(
            activePackageName = "com.instagram.android",
            allocatedDurationMs = 5L * 60_000L,
            selectedMinutes = 5,
            nowMs = start,
        )

        // Immediately after unlock (launcher / finish transition): preserve lease
        assertTrue(SocialLockEngine.shouldPreserveLeaseDuringLaunchTransition(lease, start + 500L))
        assertTrue(SocialLockEngine.shouldPreserveLeaseDuringLaunchTransition(lease, start + 4_999L))

        // After launch settles (>= 5s), leaving the app pauses cleanly right away
        assertFalse(SocialLockEngine.shouldPreserveLeaseDuringLaunchTransition(lease, start + 5_000L))
        assertFalse(SocialLockEngine.shouldPreserveLeaseDuringLaunchTransition(lease, start + 20_000L))

        // Once already paused & resumed, no second launch grace applies
        val (paused, _) = SocialLockEngine.pauseLease(lease, start + 10_000L)
        val (resumed, _) = SocialLockEngine.resumeOrSwitchLease(
            lease = paused!!,
            activePackageName = "com.instagram.android",
            rollingQuotaRemainingMs = 10L * 60_000L,
            nowMs = start + 15_000L,
        )
        assertFalse(SocialLockEngine.shouldPreserveLeaseDuringLaunchTransition(resumed!!, start + 15_500L))
    }

    @Test
    fun pauseAndResumePreservesLeftoverActiveTimeAcrossAllLockedApps() {
        val t0 = 30_000_000L
        val lease = SocialLockEngine.startNewLease(
            activePackageName = "com.instagram.android",
            allocatedDurationMs = 2L * 60_000L,
            selectedMinutes = 2,
            nowMs = t0,
        )

        // Accidental close after 30s active usage pauses with 90s left
        val (paused1, slice1) = SocialLockEngine.pauseLease(lease, t0 + 30_000L)
        assertNotNull(paused1)
        assertNotNull(slice1)
        assertEquals("com.instagram.android", slice1?.packageName)
        assertEquals(30_000L, slice1?.durationMs)
        assertEquals(90_000L, SocialLockEngine.remainingLeaseMs(paused1!!, t0 + 30_000L))

        // Staying outside locked apps for 15 minutes does NOT burn any pass time or rolling quota
        val tReopen = t0 + 15L * 60_000L
        assertEquals(90_000L, SocialLockEngine.remainingLeaseMs(paused1, tReopen))
        val quotaWhilePaused = SocialLockEngine.computeRollingQuota(
            persistedIntervals = listOf(slice1!!),
            activeLease = paused1,
            hourlyCapMinutes = 10,
            nowMs = tReopen,
        )
        assertEquals(30_000L, quotaWhilePaused.usedMs)
        assertEquals(570_000L, quotaWhilePaused.remainingMs)

        // Re-opening ANY locked app (YouTube) resumes leftover 90s cleanly
        val (resumedYouTube, outgoing) = SocialLockEngine.resumeOrSwitchLease(
            lease = paused1,
            activePackageName = "com.google.android.youtube",
            rollingQuotaRemainingMs = quotaWhilePaused.remainingMs,
            nowMs = tReopen,
        )
        assertEquals(null, outgoing)
        assertNotNull(resumedYouTube)
        assertEquals("com.google.android.youtube", resumedYouTube?.activePackageName)
        assertEquals(90_000L, SocialLockEngine.remainingLeaseMs(resumedYouTube!!, tReopen))

        // Using 45s on YouTube and pausing leaves 45s; finishing final 45s clears lease
        val (paused2, slice2) = SocialLockEngine.pauseLease(resumedYouTube, tReopen + 45_000L)
        assertEquals(45_000L, slice2?.durationMs)
        assertEquals(45_000L, SocialLockEngine.remainingLeaseMs(paused2!!, tReopen + 50_000L))

        val (resumedAgain, _) = SocialLockEngine.resumeOrSwitchLease(
            lease = paused2,
            activePackageName = "com.instagram.android",
            rollingQuotaRemainingMs = 500_000L,
            nowMs = tReopen + 55_000L,
        )
        assertEquals(0L, SocialLockEngine.remainingLeaseMs(resumedAgain!!, tReopen + 100_000L))
        val (afterFinish, finalSlice) = SocialLockEngine.pauseLease(resumedAgain, tReopen + 120_000L)
        assertEquals(null, afterFinish)
        assertEquals(45_000L, finalSlice?.durationMs)
    }

    @Test
    fun pausedPassExpiresAfterSixtyMinuteSafetyWindow() {
        val t0 = 40_000_000L
        val lease = SocialLockEngine.startNewLease(
            activePackageName = "com.instagram.android",
            allocatedDurationMs = 5L * 60_000L,
            selectedMinutes = 5,
            nowMs = t0,
        )
        val (paused, _) = SocialLockEngine.pauseLease(lease, t0 + 60_000L)
        assertNotNull(paused)
        assertEquals(4L * 60_000L, SocialLockEngine.remainingLeaseMs(paused!!, t0 + 59L * 60_000L))

        // Once 60 minutes elapse since grant, leftover pass resets so old unlocks can't skip later locks
        assertEquals(0L, SocialLockEngine.remainingLeaseMs(paused, t0 + 60L * 60_000L))
        val (resumedAfterHour, _) = SocialLockEngine.resumeOrSwitchLease(
            lease = paused,
            activePackageName = "com.instagram.android",
            rollingQuotaRemainingMs = 10L * 60_000L,
            nowMs = t0 + 60L * 60_000L,
        )
        assertEquals(null, resumedAfterHour)
    }

    @Test
    fun switchingDirectlyBetweenLockedAppsCommitsOutgoingSliceAndKeepsSharedTimer() {
        val t0 = 50_000_000L
        val lease = SocialLockEngine.startNewLease(
            activePackageName = "com.google.android.youtube",
            allocatedDurationMs = 5L * 60_000L,
            selectedMinutes = 5,
            nowMs = t0,
        )

        val (switched, outgoingSlice) = SocialLockEngine.resumeOrSwitchLease(
            lease = lease,
            activePackageName = "com.instagram.android",
            rollingQuotaRemainingMs = 10L * 60_000L,
            nowMs = t0 + 90_000L,
        )
        assertNotNull(outgoingSlice)
        assertEquals("com.google.android.youtube", outgoingSlice?.packageName)
        assertEquals(90_000L, outgoingSlice?.durationMs)
        assertNotNull(switched)
        assertEquals("com.instagram.android", switched?.activePackageName)
        assertEquals(210_000L, SocialLockEngine.remainingLeaseMs(switched!!, t0 + 90_000L))
    }

    @Test
    fun tamperDetectionRequiresChallengeOnlyWhenWeakeningEnabledRules() {
        val base = SocialLockConfig(
            enabled = true,
            hourlyCapMinutes = 5,
            lockedPackages = setOf("com.instagram.android", "com.reddit.frontpage"),
            youtubeLockMode = YouTubeLockMode.FULL_APP,
            chromeSocialGuardEnabled = true,
        )

        // Tightening / adding packages does not require tamper challenge
        assertFalse(
            SocialLockEngine.requiresTamperChallenge(
                base,
                base.copy(lockedPackages = base.lockedPackages + "com.twitter.android"),
            )
        )
        // Turning off requires confirmation sentence
        assertTrue(SocialLockEngine.requiresTamperChallenge(base, base.copy(enabled = false)))
        // Increasing 5m -> 10m requires confirmation sentence
        assertTrue(SocialLockEngine.requiresTamperChallenge(base, base.copy(hourlyCapMinutes = 10)))
        // Removing Reddit requires confirmation sentence
        assertTrue(SocialLockEngine.requiresTamperChallenge(base, base.copy(lockedPackages = setOf("com.instagram.android"))))
        // Weakening YouTube Full -> Shorts or Off requires confirmation sentence
        assertTrue(SocialLockEngine.requiresTamperChallenge(base, base.copy(youtubeLockMode = YouTubeLockMode.SHORTS_ONLY)))
        // Turning off Chrome guard requires confirmation sentence
        assertTrue(SocialLockEngine.requiresTamperChallenge(base, base.copy(chromeSocialGuardEnabled = false)))
    }

    @Test
    fun challengeSentenceMatchingAndPrefixTrackingWorkAccurately() {
        val target = SocialLockPolicy.CHALLENGE_SENTENCES.first()
        assertTrue(SocialLockPolicy.matchesChallengeSentence(target, target))
        assertTrue(SocialLockPolicy.matchesChallengeSentence(target.lowercase(), target))
        assertTrue(SocialLockPolicy.matchesChallengeSentence("  ${target.lowercase()}   ", target))
        assertFalse(SocialLockPolicy.matchesChallengeSentence(target.dropLast(5), target))
        assertFalse(SocialLockPolicy.matchesChallengeSentence("", target))

        assertEquals(10, SocialLockPolicy.matchedPrefixLength(target.take(10), target))
        assertEquals(5, SocialLockPolicy.matchedPrefixLength(target.take(5) + "X", target))
        assertTrue(SocialLockPolicy.TAMPER_CHALLENGE_SENTENCES.isNotEmpty())
    }

    @Test
    fun chromeSocialGuardMatcherRestrictsOnlyTargetSocialHostsAndShorts() {
        assertNotNull(ChromeSocialGuardMatcher.matchRestrictedUrl("https://www.instagram.com/reels/"))
        assertNotNull(ChromeSocialGuardMatcher.matchRestrictedUrl("m.facebook.com/home.php"))
        assertNotNull(ChromeSocialGuardMatcher.matchRestrictedUrl("old.reddit.com/r/android"))
        assertNotNull(ChromeSocialGuardMatcher.matchRestrictedUrl("x.com/home"))
        assertNotNull(ChromeSocialGuardMatcher.matchRestrictedUrl("https://m.youtube.com/shorts/dQw4w9WgXcQ"))

        // Normal browsing & normal YouTube videos stay unrestricted
        assertNull(ChromeSocialGuardMatcher.matchRestrictedUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(ChromeSocialGuardMatcher.matchRestrictedUrl("https://developer.android.com/guide"))
        assertNull(ChromeSocialGuardMatcher.matchRestrictedUrl("web.whatsapp.com"))
        assertNull(ChromeSocialGuardMatcher.matchRestrictedUrl("instagram login search query"))
    }

    @Test
    fun appSelectionHelpersFilterExcludedAppsAndReportLockState() {
        val cfg = SocialLockConfig(
            enabled = false,
            lockedPackages = setOf("com.instagram.android", "com.custom.app"),
            youtubeLockMode = YouTubeLockMode.SHORTS_ONLY,
        )
        assertTrue(SocialLockEngine.isPackageSelectedForLock("com.instagram.android", cfg))
        assertTrue(SocialLockEngine.isPackageSelectedForLock("com.custom.app", cfg))
        assertTrue(SocialLockEngine.isPackageSelectedForLock("com.google.android.youtube", cfg))
        assertFalse(SocialLockEngine.isPackageSelectedForLock("com.whatsapp", cfg))

        val candidates = SocialLockEngine.selectableCustomApps(
            listOf(
                "com.whatsapp" to "WhatsApp",
                "com.instagram.android" to "Instagram",
                "com.google.android.youtube" to "YouTube",
                "com.android.chrome" to "Chrome",
                "com.custom.app" to "Custom App",
            )
        )
        assertEquals(listOf("com.custom.app" to "Custom App"), candidates)
    }

    @Test
    fun floatingWindowAndPipBypassDetectionCatchesMultiResumeFocusLossAndNonStoppingApps() {
        val resumeAt = 100_000L

        // Normal fullscreen Gate opening while locked app finishes stopping (< 1200ms) -> NOT floating
        assertFalse(
            SocialLockEngine.isFloatingOrMultiWindowLockedTarget(
                otherNonSystemAppsVisible = false,
                isGateOpenFullScreen = true,
                selfVisible = true,
                gateResumedAtMs = resumeAt,
                hasGateFocus = true,
                hadGateFocusSinceResume = true,
                nowMs = resumeAt + 500L,
            )
        )

        // ColorOS / OEM floating window alongside Launcher or WhatsApp -> immediately flagged
        assertTrue(
            SocialLockEngine.isFloatingOrMultiWindowLockedTarget(
                otherNonSystemAppsVisible = true,
                isGateOpenFullScreen = false,
                selfVisible = false,
                gateResumedAtMs = 0L,
                hasGateFocus = false,
                hadGateFocusSinceResume = false,
                nowMs = resumeAt,
            )
        )

        // Floating window drawing on top of full-screen Gate steals focus immediately
        assertTrue(
            SocialLockEngine.isFloatingOrMultiWindowLockedTarget(
                otherNonSystemAppsVisible = false,
                isGateOpenFullScreen = true,
                selfVisible = true,
                gateResumedAtMs = resumeAt,
                hasGateFocus = false,
                hadGateFocusSinceResume = true,
                nowMs = resumeAt + 100L,
            )
        )

        // Locked app still visible >= 1200ms after Gate resumed (never received STOPPED) -> flagged
        assertTrue(
            SocialLockEngine.isFloatingOrMultiWindowLockedTarget(
                otherNonSystemAppsVisible = false,
                isGateOpenFullScreen = true,
                selfVisible = true,
                gateResumedAtMs = resumeAt,
                hasGateFocus = false,
                hadGateFocusSinceResume = false,
                nowMs = resumeAt + 1_200L,
            )
        )
    }
}
