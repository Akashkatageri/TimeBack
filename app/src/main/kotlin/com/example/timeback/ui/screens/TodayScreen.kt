package com.example.timeback.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.timeback.domain.AppLabel
import com.example.timeback.domain.EffectiveVisit
import com.example.timeback.domain.TimeFormatting
import com.example.timeback.domain.UsageAggregator
import com.example.timeback.ui.TimebackUiState
import com.example.timeback.ui.components.AppLabelBadge
import com.example.timeback.ui.components.BudgetEditDialog
import com.example.timeback.ui.components.BudgetProgressRing
import com.example.timeback.ui.components.HourlyUsageChart
import com.example.timeback.ui.components.StatusBannerCard
import com.example.timeback.ui.components.formatShortTime
import com.example.timeback.ui.components.formatTimeWithSeconds
import com.example.timeback.ui.theme.distractionColor
import com.example.timeback.update.OtaUpdateState
import java.time.format.DateTimeFormatter
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    uiState: TimebackUiState,
    onSelectShowWeek: (Boolean) -> Unit,
    onRefreshNow: () -> Unit,
    onOpenUsageAccessSettings: () -> Unit,
    onResumeTracking: () -> Unit,
    onOpenAppsTab: () -> Unit,
    onOpenAppDetail: (String) -> Unit,
    onSaveBudget: (Int?) -> Unit,
    onOverrideVisit: (visitId: String, label: AppLabel?) -> Unit,
    onInstallUpdate: (apkPath: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeSummary = if (uiState.todayShowWeek) uiState.weekSummary else uiState.todaySummary
    var inspectedHour by remember { mutableStateOf<Int?>(null) }
    var showBudgetDialog by remember { mutableStateOf(false) }

    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEE, MMM d") }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("today_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (uiState.todayShowWeek) "This week" else "Today",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    val subtitle = buildString {
                        append(uiState.todayDate.format(dateFormatter))
                        uiState.lastSyncMs?.let {
                            append(" · Synced ")
                            append(formatShortTime(it))
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (uiState.syncInProgress) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(10.dp)
                            .size(22.dp),
                        strokeWidth = 2.5.dp,
                    )
                } else {
                    IconButton(onClick = onRefreshNow) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh usage",
                        )
                    }
                }
            }
        }

        // Banners
        if (uiState.isDemo) {
            item {
                StatusBannerCard(
                    title = "Demo mode",
                    message = "Showing sample history because Usage Access is not granted yet.",
                    actionLabel = "Grant access",
                    onAction = onOpenUsageAccessSettings,
                )
            }
        } else if (!uiState.hasUsageAccess) {
            item {
                StatusBannerCard(
                    title = "Reconnect Usage Access",
                    message = "Permission was revoked. Reconnect so Timeback can resume recording.",
                    actionLabel = "Settings",
                    onAction = onOpenUsageAccessSettings,
                    isWarning = true,
                )
            }
        }

        if (uiState.trackingPaused && !uiState.isDemo) {
            item {
                StatusBannerCard(
                    title = "Tracking paused",
                    message = "Paused intervals are excluded from imports.",
                    actionLabel = "Resume",
                    onAction = onResumeTracking,
                    isPaused = true,
                )
            }
        }

        val readyUpdate = uiState.otaUpdateState as? OtaUpdateState.ReadyToInstall
        if (readyUpdate != null) {
            item {
                StatusBannerCard(
                    title = "Update v${readyUpdate.version} ready",
                    message = "Downloaded automatically via OTA. Tap to install.",
                    actionLabel = "Install",
                    onAction = { onInstallUpdate(readyUpdate.apkPath) },
                )
            }
        }

        if (activeSummary != null && activeSummary.hasAnyGap) {
            item {
                val reasons = activeSummary.gapsInPeriod.map {
                    when (it.reason) {
                        com.example.timeback.domain.GapReason.REBOOT -> "device reboot"
                        com.example.timeback.domain.GapReason.REVOKED_ACCESS -> "revoked access"
                        com.example.timeback.domain.GapReason.EXPIRED_EVENTS -> "expired system events"
                    }
                }.distinct().joinToString(", ")
                StatusBannerCard(
                    title = "Unrecoverable tracking gap",
                    message = "Missing history ($reasons) is excluded rather than shown as zero.",
                    isWarning = true,
                )
            }
        }

        // Day / Week toggle
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !uiState.todayShowWeek,
                    onClick = { onSelectShowWeek(false) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                ) {
                    Text("Today")
                }
                SegmentedButton(
                    selected = uiState.todayShowWeek,
                    onClick = { onSelectShowWeek(true) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                ) {
                    Text("This Week")
                }
            }
        }

        if (activeSummary != null) {
            // Hero Distraction / Budget Card
            item {
                HeroDistractionCard(
                    hasClassifiedApps = activeSummary.hasClassifiedApps,
                    distractionMs = activeSummary.distractionMs,
                    totalMs = activeSummary.totalMs,
                    distractionSharePercent = activeSummary.distractionSharePercent,
                    budgetMinutes = if (uiState.todayShowWeek) null else uiState.dailyBudgetMinutes,
                    isWeekly = uiState.todayShowWeek,
                    trackedDays = activeSummary.trackedDaysCount,
                    onChooseDistractions = onOpenAppsTab,
                    onEditBudget = { showBudgetDialog = true },
                )
            }

            // Time regained card (when weekly complete comparison exists)
            uiState.timeRegained?.let { regained ->
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (regained.deltaMinutesPerDay >= 0L) {
                                    Icons.AutoMirrored.Outlined.TrendingDown
                                } else {
                                    Icons.AutoMirrored.Outlined.TrendingUp
                                },
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Time regained",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(
                                    text = regained.headline,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "This week: ${regained.currentAvgMinutesPerDay} min/day vs ${regained.previousAvgMinutesPerDay} min/day last week",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            }

            // Total app time + Unclassified time (always shown separately)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MetricStatCard(
                        label = "Total app time",
                        value = TimeFormatting.formatDurationFromMs(activeSummary.totalMs),
                        subtitle = if (uiState.todayShowWeek) {
                            "${activeSummary.trackedDaysCount} days tracked"
                        } else {
                            "Each second counted once"
                        },
                        modifier = Modifier.weight(1f),
                        onClick = onOpenAppsTab,
                    )
                    MetricStatCard(
                        label = "Unclassified",
                        value = TimeFormatting.formatDurationFromMs(activeSummary.unclassifiedMs),
                        subtitle = if (activeSummary.unclassifiedMs > 0L) {
                            "Tap to classify"
                        } else {
                            "All visits labeled"
                        },
                        modifier = Modifier.weight(1f),
                        onClick = onOpenAppsTab,
                    )
                }
            }

            // Hourly Chart
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    ),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = if (uiState.todayShowWeek) "Hourly rhythm (week total)" else "Hourly breakdown",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        HourlyUsageChart(
                            buckets = activeSummary.hourlyBuckets,
                            selectedHour = inspectedHour,
                            onHourTap = { hour -> inspectedHour = hour },
                        )
                    }
                }
            }

            // Top Three Distractions
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    ),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Top three distractions",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onOpenAppsTab) {
                                Text("All apps")
                            }
                        }

                        if (!activeSummary.hasClassifiedApps) {
                            Text(
                                text = "Choose distractions in Apps to see which apps cost the most focus.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (activeSummary.topDistractions.isEmpty()) {
                            Text(
                                text = "No distraction sessions recorded in this period.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            activeSummary.topDistractions.forEachIndexed { idx, app ->
                                val sharePct = if (activeSummary.distractionMs > 0L) {
                                    ((app.distractionMs * 100.0) / activeSummary.distractionMs).toInt()
                                } else 0
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onOpenAppDetail(app.packageName) },
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "${idx + 1}",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = distractionColor(),
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.width(24.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = app.displayName,
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.Medium,
                                            )
                                            Text(
                                                text = "${app.visitCount} visits · $sharePct% of distractions",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            text = TimeFormatting.formatDurationFromMs(app.distractionMs),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                            contentDescription = "Open ${app.displayName} details",
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Hour inspection modal bottom sheet
    inspectedHour?.let { hour ->
        val inspectVisits = remember(uiState.allVisits, uiState.todayDate, hour, uiState.todayShowWeek) {
            if (!uiState.todayShowWeek) {
                UsageAggregator.visitsForHour(
                    visits = uiState.allVisits,
                    date = uiState.todayDate,
                    hour = hour,
                    clock = uiState.clock,
                )
            } else {
                val (weekStart, weekEnd) = UsageAggregator.dateRangeForFilter(
                    uiState.todayDate,
                    com.example.timeback.domain.RangeFilter.WEEK,
                )
                val combined = mutableListOf<Pair<EffectiveVisit, Long>>()
                var cursor = weekStart
                while (!cursor.isAfter(weekEnd)) {
                    combined.addAll(UsageAggregator.visitsForHour(uiState.allVisits, cursor, hour, uiState.clock))
                    cursor = cursor.plusDays(1)
                }
                combined.sortedByDescending { it.first.startMs }
            }
        }

        ModalBottomSheet(onDismissRequest = { inspectedHour = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Sessions during ${TimeFormatting.formatHourWindow(hour)}",
                    style = MaterialTheme.typography.titleLarge,
                )
                if (inspectVisits.isEmpty()) {
                    Text(
                        text = "No foreground sessions overlapped this hour.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    inspectVisits.take(25).forEach { (visit, overlapMs) ->
                        val name = uiState.appsMap[visit.packageName]?.displayName
                            ?: visit.packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    inspectedHour = null
                                    onOpenAppDetail(visit.packageName)
                                },
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "${formatTimeWithSeconds(visit.startMs)} – ${formatTimeWithSeconds(visit.endMs)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        AppLabelBadge(label = visit.effectiveLabel)
                                        if (visit.isOverridden) {
                                            Text(
                                                text = "Override",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.align(Alignment.CenterVertically),
                                            )
                                        }
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = TimeFormatting.formatDurationFromMs(overlapMs),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    TextButton(
                                        onClick = {
                                            val next = when (visit.effectiveLabel) {
                                                AppLabel.DISTRACTION -> AppLabel.INTENTIONAL
                                                AppLabel.INTENTIONAL -> AppLabel.DISTRACTION
                                                AppLabel.UNCLASSIFIED -> AppLabel.DISTRACTION
                                            }
                                            onOverrideVisit(visit.id, next)
                                        },
                                    ) {
                                        Text(
                                            if (visit.effectiveLabel == AppLabel.DISTRACTION) "Mark intentional" else "Mark distraction"
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }

    if (showBudgetDialog) {
        BudgetEditDialog(
            currentBudgetMinutes = uiState.dailyBudgetMinutes,
            onDismiss = { showBudgetDialog = false },
            onSave = { budget ->
                onSaveBudget(budget)
                showBudgetDialog = false
            },
        )
    }
}

@Composable
private fun HeroDistractionCard(
    hasClassifiedApps: Boolean,
    distractionMs: Long,
    totalMs: Long,
    distractionSharePercent: Int,
    budgetMinutes: Int?,
    isWeekly: Boolean,
    trackedDays: Int,
    onChooseDistractions: () -> Unit,
    onEditBudget: () -> Unit,
) {
    val distractionMin = TimeFormatting.roundMsToMinutes(distractionMs)
    val isOver = budgetMinutes != null && hasClassifiedApps && distractionMin > budgetMinutes
    val progress = when {
        !hasClassifiedApps -> 0f
        budgetMinutes != null -> (distractionMin.toFloat() / budgetMinutes.toFloat()).coerceIn(0f, 1f)
        totalMs > 0L -> (distractionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
        else -> 0f
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        ),
        shape = RoundedCornerShape(22.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!hasClassifiedApps) {
                    Text(
                        text = "Choose distractions",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (totalMs > 0L) {
                            "${TimeFormatting.formatDurationFromMs(totalMs)} observed so far. Mark distracting apps to measure wasted time."
                        } else {
                            "Mark which apps count as distractions instead of assuming zero wasted minutes."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(onClick = onChooseDistractions) {
                        Text("Choose distractions")
                    }
                } else {
                    Text(
                        text = if (isWeekly) "Weekly distraction time" else "Distraction time",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = TimeFormatting.formatDurationFromMs(distractionMs),
                        style = MaterialTheme.typography.displaySmall,
                        color = if (isOver) distractionColor() else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "$distractionSharePercent% of total app time",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!isWeekly) {
                        if (budgetMinutes != null) {
                            val delta = budgetMinutes - distractionMin
                            val stateText = if (delta >= 0L) {
                                "$delta min left of $budgetMinutes min budget"
                            } else {
                                "${abs(delta)} min over $budgetMinutes min budget"
                            }
                            Text(
                                text = stateText,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (delta >= 0L) MaterialTheme.colorScheme.primary else distractionColor(),
                                fontWeight = FontWeight.SemiBold,
                            )
                            TextButton(
                                onClick = onEditBudget,
                                contentPadding = PaddingValues(0.dp),
                            ) {
                                Text("Adjust budget")
                            }
                        } else {
                            FilledTonalButton(onClick = onEditBudget) {
                                Text("Set daily budget")
                            }
                        }
                    } else {
                        val avgMin = TimeFormatting.roundMsToMinutes(distractionMs / trackedDays.coerceAtLeast(1))
                        Text(
                            text = "Avg $avgMin min/day across $trackedDays days",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            if (hasClassifiedApps && !isWeekly) {
                Spacer(modifier = Modifier.width(12.dp))
                val ringTitle = if (budgetMinutes != null) {
                    val delta = budgetMinutes - distractionMin
                    if (delta >= 0L) "${delta}m" else "+${abs(delta)}m"
                } else {
                    "$distractionSharePercent%"
                }
                val ringSub = if (budgetMinutes != null) {
                    if (isOver) "over" else "left"
                } else {
                    "of total"
                }
                BudgetProgressRing(
                    progress = progress,
                    isOverBudget = isOver,
                    centerTitle = ringTitle,
                    centerSubtitle = ringSub,
                )
            }
        }
    }
}

@Composable
private fun MetricStatCard(
    label: String,
    value: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        ),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
