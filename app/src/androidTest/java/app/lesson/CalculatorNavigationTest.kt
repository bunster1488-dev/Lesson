package app.lesson

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.rules.RuleChain
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalculatorNavigationTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules = RuleChain.outerRule(
        GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)
    ).around(compose)

    @Test fun calculatorAccessibleFromMenuAndHistorySurvivesNavigation() {
        var guideDismissed = false
        fun openCalculator() {
            // The first-run guide is part of the real launcher flow; dismiss it before
            // asserting the drawer route rather than assuming a returning-user state.
            if (!guideDismissed) {
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText("Skip tour").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText("Skip tour").performClick()
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText("Skip tour").fetchSemanticsNodes().isEmpty()
                }
                guideDismissed = true
            }
            compose.onNodeWithContentDescription("Lesson menu").performClick()
            compose.onNodeWithText("Calculator").performScrollTo().performClick()
        }
        openCalculator()
        listOf("2", "+", "3", "×", "4").forEach {
            compose.onNodeWithContentDescription(it).performClick()
        }
        compose.onNodeWithText("=").performScrollTo().performClick()
        compose.onNodeWithText("14").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        openCalculator()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("2+3×4 = 14").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("2+3×4 = 14").performScrollTo().assertIsDisplayed()
    }
}
