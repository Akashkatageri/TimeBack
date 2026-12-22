package com.example.timeback

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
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
            composeRule.onNodeWithText("Skip for now · View demo").performClick()

            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithText("Demo mode").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Demo mode").assertIsDisplayed()
            composeRule.onNodeWithText("Distraction time").assertIsDisplayed()

            composeRule.onNodeWithTag("home_period_week").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Weekly distraction time").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Weekly distraction time").assertIsDisplayed()

            composeRule.onNodeWithTag("home_period_month").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Monthly distraction time").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Monthly distraction time").assertIsDisplayed()
            composeRule.onNodeWithTag("today_list").performScrollToNode(hasText("Hourly rhythm (month total)"))
            composeRule.onNodeWithText("Hourly rhythm (month total)").assertIsDisplayed()

            composeRule.onNodeWithTag("today_list").performScrollToIndex(0)
            composeRule.onNodeWithTag("home_period_today").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Distraction time").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("today_list").performScrollToNode(hasText("Top three distractions"))
            composeRule.onNodeWithText("Top three distractions").assertIsDisplayed()

            composeRule.onNodeWithText("Apps").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("ReelStream").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("ReelStream").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Visit timeline").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Longest visit").assertIsDisplayed()
            Espresso.pressBack()
        } else {
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithText("Choose distracting apps").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Skip").performClick()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithText("Choose distractions").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Apps").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("All apps").fetchSemanticsNodes().isNotEmpty()
            }
        }

        // Verify Recaps tab & Story / Summary
        composeRule.onNodeWithText("Recaps").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Saved archive").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Saved archive").assertIsDisplayed()
        val playNodes = composeRule.onAllNodesWithText("Play story").fetchSemanticsNodes()
        if (playNodes.isNotEmpty()) {
            composeRule.onAllNodesWithText("Play story").onFirst().performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Summary").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Summary").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Play cards").fetchSemanticsNodes().isNotEmpty()
            }
            Espresso.pressBack()
        }

        // Verify Settings tab
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Tracking").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Reporting time zone").assertIsDisplayed()
    }
}
