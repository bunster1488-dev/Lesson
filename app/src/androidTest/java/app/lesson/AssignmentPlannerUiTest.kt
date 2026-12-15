package app.lesson

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.data.HomeworkEntity
import app.lesson.data.SubjectEntity
import app.lesson.ui.HomeworkPageControls
import app.lesson.ui.HomeworkPageIcon
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.PlannerScreen
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AssignmentPlannerUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun emptyStateSwitchingAndLongTitleRemainUsableAtLargeFontScale() {
        val today = LocalDate.of(2026, 12, 4)
        val assignments = mutableStateOf(emptyList<HomeworkEntity>())
        val assignmentView = mutableStateOf("ALL:DUE:dates")
        val clock = mutableStateOf(today.atTime(12, 0))
        val lastImportance = mutableIntStateOf(0)
        val openedAssignment = mutableStateOf<Long?>(null)
        val longTitle = "Write a detailed summary of the chapter and explain how its main ideas connect to the examples discussed in class"

        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalWords provides Words("en"),
                LocalDensity provides Density(density.density, 1.8f),
            ) {
                LessonTheme(Preferences()) {
                    PlannerScreen(
                        subjects = listOf(SubjectEntity(id = 1, name = "Mathematics")),
                        lessons = emptyList(),
                        homework = assignments.value,
                        selectedDate = today.toEpochDay(),
                        onDate = {},
                        todayMode = false,
                        onAdd = {},
                        onEdit = {},
                        onDelete = {},
                        onToggle = {},
                        clock = clock,
                        assignmentView = assignmentView.value,
                        onAssignmentView = { assignmentView.value = it },
                        onAssignmentImportance = { _, importance -> lastImportance.intValue = importance },
                        homeworkPageAction = { task ->
                            HomeworkPageIcon(task, HomeworkPageControls(setOf(1L), null, false) { openedAssignment.value = it.id })
                        },
                    )
                }
            }
        }

        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("No assignments in this view."))
        compose.onNodeWithText("No assignments in this view.").assertIsDisplayed()

        compose.runOnIdle {
            assignments.value = listOf(
                HomeworkEntity(id = 1, subjectId = 1, text = longTitle, dueEpochDay = today.toEpochDay() - 1),
                HomeworkEntity(id = 2, subjectId = 1, text = "Upcoming assignment", dueEpochDay = today.toEpochDay() + 1),
            )
        }
        compose.onNodeWithText("No assignments in this view.").assertDoesNotExist()

        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("Overdue · 1"))
        compose.onNodeWithTag("assignments-controls").performScrollTo()
        compose.onNodeWithText("Overdue · 1").performScrollTo().performClick()
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText(longTitle))
        compose.onNodeWithText(longTitle).assertIsDisplayed()
        compose.onNodeWithText("Upcoming assignment").assertDoesNotExist()

        // At 1.8x font size the previous lazy item can be outside the composition.
        compose.onNodeWithTag("planner-list").performScrollToKey("assignments-controls")
        compose.onNodeWithTag("assignments-controls").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("All assignments · 2").performScrollTo().performClick()
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("Upcoming assignment"))
        compose.onNodeWithText("Upcoming assignment").assertIsDisplayed()
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText(longTitle))
        compose.onNodeWithText(longTitle).assertIsDisplayed()
        compose.onNodeWithTag("assignment-textbook-1").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1L, openedAssignment.value) }
        compose.onNodeWithTag("assignment-actions-1").performScrollTo().performClick()
        compose.onNodeWithText("Change priority").performClick()
        compose.onNodeWithText("Urgent").performClick()
        compose.runOnIdle { assertEquals(3, lastImportance.intValue) }
    }

    @Test fun overdueStatusUpdatesWhenClockCrossesMidnight() {
        val today = LocalDate.of(2026, 12, 4)
        val assignments = mutableStateOf(
            listOf(HomeworkEntity(id = 10, subjectId = 1, text = "Due today", dueEpochDay = today.toEpochDay()))
        )
        val assignmentView = mutableStateOf("TODAY:DUE:dates")
        val clock = mutableStateOf(today.atTime(23, 59))

        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(
                        subjects = listOf(SubjectEntity(id = 1, name = "Mathematics")),
                        lessons = emptyList(), homework = assignments.value,
                        selectedDate = today.toEpochDay(), onDate = {}, todayMode = false,
                        onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {}, clock = clock,
                        assignmentView = assignmentView.value,
                        onAssignmentView = { assignmentView.value = it },
                    )
                }
            }
        }

        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("Due today"))
        compose.onNodeWithText("Due today").assertIsDisplayed()
        compose.runOnIdle { clock.value = LocalDateTime.of(2026, 12, 5, 0, 1) }
        compose.onNodeWithTag("assignments-controls").performScrollTo()
        compose.onNodeWithText("No assignments in this view.").assertIsDisplayed()
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("Overdue · 1"))
        compose.onNodeWithTag("assignments-controls").performScrollTo()
        compose.onNodeWithText("Overdue · 1").performScrollTo().performClick()
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("Due today"))
        compose.onNodeWithText("Due today").assertIsDisplayed()
    }
}
