package app.lesson

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsRating
import app.lesson.lesscards.LessCardsRatingButtons
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessCardsRatingLayoutTest {
    @get:Rule val compose = createComposeRule()
    private val card = LessCardsCardEntity(1, 1, "Q", "A", 20_000L)
    private val saving = mutableStateOf(false)
    private val taps = mutableListOf<LessCardsRating>()
    private lateinit var focus: FocusManager
    private lateinit var input: InputModeManager

    private fun show(language: String, scale: Float = 2f) {
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalWords provides Words(language), LocalDensity provides Density(density, scale)) {
                LessonTheme(Preferences(reducedMotion = true)) {
                    focus = LocalFocusManager.current
                    input = LocalInputModeManager.current
                    // Same usable width as the real review list: 320 minus two 20 dp gutters.
                    Box(Modifier.width(320.dp).padding(horizontal = 20.dp).verticalScroll(rememberScrollState())
                        .testTag("rating-area")) {
                        LessCardsRatingButtons(card, card.dueEpochDay, saving.value) { taps.add(it) }
                    }
                }
            }
        }
    }

    @Test fun russianAtTwoHundredPercent() = verifyStack(
        "ru", listOf("Снова", "Трудно", "Хорошо", "Легко"),
        listOf("В этой сессии", "Завтра", "Через 2 дн.", "Через 8 дн."),
    )

    @Test fun romanianAtTwoHundredPercent() = verifyStack(
        "ro", listOf("Din nou", "Greu", "Bine", "Ușor"),
        listOf("În această sesiune", "Mâine", "Peste 2 zile", "Peste 8 zile"),
    )

    @Test fun englishAtTwoHundredPercent() = verifyStack(
        "en", listOf("Again", "Hard", "Good", "Easy"),
        listOf("This session", "Tomorrow", "In 2 days", "In 8 days"),
    )

    private fun verifyStack(language: String, titles: List<String>, intervals: List<String>) {
        show(language)
        val width = compose.onNodeWithTag("rating-area").fetchSemanticsNode().boundsInRoot.width
        for ((title, interval) in titles.zip(intervals)) {
            // TalkBack should find the rating and its interval on the same actionable node.
            val button = compose.onNode(hasText(title) and hasText(interval) and hasClickAction())
                .performScrollTo().assertIsDisplayed().assertIsEnabled()
            val bounds = button.fetchSemanticsNode().boundsInRoot
            assertEquals(title, width, bounds.width, 1f)
            assertTrue(title, bounds.height >= with(compose.density) { 64.dp.toPx() } - 1f)
            checkLine(title)
            checkLine(interval)
            button.performTouchInput { click() }
        }
        compose.runOnIdle { assertEquals(LessCardsRating.entries.toList(), taps) }
    }

    private fun checkLine(value: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(value, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(value, 1, layout.lineCount)
        assertFalse(value, layout.didOverflowWidth || layout.didOverflowHeight || layout.isLineEllipsized(0))
        assertEquals(value.length, layout.getLineEnd(0, visibleEnd = true))
    }

    @Test fun defaultEnglishKeepsTwoColumnsAndIgnoresInputWhileSaving() {
        show("en", scale = 1f)
        val again = compose.onNodeWithText("Again")
        val hard = compose.onNodeWithText("Hard")
        val left = again.fetchSemanticsNode().boundsInRoot
        val right = hard.fetchSemanticsNode().boundsInRoot
        assertEquals(left.top, right.top, 1f)
        assertTrue(left.right < right.left)
        compose.runOnIdle { saving.value = true }
        again.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertTrue(taps.isEmpty()) }
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun keyboardFocusFollowsTheRatingOrderInOneColumn() {
        show("ro")
        compose.runOnIdle { input.requestInputMode(InputMode.Keyboard) }
        compose.onNodeWithText("Din nou").performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        for (next in listOf("Greu", "Bine", "Ușor")) {
            compose.runOnIdle { assertTrue(focus.moveFocus(FocusDirection.Next)) }
            compose.onNodeWithText(next).assertIsFocused()
        }
    }
}
