package com.example.timeback.ui.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.TimerOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.timeback.domain.RollingQuotaResult
import com.example.timeback.domain.SessionDurationOption
import com.example.timeback.domain.SocialLockEngine
import com.example.timeback.domain.SocialLockPolicy
import com.example.timeback.domain.TimeFormatting
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class GateLaunchMode {
    PROMPT,
    TIME_UP,
    QUOTA_EXHAUSTED,
}

enum class GateUiStep {
    INTERVENTION_PROMPT,
    MINDFUL_WAIT,
    PASSWORD_AND_BUDGET,
    QUOTA_LOCKED,
}

/**
 * Blocks the standard copy/paste floating action bar inside manual long-password fields.
 */
object DisabledTextToolbar : TextToolbar {
    override val status: TextToolbarStatus = TextToolbarStatus.Hidden

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) = Unit

    override fun hide() = Unit
}

@Composable
fun ManualPasswordTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    errorMessage: String? = null,
    onPasteAttempted: (String) -> Unit = {},
) {
    var showChars by remember { mutableStateOf(false) }

    CompositionLocalProvider(LocalTextToolbar provides DisabledTextToolbar) {
        OutlinedTextField(
            value = value,
            onValueChange = { incoming ->
                if (incoming.length - value.length > 3) {
                    onPasteAttempted("Pasting is disabled. Type your long password manually.")
                } else {
                    onValueChange(incoming)
                }
            },
            label = { Text(label) },
            supportingText = {
                val text = errorMessage
                    ?: "Type manually (${value.length}/${SocialLockPolicy.MIN_PASSWORD_LENGTH}+ chars · no biometrics or paste)"
                Text(text)
            },
            isError = errorMessage != null,
            singleLine = true,
            visualTransformation = if (showChars) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
            ),
            trailingIcon = {
                TextButton(onClick = { showChars = !showChars }) {
                    Text(if (showChars) "Hide" else "Show")
                }
            },
            modifier = modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppLockGateScreen(
    displayName: String,
    targetKey: String,
    isFromChrome: Boolean,
    chromeGuardEnabled: Boolean,
    launchMode: GateLaunchMode,
    quota: RollingQuotaResult,
    onVerifyPassword: (String) -> Boolean,
    onOpenInChrome: () -> Unit,
    onLeaveToHome: () -> Unit,
    onConfirmUnlock: (requestedMinutes: Int) -> Unit,
    mindfulWaitSeconds: Int = SocialLockPolicy.MINDFUL_WAIT_SECONDS,
    modifier: Modifier = Modifier,
) {
    val hasChromeFallback = !isFromChrome && SocialLockPolicy.chromeFallbackUrlFor(targetKey) != null
    val initialStep = when {
        launchMode != GateLaunchMode.PROMPT || !quota.hasAtLeastOneMinuteLeft -> GateUiStep.QUOTA_LOCKED
        else -> GateUiStep.INTERVENTION_PROMPT
    }

    var step by remember(launchMode, quota.hasAtLeastOneMinuteLeft) { mutableStateOf(initialStep) }
    var waitRemaining by remember(step) { mutableIntStateOf(mindfulWaitSeconds.coerceAtLeast(0)) }
    var passwordInput by remember { mutableStateOf("") }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var passwordVerified by remember { mutableStateOf(false) }
    var selectedDuration by remember { mutableStateOf<SessionDurationOption?>(null) }

    val availableDurations = remember(quota.remainingMs, quota.capMinutes) {
        SocialLockEngine.allowedSessionDurations(quota.remainingMs, quota.capMinutes)
    }

    if (step == GateUiStep.MINDFUL_WAIT) {
        LaunchedEffect(step) {
            while (waitRemaining > 0) {
                delay(1_000L)
                waitRemaining -= 1
            }
            step = GateUiStep.PASSWORD_AND_BUDGET
        }
    }

    val remainingMin = TimeFormatting.roundMsToMinutes(quota.remainingMs)
    val usedMin = TimeFormatting.roundMsToMinutes(quota.usedMs)
    val refillText = remember(quota.nextRefillAtMs, quota.nextRefillDelayMs) {
        val nextMs = quota.nextRefillAtMs
        if (nextMs == null) {
            null
        } else {
            val mins = ((quota.nextRefillDelayMs + 59_999L) / 60_000L).coerceAtLeast(1L)
            val timeStr = Instant.ofEpochMilli(nextMs)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("h:mm a"))
            "Next minute unlocks in $mins min (at $timeStr)"
        }
    }

    Scaffold(modifier = modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val headerIcon = when (step) {
                GateUiStep.MINDFUL_WAIT -> Icons.Outlined.HourglassBottom
                GateUiStep.QUOTA_LOCKED -> Icons.Outlined.TimerOff
                else -> Icons.Outlined.Lock
            }
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(64.dp),
            ) {
                Icon(
                    imageVector = headerIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(16.dp),
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            when (step) {
                GateUiStep.INTERVENTION_PROMPT -> {
                    Text(
                        text = if (isFromChrome) {
                            "$displayName is paused"
                        } else {
                            "Please open your account in Chrome to use $displayName"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (isFromChrome) {
                            "Social sites share your ${quota.capMinutes} min/hr pool while normal Chrome browsing stays open."
                        } else {
                            "Using Chrome web breaks infinite-scroll muscle memory. You have $remainingMin min left of your shared ${quota.capMinutes} min/hr limit."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    QuotaStatusPill(usedMin = usedMin, capMinutes = quota.capMinutes, remainingMin = remainingMin)
                    Spacer(modifier = Modifier.height(22.dp))

                    if (hasChromeFallback) {
                        Button(
                            onClick = onOpenInChrome,
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(vertical = 14.dp),
                        ) {
                            Icon(Icons.Outlined.OpenInBrowser, contentDescription = null)
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("Open in Chrome")
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    OutlinedButton(
                        onClick = onLeaveToHome,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 14.dp),
                    ) {
                        Text("Leave & stay focused")
                    }

                    if (quota.hasAtLeastOneMinuteLeft) {
                        Spacer(modifier = Modifier.height(12.dp))
                        TextButton(
                            onClick = {
                                if (mindfulWaitSeconds <= 0) {
                                    step = GateUiStep.PASSWORD_AND_BUDGET
                                } else {
                                    waitRemaining = mindfulWaitSeconds
                                    step = GateUiStep.MINDFUL_WAIT
                                }
                            },
                            modifier = Modifier.testTag("unlock_with_password_btn"),
                        ) {
                            Text("Unlock anyway (requires long password)")
                        }
                    }
                }

                GateUiStep.MINDFUL_WAIT -> {
                    Text(
                        text = "Take a breath ($waitRemaining s)",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Pause before typing your password. Is this intentional, or can Chrome handle what you came to check?",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    val progress = 1f - (waitRemaining.toFloat() / mindfulWaitSeconds.coerceAtLeast(1).toFloat())
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(22.dp))

                    if (hasChromeFallback) {
                        Button(
                            onClick = onOpenInChrome,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Open in Chrome instead")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    OutlinedButton(
                        onClick = onLeaveToHome,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Leave & stay focused")
                    }
                }

                GateUiStep.PASSWORD_AND_BUDGET -> {
                    Text(
                        text = "Unlock $displayName",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Long password required (biometrics and clipboard paste disabled).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    QuotaStatusPill(usedMin = usedMin, capMinutes = quota.capMinutes, remainingMin = remainingMin)
                    Spacer(modifier = Modifier.height(16.dp))

                    if (!passwordVerified) {
                        ManualPasswordTextField(
                            value = passwordInput,
                            onValueChange = {
                                passwordInput = it
                                passwordError = null
                            },
                            label = "Enter long password",
                            errorMessage = passwordError,
                            onPasteAttempted = { msg -> passwordError = msg },
                            modifier = Modifier.testTag("gate_password_field"),
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = {
                                if (onVerifyPassword(passwordInput)) {
                                    passwordVerified = true
                                    passwordInput = ""
                                    passwordError = null
                                } else {
                                    passwordError = "Incorrect password. Try again manually."
                                }
                            },
                            enabled = passwordInput.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("verify_gate_password_btn"),
                        ) {
                            Text("Verify password")
                        }
                    } else {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            ),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "Select session time (required)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "$displayName will close automatically when this timer or your ${quota.capMinutes} min/hr pool hits 0.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    availableDurations.forEach { option ->
                                        val isSelected = selectedDuration?.requestedMinutes == option.requestedMinutes
                                        FilterChip(
                                            selected = isSelected,
                                            onClick = { selectedDuration = option },
                                            label = { Text(option.label) },
                                            modifier = Modifier.testTag("duration_option_${option.requestedMinutes}"),
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = {
                                selectedDuration?.let { chosen ->
                                    onConfirmUnlock(chosen.requestedMinutes)
                                }
                            },
                            enabled = selectedDuration != null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("enter_locked_app_btn"),
                            contentPadding = PaddingValues(vertical = 14.dp),
                        ) {
                            Text(
                                selectedDuration?.let { "Open $displayName (${it.label})" }
                                    ?: "Choose 2m / 5m / 10m to continue"
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onLeaveToHome,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Cancel & stay focused")
                    }
                }

                GateUiStep.QUOTA_LOCKED -> {
                    val isTimeUp = launchMode == GateLaunchMode.TIME_UP
                    Text(
                        text = if (isTimeUp) {
                            "Time's up — $displayName closed"
                        } else {
                            "Hourly social limit reached"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (isTimeUp && quota.hasAtLeastOneMinuteLeft) {
                            "Your selected session ended automatically. You still have $remainingMin min in your rolling hourly budget."
                        } else {
                            refillText ?: "You've used your ${quota.capMinutes} min shared limit for the past 60 minutes."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    QuotaStatusPill(usedMin = usedMin, capMinutes = quota.capMinutes, remainingMin = remainingMin)
                    Spacer(modifier = Modifier.height(22.dp))

                    if (hasChromeFallback && !chromeGuardEnabled) {
                        Button(
                            onClick = onOpenInChrome,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Please open your account in Chrome")
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    } else if (chromeGuardEnabled && !quota.hasAtLeastOneMinuteLeft) {
                        Text(
                            text = "Normal Chrome browsing stays open; social sites wait until your rolling quota refills.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    Button(
                        onClick = onLeaveToHome,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 14.dp),
                    ) {
                        Text("Back to Home")
                    }
                }
            }
        }
    }
}

@Composable
private fun QuotaStatusPill(
    usedMin: Long,
    capMinutes: Int,
    remainingMin: Long,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            text = "Rolling hour: ${usedMin}m used · ${remainingMin}m / ${capMinutes}m left",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}
