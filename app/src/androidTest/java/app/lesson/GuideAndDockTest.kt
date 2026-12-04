package app.lesson

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.ai.LessonQuickAccessScreen
import app.lesson.ui.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class GuideAndDockTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun completesEveryPracticeAndReportsWrongSwipe() {
        var result: List<Any?>? = null
        showGuide { name, schoolClass, theme, accent, scale -> result = listOf(name, schoolClass, theme, accent, scale) }

        compose.onNodeWithText("Set up reminders").assertIsDisplayed()
        compose.onNodeWithText("Background activity").assertExists()
        click("Next")

        practice()
        click("Planner")
        click("Close preview")
        compose.onNodeWithText("Open “Planner” and choose “Add lesson”.").assertIsDisplayed()
        click("Planner")
        click("Add lesson")
        click("Next")

        practice()
        val lesson = compose.onNodeWithTag("guide-lesson-preview").performScrollTo()
        lesson.performTouchInput { swipeDown() }
        compose.onNodeWithText("That swipe went down. Start lower and move up.").assertIsDisplayed()
        lesson.performTouchInput { swipeUp(); swipeUp() }
        compose.onNodeWithText("2 / 3").assertIsDisplayed()
        compose.onNodeWithText("Leave lesson mode").assertDoesNotExist()
        lesson.performTouchInput { swipeUp() }
        compose.onNodeWithText("I’m taking a test now").assertIsDisplayed()
        click("Leave lesson mode")
        click("Next")

        practice()
        compose.onNodeWithText("Search settings").performTextInput("wrong")
        compose.onNodeWithText("Try entering “Appearance”.").assertIsDisplayed()
        compose.onNodeWithText("Search settings").performTextReplacement("Appearance")
        click("Appearance")
        click("Next")

        practice()
        click("Light")
        click("Auto colour")
        click("Next")

        practice()
        click("Home widget editor")
        click("Clock widget")
        click("Next")

        practice()
        click("Lesson menu")
        click("Library")
        click("Next")

        compose.onNodeWithText("Name").performTextInput("Alex")
        compose.onNodeWithText("Class").performTextInput("9b")
        click("5-point")
        click("Finish")
        compose.runOnIdle { assertEquals(listOf("Alex", "9B", "light", 0, 5), result) }
    }

    @Test fun skipsAnIndividualStepOrEntireGuide() {
        var completed = false
        showGuide { _, _, _, _, _ -> completed = true }
        click("Skip step")
        compose.onNodeWithText("Build your timetable").assertIsDisplayed()
        click("Skip step")
        compose.onNodeWithText("Try an active lesson").assertIsDisplayed()
        click("Skip tour")
        compose.runOnIdle { assertEquals(true, completed) }
    }

    @Test fun activeLessonQuickAccessActionsBothRespond() {
        var started = false
        var leftLesson = false
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    LessonQuickAccessScreen(
                        sessionKey = "lesson:mathematics",
                        context = "Mathematics · Chapter 4",
                        onLeaveLesson = { leftLesson = true },
                        onStart = { started = true },
                    )
                }
            }
        }
        compose.onNodeWithText("I’m taking a test now").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(true, started) }
        compose.onNodeWithText("Leave lesson mode").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(true, leftLesson) }
    }

    @Test fun indicatorCanBeDraggedToBothEndsAndStillSelectByTap() {
        val selected = mutableIntStateOf(1)
        val visits = mutableListOf<Int>()
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    LessonDock(
                        selected = selected.intValue, onSelect = { visits += it; selected.intValue = it },
                        onMenu = {}, reducedMotion = false, modifier = Modifier.fillMaxWidth().testTag("dock"),
                    )
                }
            }
        }
        val dock = compose.onNodeWithTag("dock")
        dock.performTouchInput { swipe(Offset(width * .62f, centerY), Offset(width * .22f, centerY)) }
        compose.onNodeWithContentDescription("Today").assertIsSelected()
        dock.performTouchInput { swipe(Offset(width * .27f, centerY), Offset(width * .96f, centerY)) }
        compose.onNodeWithContentDescription("Progress").assertIsSelected()
        compose.onNodeWithContentDescription("Planner").performClick().assertIsSelected()
        compose.runOnIdle { assertEquals(listOf(0, 2, 1), visits) }
    }

    private fun showGuide(onComplete: (String, String, String, Int?, Int) -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    LessonOnboardingScreen(Preferences(), "", "", onComplete)
                }
            }
        }
    }

    private fun practice() {
        click("Next")
        compose.waitUntilExactlyOneExists(hasText("Now you try"), timeoutMillis = 7_000)
    }

    private fun click(label: String) {
        val node = compose.onNode(hasText(label) and hasClickAction() and !hasSetTextAction())
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
    }
}
