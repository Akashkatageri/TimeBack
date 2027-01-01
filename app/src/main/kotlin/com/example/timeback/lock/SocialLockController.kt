package com.example.timeback.lock

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import com.example.timeback.data.AndroidUsageSource
import com.example.timeback.data.AppPreferences
import com.example.timeback.data.TimebackRepository
import com.example.timeback.data.db.TimebackDatabase
import com.example.timeback.domain.ActiveSessionLease
import com.example.timeback.domain.LockEventType
import com.example.timeback.domain.RollingQuotaResult
import com.example.timeback.domain.SocialLockEngine
import com.example.timeback.domain.SocialLockPolicy
import com.example.timeback.domain.TimeFormatting
import com.example.timeback.domain.YouTubeLockMode
import com.example.timeback.notifications.TimebackNotifications
import com.example.timeback.ui.lock.AppLockGateActivity
import com.example.timeback.ui.lock.GateLaunchMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coordinates real-time App Lock interception, persisted crash-safe session leases, countdown timers,
 * automatic close ejection, and Chrome redirects.
 */
class SocialLockController private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val preferences = AppPreferences.getInstance(appContext)
    private val database = TimebackDatabase.getInstance(appContext)
    private val dao = database.dao()
    private val repository = TimebackRepository.getInstance(appContext)
    private val usageSource = AndroidUsageSource(appContext)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val leaseMutex = Mutex()

    @Volatile
    private var countdownJob: Job? = null

    @Volatile
    private var lastInterceptKey: String? = null

    @Volatile
    private var lastInterceptAtMs: Long = 0L

    @Volatile
    private var lastTimeUpAtMs: Long = 0L

    @Volatile
    private var isGateForegroundFullScreen: Boolean = false

    @Volatile
    private var gateResumedAtMs: Long = 0L

    @Volatile
    private var hasGateWindowFocus: Boolean = false

    @Volatile
    private var hadGateFocusSinceResume: Boolean = false

    @Volatile
    private var floatingLockoutPackage: String? = null

    @Volatile
    private var floatingOverlaySnoozeUntilMs: Long = 0L

    @Volatile
    private var gateFloatingAllowanceUntilMs: Long = 0L

    @Volatile
    private var gateFloatingBaselineResumedMs: Long = 0L

    @Volatile
    var onShowOverlayShield: ((appName: String, message: String, targetKey: String, isFloatingOrPip: Boolean) -> Unit)? = null

    @Volatile
    var onHideOverlayShield: (() -> Unit)? = null

    @Volatile
    var onEjectForeground: (() -> Unit)? = null

    private val ignoredSystemPackages = setOf(
        "com.android.systemui",
        "android",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.touchtype.swiftkey",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
    )

    fun isIgnoredSystemPackage(packageName: String): Boolean = packageName in ignoredSystemPackages

    fun reconcileOnStartupOrResume() {
        scope.launch {
            leaseMutex.withLock {
                reconcilePersistedLeaseLocked(System.currentTimeMillis())
            }
        }
    }

    /**
     * Evaluates all currently visible packages (fullscreen, split-screen, multi-resume floating
     * windows, and PiP windows) reported by [AppLockMonitorService].
     */
    fun evaluateVisiblePackages(
        visiblePackages: List<String>,
        nowMs: Long = System.currentTimeMillis(),
        latestResumedByPkg: Map<String, Long> = emptyMap(),
    ) {
        val settings = preferences.current()
        val config = settings.toSocialLockConfig()
        if (!config.enabled) {
            floatingLockoutPackage = null
            floatingOverlaySnoozeUntilMs = 0L
            gateFloatingAllowanceUntilMs = 0L
            onHideOverlayShield?.invoke()
            return
        }

        val nonSystemVisible = visiblePackages
            .filter { it.isNotBlank() && it !in ignoredSystemPackages && it != SocialLockPolicy.SELF_PACKAGE_NAME }
        val lockedTargets = nonSystemVisible.mapNotNull { resolveTarget(it, config) }
        val selfVisible = SocialLockPolicy.SELF_PACKAGE_NAME in visiblePackages

        // Fast-path when nothing locked is visible and there is no running or expired lease
        val existingLease = settings.activeSessionLease
        val inTimeUpWindow = (nowMs - lastTimeUpAtMs) < 3_000L
        if (lockedTargets.isEmpty() &&
            (existingLease == null || (!existingLease.isRunning && nowMs < existingLease.expiresAtWallMs))
        ) {
            floatingLockoutPackage = null
            gateFloatingAllowanceUntilMs = 0L
            if (!inTimeUpWindow && (!selfVisible || !isGateForegroundFullScreen)) {
                onHideOverlayShield?.invoke()
            }
            if (!selfVisible && !inTimeUpWindow) {
                lastInterceptKey = null
            }
            return
        }

        scope.launch {
            handleEvaluatedVisibleTargets(
                nonSystemVisible = nonSystemVisible,
                lockedTargets = lockedTargets,
                selfVisible = selfVisible,
                hourlyCapMinutes = config.hourlyCapMinutes,
                nowMs = nowMs,
                latestResumedByPkg = latestResumedByPkg,
            )
        }
    }

    private fun resolveTarget(
        packageName: String,
        config: com.example.timeback.domain.SocialLockConfig,
    ): EvaluatedTarget? {
        return when {
            SocialLockPolicy.isPermanentlyExcluded(packageName) -> null
            SocialLockPolicy.isYouTubePackage(packageName) -> {
                if (config.youtubeLockMode != YouTubeLockMode.OFF) {
                    EvaluatedTarget(
                        targetKey = packageName,
                        displayName = "YouTube",
                    )
                } else null
            }
            packageName in config.lockedPackages -> EvaluatedTarget(
                targetKey = packageName,
                displayName = SocialLockPolicy.friendlyNameFor(
                    packageName,
                    usageSource.resolveDisplayName(packageName),
                ),
            )
            else -> null
        }
    }

    private suspend fun handleEvaluatedVisibleTargets(
        nonSystemVisible: List<String>,
        lockedTargets: List<EvaluatedTarget>,
        selfVisible: Boolean,
        hourlyCapMinutes: Int,
        nowMs: Long,
        latestResumedByPkg: Map<String, Long>,
    ) {
        val timeUpTarget: EvaluatedTarget? = leaseMutex.withLock {
            reconcilePersistedLeaseLocked(nowMs)
            val currentLease = preferences.current().activeSessionLease

            if (lockedTargets.isEmpty()) {
                floatingLockoutPackage = null
                gateFloatingAllowanceUntilMs = 0L
                val inTimeUpWindow = (nowMs - lastTimeUpAtMs) < 3_000L
                if (!selfVisible && !inTimeUpWindow) {
                    lastInterceptKey = null
                }
                if (currentLease != null &&
                    currentLease.isRunning &&
                    !SocialLockEngine.shouldPreserveLeaseDuringLaunchTransition(currentLease, nowMs)
                ) {
                    pauseActiveLeaseLocked(nowMs)
                }
                if (!inTimeUpWindow && (!selfVisible || !isGateForegroundFullScreen)) {
                    onHideOverlayShield?.invoke()
                }
                return@withLock null
            }

            // Keep active slice attribution stable if multiple locked apps are open side-by-side
            val primaryTarget = lockedTargets.firstOrNull { it.targetKey == currentLease?.activePackageName }
                ?: lockedTargets.first()

            if (currentLease != null) {
                val remainingMs = SocialLockEngine.remainingLeaseMs(currentLease, nowMs)
                if (remainingMs > 0L) {
                    floatingLockoutPackage = null
                    floatingOverlaySnoozeUntilMs = 0L
                    gateFloatingAllowanceUntilMs = 0L
                    if (currentLease.isRunning && currentLease.activePackageName == primaryTarget.targetKey) {
                        val refreshed = if ((nowMs - currentLease.lastHeartbeatMs) >= 10_000L) {
                            currentLease.copy(lastHeartbeatMs = nowMs).also { preferences.saveActiveLease(it) }
                        } else {
                            currentLease
                        }
                        startCountdownLocked(refreshed, primaryTarget.displayName, isYouTubeShortsOnly = false, isFromChrome = false)
                        onHideOverlayShield?.invoke()
                        return@withLock null
                    }

                    val quota = computeCurrentQuotaLocked(nowMs, hourlyCapMinutes)
                    val (resumed, outgoingSlice) = SocialLockEngine.resumeOrSwitchLease(
                        lease = currentLease,
                        activePackageName = primaryTarget.targetKey,
                        rollingQuotaRemainingMs = quota.remainingMs,
                        nowMs = nowMs,
                    )
                    if (outgoingSlice != null) {
                        repository.recordLockWindow(outgoingSlice)
                    }
                    if (resumed != null) {
                        preferences.saveActiveLease(resumed)
                        lastInterceptKey = null
                        lastInterceptAtMs = 0L
                        startCountdownLocked(
                            lease = resumed,
                            displayName = primaryTarget.displayName,
                            isYouTubeShortsOnly = false,
                            isFromChrome = false,
                            restart = true,
                        )
                        onHideOverlayShield?.invoke()
                        return@withLock null
                    } else {
                        preferences.saveActiveLease(null)
                        cancelCountdownLocked()
                    }
                } else if (currentLease.isRunning) {
                    val nowTs = System.currentTimeMillis()
                    expireActiveLeaseLocked(nowMs, recordAutoCloseEvent = true)
                    lastInterceptKey = primaryTarget.targetKey
                    lastInterceptAtMs = nowTs + 1_500L
                    lastTimeUpAtMs = nowTs
                    return@withLock primaryTarget
                } else {
                    expireActiveLeaseLocked(nowMs, recordAutoCloseEvent = false)
                }
            }

            // Honor a brief escape window when user tapped Go Home, Open in Chrome, or App Info to close floating app
            if (nowMs < floatingOverlaySnoozeUntilMs) {
                onHideOverlayShield?.invoke()
                return@withLock null
            }

            // Check whether a focus-guarded Gate unlock attempt from floating mode was interrupted by touching the floating app
            val latestTargetResume = latestResumedByPkg[primaryTarget.targetKey] ?: 0L
            val gateAttemptInterrupted = (hadGateFocusSinceResume && !hasGateWindowFocus) ||
                (gateFloatingBaselineResumedMs > 0L && latestTargetResume > gateFloatingBaselineResumedMs + 300L)
            if (gateAttemptInterrupted) {
                gateFloatingAllowanceUntilMs = 0L
            }

            val inFloatingGateAttempt = nowMs < gateFloatingAllowanceUntilMs
            if (inFloatingGateAttempt) {
                return@withLock null
            }

            // Detect floating window / split-screen / PiP floating over Gate or running alongside another app
            val otherAppsVisible = nonSystemVisible.any { it != primaryTarget.targetKey }
            val isFloatingBypass = floatingLockoutPackage == primaryTarget.targetKey ||
                SocialLockEngine.isFloatingOrMultiWindowLockedTarget(
                    otherNonSystemAppsVisible = otherAppsVisible,
                    isGateOpenFullScreen = isGateForegroundFullScreen,
                    selfVisible = selfVisible,
                    gateResumedAtMs = gateResumedAtMs,
                    hasGateFocus = hasGateWindowFocus,
                    hadGateFocusSinceResume = hadGateFocusSinceResume,
                    nowMs = nowMs,
                )

            if (isFloatingBypass) {
                floatingLockoutPackage = primaryTarget.targetKey
                isGateForegroundFullScreen = false
                gateResumedAtMs = 0L
                onShowOverlayShield?.invoke(
                    primaryTarget.displayName,
                    "Floating ${primaryTarget.displayName} is blocked. Unlock below or close it from Home / App Info.",
                    primaryTarget.targetKey,
                    true,
                )
                return@withLock null
            }

            // Gate is already genuinely fullscreen in front of the user, or TIME_UP ejection is in progress
            if ((isGateForegroundFullScreen && selfVisible) || (nowMs - lastTimeUpAtMs) < 3_000L) {
                return@withLock null
            }

            val isFreshIntercept = lastInterceptKey != primaryTarget.targetKey ||
                (nowMs - lastInterceptAtMs) >= 1_500L

            onShowOverlayShield?.invoke(
                primaryTarget.displayName,
                "Please open your account in Chrome to use it.",
                primaryTarget.targetKey,
                false,
            )

            if (!isFreshIntercept) {
                return@withLock null
            }

            lastInterceptKey = primaryTarget.targetKey
            lastInterceptAtMs = nowMs

            val quota = computeCurrentQuotaLocked(nowMs, hourlyCapMinutes)
            val mode = if (quota.hasAtLeastOneMinuteLeft) {
                repository.recordLockEvent(primaryTarget.targetKey, LockEventType.INTERCEPTED)
                GateLaunchMode.PROMPT
            } else {
                repository.recordLockEvent(primaryTarget.targetKey, LockEventType.BLOCKED_QUOTA_EXHAUSTED)
                GateLaunchMode.QUOTA_EXHAUSTED
            }

            delay(100L)
            launchGateActivity(
                targetKey = primaryTarget.targetKey,
                displayName = primaryTarget.displayName,
                isYouTubeShortsOnly = false,
                isFromChrome = false,
                mode = mode,
            )
            null
        }

        if (timeUpTarget != null) {
            ejectAndLaunchTimeUp(
                targetKey = timeUpTarget.targetKey,
                displayName = timeUpTarget.displayName,
                isYouTubeShortsOnly = false,
                isFromChrome = false,
            )
        }
    }

    fun onScreenTurnedOff() {
        isGateForegroundFullScreen = false
        gateResumedAtMs = 0L
        hasGateWindowFocus = false
        hadGateFocusSinceResume = false
        floatingLockoutPackage = null
        floatingOverlaySnoozeUntilMs = 0L
        gateFloatingAllowanceUntilMs = 0L
        scope.launch {
            leaseMutex.withLock {
                pauseActiveLeaseLocked(System.currentTimeMillis())
            }
        }
    }

    fun onGateActivityShown(isFullScreen: Boolean) {
        isGateForegroundFullScreen = isFullScreen
        if (isFullScreen) {
            gateResumedAtMs = System.currentTimeMillis()
            hadGateFocusSinceResume = false
            // Hide blocker only if no un-unlocked floating window is active (unless in explicit Gate unlock attempt)
            if (floatingLockoutPackage == null || System.currentTimeMillis() < gateFloatingAllowanceUntilMs) {
                onHideOverlayShield?.invoke()
            }
        } else {
            gateResumedAtMs = 0L
        }
    }

    fun onGateWindowFocusChanged(hasFocus: Boolean) {
        hasGateWindowFocus = hasFocus
        if (hasFocus && isGateForegroundFullScreen) {
            hadGateFocusSinceResume = true
        }
    }

    fun onGateActivityPaused() {
        isGateForegroundFullScreen = false
        gateResumedAtMs = 0L
        hasGateWindowFocus = false
        hadGateFocusSinceResume = false
    }

    fun onGateWindowCompromised(
        targetKey: String,
        displayName: String,
    ) {
        isGateForegroundFullScreen = false
        gateResumedAtMs = 0L
        hasGateWindowFocus = false
        hadGateFocusSinceResume = false
        gateFloatingAllowanceUntilMs = 0L
        if (targetKey.isNotBlank()) {
            floatingLockoutPackage = targetKey
        }
        lastInterceptKey = targetKey
        lastInterceptAtMs = System.currentTimeMillis()
        onShowOverlayShield?.invoke(
            displayName,
            "Full screen is required to unlock $displayName.",
            targetKey,
            true,
        )
    }

    suspend fun getRollingQuota(nowMs: Long = System.currentTimeMillis()): RollingQuotaResult {
        return leaseMutex.withLock {
            reconcilePersistedLeaseLocked(nowMs)
            val cap = preferences.current().socialHourlyCapMinutes
            computeCurrentQuotaLocked(nowMs, cap)
        }
    }

    /**
     * Grants a strictly bounded shared pass after the challenge sentence has been verified and the user
     * explicitly picked 2m, 5m, or 10m. Persists the lease and returns the target launch [Intent]
     * so the foreground gate activity can launch it cleanly before finishing.
     */
    suspend fun grantSessionAndBuildLaunchIntent(
        targetKey: String,
        displayName: String,
        requestedMinutes: Int,
        isYouTubeShortsOnly: Boolean,
        isFromChrome: Boolean,
    ): Pair<Boolean, Intent?> {
        val nowMs = System.currentTimeMillis()
        val grantedLease = leaseMutex.withLock {
            reconcilePersistedLeaseLocked(nowMs)
            pauseActiveLeaseLocked(nowMs)
            val cap = preferences.current().socialHourlyCapMinutes
            val quota = computeCurrentQuotaLocked(nowMs, cap)
            if (!quota.hasAtLeastOneMinuteLeft) return false to null

            val effectiveMs = minOf(
                requestedMinutes.coerceIn(1, cap) * TimeFormatting.MILLIS_PER_MINUTE,
                quota.remainingMs,
            )
            if (effectiveMs < TimeFormatting.MILLIS_PER_MINUTE) return false to null

            val lease = SocialLockEngine.startNewLease(
                activePackageName = targetKey,
                allocatedDurationMs = effectiveMs,
                selectedMinutes = requestedMinutes,
                nowMs = nowMs,
                isYouTubeShortsOnly = isYouTubeShortsOnly,
            )
            preferences.saveActiveLease(lease)
            lastInterceptKey = null
            lastInterceptAtMs = 0L
            isGateForegroundFullScreen = false
            gateResumedAtMs = 0L
            hasGateWindowFocus = false
            hadGateFocusSinceResume = false
            floatingLockoutPackage = null
            floatingOverlaySnoozeUntilMs = 0L
            gateFloatingAllowanceUntilMs = 0L
            repository.recordLockEvent(targetKey, LockEventType.UNLOCKED_NATIVE, requestedMinutes)
            startCountdownLocked(
                lease = lease,
                displayName = displayName,
                isYouTubeShortsOnly = isYouTubeShortsOnly,
                isFromChrome = isFromChrome,
                restart = true,
            )
            lease
        }

        onHideOverlayShield?.invoke()
        val targetPkg = when {
            isFromChrome -> "com.android.chrome"
            isYouTubeShortsOnly -> "com.google.android.youtube"
            else -> grantedLease.activePackageName
        }
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        return true to launchIntent
    }

    fun recordLeaveToHome(targetKey: String) {
        isGateForegroundFullScreen = false
        gateResumedAtMs = 0L
        gateFloatingAllowanceUntilMs = 0L
        val wasFloating = floatingLockoutPackage != null
        if (wasFloating) {
            floatingOverlaySnoozeUntilMs = System.currentTimeMillis() + FLOATING_ESCAPE_SNOOZE_MS
        }
        scope.launch {
            repository.recordLockEvent(targetKey, LockEventType.LEFT_TO_HOME)
        }
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        sendIntentKeepingBalExemption(home, requestCode = 1001)
        onHideOverlayShield?.invoke()
        if (wasFloating) {
            showQuickToast("Tap ✕ on the floating window to close it")
        }
    }

    fun openTargetInChrome(targetKey: String) {
        isGateForegroundFullScreen = false
        gateResumedAtMs = 0L
        gateFloatingAllowanceUntilMs = 0L
        val wasFloating = floatingLockoutPackage != null
        if (wasFloating) {
            floatingOverlaySnoozeUntilMs = System.currentTimeMillis() + FLOATING_ESCAPE_SNOOZE_MS
        }
        val url = SocialLockPolicy.chromeFallbackUrlFor(targetKey) ?: return
        scope.launch {
            repository.recordLockEvent(targetKey, LockEventType.OPENED_CHROME)
        }

        val uri = Uri.parse(url)
        val chromeIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setPackage("com.android.chrome")
        }
        val canOpenChrome = chromeIntent.resolveActivity(appContext.packageManager) != null
        if (canOpenChrome) {
            sendIntentKeepingBalExemption(chromeIntent, requestCode = targetKey.hashCode())
        } else {
            val fallbackIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (fallbackIntent.resolveActivity(appContext.packageManager) != null) {
                sendIntentKeepingBalExemption(fallbackIntent, requestCode = targetKey.hashCode())
            }
        }
        onHideOverlayShield?.invoke()
        if (wasFloating) {
            showQuickToast("Close the floating app (✕) if it stays over Chrome")
        }
    }

    fun openTargetAppInfo(targetKey: String) {
        isGateForegroundFullScreen = false
        gateResumedAtMs = 0L
        gateFloatingAllowanceUntilMs = 0L
        floatingOverlaySnoozeUntilMs = System.currentTimeMillis() + APP_INFO_SNOOZE_MS
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", targetKey, null),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        sendIntentKeepingBalExemption(intent, requestCode = targetKey.hashCode() * 31 + 99)
        onHideOverlayShield?.invoke()
        showQuickToast("Tap Force stop to close the floating window")
    }

    fun launchGateFromOverlay(
        targetKey: String,
        displayName: String,
        mode: GateLaunchMode = GateLaunchMode.PROMPT,
    ) {
        if (floatingLockoutPackage == targetKey) {
            val now = System.currentTimeMillis()
            gateFloatingBaselineResumedMs = now
            gateFloatingAllowanceUntilMs = now + GATE_FLOATING_UNLOCK_ALLOWANCE_MS
        }
        launchGateActivity(
            targetKey = targetKey,
            displayName = displayName,
            isYouTubeShortsOnly = false,
            isFromChrome = false,
            mode = mode,
        )
    }

    private fun showQuickToast(text: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(appContext, text, Toast.LENGTH_SHORT).show()
        }
    }

    private suspend fun reconcilePersistedLeaseLocked(nowMs: Long) {
        val persisted = preferences.current().activeSessionLease ?: return
        if (!persisted.isRunning && nowMs >= persisted.expiresAtWallMs) {
            expireActiveLeaseLocked(nowMs, recordAutoCloseEvent = false)
            return
        }

        val jobMissing = countdownJob?.isActive != true
        if (persisted.isRunning && jobMissing) {
            val (pausedOrNull, slice) = SocialLockEngine.reconcileInterruptedLease(persisted, nowMs)
            if (slice != null) {
                repository.recordLockWindow(slice)
            }
            preferences.saveActiveLease(pausedOrNull)
            TimebackNotifications.cancelSocialLockTimerNotification(appContext)
            if (pausedOrNull == null) {
                repository.recordLockEvent(
                    persisted.activePackageName,
                    LockEventType.EXPIRED_AUTO_CLOSED,
                    persisted.selectedMinutes,
                )
            }
        }
    }

    private suspend fun pauseActiveLeaseLocked(nowMs: Long) {
        val lease = preferences.current().activeSessionLease ?: return
        val (pausedOrNull, slice) = SocialLockEngine.pauseLease(lease, nowMs)
        if (slice != null) {
            repository.recordLockWindow(slice)
        }
        preferences.saveActiveLease(pausedOrNull)
        cancelCountdownLocked()
    }

    private suspend fun expireActiveLeaseLocked(
        nowMs: Long,
        recordAutoCloseEvent: Boolean,
        cancelTimerJob: Boolean = true,
    ) {
        val lease = preferences.current().activeSessionLease ?: return
        val (_, slice) = SocialLockEngine.pauseLease(lease, nowMs)
        if (slice != null) {
            repository.recordLockWindow(slice)
        }
        preferences.saveActiveLease(null)
        if (cancelTimerJob) {
            cancelCountdownLocked()
        } else {
            countdownJob = null
            TimebackNotifications.cancelSocialLockTimerNotification(appContext)
        }
        if (recordAutoCloseEvent) {
            repository.recordLockEvent(
                lease.activePackageName,
                LockEventType.EXPIRED_AUTO_CLOSED,
                lease.selectedMinutes,
            )
        }
    }

    private fun cancelCountdownLocked() {
        countdownJob?.cancel()
        countdownJob = null
        TimebackNotifications.cancelSocialLockTimerNotification(appContext)
    }

    private fun startCountdownLocked(
        lease: ActiveSessionLease,
        displayName: String,
        isYouTubeShortsOnly: Boolean,
        isFromChrome: Boolean,
        restart: Boolean = false,
    ) {
        if (!restart && countdownJob?.isActive == true) return
        if (restart) {
            countdownJob?.cancel()
            countdownJob = null
        }
        val expectedSegStart = lease.currentSegmentStartMs ?: return
        countdownJob = scope.launch {
            var oneMinuteWarningSent = false
            while (isActive) {
                val now = System.currentTimeMillis()
                val active = preferences.current().activeSessionLease ?: break
                val segStart = active.currentSegmentStartMs ?: break
                if (active.grantedAtMs != lease.grantedAtMs ||
                    active.activePackageName != lease.activePackageName ||
                    segStart != expectedSegStart
                ) {
                    break
                }

                val remainingMs = SocialLockEngine.remainingLeaseMs(active, now)
                if (remainingMs <= 0L) {
                    val timedOut = leaseMutex.withLock {
                        val latest = preferences.current().activeSessionLease
                        if (latest != null &&
                            latest.grantedAtMs == active.grantedAtMs &&
                            latest.activePackageName == active.activePackageName &&
                            latest.currentSegmentStartMs == expectedSegStart &&
                            SocialLockEngine.remainingLeaseMs(latest, now) <= 0L
                        ) {
                            expireActiveLeaseLocked(now, recordAutoCloseEvent = true, cancelTimerJob = false)
                            val nowTs = System.currentTimeMillis()
                            lastInterceptKey = active.activePackageName
                            lastInterceptAtMs = nowTs + 1_500L
                            lastTimeUpAtMs = nowTs
                            true
                        } else {
                            false
                        }
                    }
                    if (!timedOut) break
                    ejectAndLaunchTimeUp(
                        targetKey = active.activePackageName,
                        displayName = displayName,
                        isYouTubeShortsOnly = isYouTubeShortsOnly,
                        isFromChrome = isFromChrome,
                    )
                    break
                }

                val remainingSec = ((remainingMs + 999L) / 1000L).coerceAtLeast(1L)
                val shouldWarn = !oneMinuteWarningSent && remainingSec <= 60L
                if (shouldWarn) oneMinuteWarningSent = true
                TimebackNotifications.sendSocialLockTimerNotification(
                    context = appContext,
                    appName = displayName,
                    remainingSeconds = remainingSec,
                    oneMinuteWarning = shouldWarn,
                )

                // Periodically refresh heartbeat inside leaseMutex so it never overwrites a pause
                if ((now - active.lastHeartbeatMs) >= 10_000L) {
                    leaseMutex.withLock {
                        val latest = preferences.current().activeSessionLease
                        if (latest != null &&
                            latest.grantedAtMs == active.grantedAtMs &&
                            latest.activePackageName == active.activePackageName &&
                            latest.currentSegmentStartMs == expectedSegStart
                        ) {
                            preferences.saveActiveLease(latest.copy(lastHeartbeatMs = now))
                        }
                    }
                }
                delay(1_000L)
            }
        }
    }

    private suspend fun ejectAndLaunchTimeUp(
        targetKey: String,
        displayName: String,
        isYouTubeShortsOnly: Boolean,
        isFromChrome: Boolean,
    ) {
        onShowOverlayShield?.invoke(
            displayName,
            "Session time ended — closed automatically",
            targetKey,
            false,
        )
        onEjectForeground?.invoke()
        delay(180L)
        launchGateActivity(
            targetKey = targetKey,
            displayName = displayName,
            isYouTubeShortsOnly = isYouTubeShortsOnly,
            isFromChrome = isFromChrome,
            mode = GateLaunchMode.TIME_UP,
        )
    }

    private suspend fun computeCurrentQuotaLocked(nowMs: Long, capMinutes: Int): RollingQuotaResult {
        val windowSince = nowMs - SocialLockEngine.ROLLING_WINDOW_MS
        val persisted = dao.getLockWindowsSince(windowSince).map { it.toDomainInterval() }
        val activeLease = preferences.current().activeSessionLease
        return SocialLockEngine.computeRollingQuota(
            persistedIntervals = persisted,
            activeLease = activeLease,
            hourlyCapMinutes = capMinutes,
            nowMs = nowMs,
        )
    }

    private fun launchGateActivity(
        targetKey: String,
        displayName: String,
        isYouTubeShortsOnly: Boolean,
        isFromChrome: Boolean,
        mode: GateLaunchMode,
    ) {
        val intent = AppLockGateActivity.createIntent(
            context = appContext,
            targetKey = targetKey,
            displayName = displayName,
            isYouTubeShortsOnly = isYouTubeShortsOnly,
            isFromChrome = isFromChrome,
            mode = mode,
        )
        sendIntentKeepingBalExemption(intent, requestCode = targetKey.hashCode() * 31 + mode.ordinal)
    }

    private fun sendIntentKeepingBalExemption(intent: Intent, requestCode: Int) {
        val creatorBundle = when {
            Build.VERSION.SDK_INT >= 36 -> ActivityOptions.makeBasic()
                .setPendingIntentCreatorBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS,
                )
                .toBundle()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                @Suppress("DEPRECATION")
                ActivityOptions.makeBasic()
                    .setPendingIntentCreatorBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                    )
                    .toBundle()
            }
            else -> null
        }

        val senderBundle = when {
            Build.VERSION.SDK_INT >= 36 -> ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS,
                )
                .toBundle()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                @Suppress("DEPRECATION")
                ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                    )
                    .toBundle()
            }
            else -> null
        }

        val pi = PendingIntent.getActivity(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            creatorBundle,
        )
        val sentViaPendingIntent = runCatching {
            if (senderBundle != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                pi.send(appContext, 0, null, null, null, null, senderBundle)
            } else {
                pi.send()
            }
            true
        }.getOrDefault(false)

        if (!sentViaPendingIntent) {
            runCatching {
                appContext.startActivity(intent)
            }
        }
    }

    private data class EvaluatedTarget(
        val targetKey: String,
        val displayName: String,
    )

    companion object {
        private const val FLOATING_ESCAPE_SNOOZE_MS = 5_000L
        private const val APP_INFO_SNOOZE_MS = 8_000L
        private const val GATE_FLOATING_UNLOCK_ALLOWANCE_MS = 25_000L

        @Volatile
        private var INSTANCE: SocialLockController? = null

        fun getInstance(context: Context): SocialLockController {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SocialLockController(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
