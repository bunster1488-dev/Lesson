package app.lesson

import androidx.compose.ui.test.assertIsDisplayed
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
        compose.onNodeWithText("Arrange home widgets").performClick()
        compose.onNodeWithText("Home screen widgets").assertIsDisplayed()
        compose.onNodeWithText("Today's timetable").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
    }

    @Test fun homeScreenHasDirectEntryToVisualWidgetCanvas() {
        compose.onNodeWithContentDescription("Customize home screen").performClick()
        compose.onNodeWithText("Arrange your Home screen").assertIsDisplayed()
        compose.onNodeWithTag("home-widget-card-schedule").assertIsDisplayed()
    }

    @Test fun classAndDateScopedSubstitutionManagerIsReachable() {
        compose.onNodeWithContentDescription("Lesson menu").performClick()
        compose.onNodeWithText("Substitutions").performClick()
        compose.onNodeWithText("Schedule changes").assertIsDisplayed()
        compose.onNodeWithText("Scan replacement notice").assertIsDisplayed()
    }
}
