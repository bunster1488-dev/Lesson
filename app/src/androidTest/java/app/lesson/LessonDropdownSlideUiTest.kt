package app.lesson

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.ui.LessonDropdownMenu
import app.lesson.ui.LessonDropdownMenuItem
import app.lesson.ui.LessonOverflowMenu
import app.lesson.ui.LessonOverflowMenuSection
import app.lesson.ui.LessonTheme
import app.lesson.ui.Preferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessonDropdownSlideUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun fingerSlideCommitsOnReleaseAcrossNestedRowsAndSkipsDisabledRows() {
        val selected = mutableListOf<String>()
        compose.setContent {
            LessonTheme(Preferences(reducedMotion = true)) {
                Box(Modifier.fillMaxSize()) {
                    LessonDropdownMenu(true, {}, modifier = Modifier.testTag("slide-menu")) {
                        LessonDropdownMenuItem({ Text("First") }, { selected += "First" })
                        Column {
                            LessonDropdownMenuItem({ Text("Second") }, { selected += "Second" })
                            LessonDropdownMenuItem({ Text("Disabled") }, { selected += "Disabled" }, enabled = false)
                        }
                    }
                }
            }
        }
        val menu = compose.onNodeWithTag("slide-menu").assertIsDisplayed()
        val first = menuPosition("First")
        val second = menuPosition("Second")
        val disabled = menuPosition("Disabled")
        menu.performTouchInput { down(first); moveTo(second) }
        compose.runOnIdle { assertEquals(emptyList<String>(), selected) }
        menu.performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf("Second"), selected) }
        menu.performTouchInput { down(first); moveTo(disabled); up() }
        compose.runOnIdle { assertEquals(listOf("Second"), selected) }
        compose.onNodeWithText("First").performClick()
        compose.runOnIdle { assertEquals(listOf("Second", "First"), selected) }
    }

    @Test fun overflowingMenuSupportsHoldThenSlideAndStillScrollsOnAFastSwipe() {
        val selected = mutableListOf<Int>()
        compose.setContent {
            LessonTheme(Preferences(reducedMotion = true)) {
                Box(Modifier.fillMaxSize()) {
                    LessonDropdownMenu(true, {}, Modifier.heightIn(max = 168.dp).testTag("slide-menu")) {
                        repeat(8) { number ->
                            LessonDropdownMenuItem({ Text("Option $number") }, { selected += number })
                        }
                    }
                }
            }
        }
        val menu = compose.onNodeWithTag("slide-menu").assertIsDisplayed()
        val first = menuPosition("Option 0")
        val second = menuPosition("Option 1")
        menu.performTouchInput {
            down(first)
            advanceEventTime(750)
            moveTo(second)
            up()
        }
        compose.runOnIdle { assertEquals(listOf(1), selected) }
        menu.performTouchInput {
            swipe(Offset(center.x, height * .83f), Offset(center.x, height * .09f), durationMillis = 110)
        }
        compose.onNodeWithText("Option 4").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(1), selected) }
    }

    @Test fun overflowSectionExpandsAndSlideCommitsOnceWhileClosing() {
        val menuOpen = mutableStateOf(true)
        val sectionOpen = mutableStateOf(false)
        val selected = mutableListOf<String>()
        val heights = mutableListOf<Int>()
        compose.setContent {
            LessonTheme(Preferences()) {
                Box(Modifier.fillMaxSize()) {
                    LessonOverflowMenu(
                        menuOpen.value,
                        { menuOpen.value = false },
                        Modifier.testTag("slide-menu").onSizeChanged { heights += it.height },
                    ) {
                        LessonDropdownMenuItem({ Text("Models") }, { sectionOpen.value = !sectionOpen.value })
                        LessonOverflowMenuSection(sectionOpen.value, content = {
                            Column {
                                LessonDropdownMenuItem({ Text("Local model") }, {
                                    selected += "Local"
                                    menuOpen.value = false
                                })
                                LessonDropdownMenuItem({ Text("Cloud model") }, {}, enabled = false)
                            }
                        })
                    }
                }
            }
        }
        val closedHeight = compose.runOnIdle { heights.last().also { heights.clear() } }
        compose.onNodeWithText("Models").performClick()
        compose.onNodeWithText("Local model").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals("The popup reserves the final section height in one step", 1, heights.size)
            assertTrue(heights.single() > closedHeight)
        }
        val menu = compose.onNodeWithTag("slide-menu")
        val models = menuPosition("Models")
        val local = menuPosition("Local model")
        val cloud = menuPosition("Cloud model")
        menu.performTouchInput { down(models); moveTo(cloud); up() }
        compose.runOnIdle { assertEquals(emptyList<String>(), selected) }
        menu.performTouchInput { down(models); moveTo(local) }
        compose.runOnIdle { assertEquals(emptyList<String>(), selected) }
        menu.performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf("Local"), selected) }
        menu.assertDoesNotExist()
    }

    @Test fun firstOverflowHighlightFadesInAfterTouchDown() {
        compose.setContent {
            LessonTheme(Preferences(haptics = false)) {
                Box(Modifier.fillMaxSize()) {
                    LessonOverflowMenu(true, {}, Modifier.testTag("slide-menu")) {
                        LessonDropdownMenuItem({ Text("First") }, {})
                    }
                }
            }
        }
        val menu = compose.onNodeWithTag("slide-menu").assertIsDisplayed()
        val first = menuPosition("First")
        fun shade(): Float {
            val pixels = menu.captureToImage().toPixelMap()
            return pixels[pixels.width * 4 / 5, first.y.toInt()].red
        }
        val resting = shade()
        compose.mainClock.autoAdvance = false
        try {
            menu.performTouchInput { down(first) }
            compose.mainClock.advanceTimeBy(48)
            val early = shade()
            compose.mainClock.advanceTimeBy(160)
            val visible = shade()
            assertTrue("The highlight becomes visible", visible > resting + .06f)
            assertTrue("The first frame must be dimmer than the settled highlight", early < visible - .02f)
            menu.performTouchInput { up() }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    private fun menuPosition(text: String): Offset {
        val menu = compose.onNodeWithTag("slide-menu").fetchSemanticsNode().boundsInRoot
        val row = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot
        return row.center - menu.topLeft
    }
}
