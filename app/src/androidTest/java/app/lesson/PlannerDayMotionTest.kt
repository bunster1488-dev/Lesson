package app.lesson

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.data.LessonEntity
import app.lesson.data.SubjectEntity
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.PlannerScreen
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlannerDayMotionTest {
    @get:Rule val compose = createComposeRule()
    private val monday = LocalDate.of(2026, 12, 7)
    private val words = Words("en")
    private val fullDate = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(words.locale)

    @Test fun dayNumberMovesInOrderWithoutDuplicatingTheWeekOrList() = verifyDirection(LayoutDirection.Ltr)

    @Test fun dayNumberMirrorsDirectionInRtl() = verifyDirection(LayoutDirection.Rtl)

    @Test fun physicalTapReplacesTheTimetableAndKeepsTheList() {
        val listId = show()
        compose.mainClock.autoAdvance = true
        val tuesday = monday.plusDays(1)
        compose.onNodeWithText("M-101", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription(tuesday.format(fullDate)).performTouchInput { click() }
        compose.onNodeWithText("M-101", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("T-202", useUnmergedTree = true).assertIsDisplayed()
        offset(tuesday, listId)
    }

    @Test fun reducedMotionSelectsTheNewWeekAtRestOnTheFirstFrame() {
        val listId = show(reduced = true)
        compose.onNodeWithContentDescription("Next week").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithContentDescription(monday.format(fullDate)).assertDoesNotExist()
        val initial = offset(monday.plusWeeks(1), listId)
        compose.mainClock.advanceTimeBy(240)
        assertEquals(initial, offset(monday.plusWeeks(1), listId), .5f)
    }

    private fun verifyDirection(layout: LayoutDirection) {
        val listId = show(layout = layout)
        for (date in listOf(monday.plusDays(1), monday)) {
            compose.onNodeWithContentDescription(date.format(fullDate)).performClick()
            compose.mainClock.advanceTimeBy(32)
            val moving = offset(date, listId)
            compose.mainClock.advanceTimeBy(240)
            val settled = offset(date, listId)
            val forward = date.isAfter(monday)
            if (forward == (layout == LayoutDirection.Ltr)) assertTrue(moving < settled)
            else assertTrue(moving > settled)
        }
    }

    private fun show(layout: LayoutDirection = LayoutDirection.Ltr, reduced: Boolean = false): Int {
        val selected = mutableStateOf(monday.toEpochDay())
        val clock = mutableStateOf(monday.atTime(16, 0))
        val subjects = listOf(SubjectEntity(1, "Geometry"))
        val lessons = listOf(
            LessonEntity(1, 1, 1, 540, room = "M-101"),
            LessonEntity(2, 1, 2, 600, room = "T-202"),
        )
        compose.setContent {
            CompositionLocalProvider(LocalWords provides words, LocalLayoutDirection provides layout) {
                LessonTheme(Preferences(reducedMotion = reduced)) {
                    PlannerScreen(
                        subjects = subjects, lessons = lessons, homework = emptyList(), daySwipeEnabled = true,
                        selectedDate = selected.value, onDate = { selected.value = it }, todayMode = false,
                        onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {}, clock = clock,
                    )
                }
            }
        }
        val listId = compose.onNodeWithTag("planner-list").fetchSemanticsNode().id
        compose.mainClock.autoAdvance = false
        return listId
    }

    private fun offset(date: LocalDate, listId: Int): Float {
        compose.onAllNodesWithTag("planner-list", useUnmergedTree = true).assertCountEquals(1)
        assertEquals(listId, compose.onNodeWithTag("planner-list").fetchSemanticsNode().id)
        val start = date.minusDays(date.dayOfWeek.value - 1L)
        val week = (0L..6L).map { hasContentDescription(start.plusDays(it).format(fullDate)) }.reduce { a, b -> a or b }
        compose.onAllNodes(week).assertCountEquals(7)
        compose.onAllNodes(week and isSelected()).assertCountEquals(1)
        val chip = compose.onNodeWithContentDescription(date.format(fullDate)).assertIsSelected().fetchSemanticsNode()
        val number = compose.onNodeWithTag("planner-selected-day-number", useUnmergedTree = true).fetchSemanticsNode()
        return number.boundsInRoot.center.x - chip.boundsInRoot.center.x
    }
}
