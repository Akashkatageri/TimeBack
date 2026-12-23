package com.example.timeback.data

import android.content.Context
import android.os.SystemClock
import com.example.timeback.data.db.AppClassificationEntity
import com.example.timeback.data.db.AppVisitEntity
import com.example.timeback.data.db.PausedIntervalEntity
import com.example.timeback.data.db.RecapEntity
import com.example.timeback.data.db.SocialLockEventEntity
import com.example.timeback.data.db.SocialLockWindowEntity
import com.example.timeback.data.db.SyncGapEntity
import com.example.timeback.data.db.TimeZoneRuleEntity
import com.example.timeback.data.db.TimebackDatabase
import com.example.timeback.domain.AppLabel
import com.example.timeback.domain.ComputedGap
import com.example.timeback.domain.EffectiveVisit
import com.example.timeback.domain.GapReason
import com.example.timeback.domain.LockEventType
import com.example.timeback.domain.PeriodSummary
import com.example.timeback.domain.RecapCalendarEngine
import com.example.timeback.domain.RecapEditionSpec
import com.example.timeback.domain.RecapKind
import com.example.timeback.domain.RecapStoryGenerator
import com.example.timeback.domain.RecapStoryPayload
import com.example.timeback.domain.ReportingClock
import com.example.timeback.domain.SessionBuildConfig
import com.example.timeback.domain.SocialLockConfig
import com.example.timeback.domain.SocialLockEngine
import com.example.timeback.domain.SocialLockPolicy
import com.example.timeback.domain.SocialLockStats
import com.example.timeback.domain.SocialUsageInterval
import com.example.timeback.domain.TimeRange
import com.example.timeback.domain.TimeRegainedSummary
import com.example.timeback.domain.TimeZoneRule
import com.example.timeback.domain.UsageAggregator
import com.example.timeback.domain.UsageSessionBuilder
import com.example.timeback.lock.SocialPasswordHasher
import com.example.timeback.notifications.TimebackNotifications
import com.example.timeback.widget.TimebackWidgetUpdater
import com.example.timeback.widget.WidgetAppRow
import com.example.timeback.widget.WidgetSnapshot
import com.example.timeback.widget.WidgetSnapshotStore
import com.example.timeback.worker.WorkScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs

data class TimebackStateSnapshot(
    val settings: TimebackSettings,
    val hasUsageAccess: Boolean,
    val apps: List<AppClassificationEntity>,
    val visits: List<EffectiveVisit>,
    val gaps: List<ComputedGap>,
    val timeZoneRules: List<TimeZoneRule>,
    val recaps: List<RecapStoryPayload>,
    val reportingClock: ReportingClock,
    val isDemo: Boolean,
    val socialLockStats: SocialLockStats = SocialLockStats(),
    val lockWindows: List<SocialUsageInterval> = emptyList(),
)

class TimebackRepository(
    private val appContext: Context,
    private val database: TimebackDatabase,
    private val preferences: AppPreferences,
    private val usageSource: UsageSource,
    private val nowProvider: () -> Long = { System.currentTimeMillis() },
    private val elapsedRealtimeProvider: () -> Long = { SystemClock.elapsedRealtime() },
    private val widgetRefreshHook: suspend (Context) -> Unit = { TimebackWidgetUpdater.refreshAll(it) },
    private val scheduleWorkHook: (Context) -> Unit = { WorkScheduler.schedulePeriodicSync(it) },
    private val cancelWorkHook: (Context) -> Unit = { WorkScheduler.cancelAllWork(it) },
) {

    private val dao = database.dao()
    private val syncMutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _demoDataset = MutableStateFlow<DemoDataset?>(null)
    private val _syncInProgress = MutableStateFlow(false)
    val syncInProgress: Flow<Boolean> = _syncInProgress

    private val lockDataFlow = combine(
        dao.observeLockWindowsSince(0L),
        dao.observeLockEventsSince(0L),
    ) { windows, events -> windows to events }

    val stateFlow: Flow<TimebackStateSnapshot> = combine(
        preferences.settings,
        dao.observeApps(),
        dao.observeAllVisits(),
        dao.observeAllGaps(),
        dao.observeTimeZoneRules(),
        dao.observeRecaps(),
        _demoDataset,
        lockDataFlow,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val settings = values[0] as TimebackSettings
        @Suppress("UNCHECKED_CAST")
        val realApps = values[1] as List<AppClassificationEntity>
        @Suppress("UNCHECKED_CAST")
        val realVisits = values[2] as List<AppVisitEntity>
        @Suppress("UNCHECKED_CAST")
        val realGaps = values[3] as List<SyncGapEntity>
        @Suppress("UNCHECKED_CAST")
        val tzEntities = values[4] as List<TimeZoneRuleEntity>
        @Suppress("UNCHECKED_CAST")
        val recapEntities = values[5] as List<RecapEntity>
        val demo = values[6] as DemoDataset?
        @Suppress("UNCHECKED_CAST")
        val lockPair = values[7] as Pair<List<SocialLockWindowEntity>, List<SocialLockEventEntity>>

        val hasAccess = usageSource.hasUsageAccess()
        val rules = if (tzEntities.isEmpty()) {
            listOf(TimeZoneRule(LocalDate.of(1970, 1, 1), ZoneId.systemDefault()))
        } else {
            tzEntities.map { TimeZoneRule(LocalDate.parse(it.effectiveDate), ZoneId.of(it.zoneId)) }
        }
        val clock = ReportingClock(rules)
        val nowMs = nowProvider()
        val todayStartMs = clock.dayBoundsMs(clock.dateForInstant(nowMs)).startMs
        val domainWindows = lockPair.first.map { it.toDomainInterval() }
        val lockEvents = lockPair.second
        val rollingQuota = SocialLockEngine.computeRollingQuota(
            persistedIntervals = domainWindows,
            activeLease = settings.activeSessionLease,
            hourlyCapMinutes = settings.socialHourlyCapMinutes,
            nowMs = nowMs,
        )
        val socialLockStats = SocialLockStats(
            interceptedTodayCount = lockEvents.count {
                it.timestampMs >= todayStartMs &&
                    (it.eventType == LockEventType.INTERCEPTED || it.eventType == LockEventType.BLOCKED_QUOTA_EXHAUSTED)
            },
            chromeRedirectTodayCount = lockEvents.count {
                it.timestampMs >= todayStartMs && it.eventType == LockEventType.OPENED_CHROME
            },
            autoClosedTodayCount = lockEvents.count {
                it.timestampMs >= todayStartMs && it.eventType == LockEventType.EXPIRED_AUTO_CLOSED
            },
            usedLastHourMs = rollingQuota.usedMs,
            remainingThisHourMs = rollingQuota.remainingMs,
            nextRefillAtMs = rollingQuota.nextRefillAtMs,
        )

        if (!hasAccess && settings.demoModeActive) {
            val activeDemo = demo ?: DemoDataProvider.buildDemoDataset(nowMs, clock.currentZone(nowMs)).also {
                _demoDataset.value = it
            }
            val demoRecaps = activeDemo.recaps.mapNotNull { entity ->
                runCatching { json.decodeFromString<RecapStoryPayload>(entity.storyJson) }.getOrNull()
            }
            TimebackStateSnapshot(
                settings = settings.copy(
                    consentGrantedAtMs = activeDemo.consentStartMs,
                    dailyBudgetMinutes = settings.dailyBudgetMinutes ?: activeDemo.suggestedBudgetMinutes,
                ),
                hasUsageAccess = false,
                apps = activeDemo.apps,
                visits = activeDemo.visits.map { it.toEffectiveVisit() },
                gaps = emptyList(),
                timeZoneRules = rules,
                recaps = demoRecaps,
                reportingClock = clock,
                isDemo = true,
                socialLockStats = socialLockStats,
                lockWindows = domainWindows,
            )
        } else {
            val parsedRecaps = recapEntities.mapNotNull { entity ->
                runCatching { json.decodeFromString<RecapStoryPayload>(entity.storyJson) }.getOrNull()
            }
            TimebackStateSnapshot(
                settings = settings,
                hasUsageAccess = hasAccess,
                apps = realApps,
                visits = realVisits.map { it.toEffectiveVisit() },
                gaps = realGaps.map {
                    ComputedGap(
                        id = it.id,
                        startMs = it.startMs,
                        endMs = it.endMs,
                        reportingStartDate = it.reportingStartDate,
                        reportingEndDate = it.reportingEndDate,
                        reason = it.reason,
                    )
                },
                timeZoneRules = rules,
                recaps = parsedRecaps,
                reportingClock = clock,
                isDemo = false,
                socialLockStats = socialLockStats,
                lockWindows = domainWindows,
            )
        }
    }

    suspend fun ensureInitialized() {
        if (dao.getTimeZoneRules().isEmpty()) {
            dao.upsertTimeZoneRule(
                TimeZoneRuleEntity(
                    effectiveDate = "1970-01-01",
                    zoneId = ZoneId.systemDefault().id,
                    createdAtMs = nowProvider(),
                )
            )
        }
        val current = preferences.current()
        if (!usageSource.hasUsageAccess() && current.demoModeActive && _demoDataset.value == null) {
            val clock = loadReportingClock()
            _demoDataset.value = DemoDataProvider.buildDemoDataset(
                nowProvider(),
                clock.currentZone(nowProvider()),
            )
        }
    }

    fun hasUsageAccess(): Boolean = usageSource.hasUsageAccess()

    fun getInstalledUserApps(): List<Pair<String, String>> = usageSource.getInstalledUserApps()

    suspend fun onUsageAccessGrantedFromOnboarding(
        selectedDistractionPackages: Set<String>,
        budgetMinutes: Int?,
        completeOnboarding: Boolean,
    ) {
        val nowMs = nowProvider()
        ensureInitialized()
        preferences.update {
            if (!preferences.current().let { it.consentGrantedAtMs != null }) {
                putLong(AppPreferences.KEY_CONSENT_AT_MS, nowMs)
            }
            putBoolean(AppPreferences.KEY_DEMO_MODE, false)
            putBoolean(AppPreferences.KEY_LAST_PERM_GRANTED, true)
            putBoolean(AppPreferences.KEY_TRACKING_PAUSED, false)
            remove(AppPreferences.KEY_PERM_LOST_MS)
            if (budgetMinutes != null && budgetMinutes in 1..1440) {
                putInt(AppPreferences.KEY_BUDGET_MIN, budgetMinutes)
            }
            if (completeOnboarding) {
                putBoolean(AppPreferences.KEY_ONBOARDING_DONE, true)
            }
        }
        _demoDataset.value = null

        val installed = usageSource.getInstalledUserApps().toMap()
        if (selectedDistractionPackages.isNotEmpty()) {
            val entities = selectedDistractionPackages.map { pkg ->
                AppClassificationEntity(
                    packageName = pkg,
                    displayName = installed[pkg] ?: usageSource.resolveDisplayName(pkg),
                    label = AppLabel.DISTRACTION,
                    labelUpdatedAtMs = nowMs,
                )
            }
            entities.forEach { dao.upsertApp(it) }
        }
        scheduleWorkHook(appContext)
        syncNow(manual = true)
    }

    suspend fun markOnboardingComplete() {
        preferences.update {
            putBoolean(AppPreferences.KEY_ONBOARDING_DONE, true)
        }
    }

    suspend fun enableDemoMode() {
        ensureInitialized()
        val nowMs = nowProvider()
        val clock = loadReportingClock()
        _demoDataset.value = DemoDataProvider.buildDemoDataset(nowMs, clock.currentZone(nowMs))
        preferences.update {
            putBoolean(AppPreferences.KEY_DEMO_MODE, true)
            putBoolean(AppPreferences.KEY_ONBOARDING_DONE, true)
        }
        refreshWidgetSnapshotAndWidgets(nowMs)
    }

    suspend fun retryUsageAccessFromDemo(): Boolean {
        val hasAccess = usageSource.hasUsageAccess()
        if (hasAccess) {
            val nowMs = nowProvider()
            _demoDataset.value = null
            preferences.update {
                if (!preferences.current().let { it.consentGrantedAtMs != null }) {
                    putLong(AppPreferences.KEY_CONSENT_AT_MS, nowMs)
                }
                putBoolean(AppPreferences.KEY_DEMO_MODE, false)
                putBoolean(AppPreferences.KEY_LAST_PERM_GRANTED, true)
                putBoolean(AppPreferences.KEY_TRACKING_PAUSED, false)
                remove(AppPreferences.KEY_PERM_LOST_MS)
            }
            scheduleWorkHook(appContext)
            syncNow(manual = true)
        }
        return hasAccess
    }

    /**
     * Synchronizes foreground usage events, detects gaps, updates recaps, evaluates alerts,
     * and refreshes Glance home screen widgets.
     */
    suspend fun syncNow(manual: Boolean = false) {
        syncMutex.withLock {
            _syncInProgress.value = true
            try {
                ensureInitialized()
                val nowMs = nowProvider()
                val clock = loadReportingClock()
                val settings = preferences.current()
                val hasAccess = usageSource.hasUsageAccess()

                if (settings.consentGrantedAtMs == null) {
                    if (hasAccess && settings.onboardingCompleted && !settings.demoModeActive) {
                        preferences.update {
                            putLong(AppPreferences.KEY_CONSENT_AT_MS, nowMs)
                            putBoolean(AppPreferences.KEY_LAST_PERM_GRANTED, true)
                        }
                    } else {
                        refreshWidgetSnapshotAndWidgets(nowMs)
                        return
                    }
                }

                val activeSettings = preferences.current()
                val consentStartMs = activeSettings.consentGrantedAtMs ?: nowMs

                // Check permission loss / restoration
                if (!hasAccess) {
                    if (activeSettings.lastKnownPermissionGranted && activeSettings.lastPermissionLostMs == null) {
                        val lostAt = activeSettings.lastSyncMs ?: nowMs
                        preferences.update {
                            putBoolean(AppPreferences.KEY_LAST_PERM_GRANTED, false)
                            putLong(AppPreferences.KEY_PERM_LOST_MS, lostAt)
                        }
                    }
                    refreshWidgetSnapshotAndWidgets(nowMs)
                    return
                }

                var restoredFromLoss: Pair<Long, Long>? = null
                if (!activeSettings.lastKnownPermissionGranted && activeSettings.lastPermissionLostMs != null) {
                    restoredFromLoss = activeSettings.lastPermissionLostMs to nowMs
                    preferences.update {
                        putBoolean(AppPreferences.KEY_LAST_PERM_GRANTED, true)
                        remove(AppPreferences.KEY_PERM_LOST_MS)
                    }
                } else if (!activeSettings.lastKnownPermissionGranted) {
                    preferences.update { putBoolean(AppPreferences.KEY_LAST_PERM_GRANTED, true) }
                }

                if (activeSettings.trackingPaused) {
                    refreshWidgetSnapshotAndWidgets(nowMs)
                    return
                }

                // Compute overlap reprocessing window (from start of yesterday in reporting clock, or 24h before lastSyncMs)
                val todayDate = clock.dateForInstant(nowMs)
                val yesterdayStartMs = clock.dayBoundsMs(todayDate.minusDays(1)).startMs
                val overlapAnchor = activeSettings.lastSyncMs?.let { it - 24L * 3_600_000L } ?: yesterdayStartMs
                val windowStartMs = maxOf(consentStartMs, minOf(yesterdayStartMs, overlapAnchor))

                // Query 12 hours earlier to establish accurate interactive/unlocked/activity state entering window
                val queryStartMs = maxOf(consentStartMs - 12L * 3_600_000L, windowStartMs - 12L * 3_600_000L)
                val rawEvents = usageSource.queryRawEvents(queryStartMs, nowMs)
                val excluded = usageSource.getExcludedPackages()

                val pausedIntervals = dao.getAllPausedIntervals().map { entity ->
                    TimeRange(
                        startMs = entity.startMs,
                        endMs = entity.endMs ?: nowMs,
                    )
                }

                val currentElapsed = elapsedRealtimeProvider()
                val estimatedBootMs = detectBootBetweenSyncs(
                    lastWallClockMs = activeSettings.lastWallClockMs,
                    lastElapsedRealtimeMs = activeSettings.lastElapsedRealtimeMs,
                    nowWallClockMs = nowMs,
                    nowElapsedRealtimeMs = currentElapsed,
                )

                val initialInteractive = inferInitialInteractive(rawEvents, windowStartMs, usageSource.isDeviceInteractive())
                val initialUnlocked = inferInitialUnlocked(rawEvents, windowStartMs, !usageSource.isDeviceLocked())

                val buildResult = UsageSessionBuilder.build(
                    rawEvents = rawEvents,
                    clock = clock,
                    config = SessionBuildConfig(
                        windowStartMs = windowStartMs,
                        windowEndMs = nowMs,
                        consentStartMs = consentStartMs,
                        excludedPackages = excluded,
                        pausedIntervals = pausedIntervals,
                        initialInteractive = initialInteractive,
                        initialUnlocked = initialUnlocked,
                        lastSyncedMs = activeSettings.lastSyncMs,
                        permissionRevokedAtMs = restoredFromLoss?.first,
                        permissionRestoredAtMs = restoredFromLoss?.second,
                        bootTimestampMs = estimatedBootMs,
                    ),
                )

                // Upsert newly observed packages as UNCLASSIFIED by default
                val existingApps = dao.getAllApps().associateBy { it.packageName }
                val observedPackages = buildResult.visits.map { it.packageName }.distinct()
                val newApps = observedPackages
                    .filter { it !in existingApps }
                    .map { pkg ->
                        AppClassificationEntity(
                            packageName = pkg,
                            displayName = usageSource.resolveDisplayName(pkg),
                            label = AppLabel.UNCLASSIFIED,
                            labelUpdatedAtMs = nowMs,
                        )
                    }
                if (newApps.isNotEmpty()) {
                    dao.insertAppsIgnore(newApps)
                }

                val allApps = dao.getAllApps()
                val currentLabelMap = allApps.associate { it.packageName to it.label }

                val visitEntities = buildResult.visits.map { cv ->
                    AppVisitEntity(
                        id = cv.id,
                        packageName = cv.packageName,
                        startMs = cv.startMs,
                        endMs = cv.endMs,
                        durationMs = cv.durationMs,
                        reportingDate = cv.reportingDate,
                        zoneId = cv.zoneId,
                        appliedAppLabel = currentLabelMap[cv.packageName] ?: AppLabel.UNCLASSIFIED,
                        sessionOverrideLabel = null,
                    )
                }

                dao.replaceWindowVisitsPreservingOverrides(
                    windowStartMs = windowStartMs,
                    windowEndMs = nowMs,
                    recomputedVisits = visitEntities,
                    currentAppLabels = currentLabelMap,
                )

                if (buildResult.gaps.isNotEmpty()) {
                    dao.insertGaps(
                        buildResult.gaps.map { g ->
                            SyncGapEntity(
                                id = g.id,
                                startMs = g.startMs,
                                endMs = g.endMs,
                                reportingStartDate = g.reportingStartDate,
                                reportingEndDate = g.reportingEndDate,
                                reason = g.reason,
                            )
                        }
                    )
                }

                preferences.update {
                    putLong(AppPreferences.KEY_LAST_SYNC_MS, nowMs)
                    putLong(AppPreferences.KEY_LAST_WALL_MS, nowMs)
                    putLong(AppPreferences.KEY_LAST_ELAPSED_MS, currentElapsed)
                    putString(AppPreferences.KEY_WIDGET_SNAPSHOT_DATE, todayDate.toString())
                }

                // Check due recaps & notifications
                checkAndGenerateDueRecaps(nowMs, clock)

                // Check daily budget alert (at most once per day when >= limit)
                evaluateDailyBudgetAlert(nowMs, clock)

                // Refresh Glance widgets
                refreshWidgetSnapshotAndWidgets(nowMs)
            } finally {
                _syncInProgress.value = false
            }
        }
    }

    /**
     * Classifies an app. Applies to future visits by default; if [updateRetainedHistory] is true,
     * updates all retained visits' appliedAppLabel while preserving explicit session overrides,
     * and recalculates saved recaps + widgets.
     */
    suspend fun classifyApp(
        packageName: String,
        newLabel: AppLabel,
        updateRetainedHistory: Boolean,
        displayNameFallback: String? = null,
    ) {
        val nowMs = nowProvider()
        val state = stateFlow.first()
        if (state.isDemo) {
            val demo = _demoDataset.value ?: return
            val updatedApps = demo.apps.map { app ->
                if (app.packageName == packageName) app.copy(label = newLabel, labelUpdatedAtMs = nowMs) else app
            }
            val updatedVisits = if (updateRetainedHistory) {
                demo.visits.map { visit ->
                    if (visit.packageName == packageName) visit.copy(appliedAppLabel = newLabel) else visit
                }
            } else demo.visits
            _demoDataset.value = demo.copy(apps = updatedApps, visits = updatedVisits)
            recomputeDemoRecaps(nowMs)
            refreshWidgetSnapshotAndWidgets(nowMs)
            return
        }

        val existing = dao.getApp(packageName)
        if (existing == null) {
            dao.upsertApp(
                AppClassificationEntity(
                    packageName = packageName,
                    displayName = displayNameFallback ?: usageSource.resolveDisplayName(packageName),
                    label = newLabel,
                    labelUpdatedAtMs = nowMs,
                )
            )
        } else {
            dao.updateAppLabel(packageName, newLabel, nowMs)
        }

        if (updateRetainedHistory) {
            dao.updateRetainedVisitsAppliedLabel(packageName, newLabel)
            recalculateAllSavedRecaps(nowMs)
        }
        refreshWidgetSnapshotAndWidgets(nowMs)
    }

    /**
     * Overrides a single continuous visit's label (or clears override with null),
     * then recalculates affected recaps and refreshes widgets.
     */
    suspend fun overrideVisit(visitId: String, overrideLabel: AppLabel?) {
        val nowMs = nowProvider()
        val state = stateFlow.first()
        if (state.isDemo) {
            val demo = _demoDataset.value ?: return
            val updatedVisits = demo.visits.map { v ->
                if (v.id == visitId) v.copy(sessionOverrideLabel = overrideLabel) else v
            }
            _demoDataset.value = demo.copy(visits = updatedVisits)
            recomputeDemoRecaps(nowMs)
            refreshWidgetSnapshotAndWidgets(nowMs)
            return
        }

        dao.updateVisitOverride(visitId, overrideLabel)
        recalculateAllSavedRecaps(nowMs)
        refreshWidgetSnapshotAndWidgets(nowMs)
    }

    suspend fun setDailyBudget(minutes: Int?) {
        val clamped = minutes?.coerceIn(1, 1440)
        preferences.update {
            if (clamped == null) {
                remove(AppPreferences.KEY_BUDGET_MIN)
            } else {
                putInt(AppPreferences.KEY_BUDGET_MIN, clamped)
            }
        }
        val nowMs = nowProvider()
        recalculateAllSavedRecaps(nowMs)
        refreshWidgetSnapshotAndWidgets(nowMs)
    }

    suspend fun setBudgetAlertEnabled(enabled: Boolean) {
        preferences.update { putBoolean(AppPreferences.KEY_BUDGET_ALERT_ENABLED, enabled) }
    }

    suspend fun setRecapRemindersEnabled(enabled: Boolean) {
        preferences.update { putBoolean(AppPreferences.KEY_RECAP_REMINDERS_ENABLED, enabled) }
    }

    suspend fun setWidgetPrivacyHideNames(hide: Boolean) {
        preferences.update { putBoolean(AppPreferences.KEY_WIDGET_PRIVACY_HIDE_NAMES, hide) }
        refreshWidgetSnapshotAndWidgets(nowProvider())
    }

    suspend fun setOtaAutoDownloadEnabled(enabled: Boolean) {
        preferences.update { putBoolean(AppPreferences.KEY_OTA_AUTO_DOWNLOAD, enabled) }
        if (enabled) {
            WorkScheduler.schedulePeriodicOtaCheck(appContext)
        } else {
            WorkScheduler.cancelPeriodicOtaCheck(appContext)
        }
    }

    suspend fun setOtaRepoSlug(slug: String) {
        val cleaned = slug.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removeSuffix(".git")
            .trim('/')
        if (cleaned.contains('/')) {
            preferences.update { putString(AppPreferences.KEY_OTA_REPO_SLUG, cleaned) }
        }
    }

    suspend fun pauseTracking() {
        val nowMs = nowProvider()
        if (preferences.current().trackingPaused) return
        val existingOpen = dao.getOpenPausedInterval()
        if (existingOpen == null) {
            dao.insertPausedInterval(PausedIntervalEntity(startMs = nowMs, endMs = null))
        }
        preferences.update { putBoolean(AppPreferences.KEY_TRACKING_PAUSED, true) }
        cancelWorkHook(appContext)
        refreshWidgetSnapshotAndWidgets(nowMs)
    }

    suspend fun resumeTracking() {
        val nowMs = nowProvider()
        val open = dao.getOpenPausedInterval()
        if (open != null) {
            dao.closePausedInterval(open.id, nowMs)
        }
        preferences.update { putBoolean(AppPreferences.KEY_TRACKING_PAUSED, false) }
        if (usageSource.hasUsageAccess()) {
            scheduleWorkHook(appContext)
            syncNow(manual = true)
        } else {
            refreshWidgetSnapshotAndWidgets(nowMs)
        }
    }

    suspend fun scheduleProspectiveTimeZoneChange(newZoneId: ZoneId) {
        ensureInitialized()
        val nowMs = nowProvider()
        val clock = loadReportingClock()
        val rule = clock.scheduleProspectiveChange(newZoneId, nowMs)
        dao.upsertTimeZoneRule(
            TimeZoneRuleEntity(
                effectiveDate = rule.effectiveDate.toString(),
                zoneId = rule.zoneId.id,
                createdAtMs = nowMs,
            )
        )
        refreshWidgetSnapshotAndWidgets(nowMs)
    }

    fun verifySocialLockPassword(candidate: String): Boolean {
        return SocialPasswordHasher.verifyPassword(candidate, preferences.current().socialPasswordHash)
    }

    suspend fun saveSocialLockPassword(newPassword: String) {
        val hash = SocialPasswordHasher.hashPassword(newPassword)
        preferences.update {
            putString(AppPreferences.KEY_SOCIAL_PASSWORD_HASH, hash)
            remove(AppPreferences.KEY_SOCIAL_RESET_REQUEST_MS)
        }
    }

    suspend fun updateSocialLockConfig(config: SocialLockConfig) {
        val filteredPackages = SocialLockPolicy.filterAllowedCustomPackages(config.lockedPackages)
        val capMin = if (config.hourlyCapMinutes <= 5) 5 else 10
        preferences.update {
            putBoolean(AppPreferences.KEY_SOCIAL_LOCK_ENABLED, config.enabled)
            putInt(AppPreferences.KEY_SOCIAL_HOURLY_CAP_MIN, capMin)
            putStringSet(AppPreferences.KEY_SOCIAL_LOCKED_PACKAGES, filteredPackages)
            putString(AppPreferences.KEY_SOCIAL_YT_MODE, config.youtubeLockMode.name)
            putBoolean(AppPreferences.KEY_SOCIAL_CHROME_GUARD_ENABLED, config.chromeSocialGuardEnabled)
        }
    }

    suspend fun requestSocialPasswordReset() {
        val nowMs = nowProvider()
        preferences.update {
            if (!preferences.current().let { it.socialPasswordResetRequestedAtMs != null }) {
                putLong(AppPreferences.KEY_SOCIAL_RESET_REQUEST_MS, nowMs)
            }
        }
    }

    suspend fun cancelSocialPasswordReset() {
        preferences.update { remove(AppPreferences.KEY_SOCIAL_RESET_REQUEST_MS) }
    }

    suspend fun recordLockWindow(slice: SocialUsageInterval) {
        if (slice.durationMs <= 0L) return
        val nowMs = nowProvider()
        dao.upsertLockWindow(
            SocialLockWindowEntity(
                id = slice.id,
                packageName = slice.packageName,
                startMs = slice.startMs,
                endMs = slice.endMs,
            )
        )
        dao.pruneLockWindowsBefore(nowMs - 7L * 86_400_000L)
    }

    suspend fun recordLockEvent(
        packageName: String,
        eventType: LockEventType,
        selectedMinutes: Int = 0,
    ) {
        val nowMs = nowProvider()
        dao.insertLockEvent(
            SocialLockEventEntity(
                packageName = packageName,
                eventType = eventType,
                timestampMs = nowMs,
                selectedMinutes = selectedMinutes,
            )
        )
        dao.pruneLockEventsBefore(nowMs - 14L * 86_400_000L)
    }

    suspend fun deleteAllData(verifiedLockPassword: String? = null): Boolean {
        val current = preferences.current()
        if (current.socialLockEnabled && !current.socialPasswordHash.isNullOrBlank()) {
            if (verifiedLockPassword == null ||
                !SocialPasswordHasher.verifyPassword(verifiedLockPassword, current.socialPasswordHash)
            ) {
                return false
            }
        }
        syncMutex.withLock {
            cancelWorkHook(appContext)
            TimebackNotifications.cancelAllNotifications(appContext)
            dao.deleteAllTrackingData()
            _demoDataset.value = null
            preferences.clearAll()
            preferences.update {
                putBoolean(AppPreferences.KEY_TRACKING_PAUSED, true)
                putBoolean(AppPreferences.KEY_ONBOARDING_DONE, false)
            }
            // Clear cached share images & downloaded OTA APKs
            val sharesDir = File(appContext.cacheDir, "shares")
            if (sharesDir.exists()) {
                sharesDir.deleteRecursively()
            }
            val updatesDir = File(appContext.cacheDir, "updates")
            if (updatesDir.exists()) {
                updatesDir.deleteRecursively()
            }
            WidgetSnapshotStore.clear(appContext)
            widgetRefreshHook(appContext)
        }
        return true
    }

    /**
     * Generates an on-demand preview story for any period (e.g., current in-progress month)
     * without saving it as a closed edition.
     */
    suspend fun buildInProgressMonthlyPreview(): RecapStoryPayload {
        val state = stateFlow.first()
        val nowMs = nowProvider()
        val currentMonth = YearMonth.from(state.reportingClock.dateForInstant(nowMs))
        val spec = RecapCalendarEngine.monthlyEditionSpec(currentMonth)
        val appMap = state.apps.associate { it.packageName to (it.displayName to it.label) }
        return RecapStoryGenerator.generate(
            spec = spec,
            visits = state.visits,
            appLabels = appMap,
            gaps = state.gaps,
            clock = state.reportingClock,
            consentStartMs = state.settings.consentGrantedAtMs,
            nowMs = nowMs,
            currentBudgetMinutes = state.settings.dailyBudgetMinutes,
        )
    }

    private suspend fun checkAndGenerateDueRecaps(nowMs: Long, clock: ReportingClock) {
        val settings = preferences.current()
        val consentStartMs = settings.consentGrantedAtMs ?: return
        val dueSpecs = RecapCalendarEngine.dueEditions(consentStartMs, nowMs, clock)
        if (dueSpecs.isEmpty()) return

        val visits = dao.getAllVisits().map { it.toEffectiveVisit() }
        val appMap = dao.getAllApps().associate { it.packageName to (it.displayName to it.label) }
        val gaps = dao.getAllGaps().map {
            ComputedGap(it.id, it.startMs, it.endMs, it.reportingStartDate, it.reportingEndDate, it.reason)
        }

        for (spec in dueSpecs) {
            val existing = dao.getRecap(spec.editionKey)
            if (existing == null) {
                val payload = RecapStoryGenerator.generate(
                    spec = spec,
                    visits = visits,
                    appLabels = appMap,
                    gaps = gaps,
                    clock = clock,
                    consentStartMs = consentStartMs,
                    nowMs = nowMs,
                    currentBudgetMinutes = settings.dailyBudgetMinutes,
                )
                dao.insertRecapIfAbsent(
                    RecapEntity(
                        editionKey = spec.editionKey,
                        kind = spec.kind,
                        title = spec.title,
                        periodStartDate = spec.periodStartDate.toString(),
                        periodEndDate = spec.periodEndDate.toString(),
                        releaseDate = spec.releaseDate.toString(),
                        generatedAtMs = nowMs,
                        notificationSentAtMs = null,
                        notificationId = spec.notificationId,
                        storyJson = json.encodeToString(payload),
                    )
                )
            }

            val stored = dao.getRecap(spec.editionKey)
            if (stored != null &&
                stored.notificationSentAtMs == null &&
                settings.recapRemindersEnabled &&
                RecapCalendarEngine.isReminderDue(spec, nowMs, clock)
            ) {
                val payload = runCatching { json.decodeFromString<RecapStoryPayload>(stored.storyJson) }.getOrNull()
                val summaryLine = payload?.openingHeadline ?: "Your ${spec.title} story is ready to view."
                val sent = TimebackNotifications.sendRecapReminder(appContext, spec, summaryLine)
                if (sent) {
                    dao.markRecapNotificationSent(spec.editionKey, nowMs)
                }
            }
        }
    }

    private suspend fun recalculateAllSavedRecaps(nowMs: Long) {
        val state = stateFlow.first()
        if (state.isDemo) {
            recomputeDemoRecaps(nowMs)
            return
        }
        val saved = dao.getAllRecaps()
        if (saved.isEmpty()) return
        val clock = loadReportingClock()
        val settings = preferences.current()
        val visits = dao.getAllVisits().map { it.toEffectiveVisit() }
        val appMap = dao.getAllApps().associate { it.packageName to (it.displayName to it.label) }
        val gaps = dao.getAllGaps().map {
            ComputedGap(it.id, it.startMs, it.endMs, it.reportingStartDate, it.reportingEndDate, it.reason)
        }

        for (entity in saved) {
            val start = LocalDate.parse(entity.periodStartDate)
            val end = LocalDate.parse(entity.periodEndDate)
            val spec = RecapEditionSpec(
                editionKey = entity.editionKey,
                kind = entity.kind,
                title = entity.title,
                periodStartDate = start,
                periodEndDate = end,
                releaseDate = LocalDate.parse(entity.releaseDate),
                notificationId = entity.notificationId,
            )
            val payload = RecapStoryGenerator.generate(
                spec = spec,
                visits = visits,
                appLabels = appMap,
                gaps = gaps,
                clock = clock,
                consentStartMs = settings.consentGrantedAtMs,
                nowMs = nowMs,
                currentBudgetMinutes = settings.dailyBudgetMinutes,
            )
            dao.updateRecapContent(
                editionKey = entity.editionKey,
                title = entity.title,
                generatedAtMs = nowMs,
                storyJson = json.encodeToString(payload),
            )
        }
    }

    private suspend fun recomputeDemoRecaps(nowMs: Long) {
        val demo = _demoDataset.value ?: return
        val clock = loadReportingClock()
        val settings = preferences.current()
        val appMap = demo.apps.associate { it.packageName to (it.displayName to it.label) }
        val effectiveVisits = demo.visits.map { it.toEffectiveVisit() }
        val updatedRecaps = demo.recaps.map { entity ->
            val spec = RecapEditionSpec(
                editionKey = entity.editionKey,
                kind = entity.kind,
                title = entity.title,
                periodStartDate = LocalDate.parse(entity.periodStartDate),
                periodEndDate = LocalDate.parse(entity.periodEndDate),
                releaseDate = LocalDate.parse(entity.releaseDate),
                notificationId = entity.notificationId,
            )
            val payload = RecapStoryGenerator.generate(
                spec = spec,
                visits = effectiveVisits,
                appLabels = appMap,
                gaps = emptyList(),
                clock = clock,
                consentStartMs = demo.consentStartMs,
                nowMs = nowMs,
                currentBudgetMinutes = settings.dailyBudgetMinutes ?: demo.suggestedBudgetMinutes,
            )
            entity.copy(generatedAtMs = nowMs, storyJson = json.encodeToString(payload))
        }
        _demoDataset.value = demo.copy(recaps = updatedRecaps)
    }

    private suspend fun evaluateDailyBudgetAlert(nowMs: Long, clock: ReportingClock) {
        val settings = preferences.current()
        val budget = settings.dailyBudgetMinutes ?: return
        if (!settings.budgetAlertEnabled) return

        val today = clock.dateForInstant(nowMs)
        val todayStr = today.toString()
        if (settings.lastBudgetAlertDate == todayStr) return

        val todayVisits = dao.getVisitsForDate(todayStr).map { it.toEffectiveVisit() }
        val appMap = dao.getAllApps().associate { it.packageName to (it.displayName to it.label) }
        val summary = UsageAggregator.summarizePeriod(
            visits = todayVisits,
            appLabels = appMap,
            gaps = emptyList(),
            clock = clock,
            startDate = today,
            endDate = today,
            consentStartMs = settings.consentGrantedAtMs,
            nowMs = nowMs,
        )
        if (!summary.hasClassifiedApps) return
        if (summary.distractionMinutes >= budget) {
            val sent = TimebackNotifications.sendBudgetLimitAlert(
                context = appContext,
                distractionMinutes = summary.distractionMinutes,
                budgetMinutes = budget,
            )
            if (sent) {
                preferences.update { putString(AppPreferences.KEY_LAST_BUDGET_ALERT_DATE, todayStr) }
            }
        }
    }

    suspend fun refreshWidgetSnapshotAndWidgets(nowMs: Long = nowProvider()) {
        val state = stateFlow.first()
        val today = state.reportingClock.dateForInstant(nowMs)
        val todayStr = today.toString()
        val appMap = state.apps.associate { it.packageName to (it.displayName to it.label) }
        val todaySummary: PeriodSummary = UsageAggregator.summarizePeriod(
            visits = state.visits,
            appLabels = appMap,
            gaps = state.gaps,
            clock = state.reportingClock,
            startDate = today,
            endDate = today,
            consentStartMs = state.settings.consentGrantedAtMs,
            nowMs = nowMs,
        )

        val permissionLost = !state.hasUsageAccess && !state.isDemo && state.settings.consentGrantedAtMs != null

        val snapshot = WidgetSnapshot(
            reportingDate = todayStr,
            zoneId = state.reportingClock.currentZone(nowMs).id,
            hasConsent = state.settings.consentGrantedAtMs != null || state.isDemo,
            permissionLost = permissionLost,
            trackingPaused = state.settings.trackingPaused,
            demoModeActive = state.isDemo,
            hasClassifiedApps = todaySummary.hasClassifiedApps,
            budgetMinutes = state.settings.dailyBudgetMinutes,
            distractionMinutes = todaySummary.distractionMinutes,
            totalMinutes = todaySummary.totalMinutes,
            topDistractions = todaySummary.topDistractions.map { app ->
                WidgetAppRow(
                    packageName = app.packageName,
                    displayName = app.displayName,
                    distractionMinutes = app.distractionMinutes,
                )
            },
            lastSyncMs = state.settings.lastSyncMs,
            privacyHideNames = state.settings.widgetPrivacyHideNames,
        )
        WidgetSnapshotStore.save(appContext, snapshot)
        widgetRefreshHook(appContext)
    }

    private suspend fun loadReportingClock(): ReportingClock {
        val rules = dao.getTimeZoneRules()
        return if (rules.isEmpty()) {
            ReportingClock(listOf(TimeZoneRule(LocalDate.of(1970, 1, 1), ZoneId.systemDefault())))
        } else {
            ReportingClock(rules.map { TimeZoneRule(LocalDate.parse(it.effectiveDate), ZoneId.of(it.zoneId)) })
        }
    }

    private fun detectBootBetweenSyncs(
        lastWallClockMs: Long?,
        lastElapsedRealtimeMs: Long?,
        nowWallClockMs: Long,
        nowElapsedRealtimeMs: Long,
    ): Long? {
        if (lastWallClockMs == null || lastElapsedRealtimeMs == null) return null
        val wallDelta = nowWallClockMs - lastWallClockMs
        val elapsedDelta = nowElapsedRealtimeMs - lastElapsedRealtimeMs
        // If elapsedRealtime reset or fell significantly behind wallClock delta (> 10s), a reboot happened.
        val rebooted = nowElapsedRealtimeMs < lastElapsedRealtimeMs || (wallDelta - elapsedDelta) > 10_000L
        return if (rebooted) {
            (nowWallClockMs - nowElapsedRealtimeMs).coerceIn(lastWallClockMs, nowWallClockMs)
        } else null
    }

    private fun inferInitialInteractive(
        events: List<com.example.timeback.domain.RawUsageEvent>,
        windowStartMs: Long,
        currentInteractive: Boolean,
    ): Boolean {
        val beforeWindow = events.filter { it.timestampMs < windowStartMs }
        val lastScreen = beforeWindow.lastOrNull {
            it.type == com.example.timeback.domain.RawEventType.SCREEN_INTERACTIVE ||
                it.type == com.example.timeback.domain.RawEventType.SCREEN_NON_INTERACTIVE
        }
        if (lastScreen != null) {
            return lastScreen.type == com.example.timeback.domain.RawEventType.SCREEN_INTERACTIVE
        }
        val firstInWindow = events.firstOrNull {
            it.timestampMs >= windowStartMs && (
                it.type == com.example.timeback.domain.RawEventType.SCREEN_INTERACTIVE ||
                    it.type == com.example.timeback.domain.RawEventType.SCREEN_NON_INTERACTIVE
                )
        }
        if (firstInWindow != null) {
            return firstInWindow.type == com.example.timeback.domain.RawEventType.SCREEN_NON_INTERACTIVE
        }
        return currentInteractive
    }

    private fun inferInitialUnlocked(
        events: List<com.example.timeback.domain.RawUsageEvent>,
        windowStartMs: Long,
        currentUnlocked: Boolean,
    ): Boolean {
        val beforeWindow = events.filter { it.timestampMs < windowStartMs }
        val lastKeyguard = beforeWindow.lastOrNull {
            it.type == com.example.timeback.domain.RawEventType.KEYGUARD_SHOWN ||
                it.type == com.example.timeback.domain.RawEventType.KEYGUARD_HIDDEN
        }
        if (lastKeyguard != null) {
            return lastKeyguard.type == com.example.timeback.domain.RawEventType.KEYGUARD_HIDDEN
        }
        val firstInWindow = events.firstOrNull {
            it.timestampMs >= windowStartMs && (
                it.type == com.example.timeback.domain.RawEventType.KEYGUARD_SHOWN ||
                    it.type == com.example.timeback.domain.RawEventType.KEYGUARD_HIDDEN
                )
        }
        if (firstInWindow != null) {
            return firstInWindow.type == com.example.timeback.domain.RawEventType.KEYGUARD_SHOWN
        }
        return currentUnlocked
    }

    companion object {
        @Volatile
        private var INSTANCE: TimebackRepository? = null

        fun getInstance(context: Context): TimebackRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appContext = context.applicationContext
                    TimebackRepository(
                        appContext = appContext,
                        database = TimebackDatabase.getInstance(appContext),
                        preferences = AppPreferences.getInstance(appContext),
                        usageSource = AndroidUsageSource(appContext),
                    )
                }.also { INSTANCE = it }
            }
        }
    }
}
