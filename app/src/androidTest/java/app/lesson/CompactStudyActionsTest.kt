package app.lesson

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.ai.SmartSuggestionProgress
import app.lesson.data.GradeEntity
import app.lesson.data.NoteEntity
import app.lesson.data.SubjectEntity
import app.lesson.ui.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CompactStudyActionsTest {
    @get:Rule val compose = createComposeRule()
    private val subject = SubjectEntity(1, "Math")

    private fun compact(language: String, tab: Int? = null, content: @Composable () -> Unit) {
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalWords provides Words(language), LocalDensity provides Density(density, 2f)) {
                LessonTheme(Preferences(reducedMotion = true)) {
                    Box(Modifier.width(320.dp).fillMaxHeight().statusBarsPadding()) {
                        content()
                        if (tab != null) LessonDock(
                            selected = tab, onSelect = {}, onMenu = {}, reducedMotion = true,
                            modifier = Modifier.align(Alignment.BottomCenter).testTag("expanded-dock"),
                        )
                    }
                }
            }
        }
    }

    @Test fun russianResetIsReachable() = checkReset("ru", "Убрать последнюю", "Очистить предмет")
    @Test fun romanianResetIsReachable() = checkReset("ro", "Anulează ultima", "Golește disciplina")
    @Test fun englishResetIsReachable() = checkReset("en", "Undo last", "Clear subject")

    private fun checkReset(language: String, undoLabel: String, clearLabel: String) {
        compact(language) { GradeForecast(listOf(subject), emptyList(), subject.id) }
        for (value in listOf("7", "9")) {
            compose.onNode(hasText(value) and hasClickAction()).performScrollTo().performClick()
        }
        val undo = compose.onNodeWithText(undoLabel).performScrollTo().assertHasClickAction()
        val clear = compose.onNodeWithText(clearLabel).performScrollTo().assertHasClickAction()
        val undoBounds = undo.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val clearBounds = clear.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Reset must wrap below undo in $language", clearBounds.top >= undoBounds.bottom)
        assertTrue("Reset must have a touch target", clearBounds.width >= with(compose.density) { 48.dp.toPx() } - 1f)
        // A semantics click alone also succeeds on a zero-width button.
        clear.performTouchInput { click() }
        compose.onNodeWithText(clearLabel).assertDoesNotExist()
        compose.onNodeWithText(undoLabel).assertDoesNotExist()
    }

    @Test fun russianExamAndUrgentChipsRemainSelectable() {
        val kind = mutableStateOf("HOMEWORK")
        val importance = mutableStateOf(1)
        compact("ru") {
            Column(Modifier.padding(horizontal = 24.dp).verticalScroll(rememberScrollState())) {
                HomeworkKindChoices(kind.value) { kind.value = it }
                HomeworkImportanceChoices(importance.value) { importance.value = it }
            }
        }
        for (label in listOf("Контрольная", "Срочная")) {
            val chip = compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
            chip.performTouchInput { click() }
            chip.assertIsSelected()
        }
        compose.runOnIdle {
            assertEquals("EXAM", kind.value)
            assertEquals(3, importance.value)
        }
    }

    @Test fun notePhotoButtonsWrapAndInvokeSeparateActions() {
        val actions = mutableListOf<String>()
        compact("ru") {
            Box(Modifier.padding(horizontal = 24.dp)) {
                NotePhotoChoices({ actions.add("camera") }, { actions.add("picker") })
            }
        }
        val camera = compose.onNodeWithText("Сделать фото").assertIsDisplayed()
        val picker = compose.onNodeWithText("Выбрать фото").assertIsDisplayed()
        assertTrue(picker.fetchSemanticsNode().boundsInRoot.top >= camera.fetchSemanticsNode().boundsInRoot.bottom)
        camera.performTouchInput { click() }
        picker.performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("camera", "picker"), actions) }
    }

    @Test fun tutorSuggestionCancelRemainsTappableInEachLanguage() {
        val languages = listOf("ru" to "Отмена", "ro" to "Anulează", "en" to "Cancel")
        val cancelled = mutableListOf<String>()
        compact("ru") {
            Column(Modifier.padding(horizontal = 16.dp).verticalScroll(rememberScrollState())) {
                languages.forEach { (code, _) ->
                    CompositionLocalProvider(LocalWords provides Words(code)) {
                        SmartSuggestionProgress { cancelled.add(code) }
                    }
                }
            }
        }
        languages.forEach { (_, label) ->
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed().performTouchInput { click() }
        }
        compose.runOnIdle { assertEquals(languages.map { it.first }, cancelled) }
    }

    @Test fun lastNoteOpensAboveExpandedDock() {
        val notes = (1L..12L).map { NoteEntity(it, "Notița $it", "Text") }
        var opened: NoteEntity? = null
        compact("ro", tab = -1) {
            LibraryScreen(
                notes = notes, books = emptyList(), subjects = listOf(subject), query = "", onQuery = {},
                indexes = emptyList(), indexingIds = emptySet(), onAdd = {}, onImport = {}, onEdit = { opened = it },
                onDelete = {}, onOpen = { _, _ -> }, onIndex = {}, onAssign = { _, _ -> },
                search = { _, _ -> emptyList() }, onAi = {},
            )
        }
        tapFinalRow("note-12", notes.last().title)
        compose.runOnIdle { assertEquals(notes.last(), opened) }
    }

    @Test fun lastGradeOpensAboveExpandedDock() {
        val grades = (1L..12L).map {
            GradeEntity(it, subject.id, 8.0, dateEpochDay = 20_000L - it, label = "Тест $it")
        }
        var opened: EditRequest? = null
        compact("ru", tab = 2) {
            ProgressScreen(listOf(subject), grades, onAdd = {}, onEdit = { opened = it }, onDelete = {})
        }
        tapFinalRow("grade-12", grades.last().label)
        compose.runOnIdle { assertEquals(grades.last(), opened?.entity) }
    }

    private fun tapFinalRow(key: String, marker: String) {
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).performScrollToKey(key)
        val row = compose.onNode(hasText(marker, substring = true) and hasClickAction()).assertIsDisplayed()
        val bounds = row.fetchSemanticsNode().boundsInRoot
        val dock = compose.onNodeWithTag("expanded-dock").fetchSemanticsNode().boundsInRoot
        assertTrue("$marker ends at ${bounds.bottom}, dock begins at ${dock.top}", bounds.bottom <= dock.top + 1f)
        row.performTouchInput { click() }
    }
}
