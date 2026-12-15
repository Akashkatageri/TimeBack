package com.example.timeback.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.timeback.domain.RecapKind
import com.example.timeback.domain.RecapStoryPayload
import com.example.timeback.domain.TimeFormatting
import com.example.timeback.share.RecapShareImageGenerator
import com.example.timeback.ui.theme.rememberReducedMotion
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecapStoryScreen(
    recap: RecapStoryPayload,
    initialShowSummary: Boolean,
    onClose: () -> Unit,
    onApplyBudgetGoal: (Int) -> Unit,
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var cardIndex by remember { mutableIntStateOf(0) }
    var isPaused by remember { mutableStateOf(false) }
    var showTextSummary by remember(initialShowSummary) { mutableStateOf(initialShowSummary) }
    var showBusiestBreakdown by remember { mutableStateOf(false) }
    var showSharePreview by remember { mutableStateOf(false) }
    var goalInput by remember(recap.suggestedGoalMinutes) {
        mutableStateOf(recap.suggestedGoalMinutes.toString())
    }
    var goalAppliedConfirmation by remember { mutableStateOf(false) }
    val reducedMotion = rememberReducedMotion()
    val view = LocalView.current
    val darkTheme = isSystemInDarkTheme()

    DisposableEffect(view, showTextSummary, darkTheme) {
        val window = findActivity(view.context)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = showTextSummary && !darkTheme
        onDispose {
            controller?.isAppearanceLightStatusBars = !darkTheme
        }
    }

    val totalCards = 5

    // Auto-advance on cards 0..3 unless paused, reduced motion, or modal open
    LaunchedEffect(cardIndex, isPaused, showTextSummary, showBusiestBreakdown, showSharePreview, reducedMotion) {
        if (!reducedMotion &&
            !isPaused &&
            !showTextSummary &&
            !showBusiestBreakdown &&
            !showSharePreview &&
            recap.hasData &&
            cardIndex < totalCards - 1
        ) {
            delay(6500L)
            cardIndex = (cardIndex + 1).coerceAtMost(totalCards - 1)
        }
    }

    val gradientColors = listOf(
        Color(0xFF0C1821),
        Color(0xFF103844),
        Color(0xFF162C3B),
    )

    Surface(
        modifier = modifier.fillMaxSize(),
        color = Color(0xFF0C1821),
    ) {
        if (showTextSummary) {
            RecapTextSummaryView(
                recap = recap,
                onBackToCards = { showTextSummary = false },
                onClose = onClose,
                onSharePreview = { showSharePreview = true },
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(gradientColors))
                    .safeDrawingPadding()
                    .pointerInput(cardIndex, recap.hasData) {
                        detectTapGestures { offset ->
                            if (!recap.hasData) return@detectTapGestures
                            val tapLeft = offset.x < size.width * 0.32f
                            val tapRight = offset.x > size.width * 0.38f
                            if (tapLeft && cardIndex > 0) {
                                cardIndex--
                            } else if (tapRight && cardIndex < totalCards - 1) {
                                cardIndex++
                            }
                        }
                    }
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Progress indicator bars
                    if (recap.hasData) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            repeat(totalCards) { idx ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(
                                            if (idx <= cardIndex) Color.White else Color.White.copy(alpha = 0.28f)
                                        ),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    // Top controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = recap.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = recap.coverageLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.78f),
                            )
                        }
                        if (recap.hasData) {
                            IconButton(onClick = { isPaused = !isPaused }) {
                                Icon(
                                    imageVector = if (isPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                    contentDescription = if (isPaused) "Resume story" else "Pause story",
                                    tint = Color.White,
                                )
                            }
                            TextButton(onClick = { showTextSummary = true }) {
                                Text("Summary", color = Color(0xFF9BE7F2))
                            }
                        }
                        IconButton(onClick = onClose) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Close story",
                                tint = Color.White,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    if (!recap.hasData) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = 32.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = recap.openingHeadline,
                                style = MaterialTheme.typography.headlineMedium,
                                color = Color.White,
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = recap.distractionHeadline,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White.copy(alpha = 0.8f),
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            Button(onClick = onOpenSetup) {
                                Text("Set up tracking")
                            }
                        }
                    } else {
                        // Active story card content
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            when (cardIndex) {
                                0 -> StoryCard1Opening(recap)
                                1 -> StoryCard2Distractions(recap)
                                2 -> StoryCard3BusiestHour(
                                    recap = recap,
                                    onInspectBreakdown = {
                                        isPaused = true
                                        showBusiestBreakdown = true
                                    },
                                )
                                3 -> StoryCard4Comparison(recap)
                                4 -> StoryCard5GoalAndShare(
                                    recap = recap,
                                    goalInput = goalInput,
                                    goalApplied = goalAppliedConfirmation,
                                    onGoalInputChange = { input ->
                                        if (input.length <= 4 && input.all { it.isDigit() }) {
                                            goalInput = input
                                            goalAppliedConfirmation = false
                                        }
                                    },
                                    onApplyGoal = { mins ->
                                        onApplyBudgetGoal(mins)
                                        goalAppliedConfirmation = true
                                    },
                                    onSkip = {
                                        if (showTextSummary) onClose() else onClose()
                                    },
                                    onSharePreview = { showSharePreview = true },
                                )
                            }
                        }

                        // Explicit accessible Back / Next navigation bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                onClick = { if (cardIndex > 0) cardIndex-- },
                                enabled = cardIndex > 0,
                            ) {
                                Text(
                                    "Back",
                                    color = if (cardIndex > 0) Color.White else Color.White.copy(alpha = 0.35f),
                                )
                            }
                            Text(
                                text = "${cardIndex + 1} / $totalCards",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White.copy(alpha = 0.72f),
                            )
                            if (cardIndex < totalCards - 1) {
                                TextButton(onClick = { cardIndex++ }) {
                                    Text("Next", color = Color(0xFF9BE7F2))
                                }
                            } else {
                                TextButton(onClick = onClose) {
                                    Text("Done", color = Color(0xFF9BE7F2))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBusiestBreakdown) {
        ModalBottomSheet(onDismissRequest = { showBusiestBreakdown = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Daily breakdown · ${recap.busiestHourLabel}",
                    style = MaterialTheme.typography.titleLarge,
                )
                if (recap.busiestHourDailyBreakdown.isEmpty()) {
                    Text(
                        text = "No daily entries recorded for this hour.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.height(320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(recap.busiestHourDailyBreakdown, key = { it.date }) { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(item.date, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    TimeFormatting.formatDurationFromMs(item.durationMs),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showSharePreview) {
        RecapSharePreviewSheet(
            recap = recap,
            onDismiss = { showSharePreview = false },
        )
    }
}

@Composable
private fun StoryCard1Opening(recap: RecapStoryPayload) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
    ) {
        if (recap.kind == RecapKind.ANNUAL) {
            Surface(
                color = Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(999.dp),
            ) {
                Text(
                    text = "${recap.periodStartDate} – ${recap.periodEndDate}",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF9BE7F2),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
        Text(
            text = TimeFormatting.formatHoursDecimalOrWhole(recap.totalMs),
            style = MaterialTheme.typography.displaySmall.copy(
                fontSize = MaterialTheme.typography.displaySmall.fontSize * 1.35f,
            ),
            color = Color.White,
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = recap.openingHeadline,
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "That equals ${recap.equivalentFullDaysText} across ${recap.trackedDaysCount} tracked days.",
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.85f),
        )
    }
}

@Composable
private fun StoryCard2Distractions(recap: RecapStoryPayload) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
    ) {
        if (recap.hasClassifications) {
            Text(
                text = "${recap.distractionSharePercent}%",
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = MaterialTheme.typography.displaySmall.fontSize * 1.4f,
                ),
                color = Color(0xFFFFA98D),
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(10.dp))
        }
        Text(
            text = recap.distractionHeadline,
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
        )
        Spacer(modifier = Modifier.height(20.dp))
        recap.topThreeApps.forEach { app ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp),
                color = Color.White.copy(alpha = 0.12f),
                shape = RoundedCornerShape(14.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "#${app.rank}",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFF9BE7F2),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(32.dp),
                    )
                    Text(
                        text = app.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${TimeFormatting.formatDurationFromMs(app.durationMs)} (${app.sharePercent}%)",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White.copy(alpha = 0.9f),
                    )
                }
            }
        }
    }
}

@Composable
private fun StoryCard3BusiestHour(
    recap: RecapStoryPayload,
    onInspectBreakdown: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = recap.busiestHourLabel.ifBlank { "No peak hour" },
            style = MaterialTheme.typography.displaySmall,
            color = Color(0xFF9BE7F2),
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = recap.busiestHourHeadline,
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "${TimeFormatting.formatDurationFromMs(recap.busiestHourDurationMs)} accumulated in this hour window.",
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.85f),
        )
        Spacer(modifier = Modifier.height(20.dp))
        if (recap.busiestHourDailyBreakdown.isNotEmpty()) {
            OutlinedButton(
                onClick = onInspectBreakdown,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
            ) {
                Text("Tap to see daily breakdown")
            }
        }
    }
}

@Composable
private fun StoryCard4Comparison(recap: RecapStoryPayload) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = recap.comparisonHeadline ?: "Period summary",
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
            fontWeight = FontWeight.Bold,
        )
        recap.comparisonDetail?.let { detail ->
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White.copy(alpha = 0.82f),
            )
        }

        if (recap.monthlyBreakdown.isNotEmpty()) {
            Spacer(modifier = Modifier.height(20.dp))
            val maxAvg = (recap.monthlyBreakdown.maxOfOrNull { it.dailyAverageMinutes } ?: 1L).coerceAtLeast(1L)
            Surface(
                color = Color.White.copy(alpha = 0.1f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Month-by-month daily average",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFF9BE7F2),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp),
                    ) {
                        val count = recap.monthlyBreakdown.size
                        val slot = size.width / count.coerceAtLeast(1)
                        val barW = slot * 0.62f
                        recap.monthlyBreakdown.forEachIndexed { idx, pt ->
                            val isLowest = pt.label == recap.lowestCompleteMonthLabel
                            val frac = (pt.dailyAverageMinutes.toFloat() / maxAvg.toFloat()).coerceIn(0.05f, 1f)
                            val h = size.height * frac
                            drawRect(
                                color = if (isLowest) Color(0xFF7BD8AA) else Color(0xFF9BE7F2).copy(alpha = 0.8f),
                                topLeft = Offset(idx * slot + (slot - barW) / 2f, size.height - h),
                                size = Size(barW, h),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        recap.monthlyBreakdown.forEach { pt ->
                            Text(
                                text = pt.label.take(1),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.78f),
                            )
                        }
                    }
                    recap.lowestCompleteMonthLabel?.let { lowLabel ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Lowest complete month: $lowLabel (${recap.lowestCompleteMonthDailyAvgMin} min/day)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF7BD8AA),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StoryCard5GoalAndShare(
    recap: RecapStoryPayload,
    goalInput: String,
    goalApplied: Boolean,
    onGoalInputChange: (String) -> Unit,
    onApplyGoal: (Int) -> Unit,
    onSkip: () -> Unit,
    onSharePreview: () -> Unit,
) {
    val parsed = goalInput.toIntOrNull()
    val valid = parsed != null && parsed in 1..1440

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = recap.goalHeadline,
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Edit your daily distraction budget below. Nothing changes until you tap Apply goal.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.82f),
        )
        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = goalInput,
            onValueChange = onGoalInputChange,
            label = { Text("Daily budget (1–1440 min)", color = Color.White.copy(alpha = 0.8f)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0xFF9BE7F2),
                unfocusedBorderColor = Color.White.copy(alpha = 0.5f),
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onSkip,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                modifier = Modifier.weight(1f),
            ) {
                Text("Skip")
            }
            Button(
                onClick = { if (valid) onApplyGoal(parsed) },
                enabled = valid,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (goalApplied) "Applied ✓" else "Apply goal")
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        OutlinedButton(
            onClick = onSharePreview,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF9BE7F2)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Outlined.Share, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Preview & share portrait card")
        }
    }
}

@Composable
private fun RecapTextSummaryView(
    recap: RecapStoryPayload,
    onBackToCards: () -> Unit,
    onClose: () -> Unit,
    onSharePreview: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .padding(20.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Description, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "${recap.title} · Text summary",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Outlined.Close, contentDescription = "Close")
            }
        }
        Text(
            text = "${recap.periodLabel} (${recap.coverageLabel})",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(recap.openingHeadline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Equivalent to ${recap.equivalentFullDaysText} (${recap.trackedDaysCount} days tracked).")
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(recap.distractionHeadline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                recap.topThreeApps.forEach { app ->
                    Text("${app.rank}. ${app.displayName}: ${TimeFormatting.formatDurationFromMs(app.durationMs)} (${app.sharePercent}%)")
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(recap.busiestHourHeadline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                recap.comparisonHeadline?.let { Text(it) }
                recap.comparisonDetail?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onBackToCards, modifier = Modifier.weight(1f)) {
                Text("Play cards")
            }
            Button(onClick = onSharePreview, modifier = Modifier.weight(1f)) {
                Text("Share preview")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecapSharePreviewSheet(
    recap: RecapStoryPayload,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var hideAppNames by remember { mutableStateOf(true) } // Hidden by default per spec!
    val previewBitmap: Bitmap = remember(recap, hideAppNames) {
        RecapShareImageGenerator.renderBitmap(recap, hideAppNames)
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Share preview",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Hide app names", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "On by default so app names stay private.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = hideAppNames,
                    onCheckedChange = { hideAppNames = it },
                )
            }
            Image(
                bitmap = previewBitmap.asImageBitmap(),
                contentDescription = "Preview of generated portrait share card",
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .aspectRatio(9f / 16f)
                    .clip(RoundedCornerShape(16.dp)),
            )
            Button(
                onClick = {
                    val uri = RecapShareImageGenerator.saveShareImageUri(context, recap, hideAppNames)
                    val chooser = RecapShareImageGenerator.buildShareChooserIntent(context, uri, recap.title)
                    context.startActivity(chooser)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.Share, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Share image")
            }
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

private tailrec fun findActivity(context: Context): Activity? = when (context) {
    is Activity -> context
    is ContextWrapper -> findActivity(context.baseContext)
    else -> null
}
