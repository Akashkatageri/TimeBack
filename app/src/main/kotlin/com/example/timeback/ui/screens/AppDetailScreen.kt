package com.example.timeback.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.timeback.domain.AppLabel
import com.example.timeback.domain.EffectiveVisit
import com.example.timeback.domain.SocialLockEngine
import com.example.timeback.domain.SocialLockPolicy
import com.example.timeback.domain.TimeFormatting
import com.example.timeback.domain.YouTubeLockMode
import com.example.timeback.ui.TimebackUiState
import com.example.timeback.ui.components.AppLabelBadge
import com.example.timeback.ui.components.ClassifyAppDialog
import com.example.timeback.ui.components.TimebackCard
import com.example.timeback.ui.components.formatShortTime
import com.example.timeback.ui.components.formatTimeWithSeconds
import com.example.timeback.ui.lock.VerifyTamperSentenceDialog
import com.example.timeback.ui.theme.distractionColor
import com.example.timeback.ui.theme.intentionalColor
import com.example.timeback.ui.theme.unclassifiedColor
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailScreen(
    packageName: String,
    uiState: TimebackUiState,
    onBack: () -> Unit,
    onClassifyApp: (packageName: String, displayName: String, newLabel: AppLabel, updateRetained: Boolean) -> Unit,
    onOverrideVisit: (visitId: String, overrideLabel: AppLabel?) -> Unit,
    onSetPackageLocked: (packageName: String, locked: Boolean) -> Unit,
    onOpenAppLockSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val appEntity = uiState.appsMap[packageName]
    val displayName = appEntity?.displayName
        ?: packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    val appLabel = appEntity?.label ?: AppLabel.UNCLASSIFIED

    val startDate = uiState.appsRangeStart
    val endDate = uiState.appsRangeEnd

    val visitsInRange = remember(uiState.allVisits, packageName, startDate, endDate) {
        uiState.allVisits
            .filter { visit ->
                visit.packageName == packageName &&
                    run {
                        val d = LocalDate.parse(visit.reportingDate)
                        !d.isBefore(startDate) && !d.isAfter(endDate)
                    }
            }
            .sortedByDescending { it.startMs }
    }

    val totalMs = visitsInRange.sumOf { it.durationMs }
    val visitCount = visitsInRange.size
    val longestVisitMs = visitsInRange.maxOfOrNull { it.durationMs } ?: 0L

    var showClassifyDialog by remember { mutableStateOf(false) }
    var selectedVisitForOverride by remember { mutableStateOf<EffectiveVisit?>(null) }
    var showUnlockTamperDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(text = displayName, maxLines = 1)
                        Text(
                            text = packageName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                },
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
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // App classification card
            item {
                TimebackCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Default app label",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            AppLabelBadge(label = appLabel)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Changing applies to future visits unless you update retained history.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(onClick = { showClassifyDialog = true }) {
                            Icon(Icons.Outlined.Edit, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Edit")
                        }
                    }
                }
            }

            // Social App Lock quick card
            item {
                val cfg = uiState.socialLockConfig
                val isExcluded = SocialLockPolicy.isPermanentlyExcluded(packageName)
                val isYouTube = SocialLockPolicy.isYouTubePackage(packageName)
                val isChrome = SocialLockPolicy.isChromePackage(packageName)
                val isSelected = SocialLockEngine.isPackageSelectedForLock(packageName, cfg)

                TimebackCard {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Social App Lock",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = when {
                                        isExcluded -> "Permanently excluded (WhatsApp stays open)"
                                        isChrome -> "Managed via Chrome Social Guard (${if (cfg.chromeSocialGuardEnabled) "On" else "Off"})"
                                        isYouTube -> when (cfg.youtubeLockMode) {
                                            YouTubeLockMode.SHORTS_ONLY -> "YouTube Shorts locked · regular videos open"
                                            YouTubeLockMode.FULL_APP -> "Entire YouTube app locked"
                                            YouTubeLockMode.OFF -> "Unlocked"
                                        }
                                        isSelected -> "Locked · ${cfg.hourlyCapMinutes} min/hr shared pool"
                                        else -> "Not locked"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            if (!isExcluded && !isYouTube && !isChrome) {
                                Switch(
                                    checked = isSelected,
                                    onCheckedChange = { lock ->
                                        if (!lock) {
                                            showUnlockTamperDialog = true
                                        } else {
                                            onSetPackageLocked(packageName, lock)
                                        }
                                    },
                                    modifier = Modifier.testTag("app_detail_lock_switch"),
                                )
                            } else if (!isExcluded) {
                                OutlinedButton(onClick = onOpenAppLockSettings) {
                                    Text("Configure")
                                }
                            }
                        }
                    }
                }
            }

            // Summary metrics: duration, visit count, longest visit
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DetailMetricCard(
                        label = "Duration",
                        value = TimeFormatting.formatDurationFromMs(totalMs),
                        modifier = Modifier.weight(1f),
                    )
                    DetailMetricCard(
                        label = "Visits",
                        value = visitCount.toString(),
                        modifier = Modifier.weight(1f),
                    )
                    DetailMetricCard(
                        label = "Longest visit",
                        value = TimeFormatting.formatDurationFromMs(longestVisitMs),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Timeline header
            item {
                Column {
                    Text(
                        text = "Visit timeline",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Each visit is one continuous interval. Tap any visit to override its classification.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (visitsInRange.isEmpty()) {
                item {
                    TimebackCard(cornerRadius = 18.dp) {
                        Text(
                            text = "No visits recorded for $displayName in this period.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                val maxDur = longestVisitMs.coerceAtLeast(1L)
                items(visitsInRange, key = { it.id }) { visit ->
                    val barColor = when (visit.effectiveLabel) {
                        AppLabel.DISTRACTION -> distractionColor()
                        AppLabel.INTENTIONAL -> intentionalColor()
                        AppLabel.UNCLASSIFIED -> unclassifiedColor()
                    }
                    val widthFraction = (visit.durationMs.toFloat() / maxDur.toFloat()).coerceIn(0.06f, 1f)

                    TimebackCard(
                        cornerRadius = 18.dp,
                        onClick = { selectedVisitForOverride = visit },
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${visit.reportingDate} · ${formatShortTime(visit.startMs)} – ${formatShortTime(visit.endMs)}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "${formatTimeWithSeconds(visit.startMs)} – ${formatTimeWithSeconds(visit.endMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = TimeFormatting.formatDurationFromMs(visit.durationMs),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(widthFraction)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(barColor),
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                AppLabelBadge(label = visit.effectiveLabel)
                                if (visit.isOverridden) {
                                    Text(
                                        text = "Session override",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                Text(
                                    text = "Tap to reclassify",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClassifyDialog) {
        ClassifyAppDialog(
            appName = displayName,
            currentLabel = appLabel,
            onDismiss = { showClassifyDialog = false },
            onConfirm = { newLabel, updateRetained ->
                onClassifyApp(packageName, displayName, newLabel, updateRetained)
                showClassifyDialog = false
            },
        )
    }

    selectedVisitForOverride?.let { visit ->
        VisitOverrideDialog(
            visit = visit,
            appDefaultLabel = appLabel,
            onDismiss = { selectedVisitForOverride = null },
            onSelectOverride = { override ->
                onOverrideVisit(visit.id, override)
                selectedVisitForOverride = null
            },
        )
    }

    if (showUnlockTamperDialog) {
        VerifyTamperSentenceDialog(
            title = "Confirmation required to unlock app",
            message = "Type the displayed sentence manually (no pasting) to unlock $displayName.",
            onDismiss = { showUnlockTamperDialog = false },
            onSuccess = {
                showUnlockTamperDialog = false
                onSetPackageLocked(packageName, false)
            },
        )
    }
}

@Composable
private fun DetailMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    TimebackCard(
        modifier = modifier,
        cornerRadius = 18.dp,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun VisitOverrideDialog(
    visit: EffectiveVisit,
    appDefaultLabel: AppLabel,
    onDismiss: () -> Unit,
    onSelectOverride: (AppLabel?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reclassify visit") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${formatTimeWithSeconds(visit.startMs)} – ${formatTimeWithSeconds(visit.endMs)} (${TimeFormatting.formatDurationFromMs(visit.durationMs)})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AppLabel.entries.forEach { label ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectOverride(label) },
                        color = if (visit.sessionOverrideLabel == label) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppLabelBadge(label = label)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = when (label) {
                                    AppLabel.DISTRACTION -> "Override this visit as Distraction"
                                    AppLabel.INTENTIONAL -> "Override this visit as Intentional"
                                    AppLabel.UNCLASSIFIED -> "Override this visit as Unclassified"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                if (visit.isOverridden) {
                    TextButton(
                        onClick = { onSelectOverride(null) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Clear override (use app default: ${appDefaultLabel.name.lowercase()})")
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
