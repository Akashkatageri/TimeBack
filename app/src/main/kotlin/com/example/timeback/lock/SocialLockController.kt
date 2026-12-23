package com.example.timeback.lock

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.example.timeback.data.AndroidUsageSource
import com.example.timeback.data.AppPreferences
import com.example.timeback.data.TimebackRepository
import com.example.timeback.data.db.TimebackDatabase
import com.example.timeback.domain.ActiveSessionLease
import com.example.timeback.domain.ChromeSocialGuardMatcher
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
    var onShowOverlayShield: ((appName: String, message: String, targetKey: String, isYouTubeShortsOnly: Boolean) -> Unit)? = null

    @Volatile
    var onHideOverlayShield: (() -> Unit)? = null

    @Volatile
    var onEjectForeground: ((goBackInsteadOfHome: Boolean) -> Unit)? = null

    private val ignoredSystemPackages = setOf(
        "com.android.systemui",
        "android",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.touchtype.swiftkey",
    )

    fun reconcileOnStartupOrResume() {
        scope.launch {
            leaseMutex.withLock {
                reconcilePersistedLeaseLocked(System.currentTimeMillis())
            }
        }
    }

    /**
     * Evaluates the current foreground window/state from [TimebackAppLockAccessibilityService].
     */
    fun onForegroundWindowObserved(
        packageName: String,
        rootNode: AccessibilityNodeInfo?,
    ) {
        if (packageName.isBlank()) return
        if (packageName == SocialLockPolicy.SELF_PACKAGE_NAME) {
            onHideOverlayShield?.invoke()
            return
        }
        if (packageName in ignoredSystemPackages) return

        val settings = preferences.current()
        val config = settings.toSocialLockConfig()
        if (!config.enabled) {
            onHideOverlayShield?.invoke()
            return
        }

        val chromeMatch = if (config.chromeSocialGuardEnabled && SocialLockPolicy.isChromePackage(packageName)) {
            ChromeSocialGuardMonitor.detectRestrictedChromeTarget(rootNode, packageName)
        } else null

        val isYt = SocialLockPolicy.isYouTubePackage(packageName)
        val isYtShorts = if (isYt && config.youtubeLockMode == YouTubeLockMode.SHORTS_ONLY) {
            detectYouTubeShortsNode(rootNode)
        } else false

        scope.launch {
            handleEvaluatedForeground(
                packageName = packageName,
                isYouTube = isYt,
                isYouTubeShortsVisible = isYtShorts,
                chromeMatch = chromeMatch,
            )
        }
    }

    private suspend fun handleEvaluatedForeground(
        packageName: String,
        isYouTube: Boolean,
        isYouTubeShortsVisible: Boolean,
        chromeMatch: ChromeSocialGuardMatcher.MatchResult?,
    ) {
        val nowMs = System.currentTimeMillis()
        val settings = preferences.current()
        val config = settings.toSocialLockConfig()

        // Identify whether the active surface is restricted
        val target: EvaluatedTarget? = when {
            SocialLockPolicy.isPermanentlyExcluded(packageName) -> null
            isYouTube -> when (config.youtubeLockMode) {
                YouTubeLockMode.OFF -> null
                YouTubeLockMode.SHORTS_ONLY -> if (isYouTubeShortsVisible) {
                    EvaluatedTarget(
                        targetKey = packageName,
                        displayName = "YouTube Shorts",
                        isYouTubeShortsOnly = true,
                        isFromChrome = false,
                    )
                } else null
                YouTubeLockMode.FULL_APP -> EvaluatedTarget(
                    targetKey = packageName,
                    displayName = "YouTube",
                    isYouTubeShortsOnly = false,
                    isFromChrome = false,
                )
            }
            SocialLockPolicy.isChromePackage(packageName) -> {
                if (config.chromeSocialGuardEnabled && chromeMatch != null) {
                    EvaluatedTarget(
                        targetKey = chromeMatch.virtualPackageKey,
                        displayName = chromeMatch.displayName,
                        isYouTubeShortsOnly = false,
                        isFromChrome = true,
                    )
                } else null
            }
            packageName in config.lockedPackages -> EvaluatedTarget(
                targetKey = packageName,
                displayName = SocialLockPolicy.friendlyNameFor(
                    packageName,
                    usageSource.resolveDisplayName(packageName),
                ),
                isYouTubeShortsOnly = false,
                isFromChrome = false,
            )
            else -> null
        }

        leaseMutex.withLock {
            reconcilePersistedLeaseLocked(nowMs)
            val currentLease = preferences.current().activeSessionLease

            if (target == null) {
                // Leaving a restricted app/Shorts cleanly terminates the active pass so re-opening
                // requires typing the password again and unused minutes remain in the shared pool.
                if (currentLease != null) {
                    endActiveLeaseLocked(nowMs, expired = false)
                }
                return
            }

            if (currentLease != null && currentLease.packageName == target.targetKey && nowMs < currentLease.maxEndMs) {
                val updated = currentLease.copy(lastHeartbeatMs = nowMs)
                preferences.saveActiveLease(updated)
                ensureCountdownRunningLocked(updated, target.displayName, target.isYouTubeShortsOnly, target.isFromChrome)
                return
            }

            if (currentLease != null && currentLease.packageName != target.targetKey) {
                endActiveLeaseLocked(nowMs, expired = false)
            }

            // Debounce rapid duplicate accessibility callbacks on the same window transition
            if (lastInterceptKey == target.targetKey && (nowMs - lastInterceptAtMs) < 1_200L) {
                return
            }
            lastInterceptKey = target.targetKey
            lastInterceptAtMs = nowMs

            val quota = computeCurrentQuotaLocked(nowMs, config.hourlyCapMinutes)
            val mode = if (quota.hasAtLeastOneMinuteLeft) {
                repository.recordLockEvent(target.targetKey, LockEventType.INTERCEPTED)
                GateLaunchMode.PROMPT
            } else {
                repository.recordLockEvent(target.targetKey, LockEventType.BLOCKED_QUOTA_EXHAUSTED)
                GateLaunchMode.QUOTA_EXHAUSTED
            }

            onShowOverlayShield?.invoke(
                target.displayName,
                if (target.isFromChrome) {
                    "Social site limited in Chrome"
                } else {
                    "Please open your account in Chrome to use it."
                },
                target.targetKey,
                target.isYouTubeShortsOnly,
            )
            onEjectForeground?.invoke(target.isYouTubeShortsOnly || target.isFromChrome)
            // Wait briefly for HOME/BACK transition to settle beneath the shield before starting Gate
            delay(220L)
            launchGateActivity(
                targetKey = target.targetKey,
                displayName = target.displayName,
                isYouTubeShortsOnly = target.isYouTubeShortsOnly,
                isFromChrome = target.isFromChrome,
                mode = mode,
            )
        }
    }

    fun onScreenTurnedOff() {
        scope.launch {
            leaseMutex.withLock {
                if (preferences.current().activeSessionLease != null) {
                    endActiveLeaseLocked(System.currentTimeMillis(), expired = false)
                }
            }
        }
    }

    fun onGateActivityShown() {
        onHideOverlayShield?.invoke()
    }

    suspend fun getRollingQuota(nowMs: Long = System.currentTimeMillis()): RollingQuotaResult {
        return leaseMutex.withLock {
            reconcilePersistedLeaseLocked(nowMs)
            val cap = preferences.current().socialHourlyCapMinutes
            computeCurrentQuotaLocked(nowMs, cap)
        }
    }

    /**
     * Grants a strictly bounded pass after the 20+ char password has been verified and the user
     * explicitly picked 2m, 5m, or 10m. Persists the lease before opening the target app.
     */
    suspend fun grantSessionAndOpenTarget(
        targetKey: String,
        displayName: String,
        requestedMinutes: Int,
        isYouTubeShortsOnly: Boolean,
        isFromChrome: Boolean,
    ): Boolean {
        val nowMs = System.currentTimeMillis()
        val grantedLease = leaseMutex.withLock {
            reconcilePersistedLeaseLocked(nowMs)
            val cap = preferences.current().socialHourlyCapMinutes
            val quota = computeCurrentQuotaLocked(nowMs, cap)
            if (!quota.hasAtLeastOneMinuteLeft) return false

            val effectiveMs = minOf(
                requestedMinutes.coerceIn(1, cap) * TimeFormatting.MILLIS_PER_MINUTE,
                quota.remainingMs,
            )
            if (effectiveMs < TimeFormatting.MILLIS_PER_MINUTE) return false

            val lease = ActiveSessionLease(
                packageName = targetKey,
                startMs = nowMs,
                allocatedDurationMs = effectiveMs,
                maxEndMs = nowMs + effectiveMs,
                lastHeartbeatMs = nowMs,
                selectedMinutes = requestedMinutes,
                isYouTubeShortsOnly = isYouTubeShortsOnly,
            )
            preferences.saveActiveLease(lease)
            repository.recordLockEvent(targetKey, LockEventType.UNLOCKED_NATIVE, requestedMinutes)
            ensureCountdownRunningLocked(lease, displayName, isYouTubeShortsOnly, isFromChrome)
            lease
        }

        onHideOverlayShield?.invoke()
        if (!isFromChrome && !isYouTubeShortsOnly) {
            appContext.packageManager.getLaunchIntentForPackage(grantedLease.packageName)?.let { intent ->
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                appContext.startActivity(intent)
            }
        } else if (isFromChrome) {
            appContext.packageManager.getLaunchIntentForPackage("com.android.chrome")?.let { intent ->
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                appContext.startActivity(intent)
            }
        } else {
            appContext.packageManager.getLaunchIntentForPackage("com.google.android.youtube")?.let { intent ->
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                appContext.startActivity(intent)
            }
        }
        return true
    }

    fun recordLeaveToHome(targetKey: String) {
        scope.launch {
            repository.recordLockEvent(targetKey, LockEventType.LEFT_TO_HOME)
        }
        onHideOverlayShield?.invoke()
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        appContext.startActivity(home)
    }

    fun openTargetInChrome(targetKey: String) {
        val url = SocialLockPolicy.chromeFallbackUrlFor(targetKey) ?: return
        scope.launch {
            repository.recordLockEvent(targetKey, LockEventType.OPENED_CHROME)
        }
        onHideOverlayShield?.invoke()

        val uri = Uri.parse(url)
        val chromeIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setPackage("com.android.chrome")
        }
        val canOpenChrome = chromeIntent.resolveActivity(appContext.packageManager) != null
        if (canOpenChrome) {
            appContext.startActivity(chromeIntent)
        } else {
            val fallbackIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (fallbackIntent.resolveActivity(appContext.packageManager) != null) {
                appContext.startActivity(fallbackIntent)
            }
        }
    }

    private suspend fun reconcilePersistedLeaseLocked(nowMs: Long) {
        val persisted = preferences.current().activeSessionLease ?: return
        // If no countdown coroutine exists in memory (after crash/restart/reboot) OR lease already hit maxEndMs
        val jobMissing = countdownJob?.isActive != true
        if (jobMissing || nowMs >= persisted.maxEndMs) {
            val (slice, expired) = SocialLockEngine.reconcileInterruptedLease(persisted, nowMs)
            if (slice != null) {
                repository.recordLockWindow(slice)
            }
            preferences.saveActiveLease(null)
            countdownJob?.cancel()
            countdownJob = null
            TimebackNotifications.cancelSocialLockTimerNotification(appContext)
            if (expired && jobMissing) {
                repository.recordLockEvent(persisted.packageName, LockEventType.EXPIRED_AUTO_CLOSED, persisted.selectedMinutes)
            }
        }
    }

    private suspend fun endActiveLeaseLocked(nowMs: Long, expired: Boolean) {
        val lease = preferences.current().activeSessionLease ?: return
        val (slice, _) = SocialLockEngine.reconcileInterruptedLease(lease, nowMs)
        if (slice != null) {
            repository.recordLockWindow(slice)
        }
        preferences.saveActiveLease(null)
        countdownJob?.cancel()
        countdownJob = null
        TimebackNotifications.cancelSocialLockTimerNotification(appContext)
        if (expired) {
            repository.recordLockEvent(lease.packageName, LockEventType.EXPIRED_AUTO_CLOSED, lease.selectedMinutes)
        }
    }

    private fun ensureCountdownRunningLocked(
        lease: ActiveSessionLease,
        displayName: String,
        isYouTubeShortsOnly: Boolean,
        isFromChrome: Boolean,
    ) {
        if (countdownJob?.isActive == true) return
        countdownJob = scope.launch {
            var oneMinuteWarningSent = false
            while (isActive) {
                val now = System.currentTimeMillis()
                val active = preferences.current().activeSessionLease ?: break
                if (active.startMs != lease.startMs || active.packageName != lease.packageName) break

                val remainingMs = active.maxEndMs - now
                if (remainingMs <= 0L) {
                    leaseMutex.withLock {
                        endActiveLeaseLocked(now, expired = true)
                    }
                    onShowOverlayShield?.invoke(
                        displayName,
                        "Session time ended — closed automatically",
                        active.packageName,
                        isYouTubeShortsOnly,
                    )
                    onEjectForeground?.invoke(isYouTubeShortsOnly || isFromChrome)
                    delay(220L)
                    launchGateActivity(
                        targetKey = active.packageName,
                        displayName = displayName,
                        isYouTubeShortsOnly = isYouTubeShortsOnly,
                        isFromChrome = isFromChrome,
                        mode = GateLaunchMode.TIME_UP,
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

                // Periodically refresh heartbeat so persisted lease accurately tracks activity
                if ((now - active.lastHeartbeatMs) >= 10_000L) {
                    preferences.saveActiveLease(active.copy(lastHeartbeatMs = now))
                }
                delay(1_000L)
            }
        }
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
        if (Build.VERSION.SDK_INT >= 36) {
            val options = ActivityOptions.makeBasic()
                .setPendingIntentCreatorBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS,
                )
            appContext.startActivity(intent, options.toBundle())
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            val options = ActivityOptions.makeBasic()
                .setPendingIntentCreatorBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                )
            appContext.startActivity(intent, options.toBundle())
        } else {
            appContext.startActivity(intent)
        }
    }

    private fun detectYouTubeShortsNode(rootNode: AccessibilityNodeInfo?): Boolean {
        if (rootNode == null) return false
        val shortsViewIds = listOf(
            "com.google.android.youtube:id/reel_watch_fragment_container",
            "com.google.android.youtube:id/reel_player_page_container",
            "com.google.android.youtube:id/reel_recycler",
            "com.google.android.youtube:id/reel_watch_player",
        )
        for (id in shortsViewIds) {
            val nodes = runCatching { rootNode.findAccessibilityNodeInfosByViewId(id) }.getOrNull()
            if (!nodes.isNullOrEmpty() && nodes.any { it.isVisibleToUser }) {
                return true
            }
        }
        val shortsTabs = runCatching { rootNode.findAccessibilityNodeInfosByText("Shorts") }.getOrNull()
        if (!shortsTabs.isNullOrEmpty()) {
            val selectedShortsTab = shortsTabs.any { node ->
                node.isSelected && node.isVisibleToUser &&
                    node.className?.toString()?.contains("TextView") == true
            }
            if (selectedShortsTab) return true
        }
        return false
    }

    private data class EvaluatedTarget(
        val targetKey: String,
        val displayName: String,
        val isYouTubeShortsOnly: Boolean,
        val isFromChrome: Boolean,
    )

    companion object {
        @Volatile
        private var INSTANCE: SocialLockController? = null

        fun getInstance(context: Context): SocialLockController {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SocialLockController(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
