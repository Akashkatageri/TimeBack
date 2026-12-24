package com.example.timeback.lock

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
    var onShowOverlayShield: ((appName: String, message: String, targetKey: String) -> Unit)? = null

    @Volatile
    var onHideOverlayShield: (() -> Unit)? = null

    @Volatile
    var onEjectForeground: (() -> Unit)? = null

    @Volatile
    var onLeaseGranted: ((packageName: String) -> Unit)? = null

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
     * Evaluates a newly resumed foreground package observed by [AppLockMonitorService].
     */
    fun onForegroundPackageObserved(packageName: String) {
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

        scope.launch {
            handleEvaluatedForeground(packageName = packageName)
        }
    }

    private suspend fun handleEvaluatedForeground(packageName: String) {
        val nowMs = System.currentTimeMillis()
        val settings = preferences.current()
        val config = settings.toSocialLockConfig()

        // Identify whether the active app is restricted
        val target: EvaluatedTarget? = when {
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

        leaseMutex.withLock {
            reconcilePersistedLeaseLocked(nowMs)
            val currentLease = preferences.current().activeSessionLease

            if (target == null) {
                // Leaving a restricted app cleanly terminates the active pass so re-opening
                // requires typing the challenge again, except during the initial 5s launch grace window.
                if (currentLease != null && !SocialLockEngine.shouldPreserveLeaseDuringLaunchTransition(currentLease, nowMs)) {
                    endActiveLeaseLocked(nowMs, expired = false)
                }
                return
            }

            if (currentLease != null && currentLease.packageName == target.targetKey && nowMs < currentLease.maxEndMs) {
                val updated = currentLease.copy(lastHeartbeatMs = nowMs)
                preferences.saveActiveLease(updated)
                ensureCountdownRunningLocked(updated, target.displayName, isYouTubeShortsOnly = false, isFromChrome = false)
                return
            }

            if (currentLease != null && currentLease.packageName != target.targetKey) {
                if (SocialLockEngine.shouldPreserveLeaseDuringLaunchTransition(currentLease, nowMs)) {
                    return
                }
                endActiveLeaseLocked(nowMs, expired = false)
            }

            // Debounce rapid duplicate callbacks on the same app transition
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
                "Please open your account in Chrome to use it.",
                target.targetKey,
            )
            delay(100L)
            launchGateActivity(
                targetKey = target.targetKey,
                displayName = target.displayName,
                isYouTubeShortsOnly = false,
                isFromChrome = false,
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
     * Grants a strictly bounded pass after the challenge sentence has been verified and the user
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
            val cap = preferences.current().socialHourlyCapMinutes
            val quota = computeCurrentQuotaLocked(nowMs, cap)
            if (!quota.hasAtLeastOneMinuteLeft) return false to null

            val effectiveMs = minOf(
                requestedMinutes.coerceIn(1, cap) * TimeFormatting.MILLIS_PER_MINUTE,
                quota.remainingMs,
            )
            if (effectiveMs < TimeFormatting.MILLIS_PER_MINUTE) return false to null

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
            lastInterceptKey = null
            lastInterceptAtMs = 0L
            repository.recordLockEvent(targetKey, LockEventType.UNLOCKED_NATIVE, requestedMinutes)
            ensureCountdownRunningLocked(lease, displayName, isYouTubeShortsOnly, isFromChrome)
            lease
        }

        onLeaseGranted?.invoke(grantedLease.packageName)
        onHideOverlayShield?.invoke()
        val targetPkg = when {
            isFromChrome -> "com.android.chrome"
            isYouTubeShortsOnly -> "com.google.android.youtube"
            else -> grantedLease.packageName
        }
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        return true to launchIntent
    }

    fun recordLeaveToHome(targetKey: String) {
        scope.launch {
            repository.recordLockEvent(targetKey, LockEventType.LEFT_TO_HOME)
        }
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        sendIntentKeepingBalExemption(home, requestCode = 1001)
        onHideOverlayShield?.invoke()
    }

    fun openTargetInChrome(targetKey: String) {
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
    }

    fun launchGateFromOverlay(
        targetKey: String,
        displayName: String,
        mode: GateLaunchMode = GateLaunchMode.PROMPT,
    ) {
        launchGateActivity(
            targetKey = targetKey,
            displayName = displayName,
            isYouTubeShortsOnly = false,
            isFromChrome = false,
            mode = mode,
        )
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
                    )
                    onEjectForeground?.invoke()
                    delay(180L)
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
        sendIntentKeepingBalExemption(intent, requestCode = targetKey.hashCode())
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
        @Volatile
        private var INSTANCE: SocialLockController? = null

        fun getInstance(context: Context): SocialLockController {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SocialLockController(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
