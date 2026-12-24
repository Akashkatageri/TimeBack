package com.example.timeback.ui.lock

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.timeback.domain.SocialLockConfig
import com.example.timeback.domain.SocialLockEngine
import com.example.timeback.domain.SocialLockPolicy
import com.example.timeback.domain.TimeFormatting
import com.example.timeback.domain.YouTubeLockMode
import com.example.timeback.ui.TimebackUiState
import com.example.timeback.ui.components.BudgetProgressRing
import com.example.timeback.ui.components.CompactPillButton
import com.example.timeback.ui.components.PillSegmentOptionRow
import com.example.timeback.ui.components.TimebackCard
import com.example.timeback.ui.theme.HeroPineContainer
import com.example.timeback.ui.theme.HeroPineMuted
import com.example.timeback.ui.theme.HeroPineOnContainer
import com.example.timeback.ui.theme.HeroPineRingActive
import com.example.timeback.ui.theme.HeroPineSurfaceTile
import com.example.timeback.ui.theme.HeroPineTrack
import com.example.timeback.ui.theme.calmAmberColor

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppLockSettingsScreen(
    uiState: TimebackUiState,
    onBack: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onUpdateLockConfig: (SocialLockConfig) -> Unit,
    modifier: Modifier = Modifier,
    isTopLevelTab: Boolean = false,
) {
    val config = uiState.socialLockConfig
    val perms = uiState.socialLockPermissions
    val stats = uiState.socialLockStats

    var pendingTamperConfig by remember { mutableStateOf<SocialLockConfig?>(null) }
    var showAppPickerDialog by remember { mutableStateOf(false) }

    fun applyConfigChange(proposed: SocialLockConfig) {
        if (SocialLockEngine.requiresTamperChallenge(config, proposed)) {
            pendingTamperConfig = proposed
        } else {
            onUpdateLockConfig(proposed)
        }
    }

    val installedPkgSet = remember(uiState.installedUserApps) {
        uiState.installedUserApps.map { it.first }.toSet()
    }
    val otherInstalledApps = remember(uiState.installedUserApps) {
        SocialLockEngine.selectableCustomApps(uiState.installedUserApps)
    }
    val selectedCustomApps = remember(otherInstalledApps, config.lockedPackages) {
        otherInstalledApps.filter { (pkg, _) -> pkg in config.lockedPackages }
    }
    val selectedPresetCount = remember(config.lockedPackages) {
        SocialLockPolicy.DEFAULT_PRESETS.count { preset ->
            preset.packageNames.any { it in config.lockedPackages }
        }
    }
    val totalSelectedGroups = selectedPresetCount + selectedCustomApps.size +
        if (config.youtubeLockMode != YouTubeLockMode.OFF) 1 else 0

    val bodyContent: @Composable (Modifier) -> Unit = { contentModifier ->
        LazyColumn(
            modifier = contentModifier
                .fillMaxSize()
                .testTag("app_lock_settings_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isTopLevelTab) {
                item {
                    Column {
                        Text(
                            text = "App Lock",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            text = if (perms.allRequiredGranted) {
                                "Enforced · Chrome nudge & reflection unlock"
                            } else {
                                "Mandatory · grant permissions below"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Protection & Quota Hero Card
            item {
                val capMin = cfgMinutesOr(config).coerceAtLeast(1)
                val remMin = TimeFormatting.roundMsToMinutes(stats.remainingThisHourMs)
                val ringProgress = (remMin.toFloat() / capMin.toFloat()).coerceIn(0f, 1f)

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = HeroPineContainer,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Always enforced",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = HeroPineOnContainer,
                                )
                                Text(
                                    text = "Biometrics, paste & off switch disabled",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HeroPineMuted,
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = HeroPineSurfaceTile,
                                modifier = Modifier.testTag("app_lock_enforced_badge"),
                            ) {
                                Text(
                                    text = if (perms.allRequiredGranted) "Active" else "Needs setup",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = HeroPineRingActive,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        BudgetProgressRing(
                            progress = ringProgress,
                            isOverBudget = remMin == 0L && config.enabled,
                            centerTitle = remMin.toString(),
                            centerSubtitle = "of ${capMin}m left",
                            size = 114.dp,
                            trackColor = HeroPineTrack,
                            activeColor = HeroPineRingActive,
                            titleColor = HeroPineOnContainer,
                            subtitleColor = HeroPineMuted,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Shared by all locked apps · resets hourly\n${stats.interceptedTodayCount} stopped today · ${stats.chromeRedirectTodayCount} moved to Chrome",
                            style = MaterialTheme.typography.bodySmall,
                            color = HeroPineMuted,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            onClick = { showAppPickerDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            color = HeroPineOnContainer,
                            contentColor = HeroPineContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("select_apps_to_lock_btn"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Outlined.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Select apps to lock ($totalSelectedGroups selected)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            // Permissions & OEM setup guidance
            item {
                val needsPermissions = !perms.allRequiredGranted
                LockSectionCard(
                    title = if (!perms.accessibilityEnabled) "One step before you can lock" else "Permissions",
                    subtitle = if (!perms.accessibilityEnabled) {
                        "Accessibility Guard lets Timeback notice when a social app opens and close it."
                    } else null,
                    borderColor = if (needsPermissions) calmAmberColor() else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                ) {
                    PermissionRow(
                        title = "Accessibility Guard",
                        subtitle = if (perms.accessibilityEnabled) "Connected" else "Detects launches & auto-closes",
                        granted = perms.accessibilityEnabled,
                        buttonLabel = if (perms.accessibilityEnabled) "Settings" else "Connect",
                        onClick = onOpenAccessibilitySettings,
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    PermissionRow(
                        title = "Display over other apps",
                        subtitle = if (perms.overlayEnabled) "Granted" else "Shows the lock screen immediately",
                        granted = perms.overlayEnabled,
                        buttonLabel = if (perms.overlayEnabled) "Settings" else "Grant",
                        onClick = onOpenOverlaySettings,
                    )

                    if (!perms.accessibilityEnabled) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Toggle grayed out? App Info → ⋮ → Allow restricted settings.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = onOpenAppInfoSettings,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("Open App Info")
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Battery use", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (perms.batteryOptimizationIgnored) "Unrestricted" else "Set Unrestricted if locks stop",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        CompactPillButton(
                            text = "Battery",
                            onClick = onOpenBatterySettings,
                        )
                    }
                }
            }

            // Shared Hourly Budget + YouTube + Experimental Chrome Guard
            item {
                LockSectionCard(
                    title = "Apps and limits",
                    subtitle = "Always enforced",
                ) {
                    Text("Shared cap across all locked social apps", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(6.dp))
                    val capOptions = listOf(5, 10)
                    PillSegmentOptionRow(
                        labels = listOf("5 min / hour", "10 min / hour"),
                        selectedIndex = capOptions.indexOf(config.hourlyCapMinutes).let { if (it >= 0) it else 1 },
                        onSelect = { idx -> applyConfigChange(config.copy(hourlyCapMinutes = capOptions[idx])) },
                        testTags = listOf("cap_option_5", "cap_option_10"),
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Text("YouTube", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(6.dp))
                    val ytModes = listOf(
                        YouTubeLockMode.SHORTS_ONLY,
                        YouTubeLockMode.FULL_APP,
                        YouTubeLockMode.OFF,
                    )
                    PillSegmentOptionRow(
                        labels = listOf("Shorts", "Full app", "Off"),
                        selectedIndex = ytModes.indexOf(config.youtubeLockMode).coerceAtLeast(0),
                        onSelect = { idx -> applyConfigChange(config.copy(youtubeLockMode = ytModes[idx])) },
                        testTags = ytModes.map { "yt_mode_${it.name}" },
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Chrome Social Guard", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Experimental · caps social sites & Shorts in Chrome",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = config.chromeSocialGuardEnabled,
                            onCheckedChange = { enable ->
                                applyConfigChange(config.copy(chromeSocialGuardEnabled = enable))
                            },
                            modifier = Modifier.testTag("chrome_guard_switch"),
                        )
                    }
                }
            }

            // Locked Social Media Presets & WhatsApp exclusion
            item {
                LockSectionCard(title = "Locked apps") {
                    SocialLockPolicy.DEFAULT_PRESETS.forEachIndexed { idx, preset ->
                        if (idx > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 6.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            )
                        }
                        val isEnabled = preset.packageNames.any { it in config.lockedPackages }
                        val isInstalled = preset.packageNames.any { it in installedPkgSet }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(preset.displayName, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (isInstalled) "Installed" else "Not installed",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = isEnabled,
                                onCheckedChange = { check ->
                                    val updated = if (check) {
                                        config.lockedPackages + preset.packageNames
                                    } else {
                                        config.lockedPackages - preset.packageNames
                                    }
                                    applyConfigChange(config.copy(lockedPackages = updated))
                                },
                                modifier = Modifier.testTag("lock_preset_${preset.id}"),
                            )
                        }
                    }

                    if (selectedCustomApps.isNotEmpty()) {
                        selectedCustomApps.forEach { (pkg, appName) ->
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 6.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(appName, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "Custom app",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = true,
                                    onCheckedChange = { check ->
                                        val updated = if (check) {
                                            config.lockedPackages + pkg
                                        } else {
                                            config.lockedPackages - pkg
                                        }
                                        applyConfigChange(config.copy(lockedPackages = updated))
                                    },
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    CompactPillButton(
                        text = if (otherInstalledApps.isEmpty()) {
                            "Select social apps"
                        } else {
                            "Choose from all installed apps (${otherInstalledApps.size})"
                        },
                        onClick = { showAppPickerDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "WhatsApp & WhatsApp Business",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "Permanently excluded so messaging stays open.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showAppPickerDialog) {
        SelectLockedAppsDialog(
            currentLockedPackages = config.lockedPackages,
            installedPkgSet = installedPkgSet,
            otherInstalledApps = otherInstalledApps,
            onDismiss = { showAppPickerDialog = false },
            onApply = { draftLocked ->
                showAppPickerDialog = false
                applyConfigChange(config.copy(lockedPackages = draftLocked))
            },
        )
    }

    pendingTamperConfig?.let { proposed ->
        VerifyTamperSentenceDialog(
            title = "Confirmation required to weaken lock",
            message = "Type the displayed sentence below manually (pasting disabled) to disable or loosen this restriction.",
            onDismiss = { pendingTamperConfig = null },
            onSuccess = {
                pendingTamperConfig = null
                onUpdateLockConfig(proposed)
            },
        )
    }

    if (isTopLevelTab) {
        bodyContent(modifier)
    } else {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text("Social App Lock") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            },
        ) { innerPadding ->
            bodyContent(Modifier.padding(innerPadding))
        }
    }
}

private fun cfgMinutesOr(config: SocialLockConfig): Int = config.hourlyCapMinutes

@Composable
private fun SelectLockedAppsDialog(
    currentLockedPackages: Set<String>,
    installedPkgSet: Set<String>,
    otherInstalledApps: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onApply: (Set<String>) -> Unit,
) {
    var draftSelection by remember(currentLockedPackages) { mutableStateOf(currentLockedPackages) }
    var searchQuery by remember { mutableStateOf("") }

    val query = searchQuery.trim().lowercase()
    val matchingPresets = remember(query) {
        SocialLockPolicy.DEFAULT_PRESETS.filter { preset ->
            query.isEmpty() || preset.displayName.lowercase().contains(query)
        }
    }
    val matchingCustom = remember(otherInstalledApps, query, draftSelection) {
        otherInstalledApps
            .filter { (pkg, label) ->
                query.isEmpty() ||
                    label.lowercase().contains(query) ||
                    pkg.lowercase().contains(query)
            }
            .sortedWith(
                compareByDescending<Pair<String, String>> { it.first in draftSelection }
                    .thenBy { it.second.lowercase() }
            )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select apps to lock") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "WhatsApp & WhatsApp Business stay excluded. Checked apps share your hourly limit.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search installed apps") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("app_picker_search"),
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .testTag("app_picker_list"),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (matchingPresets.isNotEmpty()) {
                        item {
                            Text(
                                text = "Social media defaults",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        items(matchingPresets, key = { "preset_${it.id}" }) { preset ->
                            val isChecked = preset.packageNames.any { it in draftSelection }
                            val isInstalled = preset.packageNames.any { it in installedPkgSet }
                            SelectableAppRow(
                                title = preset.displayName,
                                subtitle = if (isInstalled) "Installed on device" else "Pre-armed (locks when installed)",
                                checked = isChecked,
                                onToggle = { checked ->
                                    draftSelection = if (checked) {
                                        draftSelection + preset.packageNames
                                    } else {
                                        draftSelection - preset.packageNames
                                    }
                                },
                                modifier = Modifier.testTag("picker_preset_${preset.id}"),
                            )
                        }
                    }

                    if (matchingCustom.isNotEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Installed apps (${matchingCustom.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        items(matchingCustom, key = { it.first }) { (pkg, label) ->
                            val isChecked = pkg in draftSelection
                            SelectableAppRow(
                                title = label,
                                subtitle = pkg,
                                checked = isChecked,
                                onToggle = { checked ->
                                    draftSelection = if (checked) {
                                        draftSelection + pkg
                                    } else {
                                        draftSelection - pkg
                                    }
                                },
                                modifier = Modifier.testTag("picker_app_$pkg"),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onApply(draftSelection) },
                modifier = Modifier.testTag("apply_selected_apps_btn"),
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun SelectableAppRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = { onToggle(!checked) },
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (checked) 0.55f else 0.3f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = onToggle,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun LockSectionCard(
    title: String,
    subtitle: String? = null,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    content: @Composable () -> Unit,
) {
    TimebackCard(borderColor = borderColor) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    buttonLabel: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (granted) MaterialTheme.colorScheme.onSurfaceVariant else calmAmberColor(),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        CompactPillButton(
            text = buttonLabel,
            emphasized = !granted,
            onClick = onClick,
        )
    }
}

@Composable
fun VerifyTamperSentenceDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit,
    challengeSentence: String = remember { SocialLockPolicy.pickTamperChallengeSentence() },
) {
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ChallengeSentenceBox(
                    sentence = challengeSentence,
                    typedInput = input,
                )
                ManualChallengeTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        error = null
                    },
                    label = "Type confirmation sentence",
                    errorMessage = error,
                    onPasteAttempted = { error = it },
                    modifier = Modifier.testTag("tamper_sentence_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (SocialLockPolicy.matchesChallengeSentence(input, challengeSentence)) {
                        onSuccess()
                    } else {
                        error = "Sentence does not match yet."
                    }
                },
                enabled = input.isNotEmpty(),
                modifier = Modifier.testTag("tamper_sentence_confirm_btn"),
            ) {
                Text("Confirm")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
