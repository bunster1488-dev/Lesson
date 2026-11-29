package app.lesson

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalculatorNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun calculatorAccessibleFromMenuAndHistorySurvivesNavigation() {
        fun openCalculator() {
            compose.onNodeWithContentDescription("Lesson menu").performClick()
            compose.onNodeWithText("Calculator").performClick()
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
