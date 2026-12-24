package com.example.timeback

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import androidx.compose.ui.platform.testTag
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

    var selectedTab by rememberSaveable { mutableStateOf(TopDestination.LOCK) }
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
                        selectedTab = TopDestination.TODAY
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
            onContinueWithoutUsageAccess = {
                viewModel.skipOnboardingWithoutUsageAccess()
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
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.navigationBarsPadding()) {
                                HorizontalDivider(
                                    thickness = 0.75.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val navItems = listOf(
                                        Triple(TopDestination.LOCK, Icons.Filled.Lock, Icons.Outlined.Lock),
                                        Triple(TopDestination.APPS, Icons.Filled.Apps, Icons.Outlined.Apps),
                                        Triple(TopDestination.TODAY, Icons.Filled.Today, Icons.Outlined.Today),
                                        Triple(TopDestination.SETTINGS, Icons.Filled.Settings, Icons.Outlined.Settings),
                                    )
                                    navItems.forEach { (dest, activeIcon, inactiveIcon) ->
                                        val isSelected = selectedTab == dest
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(14.dp))
                                                .semantics {
                                                    selected = isSelected
                                                    role = Role.Tab
                                                }
                                                .clickable { selectedTab = dest }
                                                .testTag("nav_tab_${dest.name}"),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.primaryContainer
                                                } else {
                                                    Color.Transparent
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                ) {
                                                    Icon(
                                                        imageVector = if (isSelected) activeIcon else inactiveIcon,
                                                        contentDescription = null,
                                                        tint = if (isSelected) {
                                                            MaterialTheme.colorScheme.onPrimaryContainer
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        },
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                    Text(
                                                        text = dest.label,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        overflow = TextOverflow.Ellipsis,
                                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                        color = if (isSelected) {
                                                            MaterialTheme.colorScheme.onPrimaryContainer
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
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
                            onOpenAppLockSettings = { selectedTab = TopDestination.LOCK },
                            onOpenRecapStory = { recap, startInSummary ->
                                inProgressRecapOverride = recap
                                backStack.add(
                                    RecapStoryRoute(
                                        editionKey = recap.editionKey,
                                        startInSummary = startInSummary,
                                    )
                                )
                            },
                            onOpenAllRecaps = { backStack.add(RecapsRoute) },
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
                            onOpenAppLockSettings = { selectedTab = TopDestination.LOCK },
                            modifier = Modifier.padding(innerPadding),
                        )
                        TopDestination.LOCK -> AppLockSettingsScreen(
                            uiState = uiState,
                            onBack = { selectedTab = TopDestination.TODAY },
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
                            onUpdateLockConfig = viewModel::updateSocialLockConfig,
                            isTopLevelTab = true,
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
                            onOpenAppLockSettings = { selectedTab = TopDestination.LOCK },
                            onDeleteAllData = { verified ->
                                viewModel.deleteAllData(verified)
                                selectedTab = TopDestination.LOCK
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
                    onSetPackageLocked = viewModel::setPackageLocked,
                    onOpenAppLockSettings = {
                        while (backStack.size > 1) backStack.removeLastOrNull()
                        selectedTab = TopDestination.LOCK
                    },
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
                    onUpdateLockConfig = viewModel::updateSocialLockConfig,
                    isTopLevelTab = false,
                )
            }

            entry<RecapsRoute> {
                RecapsScreen(
                    uiState = uiState,
                    onBack = { backStack.removeLastOrNull() },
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
