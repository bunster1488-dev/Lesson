package app.lesson

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Assert.assertEquals
import org.junit.rules.RuleChain
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalculatorNavigationTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules = RuleChain.outerRule(
        GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)
    ).around(compose)

    @Test fun calculatorAccessibleFromMenuAndHistorySurvivesNavigation() {
        openDrawerItem("Calculator")
        listOf("2", "+", "3", "×", "4").forEach {
            compose.onNodeWithContentDescription(it).performClick()
        }
        compose.onNodeWithText("=").performScrollTo().performClick()
        compose.onNodeWithText("14").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        openDrawerItem("Calculator")
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("2+3×4 = 14").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("2+3×4 = 14").performScrollTo().assertIsDisplayed()
    }

    @Test fun systemBackReturnsFromAlarmsToTheMainMenu() {
        openDrawerItem("AlarmLess")
        compose.onNodeWithText("AlarmLess").assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithContentDescription("Lesson menu").assertIsDisplayed()
    }

    @Test fun calculatorEditsAnInvalidExpressionAndCopiesTheFullResult() {
        openDrawerItem("Calculator")
        compose.onNodeWithContentDescription("Clear").performClick()
        listOf("1", "÷", "0").forEach { compose.onNodeWithContentDescription(it).performClick() }
        compose.onNodeWithText("=").performClick()
        compose.onNodeWithText("Check the expression and divisors.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Delete character").performClick()
        compose.onNodeWithContentDescription("3").performClick()
        compose.onNodeWithText("=").performClick()
        val expected = "0.3333333333333333333333333333333333"
        compose.onNodeWithText(expected).assertIsDisplayed()
        compose.onNodeWithContentDescription("Copy").performClick()
        compose.runOnIdle {
            val clipboard = compose.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            assertEquals(expected, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        }
    }

    private fun openDrawerItem(name: String) {
        val guide = compose.onAllNodesWithText("Skip tour")
        val menu = compose.onAllNodesWithContentDescription("Lesson menu")
        compose.waitUntil(10_000) {
            guide.fetchSemanticsNodes().isNotEmpty() || menu.fetchSemanticsNodes().isNotEmpty()
        }
        if (guide.fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText("Skip tour").performClick()
            compose.waitUntil(10_000) { guide.fetchSemanticsNodes().isEmpty() }
        }
        compose.onNodeWithContentDescription("Lesson menu").assertIsDisplayed().performTouchInput { click() }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("lesson_drawer_items").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("lesson_drawer_items").performScrollToNode(hasText(name))
        compose.onNodeWithText(name).performClick()
    }

}
