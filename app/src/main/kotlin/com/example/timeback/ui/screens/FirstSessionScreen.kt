package com.example.timeback.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.timeback.ui.components.IconBadge
import com.example.timeback.ui.components.TimebackCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FirstSessionScreen(
    hasUsageAccess: Boolean,
    installedUserApps: List<Pair<String, String>>,
    onOpenUsageAccessSettings: () -> Unit,
    onContinueWithoutUsageAccess: () -> Unit,
    onCompleteSetup: (selectedDistractionPackages: Set<String>, budgetMinutes: Int?) -> Unit,
    onSkipSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var step by remember(hasUsageAccess) {
        mutableStateOf(if (hasUsageAccess) 2 else 1)
    }
    val selectedPackages = remember { mutableStateListOf<String>() }
    var search by remember { mutableStateOf("") }
    // Preset choices: null = no goal, 30 / 60 / 90 = preset min/day, -1 = custom
    var selectedBudgetMode by remember { mutableStateOf<Int?>(null) }
    var customBudgetText by remember { mutableStateOf("") }

    Surface(
        modifier = modifier.fillMaxSize().safeDrawingPadding(),
        color = MaterialTheme.colorScheme.background,
    ) {
        if (step == 1 && !hasUsageAccess) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        IconBadge(
                            icon = Icons.Outlined.Timer,
                            size = 44.dp,
                        )
                        Column {
                            Text(
                                text = "TIMEBACK",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Local screen time & app lock",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = "See where your phone time went — and take it back.",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        text = "To track foreground app sessions automatically on your device, Timeback needs Android Usage Access.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    InfoBulletCard(
                        icon = Icons.Outlined.QueryStats,
                        title = "What Usage Access reveals",
                        body = "Only which app was on screen while your phone was unlocked, with start and end timestamps.",
                    )
                    InfoBulletCard(
                        icon = Icons.Outlined.Shield,
                        title = "What Timeback never reads",
                        body = "No screen contents, URLs, search terms, or messages. Everything stays offline on your device.",
                    )
                    InfoBulletCard(
                        icon = Icons.Outlined.Lock,
                        title = "Built-in Social App Lock",
                        body = "Pair tracking with 5–10 min/hr shared limits, Chrome web redirects, and mindful sentence unlocks.",
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onOpenUsageAccessSettings,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        Text("Grant Usage Access")
                    }
                    OutlinedButton(
                        onClick = onContinueWithoutUsageAccess,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        Text("Set up later")
                    }
                }
            }
        } else {
            val filteredApps = remember(installedUserApps, search) {
                val q = search.trim().lowercase()
                installedUserApps.filter { (_, name) ->
                    q.isEmpty() || name.lowercase().contains(q)
                }
            }
            val parsedBudget = when (selectedBudgetMode) {
                null -> null
                -1 -> customBudgetText.toIntOrNull()?.takeIf { it in 1..1440 }
                else -> selectedBudgetMode
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Usage Access connected",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Set your daily goal & distracting apps",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(10.dp))

                TimebackCard(cornerRadius = 18.dp) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Daily limit across distracting apps",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = "Optional",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                        Text(
                            text = "Total time you want to stay under per day for the apps you check below (tracks your progress without blocking).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val chips = listOf(
                                null to "No limit",
                                30 to "30 min",
                                60 to "60 min",
                                90 to "90 min",
                                -1 to "Custom",
                            )
                            chips.forEach { (mode, label) ->
                                FilterChip(
                                    selected = selectedBudgetMode == mode,
                                    onClick = { selectedBudgetMode = mode },
                                    label = { Text(label) },
                                )
                            }
                        }
                        if (selectedBudgetMode == -1) {
                            OutlinedTextField(
                                value = customBudgetText,
                                onValueChange = { input ->
                                    if (input.length <= 4 && input.all { it.isDigit() }) {
                                        customBudgetText = input
                                    }
                                },
                                label = { Text("Minutes per day") },
                                placeholder = { Text("e.g. 45 (or 60 = 1 hour)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Apps you want to spend less time on",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(6.dp))

                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search installed apps") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(filteredApps, key = { it.first }) { (pkg, label) ->
                        val checked = pkg in selectedPackages
                        TimebackCard(
                            cornerRadius = 16.dp,
                            onClick = {
                                if (checked) selectedPackages.remove(pkg) else selectedPackages.add(pkg)
                            },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { isChecked ->
                                        if (isChecked) {
                                            if (pkg !in selectedPackages) selectedPackages.add(pkg)
                                        } else {
                                            selectedPackages.remove(pkg)
                                        }
                                    },
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = pkg,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(
                        onClick = onSkipSetup,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Skip")
                    }
                    Button(
                        onClick = {
                            onCompleteSetup(selectedPackages.toSet(), parsedBudget)
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(2f)
                            .height(48.dp),
                    ) {
                        Text(
                            if (selectedPackages.isEmpty() && parsedBudget == null) {
                                "Continue"
                            } else {
                                "Save & Start"
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoBulletCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
) {
    TimebackCard(cornerRadius = 16.dp) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
