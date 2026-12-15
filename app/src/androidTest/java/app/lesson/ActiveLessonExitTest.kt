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
import androidx.compose.ui.semantics.SemanticsActions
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
import org.junit.Assert.assertTrue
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
        val exit = "Выйти из режима урока"
        compose.onNodeWithText(exit).assertDoesNotExist()
        compose.onNodeWithTag("active-lesson-focus").performTouchInput { swipeUp(); swipeUp(); swipeUp() }
        compose.runOnIdle { assertEquals(0, quickAccess) }
        performAccessibleExit("Текущий урок: Math", exit)
        compose.onNodeWithTag("today-list").assertIsDisplayed()
        compose.onNodeWithTag("active-lesson-focus").assertDoesNotExist()
        compose.onNodeWithText("Вернуться в режим урока").performScrollTo().performClick()
        compose.onNodeWithText(exit).assertDoesNotExist()
        assertAccessibleExit("Текущий урок: Math", exit)
        pressBack()
        compose.onNodeWithTag("today-list").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(2, exits)
            assertEquals(0, outerBack)
            clock.value = monday.atTime(10, 5)
        }
        compose.onNodeWithTag("active-lesson-focus").assertIsDisplayed()
        compose.onNodeWithText("BIOLOGY").assertExists()
        compose.onNodeWithText(exit).assertDoesNotExist()
        assertAccessibleExit("Текущий урок: Biology", exit)
    }

    @Test fun quickAccessStillRequiresThreeSwipesAndOutgoingFocusDoesNotAlsoHandleBack() {
        show("ro", gesture = true)
        val focus = compose.onNodeWithTag("active-lesson-focus")
        val subject = "Lecția curentă: Math"
        val exit = "Ieși din modul lecție"
        compose.onNodeWithText(exit).assertDoesNotExist()
        assertAccessibleExit(subject, exit)
        focus.performTouchInput { swipeUp(); swipeUp() }
        compose.runOnIdle { assertEquals(0, quickAccess) }
        focus.performTouchInput { swipeUp() }
        compose.onNodeWithText(exit).assertDoesNotExist()
        compose.onNodeWithContentDescription(subject)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
        pressBack()
        compose.runOnIdle {
            assertEquals(1, quickAccess)
            assertEquals(1, outerBack)
            assertEquals(0, exits)
            foreground.value = true
        }
        performAccessibleExit(subject, exit)
        compose.onNodeWithTag("today-list").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, exits) }
    }

    @Test fun recurringLessonReentersFocusOnANewDate() {
        show("en", gesture = false)
        val exit = "Leave lesson mode"
        compose.onNodeWithText(exit).assertDoesNotExist()
        assertAccessibleExit("Current lesson: Math", exit)
        pressBack()
        compose.onNodeWithTag("today-list").assertIsDisplayed()
        compose.runOnIdle { clock.value = clock.value.plusWeeks(1) }
        compose.onNodeWithTag("active-lesson-focus").assertIsDisplayed()
        compose.onNodeWithText(exit).assertDoesNotExist()
        assertAccessibleExit("Current lesson: Math", exit)
    }

    private fun pressBack() = compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun assertAccessibleExit(subject: String, label: String) {
        val heading = compose.onNodeWithContentDescription(subject).performScrollTo().assertIsDisplayed()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        assertEquals(listOf(label), heading.fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label })
    }

    private fun performAccessibleExit(subject: String, label: String) {
        assertAccessibleExit(subject, label)
        val action = compose.onNodeWithContentDescription(subject).fetchSemanticsNode().config[SemanticsActions.CustomActions].single()
        compose.runOnIdle { assertTrue(action.action()) }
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
