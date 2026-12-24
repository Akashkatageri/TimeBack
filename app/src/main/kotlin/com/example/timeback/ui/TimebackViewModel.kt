package com.example.timeback.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.timeback.data.AppPreferences
import com.example.timeback.data.TimebackRepository
import com.example.timeback.data.TimebackStateSnapshot
import com.example.timeback.data.db.AppClassificationEntity
import com.example.timeback.domain.AppLabel
import com.example.timeback.domain.AppPeriodSummary
import com.example.timeback.domain.AppSortOrder
import com.example.timeback.domain.ComputedGap
import com.example.timeback.domain.EffectiveVisit
import com.example.timeback.domain.HomePeriod
import com.example.timeback.domain.PeriodSummary
import com.example.timeback.domain.RangeFilter
import com.example.timeback.domain.RecapCalendarEngine
import com.example.timeback.domain.RecapStoryGenerator
import com.example.timeback.domain.RecapStoryPayload
import com.example.timeback.domain.ReportingClock
import com.example.timeback.domain.SocialLockConfig
import com.example.timeback.domain.SocialLockStats
import com.example.timeback.domain.TimeRegainedSummary
import com.example.timeback.domain.TimeZoneRule
import com.example.timeback.domain.UsageAggregator
import com.example.timeback.lock.SocialLockController
import com.example.timeback.lock.SocialLockPermissionMonitor
import com.example.timeback.lock.SocialLockPermissionStatus
import com.example.timeback.worker.WorkScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class FilterState(
    val homePeriod: HomePeriod = HomePeriod.TODAY,
    val appsRangeFilter: RangeFilter = RangeFilter.DAY,
    val appsAnchorDate: LocalDate = LocalDate.now(),
    val appsSearchQuery: String = "",
    val appsSortOrder: AppSortOrder = AppSortOrder.TIME_DESC,
    val appsLabelFilter: AppLabel? = null,
)

data class TimebackUiState(
    val isLoading: Boolean = true,
    val showOnboarding: Boolean = true,
    val hasUsageAccess: Boolean = false,
    val trackingPaused: Boolean = false,
    val todayDate: LocalDate = LocalDate.now(),
    val todaySummary: PeriodSummary? = null,
    val weekSummary: PeriodSummary? = null,
    val monthSummary: PeriodSummary? = null,
    val homePeriod: HomePeriod = HomePeriod.TODAY,
    val timeRegained: TimeRegainedSummary? = null,
    val monthlyTimeRegained: TimeRegainedSummary? = null,
    val dailyBudgetMinutes: Int? = null,
    val budgetAlertEnabled: Boolean = false,
    val recapRemindersEnabled: Boolean = false,
    val widgetPrivacyHideNames: Boolean = false,
    val lastSyncMs: Long? = null,
    val syncInProgress: Boolean = false,
    val currentZoneId: ZoneId = ZoneId.systemDefault(),
    val pendingZoneRule: TimeZoneRule? = null,
    val gaps: List<ComputedGap> = emptyList(),
    val appsRangeFilter: RangeFilter = RangeFilter.DAY,
    val appsAnchorDate: LocalDate = LocalDate.now(),
    val appsRangeStart: LocalDate = LocalDate.now(),
    val appsRangeEnd: LocalDate = LocalDate.now(),
    val appsSearchQuery: String = "",
    val appsSortOrder: AppSortOrder = AppSortOrder.TIME_DESC,
    val appsLabelFilter: AppLabel? = null,
    val appsTabSummary: PeriodSummary? = null,
    val filteredAppsList: List<AppPeriodSummary> = emptyList(),
    val savedRecaps: List<RecapStoryPayload> = emptyList(),
    val inProgressMonthlyPreview: RecapStoryPayload? = null,
    val allVisits: List<EffectiveVisit> = emptyList(),
    val appsMap: Map<String, AppClassificationEntity> = emptyMap(),
    val installedUserApps: List<Pair<String, String>> = emptyList(),
    val clock: ReportingClock = ReportingClock(emptyList()),
    val appVersionName: String = "1.0",
    val socialLockConfig: SocialLockConfig = SocialLockConfig(),
    val socialLockPermissions: SocialLockPermissionStatus = SocialLockPermissionStatus(),
    val socialLockStats: SocialLockStats = SocialLockStats(),
)

class TimebackViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = TimebackRepository.getInstance(application)
    private val lockController = SocialLockController.getInstance(application)
    private val filters = MutableStateFlow(FilterState())
    private val installedAppsFlow = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    private val lockPermissionsFlow = MutableStateFlow(SocialLockPermissionMonitor.checkStatus(application))
    private val resumeTick = MutableStateFlow(0L)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            repository.ensureInitialized()
            installedAppsFlow.value = repository.getInstalledUserApps()
            lockPermissionsFlow.value = SocialLockPermissionMonitor.checkStatus(getApplication())
            lockController.reconcileOnStartupOrResume()
            if (repository.hasUsageAccess()) {
                WorkScheduler.schedulePeriodicSync(getApplication())
            }
            repository.syncNow(manual = false)
        }
    }

    val uiState: StateFlow<TimebackUiState> = combine(
        repository.stateFlow,
        repository.syncInProgress,
        filters,
        installedAppsFlow,
        lockPermissionsFlow,
        resumeTick,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val snapshot = values[0] as TimebackStateSnapshot
        val syncing = values[1] as Boolean
        val f = values[2] as FilterState
        @Suppress("UNCHECKED_CAST")
        val installed = values[3] as List<Pair<String, String>>
        val lockPerms = values[4] as SocialLockPermissionStatus
        buildUiState(snapshot, syncing, f, installed, lockPerms)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = TimebackUiState(),
    )

    private fun buildUiState(
        snapshot: TimebackStateSnapshot,
        syncing: Boolean,
        f: FilterState,
        installed: List<Pair<String, String>>,
        lockPerms: SocialLockPermissionStatus,
    ): TimebackUiState {
        val nowMs = System.currentTimeMillis()
        val clock = snapshot.reportingClock
        val today = clock.dateForInstant(nowMs)
        val appLabelMap = snapshot.apps.associate { it.packageName to (it.displayName to it.label) }
        val appsMap = snapshot.apps.associateBy { it.packageName }

        val todaySummary = UsageAggregator.summarizePeriod(
            visits = snapshot.visits,
            appLabels = appLabelMap,
            gaps = snapshot.gaps,
            clock = clock,
            startDate = today,
            endDate = today,
            consentStartMs = snapshot.settings.consentGrantedAtMs,
            nowMs = nowMs,
        )

        val (weekStart, weekEnd) = UsageAggregator.dateRangeForFilter(today, RangeFilter.WEEK)
        val weekSummary = UsageAggregator.summarizePeriod(
            visits = snapshot.visits,
            appLabels = appLabelMap,
            gaps = snapshot.gaps,
            clock = clock,
            startDate = weekStart,
            endDate = weekEnd,
            consentStartMs = snapshot.settings.consentGrantedAtMs,
            nowMs = nowMs,
        )

        val (monthStart, monthEnd) = UsageAggregator.dateRangeForFilter(today, RangeFilter.MONTH)
        val monthSummary = UsageAggregator.summarizePeriod(
            visits = snapshot.visits,
            appLabels = appLabelMap,
            gaps = snapshot.gaps,
            clock = clock,
            startDate = monthStart,
            endDate = monthEnd,
            consentStartMs = snapshot.settings.consentGrantedAtMs,
            nowMs = nowMs,
        )

        val timeRegained = UsageAggregator.computeWeeklyTimeRegained(
            visits = snapshot.visits,
            appLabels = appLabelMap,
            gaps = snapshot.gaps,
            clock = clock,
            today = today,
            consentStartMs = snapshot.settings.consentGrantedAtMs,
            nowMs = nowMs,
        )

        val monthlyTimeRegained = UsageAggregator.computeMonthlyTimeRegained(
            visits = snapshot.visits,
            appLabels = appLabelMap,
            gaps = snapshot.gaps,
            clock = clock,
            today = today,
            consentStartMs = snapshot.settings.consentGrantedAtMs,
            nowMs = nowMs,
        )

        val (appsStart, appsEnd) = UsageAggregator.dateRangeForFilter(f.appsAnchorDate, f.appsRangeFilter)
        val appsTabSummary = UsageAggregator.summarizePeriod(
            visits = snapshot.visits,
            appLabels = appLabelMap,
            gaps = snapshot.gaps,
            clock = clock,
            startDate = appsStart,
            endDate = appsEnd,
            consentStartMs = snapshot.settings.consentGrantedAtMs,
            nowMs = nowMs,
        )

        val query = f.appsSearchQuery.trim().lowercase()
        val filteredApps = appsTabSummary.appSummaries
            .asSequence()
            .filter { app ->
                query.isEmpty() ||
                    app.displayName.lowercase().contains(query) ||
                    app.packageName.lowercase().contains(query)
            }
            .filter { app ->
                f.appsLabelFilter == null || app.appLabel == f.appsLabelFilter
            }
            .sortedWith(
                when (f.appsSortOrder) {
                    AppSortOrder.TIME_DESC -> compareByDescending<AppPeriodSummary> { it.totalMs }.thenBy { it.displayName.lowercase() }
                    AppSortOrder.VISITS_DESC -> compareByDescending<AppPeriodSummary> { it.visitCount }.thenByDescending { it.totalMs }
                }
            )
            .toList()

        val currentMonthSpec = RecapCalendarEngine.monthlyEditionSpec(YearMonth.from(today))
        val inProgressPreview = if (snapshot.settings.consentGrantedAtMs != null) {
            RecapStoryGenerator.generate(
                spec = currentMonthSpec,
                visits = snapshot.visits,
                appLabels = appLabelMap,
                gaps = snapshot.gaps,
                clock = clock,
                consentStartMs = snapshot.settings.consentGrantedAtMs,
                nowMs = nowMs,
                currentBudgetMinutes = snapshot.settings.dailyBudgetMinutes,
            )
        } else null

        val showOnboarding = !snapshot.settings.onboardingCompleted

        return TimebackUiState(
            isLoading = false,
            showOnboarding = showOnboarding,
            hasUsageAccess = snapshot.hasUsageAccess,
            trackingPaused = snapshot.settings.trackingPaused,
            todayDate = today,
            todaySummary = todaySummary,
            weekSummary = weekSummary,
            monthSummary = monthSummary,
            homePeriod = f.homePeriod,
            timeRegained = timeRegained,
            monthlyTimeRegained = monthlyTimeRegained,
            dailyBudgetMinutes = snapshot.settings.dailyBudgetMinutes,
            budgetAlertEnabled = snapshot.settings.budgetAlertEnabled,
            recapRemindersEnabled = snapshot.settings.recapRemindersEnabled,
            widgetPrivacyHideNames = snapshot.settings.widgetPrivacyHideNames,
            lastSyncMs = snapshot.settings.lastSyncMs,
            syncInProgress = syncing,
            currentZoneId = clock.currentZone(nowMs),
            pendingZoneRule = clock.pendingRule(nowMs),
            gaps = snapshot.gaps,
            appsRangeFilter = f.appsRangeFilter,
            appsAnchorDate = f.appsAnchorDate,
            appsRangeStart = appsStart,
            appsRangeEnd = appsEnd,
            appsSearchQuery = f.appsSearchQuery,
            appsSortOrder = f.appsSortOrder,
            appsLabelFilter = f.appsLabelFilter,
            appsTabSummary = appsTabSummary,
            filteredAppsList = filteredApps,
            savedRecaps = snapshot.recaps,
            inProgressMonthlyPreview = inProgressPreview,
            allVisits = snapshot.visits,
            appsMap = appsMap,
            installedUserApps = installed,
            clock = clock,
            appVersionName = readCurrentAppVersionName(),
            socialLockConfig = snapshot.settings.toSocialLockConfig(),
            socialLockPermissions = lockPerms,
            socialLockStats = snapshot.socialLockStats,
        )
    }

    fun onLifecycleResume() {
        resumeTick.value = System.currentTimeMillis()
        lockPermissionsFlow.value = SocialLockPermissionMonitor.checkStatus(getApplication())
        lockController.reconcileOnStartupOrResume()
        viewModelScope.launch(Dispatchers.IO) {
            installedAppsFlow.value = repository.getInstalledUserApps()
            val hasAccess = repository.hasUsageAccess()
            val currentState = uiState.value
            if (hasAccess && !currentState.trackingPaused) {
                WorkScheduler.schedulePeriodicSync(getApplication())
            }
            repository.syncNow(manual = false)
        }
    }

    fun syncNow() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.syncNow(manual = true)
        }
    }

    fun completeOnboarding(selectedDistractions: Set<String>, budgetMinutes: Int?) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.onUsageAccessGrantedFromOnboarding(
                selectedDistractionPackages = selectedDistractions,
                budgetMinutes = budgetMinutes,
                completeOnboarding = true,
            )
        }
    }

    fun finishOnboardingSkip() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.onUsageAccessGrantedFromOnboarding(
                selectedDistractionPackages = emptySet(),
                budgetMinutes = null,
                completeOnboarding = true,
            )
        }
    }

    fun skipOnboardingWithoutUsageAccess() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.markOnboardingComplete()
        }
    }

    fun selectHomePeriod(period: HomePeriod) {
        filters.value = filters.value.copy(homePeriod = period)
    }

    fun syncAppsFilterFromHome(period: HomePeriod) {
        val range = when (period) {
            HomePeriod.TODAY -> RangeFilter.DAY
            HomePeriod.WEEK -> RangeFilter.WEEK
            HomePeriod.MONTH -> RangeFilter.MONTH
        }
        filters.value = filters.value.copy(
            appsRangeFilter = range,
            appsAnchorDate = uiState.value.todayDate,
        )
    }

    fun setAppsRangeFilter(filter: RangeFilter) {
        filters.value = filters.value.copy(appsRangeFilter = filter)
    }

    fun setAppsSearchQuery(query: String) {
        filters.value = filters.value.copy(appsSearchQuery = query)
    }

    fun setAppsSortOrder(order: AppSortOrder) {
        filters.value = filters.value.copy(appsSortOrder = order)
    }

    fun setAppsLabelFilter(label: AppLabel?) {
        filters.value = filters.value.copy(appsLabelFilter = label)
    }

    fun stepAppsPeriod(delta: Int) {
        val f = filters.value
        val nextDate = when (f.appsRangeFilter) {
            RangeFilter.DAY -> f.appsAnchorDate.plusDays(delta.toLong())
            RangeFilter.WEEK -> f.appsAnchorDate.plusWeeks(delta.toLong())
            RangeFilter.MONTH -> f.appsAnchorDate.plusMonths(delta.toLong())
            RangeFilter.YEAR -> f.appsAnchorDate.plusYears(delta.toLong())
        }
        filters.value = f.copy(appsAnchorDate = nextDate)
    }

    fun resetAppsToToday() {
        filters.value = filters.value.copy(appsAnchorDate = uiState.value.todayDate)
    }

    fun classifyApp(
        packageName: String,
        newLabel: AppLabel,
        updateRetainedHistory: Boolean,
        displayNameFallback: String? = null,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.classifyApp(
                packageName = packageName,
                newLabel = newLabel,
                updateRetainedHistory = updateRetainedHistory,
                displayNameFallback = displayNameFallback,
            )
        }
    }

    fun overrideVisit(visitId: String, overrideLabel: AppLabel?) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.overrideVisit(visitId, overrideLabel)
        }
    }

    fun setDailyBudget(minutes: Int?) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.setDailyBudget(minutes)
        }
    }

    fun setBudgetAlertEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.setBudgetAlertEnabled(enabled)
        }
    }

    fun setRecapRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.setRecapRemindersEnabled(enabled)
        }
    }

    fun setWidgetPrivacyHideNames(hide: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.setWidgetPrivacyHideNames(hide)
        }
    }

    fun pauseTracking() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.pauseTracking()
        }
    }

    fun resumeTracking() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.resumeTracking()
        }
    }

    fun scheduleTimeZoneChange(zoneId: ZoneId) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.scheduleProspectiveTimeZoneChange(zoneId)
        }
    }

    fun deleteAllData(verifiedLockChallenge: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            if (repository.deleteAllData(verifiedLockChallenge)) {
                filters.value = FilterState(appsAnchorDate = LocalDate.now())
            }
        }
    }

    fun updateSocialLockConfig(config: SocialLockConfig) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateSocialLockConfig(config)
        }
    }

    fun setPackageLocked(packageName: String, lock: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = repository.stateFlow.first().settings.toSocialLockConfig()
            val updated = if (lock) {
                current.lockedPackages + packageName
            } else {
                current.lockedPackages - packageName
            }
            repository.updateSocialLockConfig(current.copy(lockedPackages = updated))
        }
    }

    fun openAccessibilitySettingsIntent() = SocialLockPermissionMonitor.buildAccessibilitySettingsIntent()

    fun openOverlayPermissionIntent() = SocialLockPermissionMonitor.buildOverlayPermissionIntent(getApplication())

    fun openAppDetailsIntent() = SocialLockPermissionMonitor.buildAppDetailsSettingsIntent(getApplication())

    fun openBatteryOptimizationIntent() = SocialLockPermissionMonitor.buildBatteryOptimizationSettingsIntent(getApplication())

    fun openAppDownloadPageIntent(): Intent {
        return Intent(Intent.ACTION_VIEW, Uri.parse(APP_DOWNLOAD_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun readCurrentAppVersionName(): String {
        val ctx = getApplication<Application>()
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ctx.packageManager.getPackageInfo(
                    ctx.packageName,
                    PackageManager.PackageInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            }
            info.versionName ?: "1.0"
        } catch (_: Exception) {
            "1.0"
        }
    }

    fun openUsageAccessIntent() = com.example.timeback.data.AndroidUsageSource(getApplication()).openUsageAccessSettingsIntent()

    companion object {
        const val APP_DOWNLOAD_URL = "https://github.com/Akashkatageri/TimeBack/releases/latest"
    }
}
