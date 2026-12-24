package com.example.timeback.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.timeback.domain.AppLabel
import com.example.timeback.domain.HourBucket
import com.example.timeback.domain.TimeFormatting
import com.example.timeback.ui.theme.distractionColor
import com.example.timeback.ui.theme.intentionalColor
import com.example.timeback.ui.theme.rememberReducedMotion
import com.example.timeback.ui.theme.unclassifiedColor
import java.text.DateFormat
import java.util.Date

@Composable
fun TimebackCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    cornerRadius: Dp = 20.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val baseModifier = if (onClick != null) {
        modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
    } else {
        modifier.fillMaxWidth()
    }
    Surface(
        modifier = baseModifier,
        shape = shape,
        color = containerColor,
        border = BorderStroke(0.75.dp, borderColor),
    ) {
        Column(content = content)
    }
}

@Composable
fun CompactPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    enabled: Boolean = true,
) {
    val container = when {
        !enabled -> MaterialTheme.colorScheme.surfaceContainer
        emphasized -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentCol = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        emphasized -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = container,
        contentColor = contentCol,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun PillSegmentOptionRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    testTags: List<String> = emptyList(),
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            labels.forEachIndexed { index, label ->
                val active = index == selectedIndex
                val tag = testTags.getOrNull(index)
                Surface(
                    selected = active,
                    onClick = { onSelect(index) },
                    shape = RoundedCornerShape(11.dp),
                    color = if (active) MaterialTheme.colorScheme.surface else Color.Transparent,
                    shadowElevation = if (active) 0.5.dp else 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .let { base -> if (tag != null) base.testTag(tag) else base },
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun IconBadge(
    icon: ImageVector,
    tint: Color = MaterialTheme.colorScheme.primary,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(size * 0.54f),
            )
        }
    }
}

@Composable
fun AppLabelBadge(
    label: AppLabel,
    modifier: Modifier = Modifier,
) {
    val (text, color) = when (label) {
        AppLabel.DISTRACTION -> "Distraction" to distractionColor()
        AppLabel.INTENTIONAL -> "Intentional" to intentionalColor()
        AppLabel.UNCLASSIFIED -> "Unclassified" to unclassifiedColor()
    }
    Surface(
        modifier = modifier,
        color = color.copy(alpha = 0.14f),
        contentColor = color,
        shape = RoundedCornerShape(999.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            maxLines = 1,
        )
    }
}

@Composable
fun BudgetProgressRing(
    progress: Float,
    isOverBudget: Boolean,
    centerTitle: String,
    centerSubtitle: String,
    modifier: Modifier = Modifier,
    size: Dp = 112.dp,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    activeColor: Color = if (isOverBudget) distractionColor() else MaterialTheme.colorScheme.primary,
    titleColor: Color = if (isOverBudget) distractionColor() else MaterialTheme.colorScheme.onSurface,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val reducedMotion = rememberReducedMotion()
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 500),
        label = "budgetRing",
    )

    Box(
        modifier = modifier
            .size(size)
            .semantics(mergeDescendants = true) {
                contentDescription = "$centerTitle, $centerSubtitle"
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val strokePx = 11.dp.toPx()
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokePx),
            )
            if (animatedProgress > 0f) {
                drawArc(
                    color = activeColor,
                    startAngle = -90f,
                    sweepAngle = animatedProgress * 360f,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = centerTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = titleColor,
                maxLines = 1,
            )
            Text(
                text = centerSubtitle,
                style = MaterialTheme.typography.labelSmall,
                color = subtitleColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun HourlyUsageChart(
    buckets: List<HourBucket>,
    selectedHour: Int?,
    onHourTap: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val maxMs = (buckets.maxOfOrNull { it.totalMs } ?: 0L).coerceAtLeast(60_000L)
    val distColor = distractionColor()
    val intColor = intentionalColor()
    val uncColor = unclassifiedColor()
    val selectedBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)

    val peak = buckets.maxByOrNull { it.totalMs }
    val chartSummary = if (peak == null || peak.totalMs == 0L) {
        "No hourly foreground activity recorded in this view yet."
    } else {
        val window = TimeFormatting.formatHourWindow(peak.hour)
        "Peak hour: $window (${TimeFormatting.formatDurationFromMs(peak.totalMs)} total, ${TimeFormatting.formatDurationFromMs(peak.distractionMs)} distraction). Tap any bar to inspect sessions."
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            buckets.forEach { bucket ->
                val hour = bucket.hour
                val isSelected = selectedHour == hour
                val label = "${TimeFormatting.formatHourWindow(hour)}: ${TimeFormatting.formatDurationFromMs(bucket.totalMs)}"
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(126.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isSelected) selectedBg else Color.Transparent)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "Inspect hour $hour sessions",
                        ) { onHourTap(hour) }
                        .semantics { contentDescription = label },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(116.dp)
                            .padding(horizontal = 1.dp, vertical = 2.dp),
                    ) {
                        val barWidth = size.width
                        val totalH = size.height
                        // Subtle midpoint guide line
                        drawLine(
                            color = uncColor.copy(alpha = 0.14f),
                            start = Offset(0f, totalH * 0.5f),
                            end = Offset(barWidth, totalH * 0.5f),
                            strokeWidth = 1f,
                        )
                        if (bucket.totalMs <= 0L) {
                            drawRoundRect(
                                color = uncColor.copy(alpha = 0.2f),
                                topLeft = Offset(0f, totalH - 3.dp.toPx()),
                                size = Size(barWidth, 3.dp.toPx()),
                                cornerRadius = CornerRadius(4f, 4f),
                            )
                        } else {
                            var bottomY = totalH
                            val segments = listOf(
                                bucket.distractionMs to distColor,
                                bucket.unclassifiedMs to uncColor,
                                bucket.intentionalMs to intColor,
                            )
                            for ((ms, color) in segments) {
                                if (ms <= 0L) continue
                                val h = ((ms.toFloat() / maxMs.toFloat()) * totalH).coerceAtLeast(3.dp.toPx())
                                val topY = (bottomY - h).coerceAtLeast(0f)
                                drawRoundRect(
                                    color = color,
                                    topLeft = Offset(0f, topY),
                                    size = Size(barWidth, (bottomY - topY).coerceAtLeast(2f)),
                                    cornerRadius = CornerRadius(6f, 6f),
                                )
                                bottomY = topY
                            }
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf("12a", "6a", "12p", "6p", "11p").forEach { tick ->
                Text(
                    text = tick,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LegendDot(color = distColor, label = "Distraction")
            LegendDot(color = uncColor, label = "Unclassified")
            LegendDot(color = intColor, label = "Intentional")
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = chartSummary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun StatusBannerCard(
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    isWarning: Boolean = false,
    isPaused: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val containerColor = when {
        isWarning -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
        isPaused -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
        else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
    }
    val contentColor = when {
        isWarning -> MaterialTheme.colorScheme.onErrorContainer
        isPaused -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    val borderColor = when {
        isWarning -> MaterialTheme.colorScheme.error.copy(alpha = 0.25f)
        isPaused -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
    }
    val icon = when {
        isWarning -> Icons.Outlined.WarningAmber
        isPaused -> Icons.Outlined.PauseCircle
        else -> Icons.Outlined.Info
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(36.dp),
                shape = RoundedCornerShape(10.dp),
                color = contentColor.copy(alpha = 0.1f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onAction,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(actionLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun ClassifyAppDialog(
    appName: String,
    currentLabel: AppLabel,
    onDismiss: () -> Unit,
    onConfirm: (newLabel: AppLabel, updateRetainedHistory: Boolean) -> Unit,
) {
    var selectedLabel by remember(currentLabel) { mutableStateOf(currentLabel) }
    var updateRetained by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Classify $appName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Applies to future visits by default.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AppLabel.entries.forEach { label ->
                    val isSelected = selectedLabel == label
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { selectedLabel = label },
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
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
                                    AppLabel.DISTRACTION -> "Counts toward wasted time"
                                    AppLabel.INTENTIONAL -> "Useful / deliberate use"
                                    AppLabel.UNCLASSIFIED -> "Shown separately"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { updateRetained = !updateRetained }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = updateRetained,
                        onCheckedChange = { updateRetained = it },
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Also update retained history (preserves individual session overrides)",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selectedLabel, updateRetained) }) {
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

@Composable
fun BudgetEditDialog(
    currentBudgetMinutes: Int?,
    onDismiss: () -> Unit,
    onSave: (Int?) -> Unit,
) {
    var textValue by remember(currentBudgetMinutes) {
        mutableStateOf(currentBudgetMinutes?.toString() ?: "60")
    }
    val parsed = textValue.toIntOrNull()
    val valid = parsed != null && parsed in 1..1440

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Daily distraction goal") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Set how many total minutes per day you want to stay under across apps marked as Distraction (resets at midnight; never blocks apps).",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 60, 90, 120).forEach { preset ->
                        OutlinedButton(
                            onClick = { textValue = preset.toString() },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("${preset}m", maxLines = 1)
                        }
                    }
                }
                OutlinedTextField(
                    value = textValue,
                    onValueChange = { input ->
                        if (input.length <= 4 && input.all { it.isDigit() }) {
                            textValue = input
                        }
                    },
                    label = { Text("Custom minutes per day") },
                    placeholder = { Text("e.g. 60 (1 hour/day)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = textValue.isNotEmpty() && !valid,
                    supportingText = {
                        if (textValue.isNotEmpty() && !valid) {
                            Text("Enter between 1 and 1,440 minutes")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (valid) onSave(parsed) },
                enabled = valid,
            ) {
                Text("Save goal")
            }
        },
        dismissButton = {
            Row {
                if (currentBudgetMinutes != null) {
                    TextButton(onClick = { onSave(null) }) {
                        Text("Clear")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        },
    )
}

fun formatShortTime(timestampMs: Long): String {
    return DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(timestampMs))
}

fun formatTimeWithSeconds(timestampMs: Long): String {
    return DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(timestampMs))
}
