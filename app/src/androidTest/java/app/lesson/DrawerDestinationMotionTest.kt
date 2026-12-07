package app.lesson

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.ui.GraphiteNavigation
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalLessonPageActive
import app.lesson.ui.Preferences
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerDestinationMotionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun retainsTheOutgoingPageDuringEntryAndReturn() {
        val destination = showNavigation(reducedMotion = false)
        compose.mainClock.autoAdvance = false

        compose.runOnIdle { destination.value = "calculator" }
        compose.mainClock.advanceTimeBy(96)
        compose.onNodeWithTag("inactive-home").assertExists()
        compose.onNodeWithTag("active-calculator").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithTag("inactive-home").assertDoesNotExist()

        compose.runOnIdle { destination.value = "home" }
        compose.mainClock.advanceTimeBy(96)
        compose.onNodeWithTag("inactive-calculator").assertExists()
        compose.onNodeWithTag("active-home").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithTag("inactive-calculator").assertDoesNotExist()
    }

    @Test fun reducedMotionImmediatelyUsesTheSelectedPage() {
        val destination = showNavigation(reducedMotion = true)
        compose.runOnIdle { destination.value = "calculator" }
        compose.onNodeWithTag("active-calculator").assertIsDisplayed()
        compose.onNodeWithTag("inactive-home").assertDoesNotExist()
    }

    private fun showNavigation(reducedMotion: Boolean) = mutableStateOf("home").also { destination ->
        compose.setContent {
            LessonTheme(Preferences(reducedMotion = reducedMotion)) {
                GraphiteNavigation(
                    page = destination.value,
                    backPage = if (destination.value == "home") null else "home",
                    backEnabled = false,
                    onBack = {},
                    useGlass = false,
                ) { page ->
                    val activity = if (LocalLessonPageActive.current) "active" else "inactive"
                    Text(page, Modifier.testTag("$activity-$page"))
                }
            }
        }
    }
}
