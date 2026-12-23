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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.example.timeback.domain.TimeFormatting
import com.example.timeback.notifications.TimebackNotifications
import com.example.timeback.ui.TimebackUiState
import com.example.timeback.ui.components.BudgetEditDialog
import com.example.timeback.ui.components.formatShortTime
import com.example.timeback.ui.lock.ManualPasswordTextField
import com.example.timeback.update.OtaUpdateState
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
    onSetOtaAutoDownloadEnabled: (Boolean) -> Unit,
    onSetOtaRepoSlug: (String) -> Unit,
    onCheckForUpdates: () -> Unit,
    onDownloadUpdate: (version: String, downloadUrl: String, sizeBytes: Long, notes: String) -> Unit,
    onInstallUpdate: (apkPath: String) -> Unit,
    onOpenAppLockSettings: () -> Unit,
    onVerifyLockPassword: (String) -> Boolean,
    onDeleteAllData: (verifiedPassword: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showBudgetDialog by remember { mutableStateOf(false) }
    var showZonePicker by remember { mutableStateOf(false) }
    var showRepoDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var deletePasswordInput by remember { mutableStateOf("") }
    var deletePasswordError by remember { mutableStateOf<String?>(null) }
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
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = "Controls tracking, reminders, time zone, and local privacy.",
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
                                "Connected · ${uiState.lastSyncMs?.let { "Last sync ${formatShortTime(it)}" } ?: "Ready"}"
                            } else {
                                "Not granted"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(onClick = onOpenUsageAccessSettings) {
                        Text(if (uiState.hasUsageAccess) "Settings" else "Connect")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Pause tracking", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Stops collection and excludes paused intervals from future imports.",
                            style = MaterialTheme.typography.bodyMedium,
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

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onSyncNow,
                    enabled = !uiState.syncInProgress && uiState.hasUsageAccess && !uiState.trackingPaused,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (uiState.syncInProgress) "Syncing..." else "Sync usage now")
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
                            text = when {
                                cfg.enabled && uiState.socialLockPermissions.allRequiredGranted ->
                                    "On · ${remMin}m / ${cfg.hourlyCapMinutes}m left this hour · WhatsApp excluded"
                                cfg.enabled -> "Paused · Reconnect Accessibility / Overlay"
                                else -> "Off · Lock IG, FB, Reddit, X & YT Shorts with 20+ char password"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (cfg.enabled && !uiState.socialLockPermissions.allRequiredGranted) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    OutlinedButton(onClick = onOpenAppLockSettings) {
                        Text("Configure")
                    }
                }
            }
        }

        // Budget & Reminders
        item {
            SectionCard(title = "Budget & Reminders") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Daily distraction budget", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = uiState.dailyBudgetMinutes?.let { "$it min per day · resets at local midnight" }
                                ?: "Not set (1–1,440 min)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(onClick = { showBudgetDialog = true }) {
                        Text(if (uiState.dailyBudgetMinutes == null) "Set" else "Edit")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Daily budget alert", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Optional single alert per day on first sync at or above limit.",
                            style = MaterialTheme.typography.bodyMedium,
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

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Recap reminders", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Optional reminder at/after 9 am when monthly or annual recaps publish. Recaps stay available even if denied.",
                            style = MaterialTheme.typography.bodyMedium,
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
                                    append(" → ${pending.zoneId.id} starting ${pending.effectiveDate}")
                                }
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(onClick = { showZonePicker = true }) {
                        Text("Change")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Hide app names on distractions widget", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Replaces app names in the top distractions widget with a combined total.",
                            style = MaterialTheme.typography.bodyMedium,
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

        // App Updates (OTA via GitHub Releases)
        item {
            SectionCard(title = "App Updates (OTA)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-download updates (OTA)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Automatically checks GitHub Releases and downloads new APK updates in the background.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = uiState.otaAutoDownloadEnabled,
                        onCheckedChange = onSetOtaAutoDownloadEnabled,
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Update source", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "github.com/${uiState.otaRepoSlug} · v${uiState.appVersionName}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(onClick = { showRepoDialog = true }) {
                        Text("Edit")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                when (val ota = uiState.otaUpdateState) {
                    OtaUpdateState.Idle -> {
                        val lastCheckedText = uiState.otaLastCheckedMs?.let { "Last checked ${formatShortTime(it)}" }
                            ?: "No update check run yet."
                        Text(
                            text = lastCheckedText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OtaUpdateState.Checking -> {
                        Text("Checking GitHub Releases...", style = MaterialTheme.typography.bodyMedium)
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    is OtaUpdateState.UpToDate -> {
                        Text(
                            text = "Up to date (v${ota.currentVersion}).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    is OtaUpdateState.UpdateAvailable -> {
                        val sizeMb = String.format(java.util.Locale.US, "%.1f MB", ota.sizeBytes / (1024.0 * 1024.0))
                        Text(
                            text = "Update v${ota.version} available ($sizeMb).",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                onDownloadUpdate(ota.version, ota.downloadUrl, ota.sizeBytes, ota.releaseNotes)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Download v${ota.version}")
                        }
                    }
                    is OtaUpdateState.Downloading -> {
                        Text(
                            text = "Downloading v${ota.version} (${ota.progressPercent}%)...",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { (ota.progressPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    is OtaUpdateState.ReadyToInstall -> {
                        Text(
                            text = "v${ota.version} downloaded and ready to install.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { onInstallUpdate(ota.apkPath) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Install v${ota.version}")
                        }
                    }
                    is OtaUpdateState.Error -> {
                        Text(
                            text = ota.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onCheckForUpdates,
                    enabled = uiState.otaUpdateState !is OtaUpdateState.Checking &&
                        uiState.otaUpdateState !is OtaUpdateState.Downloading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Check for updates")
                }
            }
        }

        // Privacy & Delete All
        item {
            SectionCard(title = "Privacy & Data") {
                Text(
                    text = "Sessions, labels, and recaps stay in app-private storage, excluded from cloud backups. Timeback collects zero screen contents, URLs, or messages.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (uiState.gaps.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "${uiState.gaps.size} unrecoverable tracking gap(s) logged (${uiState.gaps.first().reportingStartDate}).",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { showDeleteConfirm = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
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

    if (showRepoDialog) {
        OtaRepoEditDialog(
            currentSlug = uiState.otaRepoSlug,
            onDismiss = { showRepoDialog = false },
            onSave = { slug ->
                onSetOtaRepoSlug(slug)
                showRepoDialog = false
            },
        )
    }

    if (showDeleteConfirm) {
        val lockNeedsPassword = uiState.socialLockConfig.enabled && uiState.socialLockConfig.hasPassword
        AlertDialog(
            onDismissRequest = {
                showDeleteConfirm = false
                deletePasswordInput = ""
                deletePasswordError = null
            },
            title = { Text("Delete all Timeback data?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("This permanently clears all visit history, app labels, recaps, widget snapshots, and pending alerts, and stops tracking.")
                    if (lockNeedsPassword) {
                        ManualPasswordTextField(
                            value = deletePasswordInput,
                            onValueChange = {
                                deletePasswordInput = it
                                deletePasswordError = null
                            },
                            label = "Enter App Lock password to delete",
                            errorMessage = deletePasswordError,
                            onPasteAttempted = { deletePasswordError = it },
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (lockNeedsPassword && !onVerifyLockPassword(deletePasswordInput)) {
                            deletePasswordError = "Incorrect App Lock password."
                        } else {
                            onDeleteAllData(if (lockNeedsPassword) deletePasswordInput else null)
                            showDeleteConfirm = false
                            deletePasswordInput = ""
                            deletePasswordError = null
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
                        deletePasswordInput = ""
                        deletePasswordError = null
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

@Composable
private fun OtaRepoEditDialog(
    currentSlug: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var input by remember(currentSlug) { mutableStateOf(currentSlug) }
    val valid = input.trim()
        .removePrefix("https://github.com/")
        .removePrefix("http://github.com/")
        .removeSuffix(".git")
        .trim('/')
        .split('/')
        .let { it.size == 2 && it[0].isNotBlank() && it[1].isNotBlank() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("GitHub OTA source") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Enter the GitHub repository (owner/repo or URL) whose Releases provide Timeback APK updates.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("GitHub repository") },
                    placeholder = { Text("Akashkatageri/TimeBack") },
                    singleLine = true,
                    isError = input.isNotBlank() && !valid,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (valid) onSave(input) },
                enabled = valid,
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
