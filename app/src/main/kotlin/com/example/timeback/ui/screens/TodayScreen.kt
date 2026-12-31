package com.example.timeback.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.timeback.domain.AppLabel
import com.example.timeback.domain.EffectiveVisit
import com.example.timeback.domain.HomePeriod
import com.example.timeback.domain.RangeFilter
import com.example.timeback.domain.RecapStoryPayload
import com.example.timeback.domain.TimeFormatting
import com.example.timeback.domain.UsageAggregator
import com.example.timeback.ui.TimebackUiState
import com.example.timeback.ui.components.AppLabelBadge
import com.example.timeback.ui.components.BudgetEditDialog
import com.example.timeback.ui.components.BudgetProgressRing
import com.example.timeback.ui.components.HourlyUsageChart
import com.example.timeback.ui.components.IconBadge
import com.example.timeback.ui.components.PillSegmentOptionRow
import com.example.timeback.ui.components.StatusBannerCard
import com.example.timeback.ui.components.TimebackCard
import com.example.timeback.ui.components.formatShortTime
import com.example.timeback.ui.components.formatTimeWithSeconds
import com.example.timeback.ui.theme.DistractionCoralDark
import com.example.timeback.ui.theme.HeroPineContainer
import com.example.timeback.ui.theme.HeroPineMuted
import com.example.timeback.ui.theme.HeroPineOnContainer
import com.example.timeback.ui.theme.HeroPineRingActive
import com.example.timeback.ui.theme.HeroPineTrack
import com.example.timeback.ui.theme.distractionColor
import java.time.Instant
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    uiState: TimebackUiState,
    onSelectHomePeriod: (HomePeriod) -> Unit,
    onRefreshNow: () -> Unit,
    onOpenUsageAccessSettings: () -> Unit,
    onResumeTracking: () -> Unit,
    onOpenAppsTab: () -> Unit,
    onOpenAppDetail: (String) -> Unit,
    onSaveBudget: (Int?) -> Unit,
    onOverrideVisit: (visitId: String, label: AppLabel?) -> Unit,
    onOpenAppLockSettings: () -> Unit,
    onOpenRecapStory: (RecapStoryPayload, startInSummary: Boolean) -> Unit,
    onOpenAllRecaps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeSummary = when (uiState.homePeriod) {
        HomePeriod.TODAY -> uiState.todaySummary
        HomePeriod.WEEK -> uiState.weekSummary
        HomePeriod.MONTH -> uiState.monthSummary
    }
    var inspectedHour by remember { mutableStateOf<Int?>(null) }
    var showBudgetDialog by remember { mutableStateOf(false) }

    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEE, MMM d") }
    val shortRangeFormatter = remember { DateTimeFormatter.ofPattern("MMM d") }
    val monthFormatter = remember { DateTimeFormatter.ofPattern("MMMM yyyy") }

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
                        text = when (uiState.homePeriod) {
                            HomePeriod.TODAY -> "Today"
                            HomePeriod.WEEK -> "This week"
                            HomePeriod.MONTH -> "This month"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    val periodLabel = when (uiState.homePeriod) {
                        HomePeriod.TODAY -> uiState.todayDate.format(dateFormatter)
                        HomePeriod.WEEK -> uiState.weekSummary?.let {
                            "${it.startDate.format(shortRangeFormatter)} – ${it.endDate.format(shortRangeFormatter)}"
                        } ?: uiState.todayDate.format(dateFormatter)
                        HomePeriod.MONTH -> YearMonth.from(uiState.todayDate).format(monthFormatter)
                    }
                    val subtitle = buildString {
                        append(periodLabel)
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
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                    ) {
                        IconButton(onClick = onRefreshNow) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Refresh usage",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }

        // Banners
        if (!uiState.hasUsageAccess) {
            item {
                val wasPreviouslyGranted = uiState.lastSyncMs != null
                StatusBannerCard(
                    title = if (wasPreviouslyGranted) "Reconnect Usage Access" else "Connect Usage Access",
                    message = if (wasPreviouslyGranted) {
                        "Permission was revoked. Reconnect so Timeback can resume recording."
                    } else {
                        "Grant Usage Access so Timeback can record your daily screen time locally."
                    },
                    actionLabel = if (wasPreviouslyGranted) "Settings" else "Connect",
                    onAction = onOpenUsageAccessSettings,
                    isWarning = wasPreviouslyGranted,
                )
            }
        }

        if (uiState.trackingPaused) {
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

        if (!uiState.socialLockPermissions.allRequiredGranted) {
            item {
                StatusBannerCard(
                    title = "Finish App Lock setup",
                    message = "App Lock is mandatory — grant Usage Access & Overlay to block social apps.",
                    actionLabel = "Setup lock",
                    onAction = onOpenAppLockSettings,
                    isWarning = true,
                )
            }
        } else {
            item {
                val remMin = TimeFormatting.roundMsToMinutes(uiState.socialLockStats.remainingThisHourMs)
                StatusBannerCard(
                    title = "Social App Lock enforced",
                    message = "${remMin}m / ${uiState.socialLockConfig.hourlyCapMinutes}m left this hour · ${uiState.socialLockStats.interceptedTodayCount} stops today",
                    actionLabel = "App Lock",
                    onAction = onOpenAppLockSettings,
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

        // Day / Week / Month pill switcher
        item {
            val periodOptions = listOf(HomePeriod.TODAY, HomePeriod.WEEK, HomePeriod.MONTH)
            PillSegmentOptionRow(
                labels = listOf("Today", "This Week", "This Month"),
                selectedIndex = periodOptions.indexOf(uiState.homePeriod).coerceAtLeast(0),
                onSelect = { idx -> onSelectHomePeriod(periodOptions[idx]) },
                testTags = listOf("home_period_today", "home_period_week", "home_period_month"),
            )
        }

        if (activeSummary != null) {
            // Hero Distraction / Budget Card
            item {
                HeroDistractionCard(
                    hasClassifiedApps = activeSummary.hasClassifiedApps,
                    distractionMs = activeSummary.distractionMs,
                    totalMs = activeSummary.totalMs,
                    distractionSharePercent = activeSummary.distractionSharePercent,
                    budgetMinutes = if (uiState.homePeriod == HomePeriod.TODAY) uiState.dailyBudgetMinutes else null,
                    period = uiState.homePeriod,
                    trackedDays = activeSummary.trackedDaysCount,
                    onChooseDistractions = onOpenAppsTab,
                    onEditBudget = { showBudgetDialog = true },
                )
            }

            // Time regained card (when complete previous week or month comparison exists)
            val activeRegained = if (uiState.homePeriod == HomePeriod.MONTH) {
                uiState.monthlyTimeRegained
            } else {
                uiState.timeRegained
            }
            activeRegained?.let { regained ->
                item {
                    val baselineLabel = if (uiState.homePeriod == HomePeriod.MONTH) {
                        "This month: ${regained.currentAvgMinutesPerDay} min/day vs ${regained.previousAvgMinutesPerDay} min/day last month"
                    } else {
                        "This week: ${regained.currentAvgMinutesPerDay} min/day vs ${regained.previousAvgMinutesPerDay} min/day last week"
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f)),
                        shape = RoundedCornerShape(22.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconBadge(
                                icon = if (regained.deltaMinutesPerDay >= 0L) {
                                    Icons.AutoMirrored.Outlined.TrendingDown
                                } else {
                                    Icons.AutoMirrored.Outlined.TrendingUp
                                },
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                                size = 44.dp,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "TIME REGAINED",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = regained.headline,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = baselineLabel,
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MetricStatCard(
                        label = "Total app time",
                        value = TimeFormatting.formatDurationFromMs(activeSummary.totalMs),
                        subtitle = if (uiState.homePeriod == HomePeriod.TODAY) {
                            "Counted once/sec"
                        } else {
                            "${activeSummary.trackedDaysCount} of ${activeSummary.totalDaysInPeriod} days"
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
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
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        onClick = onOpenAppsTab,
                    )
                }
            }

            // Hourly Chart
            item {
                val peakBucket = activeSummary.hourlyBuckets.maxByOrNull { it.totalMs }
                    ?.takeIf { it.totalMs > 0L }
                TimebackCard {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = when (uiState.homePeriod) {
                                    HomePeriod.TODAY -> "Hourly breakdown"
                                    HomePeriod.WEEK -> "Hourly rhythm (week total)"
                                    HomePeriod.MONTH -> "Hourly rhythm (month total)"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                            ) {
                                Text(
                                    text = if (peakBucket != null) {
                                        "Peak ${TimeFormatting.formatHourWindow(peakBucket.hour).substringBefore(" to ")} · ${TimeFormatting.formatDurationFromMs(peakBucket.totalMs)}"
                                    } else {
                                        "Tap a bar"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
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
                TimebackCard {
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
                                if (idx > 0) {
                                    androidx.compose.material3.HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                    )
                                }
                                val sharePct = if (activeSummary.distractionMs > 0L) {
                                    ((app.distractionMs * 100.0) / activeSummary.distractionMs).toInt()
                                } else 0
                                val shareFraction = if (activeSummary.distractionMs > 0L) {
                                    (app.distractionMs.toFloat() / activeSummary.distractionMs.toFloat()).coerceIn(0.05f, 1f)
                                } else 0f
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onOpenAppDetail(app.packageName) }
                                        .padding(vertical = 4.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "${idx + 1}.",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = distractionColor(),
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.width(24.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = app.displayName,
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = "${app.visitCount} ${if (app.visitCount == 1) "visit" else "visits"} · $sharePct%",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            text = TimeFormatting.formatDurationFromMs(app.distractionMs),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                            contentDescription = "Open ${app.displayName} details",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(shareFraction)
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(distractionColor().copy(alpha = 0.85f)),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Monthly & Annual Recaps section at bottom of Home tab
        item {
            HomeRecapsSectionCard(
                inProgressPreview = uiState.inProgressMonthlyPreview,
                savedRecaps = uiState.savedRecaps,
                hasUsageAccess = uiState.hasUsageAccess,
                onOpenStory = onOpenRecapStory,
                onOpenAllRecaps = onOpenAllRecaps,
                onConnectUsageAccess = onOpenUsageAccessSettings,
            )
        }
    }

    // Hour inspection modal bottom sheet
    inspectedHour?.let { startHour ->
        val secondHour = (startHour + 1).coerceAtMost(23)
        val inspectVisits = remember(uiState.allVisits, uiState.todayDate, startHour, uiState.homePeriod) {
            val raw = when (uiState.homePeriod) {
                HomePeriod.TODAY -> UsageAggregator.visitsForHour(
                    visits = uiState.allVisits,
                    date = uiState.todayDate,
                    hour = startHour,
                    clock = uiState.clock,
                ) + UsageAggregator.visitsForHour(
                    visits = uiState.allVisits,
                    date = uiState.todayDate,
                    hour = secondHour,
                    clock = uiState.clock,
                )
                HomePeriod.WEEK, HomePeriod.MONTH -> {
                    val filter = if (uiState.homePeriod == HomePeriod.WEEK) RangeFilter.WEEK else RangeFilter.MONTH
                    val (periodStart, periodEnd) = UsageAggregator.dateRangeForFilter(uiState.todayDate, filter)
                    val endCap = minOf(periodEnd, uiState.todayDate)
                    val combined = mutableListOf<Pair<EffectiveVisit, Long>>()
                    var cursor = periodStart
                    while (!cursor.isAfter(endCap)) {
                        combined.addAll(UsageAggregator.visitsForHour(uiState.allVisits, cursor, startHour, uiState.clock))
                        combined.addAll(UsageAggregator.visitsForHour(uiState.allVisits, cursor, secondHour, uiState.clock))
                        cursor = cursor.plusDays(1)
                    }
                    combined
                }
            }
            raw.groupBy { it.first.id }
                .values
                .map { group -> group.first().first to group.sumOf { it.second } }
                .sortedByDescending { it.first.startMs }
        }

        ModalBottomSheet(onDismissRequest = { inspectedHour = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val windowTitle = "${TimeFormatting.formatHourWindow(startHour).substringBefore(" to ")} – ${TimeFormatting.formatHourWindow(secondHour).substringAfter(" to ")}"
                Text(
                    text = "Sessions · $windowTitle",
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
                        val timeRangeText = "${formatTimeWithSeconds(visit.startMs)} – ${formatTimeWithSeconds(visit.endMs)}"
                        val visitTimestampText = if (uiState.homePeriod == HomePeriod.TODAY) {
                            timeRangeText
                        } else {
                            val datePrefix = Instant.ofEpochMilli(visit.startMs)
                                .atZone(uiState.currentZoneId)
                                .toLocalDate()
                                .format(shortRangeFormatter)
                            "$datePrefix · $timeRangeText"
                        }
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
                                        text = visitTimestampText,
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
    period: HomePeriod,
    trackedDays: Int,
    onChooseDistractions: () -> Unit,
    onEditBudget: () -> Unit,
) {
    val isToday = period == HomePeriod.TODAY
    val distractionMin = TimeFormatting.roundMsToMinutes(distractionMs)
    val isOver = budgetMinutes != null && hasClassifiedApps && distractionMin > budgetMinutes
    val progress = when {
        !hasClassifiedApps -> 0f
        budgetMinutes != null -> (distractionMin.toFloat() / budgetMinutes.toFloat()).coerceIn(0f, 1f)
        totalMs > 0L -> (distractionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
        else -> 0f
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = HeroPineContainer,
        border = BorderStroke(0.85.dp, Color(0xFF1A4F56)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xFF155C63).copy(alpha = 0.72f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.88f, size.height * 0.14f),
                            radius = size.maxDimension * 0.85f,
                        ),
                    )
                }
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!hasClassifiedApps) {
                    Text(
                        text = "Time on distractions",
                        style = MaterialTheme.typography.labelLarge,
                        color = HeroPineMuted,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Choose distractions",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = HeroPineOnContainer,
                    )
                    Text(
                        text = if (totalMs > 0L) {
                            "${TimeFormatting.formatDurationFromMs(totalMs)} observed so far. Mark distracting apps to measure wasted time."
                        } else {
                            "Mark which apps count as distractions instead of assuming zero wasted minutes."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = HeroPineMuted,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        onClick = onChooseDistractions,
                        shape = RoundedCornerShape(14.dp),
                        color = HeroPineOnContainer,
                        contentColor = HeroPineContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Choose distractions",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                } else {
                    Text(
                        text = when (period) {
                            HomePeriod.TODAY -> "Distraction time"
                            HomePeriod.WEEK -> "Weekly distraction time"
                            HomePeriod.MONTH -> "Monthly distraction time"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = HeroPineMuted,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = TimeFormatting.formatDurationFromMs(distractionMs),
                        style = MaterialTheme.typography.displaySmall,
                        color = if (isOver) DistractionCoralDark else HeroPineOnContainer,
                    )
                    Text(
                        text = "$distractionSharePercent% of total app time",
                        style = MaterialTheme.typography.bodyMedium,
                        color = HeroPineMuted,
                    )
                    if (isToday) {
                        if (budgetMinutes != null) {
                            val delta = budgetMinutes - distractionMin
                            val stateText = if (delta >= 0L) {
                                "$delta min left of $budgetMinutes min daily goal"
                            } else {
                                "${abs(delta)} min over $budgetMinutes min daily goal"
                            }
                            Text(
                                text = stateText,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (delta >= 0L) HeroPineRingActive else DistractionCoralDark,
                                fontWeight = FontWeight.SemiBold,
                            )
                            TextButton(
                                onClick = onEditBudget,
                                contentPadding = PaddingValues(0.dp),
                            ) {
                                Text("Adjust goal", color = HeroPineOnContainer)
                            }
                        } else {
                            Surface(
                                onClick = onEditBudget,
                                shape = RoundedCornerShape(14.dp),
                                color = HeroPineOnContainer,
                                contentColor = HeroPineContainer,
                            ) {
                                Text(
                                    text = "Set daily goal",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                )
                            }
                        }
                    } else if (trackedDays > 0) {
                        val avgMin = TimeFormatting.roundMsToMinutes(distractionMs / trackedDays)
                        val daysLabel = if (trackedDays == 1) "day" else "days"
                        Text(
                            text = "Avg $avgMin min/day across $trackedDays $daysLabel",
                            style = MaterialTheme.typography.bodyMedium,
                            color = HeroPineRingActive,
                            fontWeight = FontWeight.Medium,
                        )
                    } else {
                        Text(
                            text = "No tracked days in this period yet",
                            style = MaterialTheme.typography.bodyMedium,
                            color = HeroPineMuted,
                        )
                    }
                }
            }

            if (hasClassifiedApps && isToday) {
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
                    trackColor = HeroPineTrack,
                    activeColor = if (isOver) DistractionCoralDark else HeroPineRingActive,
                    titleColor = HeroPineOnContainer,
                    subtitleColor = HeroPineMuted,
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
    TimebackCard(
        modifier = modifier,
        cornerRadius = 18.dp,
        onClick = onClick,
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
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HomeRecapsSectionCard(
    inProgressPreview: RecapStoryPayload?,
    savedRecaps: List<RecapStoryPayload>,
    hasUsageAccess: Boolean,
    onOpenStory: (RecapStoryPayload, startInSummary: Boolean) -> Unit,
    onOpenAllRecaps: () -> Unit,
    onConnectUsageAccess: () -> Unit,
) {
    val featuredRecap = inProgressPreview ?: savedRecaps.firstOrNull()
    val hasAnyArchive = savedRecaps.isNotEmpty() || inProgressPreview != null

    TimebackCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Monthly & annual recaps",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (savedRecaps.isEmpty()) {
                            "5-card stories published monthly & December"
                        } else {
                            "${savedRecaps.size} saved ${if (savedRecaps.size == 1) "edition" else "editions"} archived"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (hasAnyArchive) {
                    TextButton(onClick = onOpenAllRecaps) {
                        Text("All recaps")
                    }
                }
            }

            if (featuredRecap != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (featuredRecap == inProgressPreview) {
                                "IN PROGRESS · ${featuredRecap.periodLabel.uppercase()}"
                            } else {
                                "LATEST EDITION · ${featuredRecap.periodLabel.uppercase()}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = featuredRecap.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (featuredRecap.hasData) {
                                buildString {
                                    append(TimeFormatting.formatHoursDecimalOrWhole(featuredRecap.totalMs))
                                    append(" total")
                                    if (featuredRecap.hasClassifications) {
                                        append(" · ")
                                        append(TimeFormatting.formatHoursDecimalOrWhole(featuredRecap.distractionMs))
                                        append(" distractions")
                                    }
                                }
                            } else {
                                featuredRecap.coverageLabel
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (featuredRecap.hasData) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { onOpenStory(featuredRecap, false) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Play story")
                                }
                                OutlinedButton(
                                    onClick = { onOpenStory(featuredRecap, true) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Summary")
                                }
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = if (hasUsageAccess) {
                        "Your first monthly recap preview will appear after initial sync completes."
                    } else {
                        "Connect Usage Access to unlock monthly previews and archived year-in-review stories."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!hasUsageAccess) {
                    OutlinedButton(onClick = onConnectUsageAccess) {
                        Text("Connect Usage Access")
                    }
                }
            }
        }
    }
}
