package app.lesson.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfReaderControlsTest {
    @get:Rule val compose = createComposeRule()
    private var page by mutableIntStateOf(148)
    private var pages by mutableIntStateOf(250)
    private var loading by mutableStateOf(false)
    private var reset by mutableStateOf(true)
    private val taps = mutableListOf<String>()

    private fun show(language: String, scale: Float = 2f) {
        compose.setContent {
            val density = Density(LocalDensity.current.density, scale)
            CompositionLocalProvider(LocalWords provides Words(language), LocalDensity provides density) {
                LessonTheme(Preferences(reducedMotion = true)) {
                    Box(Modifier.width(320.dp).testTag("pdf-controls")) {
                        PdfReaderControls(
                            page, pages, loading, reset,
                            onPrevious = { taps.add("previous") },
                            onResetZoom = { taps.add("reset") },
                            onNext = { taps.add("next") },
                        )
                    }
                }
            }
        }
    }

    @Test fun russian() = verify("ru", "Предыдущая страница", "Страница", "Следующая страница")
    @Test fun romanian() = verify("ro", "Pagina precedentă", "Pagina", "Pagina următoare")
    @Test fun english() = verify("en", "Previous page", "Page", "Next page")

    private fun verify(language: String, previous: String, label: String, next: String) {
        show(language)
        val frame = compose.onNodeWithTag("pdf-controls").fetchSemanticsNode().boundsInRoot
        val minimum = with(compose.density) { 48.dp.toPx() } - 1f
        for ((number, total) in listOf(149 to 250, 999 to 1000)) {
            compose.runOnIdle { page = number - 1; pages = total; taps.clear() }
            val controls = listOf(compose.onNodeWithContentDescription(previous),
                compose.onNodeWithText("100%"), compose.onNodeWithContentDescription(next))
            val bounds = controls.map { button ->
                val area = button.assertIsDisplayed().assertIsEnabled().fetchSemanticsNode().boundsInRoot
                assertTrue("$language $number: $area", area.width >= minimum && area.height >= minimum)
                assertTrue(area.left >= frame.left && area.right <= frame.right)
                area
            }
            val value = "$number / $total"
            val counter = compose.onNodeWithContentDescription("$label $value").assertIsDisplayed()
            val area = counter.fetchSemanticsNode().boundsInRoot
            assertTrue(bounds[0].right <= area.left && area.right <= bounds[1].left && bounds[1].right <= bounds[2].left)
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText("PDF · $value", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertTrue(layout.lineCount > 1)
            assertFalse(layout.didOverflowWidth || layout.didOverflowHeight)
            controls.forEach { it.performTouchInput { click() } }
            compose.runOnIdle { assertEquals(listOf("previous", "reset", "next"), taps) }
        }
    }

    @Test fun boundariesAndLoadingKeepTheirDisabledActions() {
        page = 0
        reset = false
        show("en", scale = 1f)
        val previous = compose.onNodeWithContentDescription("Previous page")
        val next = compose.onNodeWithContentDescription("Next page")
        previous.assertIsNotEnabled().performTouchInput { click() }
        compose.onNodeWithText("100%").assertIsNotEnabled().performTouchInput { click() }
        next.assertIsEnabled()
        compose.runOnIdle { page = pages - 1 }
        previous.assertIsEnabled()
        next.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { page = 1; loading = true }
        previous.assertIsNotEnabled().performTouchInput { click() }
        next.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { page = 0; pages = 0; loading = false }
        compose.onNodeWithText("—").assertIsDisplayed()
        previous.assertIsNotEnabled()
        next.assertIsNotEnabled()
        compose.runOnIdle { assertTrue(taps.isEmpty()) }
    }
}
