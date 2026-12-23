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
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.timeback.data.AppPreferences
import com.example.timeback.domain.RollingQuotaResult
import com.example.timeback.lock.SocialPasswordHasher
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
        AppPreferences.getInstance(context).clearAll()
    }

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppPreferences.getInstance(context).clearAll()
    }

    @Test
    fun gateScreen_blocksPaste_enforcesLongPassword_andRequiresDurationBeforeEnter() {
        val validLongPassword = "real focus beats endless scroll"
        val hash = SocialPasswordHasher.hashPassword(validLongPassword)
        var selectedMinutesResult = -1
        var chromeClicked = false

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
                    onVerifyPassword = { candidate ->
                        SocialPasswordHasher.verifyPassword(candidate, hash)
                    },
                    onOpenInChrome = { chromeClicked = true },
                    onLeaveToHome = {},
                    onConfirmUnlock = { mins -> selectedMinutesResult = mins },
                    mindfulWaitSeconds = 0,
                )
            }
        }

        // Default prompt recommends Chrome
        composeRule.onNodeWithText("Please open your account in Chrome to use Instagram").assertIsDisplayed()
        composeRule.onNodeWithText("Open in Chrome").assertIsDisplayed()

        // Unlock anyway -> skips 0s test wait -> password gate
        composeRule.onNodeWithTag("unlock_with_password_btn").performClick()
        composeRule.waitUntil(3_000L) {
            composeRule.onAllNodesWithText("Verify password").fetchSemanticsNodes().isNotEmpty()
        }

        // Pasting full string at once is blocked
        composeRule.onNodeWithTag("gate_password_field").performTextReplacement(validLongPassword)
        composeRule.onNodeWithText("Pasting is disabled. Type your long password manually.").assertIsDisplayed()

        // Typing manually works
        for (ch in validLongPassword) {
            composeRule.onNodeWithTag("gate_password_field").performTextInput(ch.toString())
        }
        composeRule.onNodeWithTag("verify_gate_password_btn").performClick()

        // Session budget picker is mandatory before "Open" enables
        composeRule.waitUntil(3_000L) {
            composeRule.onAllNodesWithText("Select session time (required)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("enter_locked_app_btn").assertIsNotEnabled()
        composeRule.onNodeWithTag("duration_option_5").performClick()
        composeRule.onNodeWithTag("enter_locked_app_btn").assertIsEnabled()
        composeRule.onNodeWithTag("enter_locked_app_btn").performClick()
        assertEquals(5, selectedMinutesResult)
    }

    @Test
    fun appLockSettings_whatsappExcluded_andTamperProtectionOnWeaken() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            // Enter demo / skip onboarding
            composeRule.waitUntil(10_000L) {
                composeRule.onAllNodesWithText("Skip for now · View demo").fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodesWithText("Skip").fetchSemanticsNodes().isNotEmpty()
            }
            if (composeRule.onAllNodesWithText("Skip for now · View demo").fetchSemanticsNodes().isNotEmpty()) {
                composeRule.onNodeWithText("Skip for now · View demo").performClick()
            } else {
                composeRule.onNodeWithText("Skip").performClick()
            }

            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Settings").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Settings").performClick()
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Social App Lock").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Configure").performClick()

            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Protection & Status").fetchSemanticsNodes().isNotEmpty()
            }

            // Turn on switch -> prompts creating 20+ char password
            composeRule.onNodeWithTag("app_lock_settings_list").performScrollToNode(hasTestTag("social_lock_master_switch"))
            composeRule.onNodeWithTag("social_lock_master_switch").performClick()

            composeRule.waitUntil(3_000L) {
                composeRule.onAllNodesWithText("Create 20+ char password").fetchSemanticsNodes().isNotEmpty()
            }

            val validPass = "twenty chars for social limit!"
            for (ch in validPass) {
                composeRule.onNodeWithTag("setup_password_input").performTextInput(ch.toString())
                composeRule.onNodeWithTag("setup_password_confirm").performTextInput(ch.toString())
            }
            composeRule.onNodeWithTag("save_setup_password_btn").performClick()

            composeRule.waitUntil(5_000L) {
                runCatching {
                    composeRule.onNodeWithTag("social_lock_master_switch").assertIsOn()
                    true
                }.getOrDefault(false)
            }

            // Tightening 10m -> 5m does NOT need password
            composeRule.onNodeWithTag("app_lock_settings_list").performScrollToNode(hasTestTag("cap_option_5"))
            composeRule.onNodeWithTag("cap_option_5").performClick()
            composeRule.waitUntil(5_000L) {
                runCatching {
                    composeRule.onNodeWithTag("cap_option_5").assertIsSelected()
                    true
                }.getOrDefault(false)
            }

            // Weakening 5m -> 10m MUST prompt tamper password dialog
            composeRule.onNodeWithTag("cap_option_10").performClick()
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Password required to weaken lock").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Password required to weaken lock").assertIsDisplayed()
            composeRule.onNodeWithText("Cancel").performClick()

            // Scroll to Locked Apps section and verify WhatsApp permanent exclusion
            composeRule.onNodeWithTag("app_lock_settings_list").performScrollToNode(hasText("WhatsApp & WhatsApp Business"))
            composeRule.onNodeWithText("WhatsApp & WhatsApp Business").assertIsDisplayed()
        } finally {
            scenario.close()
        }
    }
}
