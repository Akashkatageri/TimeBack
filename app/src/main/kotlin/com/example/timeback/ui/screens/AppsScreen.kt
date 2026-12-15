package com.example.timeback.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.timeback.domain.AppLabel
import com.example.timeback.domain.AppPeriodSummary
import com.example.timeback.domain.AppSortOrder
import com.example.timeback.domain.RangeFilter
import com.example.timeback.domain.TimeFormatting
import com.example.timeback.ui.TimebackUiState
import com.example.timeback.ui.components.AppLabelBadge
import com.example.timeback.ui.components.ClassifyAppDialog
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
            Text(
                text = "All apps",
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = "Every observed app in this profile, including brief visits.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Day / Week / Month / Year switch
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val options = listOf(
                    RangeFilter.DAY to "Day",
                    RangeFilter.WEEK to "Week",
                    RangeFilter.MONTH to "Month",
                    RangeFilter.YEAR to "Year",
                )
                options.forEachIndexed { idx, (filter, label) ->
                    SegmentedButton(
                        selected = uiState.appsRangeFilter == filter,
                        onClick = { onSelectRangeFilter(filter) },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = options.size),
                    ) {
                        Text(label, maxLines = 1)
                    }
                }
            }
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
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    ),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = "No apps observed for this filter",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Try switching the date range or clearing your search.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(uiState.filteredAppsList, key = { it.packageName }) { app ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onAppClick(app.packageName) },
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                AppLabelBadge(
                                    label = app.appLabel,
                                    modifier = Modifier.clickable { classifyingApp = app },
                                )
                                Text(
                                    text = "${app.visitCount} ${if (app.visitCount == 1) "visit" else "visits"}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = TimeFormatting.formatDurationFromMs(app.totalMs),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            TextButton(
                                onClick = { classifyingApp = app },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            ) {
                                Text("Label")
                            }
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
