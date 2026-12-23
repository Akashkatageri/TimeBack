package com.example.timeback.ui.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.timeback.domain.SocialLockConfig
import com.example.timeback.domain.SocialLockEngine
import com.example.timeback.domain.SocialLockPolicy
import com.example.timeback.domain.TimeFormatting
import com.example.timeback.domain.YouTubeLockMode
import com.example.timeback.ui.TimebackUiState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppLockSettingsScreen(
    uiState: TimebackUiState,
    onBack: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onSavePassword: (newPassword: String, enableLock: Boolean) -> Unit,
    onVerifyPassword: (candidate: String) -> Boolean,
    onUpdateLockConfig: (SocialLockConfig) -> Unit,
    onRequestEmergencyReset: () -> Unit,
    onCancelEmergencyReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val config = uiState.socialLockConfig
    val perms = uiState.socialLockPermissions
    val stats = uiState.socialLockStats

    var showPasswordSetupDialog by remember { mutableStateOf(false) }
    var enableAfterPasswordSaved by remember { mutableStateOf(false) }
    var pendingTamperConfig by remember { mutableStateOf<SocialLockConfig?>(null) }
    var pendingPasswordChangeAuth by remember { mutableStateOf(false) }
    var showExtraApps by remember { mutableStateOf(false) }

    fun applyConfigChange(proposed: SocialLockConfig) {
        if (SocialLockEngine.requiresTamperPassword(config, proposed)) {
            pendingTamperConfig = proposed
        } else {
            onUpdateLockConfig(proposed)
        }
    }

    val otherInstalledApps = remember(uiState.installedUserApps) {
        val presetPkgs = SocialLockPolicy.DEFAULT_LOCKED_PACKAGES
        uiState.installedUserApps.filter { (pkg, _) ->
            !SocialLockPolicy.isPermanentlyExcluded(pkg) &&
                !SocialLockPolicy.isYouTubePackage(pkg) &&
                !SocialLockPolicy.isChromePackage(pkg) &&
                pkg !in presetPkgs
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("app_lock_settings_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Status & Master Switch
            item {
                LockSectionCard(title = "Protection & Status") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Social App Lock", style = MaterialTheme.typography.titleMedium)
                            val remMin = TimeFormatting.roundMsToMinutes(stats.remainingThisHourMs)
                            Text(
                                text = when {
                                    !config.hasPassword -> "Set a 20+ char password first to activate."
                                    config.enabled && perms.allRequiredGranted ->
                                        "Active · ${remMin}m / ${config.hourlyCapMinutes}m left this rolling hour · ${stats.interceptedTodayCount} opens stopped today"
                                    config.enabled -> "Paused · Reconnect Accessibility or Overlay below"
                                    else -> "Off · Ready when you turn it on"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = config.enabled,
                            onCheckedChange = { enable ->
                                if (enable && !config.hasPassword) {
                                    enableAfterPasswordSaved = true
                                    showPasswordSetupDialog = true
                                } else {
                                    applyConfigChange(config.copy(enabled = enable))
                                }
                            },
                            modifier = Modifier.testTag("social_lock_master_switch"),
                        )
                    }

                    if (stats.chromeRedirectTodayCount > 0 || stats.autoClosedTodayCount > 0) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Today: ${stats.chromeRedirectTodayCount} moved to Chrome · ${stats.autoClosedTodayCount} auto-closed at limit",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }

            // Permissions & OEM setup guidance
            item {
                LockSectionCard(title = "Android Guard Permissions") {
                    PermissionRow(
                        title = "Accessibility Guard",
                        subtitle = if (perms.accessibilityEnabled) {
                            "Connected · monitors app switches & auto-closes timers"
                        } else {
                            "Required to detect social app launches & auto-close"
                        },
                        granted = perms.accessibilityEnabled,
                        buttonLabel = if (perms.accessibilityEnabled) "Settings" else "Connect",
                        onClick = onOpenAccessibilitySettings,
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    PermissionRow(
                        title = "Display over other apps",
                        subtitle = if (perms.overlayEnabled) {
                            "Granted · instant shield & lock screen enabled"
                        } else {
                            "Required on Android 10–17 to show the lock screen immediately"
                        },
                        granted = perms.overlayEnabled,
                        buttonLabel = if (perms.overlayEnabled) "Settings" else "Grant",
                        onClick = onOpenOverlaySettings,
                    )

                    if (!perms.accessibilityEnabled) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "Android 13–17 Sideload Tip",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "If Accessibility toggle is grayed out: tap App Info → ⋮ (top right) → Allow restricted settings, then return to Accessibility.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                TextButton(
                                    onClick = onOpenAppInfoSettings,
                                    contentPadding = PaddingValues(0.dp),
                                ) {
                                    Text("Open App Info")
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Battery optimization (Optional)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (perms.batteryOptimizationIgnored) {
                                    "Unrestricted · helps prevent OEMs killing timers"
                                } else {
                                    "Optional guidance for Samsung/Xiaomi: set to Unrestricted if background locks stop."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = onOpenBatterySettings) {
                            Text("Battery")
                        }
                    }
                }
            }

            // Long Password (No Biometrics)
            item {
                LockSectionCard(title = "Long Password (No Biometrics)") {
                    Text(
                        text = if (config.hasPassword) {
                            "Configured (min ${SocialLockPolicy.MIN_PASSWORD_LENGTH} characters). Biometrics and paste are disabled; 10s pause runs before unlocking."
                        } else {
                            "Set a password of at least ${SocialLockPolicy.MIN_PASSWORD_LENGTH} characters. Required to unlock apps or loosen limits."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            if (config.hasPassword) {
                                pendingPasswordChangeAuth = true
                            } else {
                                enableAfterPasswordSaved = false
                                showPasswordSetupDialog = true
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("set_or_change_password_btn"),
                    ) {
                        Text(if (config.hasPassword) "Change lock password" else "Set 20+ character password")
                    }

                    if (config.hasPassword) {
                        Spacer(modifier = Modifier.height(8.dp))
                        val resetAt = uiState.socialPasswordResetRequestedAtMs
                        if (resetAt == null) {
                            TextButton(
                                onClick = onRequestEmergencyReset,
                                contentPadding = PaddingValues(0.dp),
                            ) {
                                Text("Forgot password? Request 24-hour reset")
                            }
                        } else {
                            val readyAtMs = resetAt + SocialLockPolicy.RESET_COOLDOWN_MS
                            val nowMs = System.currentTimeMillis()
                            if (nowMs >= readyAtMs) {
                                Button(
                                    onClick = { showPasswordSetupDialog = true },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("24h wait complete — Set new password")
                                }
                            } else {
                                val hoursLeft = ((readyAtMs - nowMs + 3_599_999L) / 3_600_000L).coerceAtLeast(1L)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Reset pending · unlocks in ~$hoursLeft hour(s).",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = onCancelEmergencyReset) {
                                        Text("Cancel")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Shared Hourly Budget + YouTube + Experimental Chrome Guard
            item {
                LockSectionCard(title = "Shared Hourly Limit & Modes") {
                    Text("Shared cap across all locked social apps", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(6.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val caps = listOf(5 to "5 min / hour", 10 to "10 min / hour")
                        caps.forEachIndexed { idx, (minutes, label) ->
                            SegmentedButton(
                                selected = config.hourlyCapMinutes == minutes,
                                onClick = { applyConfigChange(config.copy(hourlyCapMinutes = minutes)) },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = caps.size),
                                icon = {},
                                modifier = Modifier.testTag("cap_option_$minutes"),
                            ) {
                                Text(label, maxLines = 1)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Text("YouTube control", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Shorts only keeps long-form videos/search open while gating Shorts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val ytModes = listOf(
                            YouTubeLockMode.SHORTS_ONLY to "Shorts",
                            YouTubeLockMode.FULL_APP to "Full app",
                            YouTubeLockMode.OFF to "Off",
                        )
                        ytModes.forEachIndexed { idx, (mode, label) ->
                            SegmentedButton(
                                selected = config.youtubeLockMode == mode,
                                onClick = { applyConfigChange(config.copy(youtubeLockMode = mode)) },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = ytModes.size),
                                icon = {},
                                modifier = Modifier.testTag("yt_mode_${mode.name}"),
                            ) {
                                Text(label, maxLines = 1)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Chrome Social Guard (Experimental)", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Caps instagram.com, facebook.com, reddit.com, x.com & youtube.com/shorts in Chrome; normal Chrome browsing stays free. Never stores URLs.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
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
                LockSectionCard(title = "Locked Apps (WhatsApp Always Excluded)") {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("WhatsApp & WhatsApp Business", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Permanently excluded so messaging is never blocked.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                            Text(
                                "Excluded",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    SocialLockPolicy.DEFAULT_PRESETS.forEach { preset ->
                        val isEnabled = preset.packageNames.any { it in config.lockedPackages }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(preset.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (isEnabled) "Locked · ${config.hourlyCapMinutes}m/hr shared" else "Unlocked",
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

                    if (otherInstalledApps.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider()
                        TextButton(
                            onClick = { showExtraApps = !showExtraApps },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (showExtraApps) "Hide other installed apps" else "Lock additional installed apps (${otherInstalledApps.size})")
                        }
                    }
                }
            }

            if (showExtraApps) {
                items(otherInstalledApps, key = { it.first }) { (pkg, appName) ->
                    val isLocked = pkg in config.lockedPackages
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = appName,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = isLocked,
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
            }
        }
    }

    if (showPasswordSetupDialog) {
        SetupLongPasswordDialog(
            onDismiss = {
                showPasswordSetupDialog = false
                enableAfterPasswordSaved = false
            },
            onSave = { newPass ->
                onSavePassword(newPass, enableAfterPasswordSaved)
                showPasswordSetupDialog = false
                enableAfterPasswordSaved = false
            },
        )
    }

    if (pendingPasswordChangeAuth) {
        VerifyTamperPasswordDialog(
            title = "Verify current password",
            message = "Enter your current long password before setting a new one.",
            onDismiss = { pendingPasswordChangeAuth = false },
            onVerify = onVerifyPassword,
            onSuccess = {
                pendingPasswordChangeAuth = false
                showPasswordSetupDialog = true
            },
        )
    }

    pendingTamperConfig?.let { proposed ->
        VerifyTamperPasswordDialog(
            title = "Password required to weaken lock",
            message = "Enter your ${SocialLockPolicy.MIN_PASSWORD_LENGTH}+ character lock password to turn off or loosen this rule.",
            onDismiss = { pendingTamperConfig = null },
            onVerify = onVerifyPassword,
            onSuccess = {
                pendingTamperConfig = null
                onUpdateLockConfig(proposed)
            },
        )
    }
}

@Composable
private fun LockSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
        ),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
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
                color = if (granted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
        }
        OutlinedButton(onClick = onClick) {
            Text(buttonLabel)
        }
    }
}

@Composable
private fun SetupLongPasswordDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var pass by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create 20+ char password") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Make it memorable to you (e.g., a 4-word sentence) so typing takes deliberate focus. Biometrics and paste stay disabled.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ManualPasswordTextField(
                    value = pass,
                    onValueChange = {
                        pass = it
                        error = null
                    },
                    label = "New password (min ${SocialLockPolicy.MIN_PASSWORD_LENGTH} chars)",
                    onPasteAttempted = { error = it },
                    modifier = Modifier.testTag("setup_password_input"),
                )
                ManualPasswordTextField(
                    value = confirm,
                    onValueChange = {
                        confirm = it
                        error = null
                    },
                    label = "Confirm password",
                    errorMessage = error,
                    onPasteAttempted = { error = it },
                    modifier = Modifier.testTag("setup_password_confirm"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val validationError = SocialLockPolicy.validateNewPassword(pass, confirm)
                    if (validationError != null) {
                        error = validationError
                    } else {
                        onSave(pass)
                    }
                },
                modifier = Modifier.testTag("save_setup_password_btn"),
            ) {
                Text("Save password")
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
fun VerifyTamperPasswordDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onVerify: (String) -> Boolean,
    onSuccess: () -> Unit,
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
                ManualPasswordTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        error = null
                    },
                    label = "Long password",
                    errorMessage = error,
                    onPasteAttempted = { error = it },
                    modifier = Modifier.testTag("tamper_password_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (onVerify(input)) {
                        onSuccess()
                    } else {
                        error = "Incorrect password."
                    }
                },
                enabled = input.isNotEmpty(),
                modifier = Modifier.testTag("tamper_password_confirm_btn"),
            ) {
                Text("Unlock")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
