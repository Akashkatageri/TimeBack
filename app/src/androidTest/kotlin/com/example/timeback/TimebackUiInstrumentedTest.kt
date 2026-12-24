package com.example.timeback

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.timeback.data.AppPreferences
import com.example.timeback.data.AndroidUsageSource
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimebackUiInstrumentedTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null
    private var hasUsageAccess: Boolean = false

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppPreferences(context).clearAll()
        hasUsageAccess = AndroidUsageSource(context).hasUsageAccess()
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun tearDown() {
        scenario?.close()
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppPreferences(context).clearAll()
    }

    @Test
    fun firstSessionAndFourDestinationsNavigation() {
        if (!hasUsageAccess) {
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithText("Grant Usage Access").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Grant Usage Access").assertIsDisplayed()
            composeRule.onNodeWithText("Set up later").performClick()

            // First tab is now App Lock (always enforced)
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithTag("app_lock_enforced_badge").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("app_lock_enforced_badge").assertIsDisplayed()

            // Switch to Today tab (3rd tab)
            composeRule.onNodeWithTag("nav_tab_TODAY").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Connect Usage Access").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Connect Usage Access").assertIsDisplayed()

            composeRule.onNodeWithTag("home_period_week").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("This week").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("This week").assertIsDisplayed()

            composeRule.onNodeWithTag("home_period_month").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("This month").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("This month").assertIsDisplayed()
            composeRule.onNodeWithTag("today_list").performScrollToNode(hasText("Hourly rhythm (month total)"))
            composeRule.onNodeWithText("Hourly rhythm (month total)").assertIsDisplayed()

            composeRule.onNodeWithTag("today_list").performScrollToIndex(0)
            composeRule.onNodeWithTag("home_period_today").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Choose distractions").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("today_list").performScrollToNode(hasText("Top three distractions"))
            composeRule.onNodeWithText("Top three distractions").assertIsDisplayed()
        } else {
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithText("Set your daily goal & distracting apps").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Skip").performClick()

            // First tab is now App Lock (always enforced)
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithTag("app_lock_enforced_badge").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("app_lock_enforced_badge").assertIsDisplayed()

            // Switch to Today tab (3rd tab)
            composeRule.onNodeWithTag("nav_tab_TODAY").performClick()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithText("Choose distractions").fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodesWithText("Distraction time").fetchSemanticsNodes().isNotEmpty()
            }
        }

        // Verify Recaps lives down below in the Today tab
        composeRule.onNodeWithTag("today_list").performScrollToNode(hasText("Monthly & annual recaps"))
        composeRule.onNodeWithText("Monthly & annual recaps").assertIsDisplayed()
        val playNodes = composeRule.onAllNodesWithText("Play story").fetchSemanticsNodes()
        if (playNodes.isNotEmpty()) {
            composeRule.onAllNodesWithText("Play story").onFirst().performClick()
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Summary").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Summary").performClick()
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Play cards").fetchSemanticsNodes().isNotEmpty()
            }
            Espresso.pressBack()
        }

        // Verify Apps tab (2nd tab)
        composeRule.onNodeWithTag("nav_tab_APPS").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("All apps").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("All apps").assertIsDisplayed()

        // Verify Settings tab (4th tab) and App Download link (no in-app OTA installer)
        composeRule.onNodeWithTag("nav_tab_SETTINGS").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Tracking").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Reporting time zone").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasText("App Download"))
        composeRule.onNodeWithText("App Download").assertIsDisplayed()
        composeRule.onNodeWithTag("app_download_url_link").assertIsDisplayed()
        composeRule.onNodeWithTag("app_download_button").assertIsDisplayed()
    }
}
