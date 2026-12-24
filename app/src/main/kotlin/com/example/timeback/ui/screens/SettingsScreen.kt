package com.example.timeback.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.timeback.domain.SocialLockPolicy
import com.example.timeback.domain.TimeFormatting
import com.example.timeback.notifications.TimebackNotifications
import com.example.timeback.ui.TimebackUiState
import com.example.timeback.ui.TimebackViewModel
import com.example.timeback.ui.components.BudgetEditDialog
import com.example.timeback.ui.components.CompactPillButton
import com.example.timeback.ui.components.TimebackCard
import com.example.timeback.ui.components.formatShortTime
import com.example.timeback.ui.lock.ChallengeSentenceBox
import com.example.timeback.ui.lock.ManualChallengeTextField
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import java.time.ZoneId

@Composable
fun SettingsScreen(
    uiState: TimebackUiState,
    onOpenUsageAccessSettings: () -> Unit,
    onSyncNow: () -> Unit,
    onPauseTracking: () -> Unit,
    onResumeTracking: () -> Unit,
    onSaveBudget: (Int?) -> Unit,
    onSetBudgetAlertEnabled: (Boolean) -> Unit,
    onSetRecapRemindersEnabled: (Boolean) -> Unit,
    onSetWidgetPrivacyHideNames: (Boolean) -> Unit,
    onSelectTimeZone: (ZoneId) -> Unit,
    onOpenDownloadLink: () -> Unit,
    onOpenAppLockSettings: () -> Unit,
    onDeleteAllData: (verifiedChallenge: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showBudgetDialog by remember { mutableStateOf(false) }
    var showZonePicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var deleteSentenceInput by remember { mutableStateOf("") }
    var deleteSentenceError by remember { mutableStateOf<String?>(null) }
    var pendingPermissionTarget by remember { mutableStateOf<String?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        when (pendingPermissionTarget) {
            "budget" -> onSetBudgetAlertEnabled(true) // Keep enabled preference; recaps/in-app still work if denied
            "recap" -> onSetRecapRemindersEnabled(true)
        }
        pendingPermissionTarget = null
    }

    fun requestNotificationsIfNeeded(target: String, onEnable: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !TimebackNotifications.hasNotificationPermission(context)
        ) {
            pendingPermissionTarget = target
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onEnable()
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("settings_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = "Your data stays locally on this device.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Tracking & Usage Access
        item {
            SectionCard(title = "Tracking") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Usage Access", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (uiState.hasUsageAccess) {
                                "Connected · ${uiState.lastSyncMs?.let { "Sync ${formatShortTime(it)}" } ?: "Ready"}"
                            } else {
                                "Not granted"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    CompactPillButton(
                        text = if (uiState.hasUsageAccess) "Settings" else "Connect",
                        onClick = onOpenUsageAccessSettings,
                    )
                }

                androidx.compose.material3.HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Pause tracking", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Paused time is never imported",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = uiState.trackingPaused,
                        onCheckedChange = { pause ->
                            if (pause) onPauseTracking() else onResumeTracking()
                        },
                    )
                }

                androidx.compose.material3.HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Sync usage now", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = uiState.lastSyncMs?.let { "Last sync: ${formatShortTime(it)}" } ?: "Not synced yet",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    CompactPillButton(
                        text = if (uiState.syncInProgress) "Syncing..." else "Sync now",
                        enabled = !uiState.syncInProgress && uiState.hasUsageAccess && !uiState.trackingPaused,
                        onClick = onSyncNow,
                    )
                }
            }
        }

        // Social Media App Lock Card
        item {
            SectionCard(title = "Social App Lock") {
                val cfg = uiState.socialLockConfig
                val remMin = TimeFormatting.roundMsToMinutes(uiState.socialLockStats.remainingThisHourMs)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Social Media Guard", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (uiState.socialLockPermissions.allRequiredGranted) {
                                "Enforced · ${remMin}m / ${cfg.hourlyCapMinutes}m left this hour · WhatsApp excluded"
                            } else {
                                "Setup required · grant Accessibility / Overlay"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (!uiState.socialLockPermissions.allRequiredGranted) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    CompactPillButton(
                        text = "Configure",
                        onClick = onOpenAppLockSettings,
                    )
                }
            }
        }

        // Budget & Reminders
        item {
            SectionCard(title = "Goals & Reminders") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Daily distraction goal", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = uiState.dailyBudgetMinutes?.let { "$it min/day · resets at midnight" }
                                ?: "Not set",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    CompactPillButton(
                        text = if (uiState.dailyBudgetMinutes == null) "Set" else "Edit",
                        onClick = { showBudgetDialog = true },
                    )
                }

                androidx.compose.material3.HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Daily budget alert", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Once a day at your limit",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = uiState.budgetAlertEnabled,
                        onCheckedChange = { enable ->
                            if (enable) {
                                requestNotificationsIfNeeded("budget") { onSetBudgetAlertEnabled(true) }
                            } else {
                                onSetBudgetAlertEnabled(false)
                            }
                        },
                    )
                }

                androidx.compose.material3.HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Recap reminders", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Monthly & annual, from 9 am",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = uiState.recapRemindersEnabled,
                        onCheckedChange = { enable ->
                            if (enable) {
                                requestNotificationsIfNeeded("recap") { onSetRecapRemindersEnabled(true) }
                            } else {
                                onSetRecapRemindersEnabled(false)
                            }
                        },
                    )
                }
            }
        }

        // Reporting Time Zone & Widget Privacy
        item {
            SectionCard(title = "Calendar & Widgets") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Reporting time zone", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = buildString {
                                append(uiState.currentZoneId.id)
                                uiState.pendingZoneRule?.let { pending ->
                                    append(" → ${pending.zoneId.id} (${pending.effectiveDate})")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    CompactPillButton(
                        text = "Change",
                        onClick = { showZonePicker = true },
                    )
                }

                androidx.compose.material3.HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Hide widget app names", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Shows combined total on distractions widget",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = uiState.widgetPrivacyHideNames,
                        onCheckedChange = onSetWidgetPrivacyHideNames,
                    )
                }
            }
        }

        // App Download link (GitHub Releases — no in-app OTA installer)
        item {
            SectionCard(title = "App Download") {
                Text(
                    text = "Installed v${uiState.appVersionName} · Offline build",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Opens GitHub Releases in your browser so you can download the latest APK.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = TimebackViewModel.APP_DOWNLOAD_URL,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onOpenDownloadLink() }
                        .padding(vertical = 4.dp)
                        .testTag("app_download_url_link"),
                )
                Spacer(modifier = Modifier.height(10.dp))
                CompactPillButton(
                    text = "Download latest APK",
                    onClick = onOpenDownloadLink,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("app_download_button"),
                )
            }
        }

        // Privacy & Delete All
        item {
            SectionCard(title = "Privacy & Data") {
                Text(
                    text = "All tracking stays offline in private storage.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (uiState.gaps.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "${uiState.gaps.size} tracking gap(s) logged (${uiState.gaps.first().reportingStartDate}).",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = { showDeleteConfirm = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Delete all history & data")
                }
            }
        }
    }

    if (showBudgetDialog) {
        BudgetEditDialog(
            currentBudgetMinutes = uiState.dailyBudgetMinutes,
            onDismiss = { showBudgetDialog = false },
            onSave = { mins ->
                onSaveBudget(mins)
                showBudgetDialog = false
            },
        )
    }

    if (showZonePicker) {
        TimeZonePickerDialog(
            currentZone = uiState.currentZoneId,
            onDismiss = { showZonePicker = false },
            onSelect = { zone ->
                onSelectTimeZone(zone)
                showZonePicker = false
            },
        )
    }

    if (showDeleteConfirm) {
        val lockNeedsChallenge = uiState.socialLockConfig.enabled
        val deleteChallenge = remember(showDeleteConfirm) {
            SocialLockPolicy.pickTamperChallengeSentence()
        }
        AlertDialog(
            onDismissRequest = {
                showDeleteConfirm = false
                deleteSentenceInput = ""
                deleteSentenceError = null
            },
            title = { Text("Delete all Timeback data?") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("This permanently clears all visit history, app labels, recaps, widget snapshots, and pending alerts, and stops tracking.")
                    if (lockNeedsChallenge) {
                        ChallengeSentenceBox(
                            sentence = deleteChallenge,
                            typedInput = deleteSentenceInput,
                        )
                        ManualChallengeTextField(
                            value = deleteSentenceInput,
                            onValueChange = {
                                deleteSentenceInput = it
                                deleteSentenceError = null
                            },
                            label = "Type sentence to confirm deletion",
                            errorMessage = deleteSentenceError,
                            onPasteAttempted = { deleteSentenceError = it },
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (lockNeedsChallenge &&
                            !SocialLockPolicy.matchesChallengeSentence(deleteSentenceInput, deleteChallenge)
                        ) {
                            deleteSentenceError = "Sentence does not match yet."
                        } else {
                            onDeleteAllData(lockNeedsChallenge)
                            showDeleteConfirm = false
                            deleteSentenceInput = ""
                            deleteSentenceError = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Delete all")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        deleteSentenceInput = ""
                        deleteSentenceError = null
                    },
                ) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    TimebackCard {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun TimeZonePickerDialog(
    currentZone: ZoneId,
    onDismiss: () -> Unit,
    onSelect: (ZoneId) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val allZones = remember { ZoneId.getAvailableZoneIds().sorted() }
    val filtered = remember(query) {
        val q = query.trim().lowercase()
        allZones.filter { q.isEmpty() || it.lowercase().contains(q) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reporting time zone") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Changes apply prospectively at the next local day boundary.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search time zone") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(modifier = Modifier.height(260.dp)) {
                    items(filtered, key = { it }) { id ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelect(ZoneId.of(id)) },
                            color = if (id == currentZone.id) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                        ) {
                            Text(
                                text = id,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}
