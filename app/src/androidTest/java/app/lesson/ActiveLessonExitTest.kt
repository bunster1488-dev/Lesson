package app.lesson

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.data.LessonContextState
import app.lesson.data.LessonEntity
import app.lesson.data.LessonTimetable
import app.lesson.data.SubjectEntity
import app.lesson.ui.*
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ActiveLessonExitTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val monday = LocalDate.of(2026, 12, 7)
    private val clock = mutableStateOf(monday.atTime(9, 15))
    private val foreground = mutableStateOf(true)
    private var exits = 0
    private var quickAccess = 0
    private var outerBack = 0

    @Test fun disabledGestureStillOffersAccessibleExitAndPauseOnlyAffectsThisLesson() {
        show("ru", gesture = false, fontScale = 2f)
        val exit = compose.onNodeWithText("Выйти из режима урока")
        exit.assertIsDisplayed().assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        compose.onNodeWithTag("active-lesson-focus").performTouchInput { swipeUp(); swipeUp(); swipeUp() }
        compose.runOnIdle { assertEquals(0, quickAccess) }
        exit.performClick()
        compose.onNodeWithTag("today-list").assertIsDisplayed()
        compose.onNodeWithTag("active-lesson-focus").assertDoesNotExist()
        compose.onNodeWithText("Вернуться в режим урока").performScrollTo().performClick()
        exit.assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("today-list").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(2, exits)
            assertEquals(0, outerBack)
            clock.value = monday.atTime(10, 5)
        }
        compose.onNodeWithTag("active-lesson-focus").assertIsDisplayed()
        compose.onNodeWithText("BIOLOGY").assertExists()
        exit.assertIsDisplayed()
    }

    @Test fun quickAccessStillRequiresThreeSwipesAndOutgoingFocusDoesNotAlsoHandleBack() {
        show("ro", gesture = true)
        val focus = compose.onNodeWithTag("active-lesson-focus")
        val exit = compose.onNodeWithText("Ieși din modul lecție")
        exit.assertIsDisplayed()
        focus.performTouchInput { swipeUp(); swipeUp() }
        compose.runOnIdle { assertEquals(0, quickAccess) }
        focus.performTouchInput { swipeUp() }
        exit.assertDoesNotExist()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle {
            assertEquals(1, quickAccess)
            assertEquals(1, outerBack)
            assertEquals(0, exits)
            foreground.value = true
        }
        exit.performClick()
        compose.onNodeWithTag("today-list").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, exits) }
    }

    @Test fun recurringLessonReentersFocusOnANewDate() {
        show("en", gesture = false)
        compose.onNodeWithText("Leave lesson mode").performClick()
        compose.onNodeWithTag("today-list").assertIsDisplayed()
        compose.runOnIdle { clock.value = clock.value.plusWeeks(1) }
        compose.onNodeWithTag("active-lesson-focus").assertIsDisplayed()
        compose.onNodeWithText("Leave lesson mode").assertIsDisplayed()
    }

    private fun show(language: String, gesture: Boolean, fontScale: Float = 1f) {
        val lessons = listOf(LessonEntity(11, 1, 1, 540, 45), LessonEntity(22, 2, 1, 600, 45))
        compose.setContent {
            BackHandler { outerBack++ }
            val now = clock.value
            val active = LessonTimetable.contextState(lessons, now.hour * 60 + now.minute) as LessonContextState.Active
            val key = lessonFocusKey(active.lesson.id, now.toLocalDate())
            var paused by rememberSaveable { mutableStateOf<String?>(null) }
            CompositionLocalProvider(
                LocalWords provides Words(language),
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
                LocalLessonPageActive provides foreground.value,
            ) {
                LessonTheme(Preferences(reducedMotion = true)) {
                    Box(Modifier.width(320.dp).height(420.dp)) {
                        PlannerScreen(
                            subjects = listOf(SubjectEntity(1, "Math"), SubjectEntity(2, "Biology")),
                            lessons = lessons, homework = emptyList(), selectedDate = now.toLocalDate().toEpochDay(),
                            onDate = {}, todayMode = true, onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {},
                            clock = clock, quickLessonGestureEnabled = gesture,
                            onQuickAccess = { quickAccess++; foreground.value = false },
                            showLessonFocus = paused != key,
                            onLeaveLessonFocus = { exits++; paused = key },
                            onResumeLessonFocus = { paused = null },
                        )
                    }
                }
            }
        }
    }
}
