package app.lesson

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.data.SubjectEntity
import app.lesson.ui.EditRequest
import app.lesson.ui.EditSheet
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SubjectColorEditorTest {
    @get:Rule val compose = createComposeRule()

    @Test fun russian() = verify("ru", listOf(
        "Светло-серый", "Зелёный", "Голубой", "Оранжевый", "Фиолетовый", "Розовый", "Бирюзовый",
    ))

    @Test fun romanian() = verify("ro", listOf(
        "Gri deschis", "Verde", "Albastru", "Portocaliu", "Violet", "Roz", "Turcoaz",
    ))

    @Test fun english() = verify("en", listOf(
        "Light grey", "Green", "Blue", "Orange", "Purple", "Pink", "Teal",
    ))

    private fun verify(language: String, labels: List<String>) {
        val words = Words(language)
        val subject = SubjectEntity(id = 42, name = "Biologie")
        val saved = mutableListOf<Any>()
        compose.setContent {
            CompositionLocalProvider(LocalWords provides words) {
                LessonTheme(Preferences(reducedMotion = true, haptics = false)) {
                    EditSheet(EditRequest("subject", subject), emptyList(), 20_000L,
                        onDismiss = {}, onSave = { saved.add(it) }, onAddSubject = {})
                }
            }
        }
        val group = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)
        val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and hasAnyAncestor(group)
        compose.onAllNodes(radio).assertCountEquals(7)
        compose.onNodeWithContentDescription(labels.first()).assertIsSelected()
        for (label in labels) {
            val swatch = compose.onNode(radio and hasContentDescription(label))
                .performScrollTo().assertIsDisplayed().assertIsEnabled().assertHasClickAction()
                .assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp)
            // Exercise the action exposed to accessibility services, not a coordinate tap.
            swatch.performSemanticsAction(SemanticsActions.OnClick) { assertTrue(label, it()) }
            swatch.assertIsSelected()
            compose.onAllNodes(radio and isSelected()).assertCountEquals(1)
        }
        compose.onNodeWithText(words.save).performScrollTo().assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
        compose.runOnIdle { assertEquals(subject.copy(color = 0xFF91DFD2.toInt()), saved.single()) }
    }
}
