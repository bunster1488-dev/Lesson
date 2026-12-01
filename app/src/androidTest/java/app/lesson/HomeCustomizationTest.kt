package app.lesson

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import app.lesson.ui.Preferences
import app.lesson.ui.SettingsScreen
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Words
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import java.time.LocalDate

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

    @Test fun sickDayToggleLivesInSettingsAndPersistsForToday() {
        var preferences by mutableStateOf(Preferences())
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(preferences) {
                    SettingsScreen(preferences, onChange = { preferences = it }, onExport = {}, onImport = {}, canRecover = false, onRecover = {})
                }
            }
        }
        compose.onNodeWithContentDescription("Pause lessons today").performScrollTo().performClick()
        assertTrue(LocalDate.now().toEpochDay() in preferences.awayDays)
    }

    @Test fun homeWidgetCanBeDraggedAndReordersWithItsStableKey() {
        var order by mutableStateOf(listOf("lesson", "schedule", "assignments"))
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    app.lesson.ui.HomeWidgetsScreen(value = order, onChange = { order = it })
                }
            }
        }
        compose.onNodeWithTag("home-widget-card-lesson").performTouchInput {
            down(center)
            advanceEventTime(600)
            moveBy(Offset(0f, height * 1.2f), delayMillis = 700)
            up()
        }
        compose.runOnIdle { assertEquals(listOf("schedule", "lesson", "assignments"), order) }
    }
}
