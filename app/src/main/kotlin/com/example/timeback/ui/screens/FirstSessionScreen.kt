package com.example.timeback.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun FirstSessionScreen(
    hasUsageAccess: Boolean,
    installedUserApps: List<Pair<String, String>>,
    onOpenUsageAccessSettings: () -> Unit,
    onDeclineShowDemo: () -> Unit,
    onCompleteSetup: (selectedDistractionPackages: Set<String>, budgetMinutes: Int?) -> Unit,
    onSkipSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var step by remember(hasUsageAccess) {
        mutableStateOf(if (hasUsageAccess) 2 else 1)
    }
    val selectedPackages = remember { mutableStateListOf<String>() }
    var search by remember { mutableStateOf("") }
    var budgetText by remember { mutableStateOf("") }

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
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Timeback",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "See where your phone time went — and decide what to change.",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        text = "To track foreground app sessions automatically, Timeback needs Android Usage Access.",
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
                        title = "Recording starts from consent",
                        body = "Timeback starts collecting from the moment you grant access. You can pause or delete all history anytime.",
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onOpenUsageAccessSettings,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Grant Usage Access")
                    }
                    OutlinedButton(
                        onClick = onDeclineShowDemo,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Skip for now · View demo")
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
            val parsedBudget = budgetText.toIntOrNull()?.takeIf { it in 1..1440 }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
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
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Choose distracting apps",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = "Optional: mark apps you want to spend less time on, and set a daily budget. You can skip both and classify later.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = budgetText,
                    onValueChange = { input ->
                        if (input.length <= 4 && input.all { it.isDigit() }) {
                            budgetText = input
                        }
                    },
                    label = { Text("Optional daily distraction budget (1–1440 min)") },
                    placeholder = { Text("e.g. 60") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Search installed apps") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(filteredApps, key = { it.first }) { (pkg, label) ->
                        val checked = pkg in selectedPackages
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (checked) selectedPackages.remove(pkg) else selectedPackages.add(pkg)
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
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
                            Spacer(modifier = Modifier.width(8.dp))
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

                Spacer(modifier = Modifier.height(12.dp))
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
                        modifier = Modifier.weight(2f),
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
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        ),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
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
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
