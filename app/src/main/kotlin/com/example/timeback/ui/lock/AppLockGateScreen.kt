package com.example.timeback.ui.lock

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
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
    SENTENCE_AND_BUDGET,
    QUOTA_LOCKED,
}

/**
 * Blocks the standard copy/paste floating action bar so challenge sentences cannot be copied or pasted.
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
fun ChallengeSentenceBox(
    sentence: String,
    typedInput: String,
    modifier: Modifier = Modifier,
) {
    val trimmedTyped = typedInput.trimStart()
    val matchedLen = SocialLockPolicy.matchedPrefixLength(trimmedTyped, sentence)
    val hasTypo = trimmedTyped.length > matchedLen
    val mismatchEnd = trimmedTyped.length.coerceAtMost(sentence.length)

    val primaryColor = MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error
    val remainingColor = MaterialTheme.colorScheme.onSurface

    val annotated = remember(sentence, matchedLen, hasTypo, mismatchEnd, primaryColor, errorColor, remainingColor) {
        buildAnnotatedString {
            if (matchedLen > 0) {
                withStyle(SpanStyle(color = primaryColor, fontWeight = FontWeight.Bold)) {
                    append(sentence.substring(0, matchedLen))
                }
            }
            if (hasTypo && mismatchEnd > matchedLen) {
                withStyle(SpanStyle(color = errorColor, fontWeight = FontWeight.Bold)) {
                    append(sentence.substring(matchedLen, mismatchEnd))
                }
                if (mismatchEnd < sentence.length) {
                    withStyle(SpanStyle(color = remainingColor.copy(alpha = 0.72f))) {
                        append(sentence.substring(mismatchEnd))
                    }
                }
            } else if (matchedLen < sentence.length) {
                withStyle(SpanStyle(color = remainingColor.copy(alpha = 0.72f))) {
                    append(sentence.substring(matchedLen))
                }
            }
        }
    }

    CompositionLocalProvider(LocalTextToolbar provides DisabledTextToolbar) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                1.dp,
                if (hasTypo) errorColor.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant,
            ),
            shape = RoundedCornerShape(18.dp),
            modifier = modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Type this sentence exactly (no pasting):",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = annotated,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.testTag("challenge_sentence_text"),
                )
                val fraction = (matchedLen.toFloat() / sentence.length.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = if (hasTypo) errorColor else primaryColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                )
                Text(
                    text = if (hasTypo) {
                        "Check spelling at character ${matchedLen + 1} (${trimmedTyped.length}/${sentence.length})"
                    } else {
                        "${matchedLen}/${sentence.length} characters matched"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasTypo) errorColor else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun ManualChallengeTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    errorMessage: String? = null,
    onPasteAttempted: (String) -> Unit = {},
) {
    CompositionLocalProvider(LocalTextToolbar provides DisabledTextToolbar) {
        OutlinedTextField(
            value = value,
            onValueChange = { incoming ->
                if (incoming.length - value.length > 2) {
                    onPasteAttempted("Pasting is disabled. Type the sentence character by character.")
                } else {
                    onValueChange(incoming)
                }
            },
            label = { Text(label) },
            supportingText = {
                Text(errorMessage ?: "Pasting and predictive suggestions are disabled.")
            },
            isError = errorMessage != null,
            maxLines = 3,
            visualTransformation = VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
            ),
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
    onOpenInChrome: () -> Unit,
    onLeaveToHome: () -> Unit,
    onConfirmUnlock: (requestedMinutes: Int) -> Unit,
    fullScreenRequired: Boolean = false,
    mindfulWaitSeconds: Int = SocialLockPolicy.MINDFUL_WAIT_SECONDS,
    challengeSentence: String = remember(targetKey, launchMode) {
        SocialLockPolicy.pickChallengeSentence()
    },
    modifier: Modifier = Modifier,
) {
    val hasChromeFallback = !isFromChrome && SocialLockPolicy.chromeFallbackUrlFor(targetKey) != null
    val initialStep = when {
        launchMode != GateLaunchMode.PROMPT || !quota.hasAtLeastOneMinuteLeft -> GateUiStep.QUOTA_LOCKED
        else -> GateUiStep.INTERVENTION_PROMPT
    }

    var step by remember(launchMode, quota.hasAtLeastOneMinuteLeft) { mutableStateOf(initialStep) }
    var waitRemaining by remember(step) { mutableIntStateOf(mindfulWaitSeconds.coerceAtLeast(0)) }
    var typedSentence by remember(challengeSentence) { mutableStateOf("") }
    var sentenceError by remember { mutableStateOf<String?>(null) }
    var sentenceVerified by remember { mutableStateOf(false) }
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
            step = GateUiStep.SENTENCE_AND_BUDGET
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
        val compactForInput = step == GateUiStep.SENTENCE_AND_BUDGET && !sentenceVerified
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(
                    horizontal = 24.dp,
                    vertical = if (compactForInput) 16.dp else 28.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (compactForInput) Arrangement.Top else Arrangement.Center,
        ) {
            val headerIcon = when (step) {
                GateUiStep.MINDFUL_WAIT -> Icons.Outlined.HourglassBottom
                GateUiStep.QUOTA_LOCKED -> Icons.Outlined.TimerOff
                else -> Icons.Outlined.Lock
            }
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(if (compactForInput) 52.dp else 64.dp),
            ) {
                Icon(
                    imageVector = headerIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(if (compactForInput) 13.dp else 16.dp),
                )
            }

            Spacer(modifier = Modifier.height(if (compactForInput) 12.dp else 18.dp))

            if (fullScreenRequired) {
                Text(
                    text = "Full screen required to unlock",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("gate_fullscreen_required"),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Floating windows, split screen, and Picture-in-Picture cannot be used to bypass $displayName.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(20.dp))
                OutlinedButton(
                    onClick = onLeaveToHome,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 14.dp),
                ) {
                    Text("Leave & stay focused")
                }
            } else {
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
                                    step = GateUiStep.SENTENCE_AND_BUDGET
                                } else {
                                    waitRemaining = mindfulWaitSeconds
                                    step = GateUiStep.MINDFUL_WAIT
                                }
                            },
                            modifier = Modifier.testTag("unlock_with_sentence_btn"),
                        ) {
                            Text("Unlock anyway (type sentence)")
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
                        text = "Pause before unlocking. Is this intentional, or can Chrome handle what you came to check?",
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

                GateUiStep.SENTENCE_AND_BUDGET -> {
                    Text(
                        text = "Unlock $displayName",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Type the reflection sentence manually (no biometrics or paste).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    QuotaStatusPill(usedMin = usedMin, capMinutes = quota.capMinutes, remainingMin = remainingMin)
                    Spacer(modifier = Modifier.height(16.dp))

                    if (!sentenceVerified) {
                        ChallengeSentenceBox(
                            sentence = challengeSentence,
                            typedInput = typedSentence,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        ManualChallengeTextField(
                            value = typedSentence,
                            onValueChange = {
                                typedSentence = it
                                sentenceError = null
                            },
                            label = "Type sentence here",
                            errorMessage = sentenceError,
                            onPasteAttempted = { msg -> sentenceError = msg },
                            modifier = Modifier.testTag("gate_sentence_field"),
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        val exactMatch = SocialLockPolicy.matchesChallengeSentence(typedSentence, challengeSentence)
                        Button(
                            onClick = {
                                if (exactMatch) {
                                    sentenceVerified = true
                                    typedSentence = ""
                                    sentenceError = null
                                } else {
                                    sentenceError = "Sentence does not match yet. Check the highlighted letters."
                                }
                            },
                            enabled = typedSentence.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("verify_gate_sentence_btn"),
                        ) {
                            Text("Continue")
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
                                    text = "Applies to all locked apps, counts active use only, and pauses when you leave.",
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
