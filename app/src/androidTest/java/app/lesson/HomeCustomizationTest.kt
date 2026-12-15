package app.lesson

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith


@RunWith(AndroidJUnit4::class)
class HomeCustomizationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun arbitraryHomeWidgetEditorIsReachable() {
        compose.onNodeWithContentDescription("Lesson menu").performClick()
        compose.onNodeWithTag("lesson_drawer_items").performScrollToNode(hasText("Arrange home widgets"))
        compose.onNodeWithText("Arrange home widgets").performClick()
        compose.onNodeWithText("Home screen").assertIsDisplayed()
        compose.onNodeWithTag("home-widget-canvas").performScrollToNode(hasText("Today's timetable"))
        compose.onNodeWithText("Today's timetable").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
    }

    @Test fun homeScreenHasDirectEntryToVisualWidgetCanvas() {
        compose.onNodeWithContentDescription("Customize home screen").performClick()
        compose.onNodeWithText("Home screen").assertIsDisplayed()
        compose.onNodeWithText("Hold to move a widget. Tap its size to switch between S, M and L.")
            .assertIsDisplayed()
        compose.onNodeWithTag("home-widget-canvas").performScrollToNode(hasTestTag("home-widget-card-schedule"))
        compose.onNodeWithTag("home-widget-card-schedule").assertIsDisplayed()
    }

    @Test fun classAndDateScopedSubstitutionManagerIsReachable() {
        compose.onNodeWithContentDescription("Lesson menu").performClick()
        compose.onNodeWithTag("lesson_drawer_items").performScrollToNode(hasText("Substitutions"))
        compose.onNodeWithText("Substitutions").performClick()
        compose.onNodeWithText("Substitutions").assertIsDisplayed()
        compose.onNodeWithText("Scan replacement notice").assertIsDisplayed()
    }
}
