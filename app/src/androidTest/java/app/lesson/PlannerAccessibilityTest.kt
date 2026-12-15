package app.lesson

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.LessonEntity
import app.lesson.data.SubjectEntity
import app.lesson.ui.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlannerAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    @Test fun timerSpeaksOneTimeAndUsesStaticTextOnlyWithReducedMotion() {
        val monday = LocalDate.of(2026, 12, 7)
        val clock = mutableStateOf(monday.atTime(9, 15))
        val reduced = mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences(reducedMotion = reduced.value)) {
                    PlannerScreen(
                        subjects = listOf(SubjectEntity(1, "Geometry")),
                        lessons = listOf(LessonEntity(1, 1, 1, 540, 45)), homework = emptyList(),
                        selectedDate = monday.toEpochDay(), onDate = {}, todayMode = false,
                        onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {}, clock = clock,
                    )
                }
            }
        }
        val initial = time(555)
        compose.onNodeWithContentDescription("Current time $initial").performScrollTo().assertIsDisplayed()
        // The visual Text is still inspectable in the unmerged tree, but TalkBack
        // receives the localized clock description instead of a duplicate value.
        compose.onNodeWithText(initial, useUnmergedTree = true).assertExists()
        compose.onNodeWithText(initial).assertDoesNotExist()
        compose.runOnIdle {
            reduced.value = false
            clock.value = monday.atTime(9, 16)
        }
        compose.onNodeWithContentDescription("Current time ${time(556)}").assertIsDisplayed()
        compose.onNodeWithText(":", useUnmergedTree = true).assertExists()
        compose.onNodeWithText(":").assertDoesNotExist()
    }

    @Test fun compactPlannerRevealsSelectedDayAndFinalRowAboveExpandedDockAtTwoHundredPercent() {
        val words = Words("ru")
        val monday = LocalDate.of(2026, 12, 7)
        val selected = mutableStateOf(monday)
        val clock = mutableStateOf(monday.atTime(16, 0))
        val fullDate = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(words.locale)
        val subject = SubjectEntity(1, "Геометрия")
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalWords provides words, LocalDensity provides Density(density, 2f)) {
                LessonTheme(Preferences(theme = "amoled", reducedMotion = true)) {
                    Box(
                        Modifier.width(320.dp).fillMaxHeight().background(MaterialTheme.colorScheme.background)
                            .statusBarsPadding().testTag("compact-planner"),
                    ) {
                        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                            PlannerScreen(
                                subjects = listOf(subject), lessons = emptyList(), homework = emptyList(),
                                selectedDate = selected.value.toEpochDay(), onDate = { selected.value = LocalDate.ofEpochDay(it) },
                                todayMode = false, onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {}, clock = clock,
                            )
                        }
                        LessonDock(
                            selected = 1, onSelect = {}, onMenu = {}, reducedMotion = true,
                            modifier = Modifier.align(Alignment.BottomCenter).testTag("expanded-dock"),
                        )
                    }
                }
            }
        }
        val minimumWidth = with(compose.density) { 80.dp.toPx() } - 1f
        for (day in listOf(monday, monday.plusDays(6), monday)) {
            compose.runOnIdle { selected.value = day }
            val chip = compose.onNodeWithContentDescription(day.format(fullDate)).assertIsSelected().assertIsDisplayed()
            assertTrue("Selected day must be entirely in view", chip.fetchSemanticsNode().boundsInRoot.width >= minimumWidth)
            if (day != monday) capture("planner-week-ru-200")
        }

        compose.onNodeWithTag("planner-list").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 10_000f) }
        compose.waitForIdle()
        val last = compose.onNodeWithText(subject.name).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val dock = compose.onNodeWithTag("expanded-dock").fetchSemanticsNode().boundsInRoot
        assertTrue("Final subject bottom ${last.bottom} overlaps dock at ${dock.top}", last.bottom <= dock.top + 1f)
        capture("planner-bottom-ru-200")
    }

    private fun capture(name: String) {
        val image = compose.onNodeWithTag("compact-planner").captureToImage()
        val directory = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        directory.resolve("$name.png").outputStream().use {
            assertTrue(image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
