package com.example.timeback.domain

import com.example.timeback.lock.SocialPasswordHasher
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
        val lease = ActiveSessionLease(
            packageName = "com.instagram.android",
            startMs = start,
            allocatedDurationMs = 5L * 60_000L,
            maxEndMs = start + 5L * 60_000L,
            lastHeartbeatMs = start + 120_000L,
            selectedMinutes = 5,
        )

        val (sliceAfterKill, expired) = SocialLockEngine.reconcileInterruptedLease(
            lease = lease,
            nowMs = start + 45L * 60_000L,
        )
        assertNotNull(sliceAfterKill)
        assertEquals(5L * 60_000L, sliceAfterKill?.durationMs)
        assertTrue(expired)
    }

    @Test
    fun tamperDetectionRequiresPasswordOnlyWhenWeakeningEnabledRules() {
        val base = SocialLockConfig(
            enabled = true,
            hasPassword = true,
            hourlyCapMinutes = 5,
            lockedPackages = setOf("com.instagram.android", "com.reddit.frontpage"),
            youtubeLockMode = YouTubeLockMode.FULL_APP,
            chromeSocialGuardEnabled = true,
        )

        // Tightening / adding packages does not require password
        assertFalse(
            SocialLockEngine.requiresTamperPassword(
                base,
                base.copy(lockedPackages = base.lockedPackages + "com.twitter.android"),
            )
        )
        // Turning off requires password
        assertTrue(SocialLockEngine.requiresTamperPassword(base, base.copy(enabled = false)))
        // Increasing 5m -> 10m requires password
        assertTrue(SocialLockEngine.requiresTamperPassword(base, base.copy(hourlyCapMinutes = 10)))
        // Removing Reddit requires password
        assertTrue(SocialLockEngine.requiresTamperPassword(base, base.copy(lockedPackages = setOf("com.instagram.android"))))
        // Weakening YouTube Full -> Shorts or Off requires password
        assertTrue(SocialLockEngine.requiresTamperPassword(base, base.copy(youtubeLockMode = YouTubeLockMode.SHORTS_ONLY)))
        // Turning off Chrome guard requires password
        assertTrue(SocialLockEngine.requiresTamperPassword(base, base.copy(chromeSocialGuardEnabled = false)))
    }

    @Test
    fun passwordValidationAndPbkdf2HashingWorkEndToEnd() {
        assertNotNull(SocialLockPolicy.validateNewPassword("shortpass", "shortpass"))
        assertNotNull(SocialLockPolicy.validateNewPassword("twenty+char-password1", "different+password1234"))
        assertNull(SocialLockPolicy.validateNewPassword("my calm focus boundary 2026", "my calm focus boundary 2026"))

        val hash = SocialPasswordHasher.hashPassword("my calm focus boundary 2026")
        assertTrue(SocialPasswordHasher.verifyPassword("my calm focus boundary 2026", hash))
        assertFalse(SocialPasswordHasher.verifyPassword("wrong password candidate!!", hash))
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
}
