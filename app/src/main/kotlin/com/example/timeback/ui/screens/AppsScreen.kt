package com.example.timeback.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.timeback.domain.AppLabel
import com.example.timeback.domain.AppPeriodSummary
import com.example.timeback.domain.AppSortOrder
import com.example.timeback.domain.RangeFilter
import com.example.timeback.domain.SocialLockEngine
import com.example.timeback.domain.TimeFormatting
import com.example.timeback.ui.TimebackUiState
import com.example.timeback.ui.components.AppLabelBadge
import com.example.timeback.ui.components.ClassifyAppDialog
import com.example.timeback.ui.components.CompactPillButton
import com.example.timeback.ui.components.PillSegmentOptionRow
import com.example.timeback.ui.components.TimebackCard
import java.time.format.DateTimeFormatter

@Composable
fun AppsScreen(
    uiState: TimebackUiState,
    onSelectRangeFilter: (RangeFilter) -> Unit,
    onStepPeriod: (Int) -> Unit,
    onResetToToday: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSortOrderChange: (AppSortOrder) -> Unit,
    onLabelFilterChange: (AppLabel?) -> Unit,
    onAppClick: (String) -> Unit,
    onClassifyApp: (packageName: String, displayName: String, newLabel: AppLabel, updateRetained: Boolean) -> Unit,
    onOpenAppLockSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var classifyingApp by remember { mutableStateOf<AppPeriodSummary?>(null) }

    val periodTitle = remember(uiState.appsRangeFilter, uiState.appsRangeStart, uiState.appsRangeEnd) {
        val dayFmt = DateTimeFormatter.ofPattern("MMM d, yyyy")
        val shortFmt = DateTimeFormatter.ofPattern("MMM d")
        val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy")
        when (uiState.appsRangeFilter) {
            RangeFilter.DAY -> uiState.appsRangeStart.format(dayFmt)
            RangeFilter.WEEK -> "${uiState.appsRangeStart.format(shortFmt)} – ${uiState.appsRangeEnd.format(dayFmt)}"
            RangeFilter.MONTH -> uiState.appsRangeStart.format(monthFmt)
            RangeFilter.YEAR -> uiState.appsRangeStart.year.toString()
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "All apps",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        text = "Every observed app in this profile",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                CompactPillButton(
                    text = "App Lock",
                    onClick = onOpenAppLockSettings,
                )
            }
        }

        // Day / Week / Month / Year pill switcher
        item {
            val filters = listOf(RangeFilter.DAY, RangeFilter.WEEK, RangeFilter.MONTH, RangeFilter.YEAR)
            PillSegmentOptionRow(
                labels = listOf("Day", "Week", "Month", "Year"),
                selectedIndex = filters.indexOf(uiState.appsRangeFilter).coerceAtLeast(0),
                onSelect = { idx -> onSelectRangeFilter(filters[idx]) },
            )
        }

        // Date step controls
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { onStepPeriod(-1) }) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = "Previous period")
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = periodTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val summary = uiState.appsTabSummary
                    if (summary != null) {
                        Text(
                            text = "Total ${TimeFormatting.formatDurationFromMs(summary.totalMs)} · Distractions ${TimeFormatting.formatDurationFromMs(summary.distractionMs)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (uiState.appsAnchorDate != uiState.todayDate) {
                    TextButton(onClick = onResetToToday) {
                        Text("Today")
                    }
                }
                IconButton(onClick = { onStepPeriod(1) }) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "Next period")
                }
            }
        }

        // Search
        item {
            OutlinedTextField(
                value = uiState.appsSearchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Search apps by name") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (uiState.appsSearchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Outlined.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
                    unfocusedBorderColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Sort + Label filters
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = uiState.appsSortOrder == AppSortOrder.TIME_DESC,
                    onClick = { onSortOrderChange(AppSortOrder.TIME_DESC) },
                    label = { Text("Sort: Time") },
                )
                FilterChip(
                    selected = uiState.appsSortOrder == AppSortOrder.VISITS_DESC,
                    onClick = { onSortOrderChange(AppSortOrder.VISITS_DESC) },
                    label = { Text("Sort: Visits") },
                )
                FilterChip(
                    selected = uiState.appsLabelFilter == null,
                    onClick = { onLabelFilterChange(null) },
                    label = { Text("All") },
                )
                FilterChip(
                    selected = uiState.appsLabelFilter == AppLabel.DISTRACTION,
                    onClick = { onLabelFilterChange(AppLabel.DISTRACTION) },
                    label = { Text("Distraction") },
                )
                FilterChip(
                    selected = uiState.appsLabelFilter == AppLabel.UNCLASSIFIED,
                    onClick = { onLabelFilterChange(AppLabel.UNCLASSIFIED) },
                    label = { Text("Unclassified") },
                )
                FilterChip(
                    selected = uiState.appsLabelFilter == AppLabel.INTENTIONAL,
                    onClick = { onLabelFilterChange(AppLabel.INTENTIONAL) },
                    label = { Text("Intentional") },
                )
            }
        }

        if (uiState.filteredAppsList.isEmpty()) {
            item {
                TimebackCard {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = if (uiState.hasUsageAccess) "No apps observed for this filter" else "Waiting for usage data",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (uiState.hasUsageAccess) {
                                "Try switching the date range or clearing your search."
                            } else {
                                "Connect Usage Access from Today or Settings to inspect observed apps, or configure App Lock anytime."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(uiState.filteredAppsList, key = { it.packageName }) { app ->
                val isLocked = SocialLockEngine.isPackageSelectedForLock(app.packageName, uiState.socialLockConfig)
                TimebackCard(
                    cornerRadius = 18.dp,
                    onClick = { onAppClick(app.packageName) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                AppLabelBadge(
                                    label = app.appLabel,
                                    modifier = Modifier.clickable { classifyingApp = app },
                                )
                                if (isLocked) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(999.dp),
                                    ) {
                                        Text(
                                            text = "Locked",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = "${app.visitCount} ${if (app.visitCount == 1) "visit" else "visits"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = TimeFormatting.formatDurationFromMs(app.totalMs),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            CompactPillButton(
                                text = "Label",
                                onClick = { classifyingApp = app },
                            )
                        }
                    }
                }
            }
        }
    }

    classifyingApp?.let { app ->
        ClassifyAppDialog(
            appName = app.displayName,
            currentLabel = app.appLabel,
            onDismiss = { classifyingApp = null },
            onConfirm = { newLabel, updateRetained ->
                onClassifyApp(app.packageName, app.displayName, newLabel, updateRetained)
                classifyingApp = null
            },
        )
    }
}
