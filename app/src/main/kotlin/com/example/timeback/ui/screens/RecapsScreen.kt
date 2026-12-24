package com.example.timeback.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.timeback.domain.RecapKind
import com.example.timeback.domain.RecapStoryPayload
import com.example.timeback.domain.TimeFormatting
import com.example.timeback.ui.TimebackUiState
import com.example.timeback.ui.components.IconBadge
import com.example.timeback.ui.components.TimebackCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecapsScreen(
    uiState: TimebackUiState,
    onOpenStory: (RecapStoryPayload, startInSummary: Boolean) -> Unit,
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (onBack != null) {
                TopAppBar(
                    title = { Text("Recaps") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (onBack == null) {
                item {
                    Text(
                        text = "Recaps",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                }
            }
            item {
                Text(
                    text = "Monthly stories close at midnight after the month ends. Annual editions release on the first Wednesday of December.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

        // In-progress month preview (so user can inspect partial current month anytime)
        uiState.inProgressMonthlyPreview?.let { currentPreview ->
            item {
                RecapEditionCard(
                    recap = currentPreview,
                    eyebrow = "IN PROGRESS · PREVIEW",
                    onPlayStory = { onOpenStory(currentPreview, false) },
                    onOpenSummary = { onOpenStory(currentPreview, true) },
                    onSetupClick = onOpenSetup,
                )
            }
        }

        if (uiState.savedRecaps.isEmpty()) {
            item {
                TimebackCard {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconBadge(
                            icon = Icons.Outlined.AutoStories,
                            size = 42.dp,
                        )
                        Text(
                            text = "No closed stories archived yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Your first saved monthly recap will publish automatically on the first sync after the month closes.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!uiState.hasUsageAccess) {
                            OutlinedButton(onClick = onOpenSetup) {
                                Text("Connect Usage Access")
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Text(
                    text = "Saved archive",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            items(uiState.savedRecaps, key = { it.editionKey }) { recap ->
                val eyebrow = if (recap.kind == RecapKind.ANNUAL) "ANNUAL EDITION" else "MONTHLY EDITION"
                RecapEditionCard(
                    recap = recap,
                    eyebrow = eyebrow,
                    onPlayStory = { onOpenStory(recap, false) },
                    onOpenSummary = { onOpenStory(recap, true) },
                    onSetupClick = onOpenSetup,
                )
            }
        }
    }
    }
}

@Composable
private fun RecapEditionCard(
    recap: RecapStoryPayload,
    eyebrow: String,
    onPlayStory: () -> Unit,
    onOpenSummary: () -> Unit,
    onSetupClick: () -> Unit,
) {
    TimebackCard {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = eyebrow,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = if (recap.isComplete) "Complete" else "Partial",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            Text(
                text = recap.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = recap.periodLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = recap.coverageLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (!recap.hasData) {
                Text(
                    text = "No usage data recorded in this period.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = onSetupClick) {
                    Text("Set up Usage Access")
                }
            } else {
                Text(
                    text = buildString {
                        append(TimeFormatting.formatHoursDecimalOrWhole(recap.totalMs))
                        append(" total")
                        if (recap.hasClassifications) {
                            append(" · ")
                            append(TimeFormatting.formatHoursDecimalOrWhole(recap.distractionMs))
                            append(" distractions (${recap.distractionSharePercent}%)")
                        }
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onPlayStory,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Play story")
                    }
                    OutlinedButton(
                        onClick = onOpenSummary,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.Description, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Summary")
                    }
                }
            }
        }
    }
}
