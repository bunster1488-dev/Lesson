package app.lesson

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessCardsNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun mainMenuOpensLessCards() {
        compose.onNodeWithContentDescription("Lesson menu").performClick()
        compose.onNodeWithText("LessCards").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Create your first deck").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Build a deck that sticks").assertIsDisplayed()
        compose.onNodeWithText("Create your first deck").assertIsDisplayed()
    }
}
