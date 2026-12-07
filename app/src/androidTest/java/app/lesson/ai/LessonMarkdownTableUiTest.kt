package app.lesson.ai

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.ui.LessonTheme
import app.lesson.ui.Preferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessonMarkdownTableUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun wideTableWrapsTextAndScrollsAtLargeFontSize() {
        val longCell = "Both plants use sunlight to make their own food."
        val source = """
            | Explanation | Example | Result |
            | :--- | :---: | ---: |
            | $longCell | | **Photosynthesis** |
        """.trimIndent()

        compose.setContent {
            val density = Density(LocalDensity.current.density, fontScale = 2f)
            CompositionLocalProvider(LocalDensity provides density) {
                LessonTheme(Preferences(theme = "amoled")) {
                    Box(Modifier.width(230.dp)) { LessonMarkdown(source) }
                }
            }
        }

        val table = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.CollectionInfo))
            .fetchSemanticsNode().config[SemanticsProperties.CollectionInfo]
        assertEquals(2, table.rowCount)
        assertEquals(3, table.columnCount)

        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(longCell).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.single().lineCount > 1)
        compose.onNodeWithText("Photosynthesis").assertIsNotDisplayed()
            .performScrollTo().assertIsDisplayed()
    }
}
