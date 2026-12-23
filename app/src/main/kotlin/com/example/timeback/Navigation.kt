package com.example.timeback

import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.example.timeback.domain.RecapStoryPayload
import com.example.timeback.notifications.TimebackNotifications
import com.example.timeback.ui.TimebackViewModel
import com.example.timeback.ui.lock.AppLockSettingsScreen
import com.example.timeback.ui.screens.AppDetailScreen
import com.example.timeback.ui.screens.AppsScreen
import com.example.timeback.ui.screens.FirstSessionScreen
import com.example.timeback.ui.screens.RecapStoryScreen
import com.example.timeback.ui.screens.RecapsScreen
import com.example.timeback.ui.screens.SettingsScreen
import com.example.timeback.ui.screens.TodayScreen

@Composable
fun MainNavigation(
    launchIntent: Intent?,
    onIntentConsumed: () -> Unit,
    viewModel: TimebackViewModel = viewModel(),
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onLifecycleResume()
    }

    var selectedTab by rememberSaveable { mutableStateOf(TopDestination.TODAY) }
    val backStack = rememberNavBackStack(RootShellRoute)
    var inProgressRecapOverride by remember { mutableStateOf<RecapStoryPayload?>(null) }

    // Handle widget / notification deep links
    LaunchedEffect(launchIntent, uiState.isLoading) {
        if (uiState.isLoading || launchIntent == null) return@LaunchedEffect
        val target = launchIntent.getStringExtra(TimebackNotifications.EXTRA_NAV_TARGET)
        if (target != null) {
            when (target) {
                TimebackNotifications.TARGET_TODAY -> {
                    selectedTab = TopDestination.TODAY
                    while (backStack.size > 1) backStack.removeLastOrNull()
                }
                TimebackNotifications.TARGET_SETTINGS -> {
                    selectedTab = TopDestination.SETTINGS
                    while (backStack.size > 1) backStack.removeLastOrNull()
                }
                TimebackNotifications.TARGET_APP_DETAIL -> {
                    val pkg = launchIntent.getStringExtra(TimebackNotifications.EXTRA_PACKAGE_NAME)
                    if (!pkg.isNullOrBlank()) {
                        selectedTab = TopDestination.APPS
                        while (backStack.size > 1) backStack.removeLastOrNull()
                        backStack.add(AppDetailRoute(pkg))
                    }
                }
                TimebackNotifications.TARGET_RECAP -> {
                    val editionKey = launchIntent.getStringExtra(TimebackNotifications.EXTRA_EDITION_KEY)
                    if (!editionKey.isNullOrBlank()) {
                        selectedTab = TopDestination.RECAPS
                        while (backStack.size > 1) backStack.removeLastOrNull()
                        backStack.add(RecapStoryRoute(editionKey = editionKey, startInSummary = false))
                    }
                }
            }
            onIntentConsumed()
        }
    }

    if (uiState.isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    if (uiState.showOnboarding) {
        FirstSessionScreen(
            hasUsageAccess = uiState.hasUsageAccess,
            installedUserApps = uiState.installedUserApps,
            onOpenUsageAccessSettings = {
                context.startActivity(viewModel.openUsageAccessIntent())
            },
            onDeclineShowDemo = {
                viewModel.enterDemoMode()
            },
            onCompleteSetup = { selected, budget ->
                viewModel.completeOnboarding(selected, budget)
            },
            onSkipSetup = {
                viewModel.finishOnboardingSkip()
            },
        )
        return
    }

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryProvider = entryProvider {
            entry<RootShellRoute> {
                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = selectedTab == TopDestination.TODAY,
                                onClick = { selectedTab = TopDestination.TODAY },
                                icon = { Icon(Icons.Outlined.Today, contentDescription = null) },
                                label = { Text(TopDestination.TODAY.label) },
                            )
                            NavigationBarItem(
                                selected = selectedTab == TopDestination.APPS,
                                onClick = { selectedTab = TopDestination.APPS },
                                icon = { Icon(Icons.Outlined.Apps, contentDescription = null) },
                                label = { Text(TopDestination.APPS.label) },
                            )
                            NavigationBarItem(
                                selected = selectedTab == TopDestination.RECAPS,
                                onClick = { selectedTab = TopDestination.RECAPS },
                                icon = { Icon(Icons.Outlined.AutoStories, contentDescription = null) },
                                label = { Text(TopDestination.RECAPS.label) },
                            )
                            NavigationBarItem(
                                selected = selectedTab == TopDestination.SETTINGS,
                                onClick = { selectedTab = TopDestination.SETTINGS },
                                icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                                label = { Text(TopDestination.SETTINGS.label) },
                            )
                        }
                    },
                ) { innerPadding ->
                    when (selectedTab) {
                        TopDestination.TODAY -> TodayScreen(
                            uiState = uiState,
                            onSelectHomePeriod = viewModel::selectHomePeriod,
                            onRefreshNow = viewModel::syncNow,
                            onOpenUsageAccessSettings = {
                                context.startActivity(viewModel.openUsageAccessIntent())
                            },
                            onResumeTracking = viewModel::resumeTracking,
                            onOpenAppsTab = {
                                viewModel.syncAppsFilterFromHome(uiState.homePeriod)
                                selectedTab = TopDestination.APPS
                            },
                            onOpenAppDetail = { pkg -> backStack.add(AppDetailRoute(pkg)) },
                            onSaveBudget = viewModel::setDailyBudget,
                            onOverrideVisit = viewModel::overrideVisit,
                            onInstallUpdate = viewModel::installReadyUpdate,
                            onOpenAppLockSettings = { backStack.add(AppLockSettingsRoute) },
                            modifier = Modifier.padding(innerPadding),
                        )
                        TopDestination.APPS -> AppsScreen(
                            uiState = uiState,
                            onSelectRangeFilter = viewModel::setAppsRangeFilter,
                            onStepPeriod = viewModel::stepAppsPeriod,
                            onResetToToday = viewModel::resetAppsToToday,
                            onSearchQueryChange = viewModel::setAppsSearchQuery,
                            onSortOrderChange = viewModel::setAppsSortOrder,
                            onLabelFilterChange = viewModel::setAppsLabelFilter,
                            onAppClick = { pkg -> backStack.add(AppDetailRoute(pkg)) },
                            onClassifyApp = { pkg, name, label, retained ->
                                viewModel.classifyApp(pkg, label, retained, name)
                            },
                            modifier = Modifier.padding(innerPadding),
                        )
                        TopDestination.RECAPS -> RecapsScreen(
                            uiState = uiState,
                            onOpenStory = { recap, startInSummary ->
                                inProgressRecapOverride = recap
                                backStack.add(
                                    RecapStoryRoute(
                                        editionKey = recap.editionKey,
                                        startInSummary = startInSummary,
                                    )
                                )
                            },
                            onOpenSetup = {
                                context.startActivity(viewModel.openUsageAccessIntent())
                            },
                            modifier = Modifier.padding(innerPadding),
                        )
                        TopDestination.SETTINGS -> SettingsScreen(
                            uiState = uiState,
                            onOpenUsageAccessSettings = {
                                context.startActivity(viewModel.openUsageAccessIntent())
                            },
                            onSyncNow = viewModel::syncNow,
                            onPauseTracking = viewModel::pauseTracking,
                            onResumeTracking = viewModel::resumeTracking,
                            onSaveBudget = viewModel::setDailyBudget,
                            onSetBudgetAlertEnabled = viewModel::setBudgetAlertEnabled,
                            onSetRecapRemindersEnabled = viewModel::setRecapRemindersEnabled,
                            onSetWidgetPrivacyHideNames = viewModel::setWidgetPrivacyHideNames,
                            onSelectTimeZone = viewModel::scheduleTimeZoneChange,
                            onSetOtaAutoDownloadEnabled = viewModel::setOtaAutoDownloadEnabled,
                            onSetOtaRepoSlug = viewModel::setOtaRepoSlug,
                            onCheckForUpdates = viewModel::checkForUpdatesNow,
                            onDownloadUpdate = viewModel::downloadUpdate,
                            onInstallUpdate = viewModel::installReadyUpdate,
                            onOpenAppLockSettings = { backStack.add(AppLockSettingsRoute) },
                            onVerifyLockPassword = viewModel::verifySocialLockPassword,
                            onDeleteAllData = { pwd ->
                                viewModel.deleteAllData(pwd)
                                selectedTab = TopDestination.TODAY
                            },
                            modifier = Modifier.padding(innerPadding),
                        )
                    }
                }
            }

            entry<AppDetailRoute> { route ->
                AppDetailScreen(
                    packageName = route.packageName,
                    uiState = uiState,
                    onBack = { backStack.removeLastOrNull() },
                    onClassifyApp = { pkg, name, label, retained ->
                        viewModel.classifyApp(pkg, label, retained, name)
                    },
                    onOverrideVisit = viewModel::overrideVisit,
                )
            }

            entry<AppLockSettingsRoute> {
                AppLockSettingsScreen(
                    uiState = uiState,
                    onBack = { backStack.removeLastOrNull() },
                    onOpenAccessibilitySettings = {
                        context.startActivity(viewModel.openAccessibilitySettingsIntent())
                    },
                    onOpenOverlaySettings = {
                        context.startActivity(viewModel.openOverlayPermissionIntent())
                    },
                    onOpenAppInfoSettings = {
                        context.startActivity(viewModel.openAppDetailsIntent())
                    },
                    onOpenBatterySettings = {
                        context.startActivity(viewModel.openBatteryOptimizationIntent())
                    },
                    onSavePassword = { pwd, enable -> viewModel.saveSocialLockPassword(pwd, enable) },
                    onVerifyPassword = viewModel::verifySocialLockPassword,
                    onUpdateLockConfig = viewModel::updateSocialLockConfig,
                    onRequestEmergencyReset = viewModel::requestSocialPasswordReset,
                    onCancelEmergencyReset = viewModel::cancelSocialPasswordReset,
                )
            }

            entry<RecapStoryRoute> { route ->
                val story = uiState.savedRecaps.firstOrNull { it.editionKey == route.editionKey }
                    ?: uiState.inProgressMonthlyPreview?.takeIf { it.editionKey == route.editionKey }
                    ?: inProgressRecapOverride
                if (story != null) {
                    RecapStoryScreen(
                        recap = story,
                        initialShowSummary = route.startInSummary,
                        onClose = { backStack.removeLastOrNull() },
                        onApplyBudgetGoal = { mins -> viewModel.setDailyBudget(mins) },
                        onOpenSetup = {
                            context.startActivity(viewModel.openUsageAccessIntent())
                        },
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Recap not found.")
                    }
                }
            }
        },
    )
}
