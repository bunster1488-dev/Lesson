package app.lesson

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.ui.LessonTheme
import app.lesson.ui.Preferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TypographyTest {
    @get:Rule val compose = createComposeRule()

    @Test fun titleAndBodyWrapInThreeLanguagesAtTwoHundredPercent() {
        val samples = listOf(
            Sample("Your study timetable", "Review your notes and get ready for tomorrow’s science lesson."),
            Sample("Расписание занятий", "Повторите конспект и подготовьтесь к завтрашнему уроку физики."),
            Sample("Orarul tău de studiu", "Recitește notițele și pregătește-te pentru lecția de științe de mâine.")
        )
        val sample = mutableStateOf(samples.first())
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, 2f)) {
                LessonTheme(Preferences()) {
                    Column(Modifier.width(248.dp)) {
                        Text(sample.value.title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall)
                        Text(sample.value.body, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }

        for (localized in samples) {
            compose.runOnIdle { sample.value = localized }
            val title = compose.onNodeWithText(localized.title).assertIsDisplayed().textLayout()
            val body = compose.onNodeWithText(localized.body).assertIsDisplayed().textLayout()
            assertNotNull(title.layoutInput.style.fontFamily)
            assertNotNull(body.layoutInput.style.fontFamily)
            assertNotEquals(title.layoutInput.style.fontFamily, body.layoutInput.style.fontFamily)
            for ((layout, source) in listOf(title to localized.title, body to localized.body)) {
                assertEquals(2f, layout.layoutInput.density.fontScale, 0f)
                assertTrue("Expected wrapped lines for $source", layout.lineCount > 1)
                assertFalse("Text must fit the available width", layout.didOverflowWidth)
                assertFalse("Text must fit the available height", layout.didOverflowHeight)
                assertEquals(source.length, layout.getLineEnd(layout.lineCount - 1, visibleEnd = true))
            }
        }
    }

    private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(layouts) }
        return layouts.single()
    }

    private data class Sample(val title: String, val body: String)
}
