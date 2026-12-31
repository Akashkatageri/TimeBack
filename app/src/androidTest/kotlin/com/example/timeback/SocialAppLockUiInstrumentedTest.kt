package com.example.timeback

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.timeback.data.AppPreferences
import com.example.timeback.domain.RollingQuotaResult
import com.example.timeback.domain.SocialLockPolicy
import com.example.timeback.lock.AppLockMonitorService
import com.example.timeback.ui.lock.AppLockGateScreen
import com.example.timeback.ui.lock.GateLaunchMode
import com.example.timeback.ui.theme.TimebackTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SocialAppLockUiInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppLockMonitorService.stop(context)
        AppPreferences.getInstance(context).clearAll()
    }

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppLockMonitorService.stop(context)
        AppPreferences.getInstance(context).clearAll()
    }

    @Test
    fun gateScreen_blocksPaste_enforcesDisplayedSentence_andRequiresDurationBeforeEnter() {
        val challengeSentence = SocialLockPolicy.CHALLENGE_SENTENCES.first()
        var selectedMinutesResult = -1

        composeRule.setContent {
            TimebackTheme {
                AppLockGateScreen(
                    displayName = "Instagram",
                    targetKey = "com.instagram.android",
                    isFromChrome = false,
                    chromeGuardEnabled = true,
                    launchMode = GateLaunchMode.PROMPT,
                    quota = RollingQuotaResult(
                        capMinutes = 10,
                        capMs = 600_000L,
                        usedMs = 0L,
                        remainingMs = 600_000L,
                        nextRefillDelayMs = 0L,
                        nextRefillAtMs = null,
                    ),
                    onOpenInChrome = {},
                    onLeaveToHome = {},
                    onConfirmUnlock = { mins -> selectedMinutesResult = mins },
                    mindfulWaitSeconds = 0,
                    challengeSentence = challengeSentence,
                )
            }
        }

        // Default prompt recommends Chrome
        composeRule.onNodeWithText("Please open your account in Chrome to use Instagram").assertIsDisplayed()
        composeRule.onNodeWithText("Open in Chrome").assertIsDisplayed()

        // Unlock anyway -> skips 0s test wait -> displayed sentence challenge
        composeRule.onNodeWithTag("unlock_with_sentence_btn").performClick()
        composeRule.waitUntil(3_000L) {
            composeRule.onAllNodesWithText("Continue").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("challenge_sentence_text").assertIsDisplayed()

        // Pasting full string at once is blocked
        composeRule.onNodeWithTag("gate_sentence_field").performTextReplacement(challengeSentence)
        composeRule.onNodeWithText("Pasting is disabled. Type the sentence character by character.").assertIsDisplayed()

        // Typing manually one char at a time succeeds
        composeRule.onNodeWithTag("gate_sentence_field").performScrollTo()
        for (ch in challengeSentence) {
            composeRule.onNodeWithTag("gate_sentence_field").performTextInput(ch.toString())
        }
        composeRule.onNodeWithTag("verify_gate_sentence_btn").performScrollTo()
        composeRule.onNodeWithTag("verify_gate_sentence_btn").performClick()

        // Session budget picker is mandatory before "Open" enables
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("Select session time (required)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("enter_locked_app_btn").assertIsNotEnabled()
        composeRule.onNodeWithTag("duration_option_5").performClick()
        composeRule.onNodeWithTag("enter_locked_app_btn").assertIsEnabled()
        composeRule.onNodeWithTag("enter_locked_app_btn").performClick()
        assertEquals(5, selectedMinutesResult)
    }

    @Test
    fun gateScreen_blocksInteractionWhenFullScreenRequired() {
        val challengeSentence = SocialLockPolicy.CHALLENGE_SENTENCES.first()
        var leftHome = false

        composeRule.setContent {
            TimebackTheme {
                AppLockGateScreen(
                    displayName = "YouTube",
                    targetKey = "com.google.android.youtube",
                    isFromChrome = false,
                    chromeGuardEnabled = true,
                    launchMode = GateLaunchMode.PROMPT,
                    quota = RollingQuotaResult(
                        capMinutes = 10,
                        capMs = 600_000L,
                        usedMs = 0L,
                        remainingMs = 600_000L,
                        nextRefillDelayMs = 0L,
                        nextRefillAtMs = null,
                    ),
                    onOpenInChrome = {},
                    onLeaveToHome = { leftHome = true },
                    onConfirmUnlock = {},
                    fullScreenRequired = true,
                    mindfulWaitSeconds = 0,
                    challengeSentence = challengeSentence,
                )
            }
        }

        composeRule.onNodeWithTag("gate_fullscreen_required").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("unlock_with_sentence_btn").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Leave & stay focused").performClick()
        assertEquals(true, leftHome)
    }

    @Test
    fun appLockSettings_oneTapEnable_appPicker_andTamperSentenceOnWeaken() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            // Skip onboarding without demo mode
            composeRule.waitUntil(10_000L) {
                composeRule.onAllNodesWithText("Set up later").fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodesWithText("Skip").fetchSemanticsNodes().isNotEmpty()
            }
            if (composeRule.onAllNodesWithText("Set up later").fetchSemanticsNodes().isNotEmpty()) {
                composeRule.onNodeWithText("Set up later").performClick()
            } else {
                composeRule.onNodeWithText("Skip").performClick()
            }

            // Navigate to dedicated App Lock bottom tab
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithTag("nav_tab_LOCK").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("nav_tab_LOCK").performClick()

            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Always enforced").fetchSemanticsNodes().isNotEmpty()
            }

            // App Lock is forced with zero master toggle
            composeRule.onNodeWithTag("app_lock_enforced_badge").assertIsDisplayed()

            // Tightening 10m -> 5m does NOT need tamper challenge
            composeRule.onNodeWithTag("app_lock_settings_list").performScrollToNode(hasTestTag("cap_option_5"))
            composeRule.onNodeWithTag("cap_option_5").performClick()
            composeRule.waitUntil(5_000L) {
                runCatching {
                    composeRule.onNodeWithTag("cap_option_5").assertIsSelected()
                    true
                }.getOrDefault(false)
            }

            // Weakening 5m -> 10m MUST prompt tamper sentence challenge dialog
            composeRule.onNodeWithTag("cap_option_10").performClick()
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Confirmation required to weaken lock").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Confirmation required to weaken lock").assertIsDisplayed()
            composeRule.onNodeWithText("Cancel").performClick()

            // Verify WhatsApp exclusion & Select apps to lock dialog
            composeRule.onNodeWithTag("app_lock_settings_list").performScrollToNode(hasText("WhatsApp & WhatsApp Business"))
            composeRule.onNodeWithText("WhatsApp & WhatsApp Business").assertIsDisplayed()

            composeRule.onNodeWithTag("app_lock_settings_list").performScrollToNode(hasTestTag("select_apps_to_lock_btn"))
            composeRule.onNodeWithTag("select_apps_to_lock_btn").performClick()
            composeRule.waitUntil(3_000L) {
                composeRule.onAllNodesWithText("Select apps to lock").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("app_picker_search").performTextInput("Instagram")
            composeRule.onNodeWithTag("picker_preset_instagram").assertIsDisplayed()
            composeRule.onNodeWithTag("apply_selected_apps_btn").performClick()
        } finally {
            scenario.close()
        }
    }
}
