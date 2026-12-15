package app.lesson

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.*
import app.lesson.ui.*
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NoteAssignmentReopenSmokeTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val fileName = "note-reopen-${UUID.randomUUID()}.db"
    private val day = LocalDate.of(2026, 12, 7)
    private val note = NoteEntity(41, "Клетка", "Нарисуй ядро.", updatedAt = 1234L)

    @After fun cleanUp() { context.deleteDatabase(fileName) }

    @Test fun saveFromLibraryAndEditTheSameAssignmentAfterReopeningRoom() {
        val text = note.title + "\n" + note.text
        val saved = visit(library = true) { dao ->
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
                .performScrollToKey("note-${note.id}")
            compose.onNodeWithContentDescription("Действия").performClick()
            compose.onNodeWithText("В задание").performClick()
            compose.onNode(hasSetTextAction() and hasText(text)).assertExists()
            compose.onNodeWithText("Сохранить").assertIsNotEnabled()
            compose.onNodeWithText("Предмет").performClick()
            compose.onNodeWithText("Биология").performClick()
            compose.onNodeWithText("Без срока").assertIsSelected()
            assertTrue(runBlocking { dao.allHomework().isEmpty() })
        }
        assertEquals(text, saved.text)
        assertEquals(2L, saved.subjectId)
        assertEquals(NO_HOMEWORK_DEADLINE, saved.dueEpochDay)

        val corrected = "$text Подпиши рисунок."
        val updated = visit(library = false) {
            compose.onNodeWithTag("planner-list").performScrollToKey("homework-${saved.id}")
            compose.onNode(hasText(text) and hasClickAction()).assertIsDisplayed().performClick()
            compose.onNode(hasText("Без срока") and isSelected()).assertExists()
            compose.onNode(hasSetTextAction() and hasText(text)).performTextReplacement(corrected)
        }
        assertEquals(saved.copy(text = corrected), updated)
    }

    // Each visit starts a fresh Activity and a fresh Room connection; only the private file survives.
    private fun visit(library: Boolean, beforeSave: (LessonDao) -> Unit): HomeworkEntity {
        val database = Room.databaseBuilder(context, LessonDatabase::class.java, fileName).build()
        try {
            val dao = database.dao()
            if (library) runBlocking {
                dao.upsertSubject(SubjectEntity(1, "Алгебра"))
                dao.upsertSubject(SubjectEntity(2, "Биология"))
                dao.upsertNote(note)
            }
            val subjects = runBlocking { dao.observeSubjects().first() }
            val notes = runBlocking { dao.observeNotes().first() }
            val homework = runBlocking { dao.observeHomework().first() }
            val form = mutableStateOf<EditRequest?>(null)
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        CompositionLocalProvider(LocalWords provides Words("ru")) {
                            LessonTheme(Preferences(reducedMotion = true, haptics = false)) {
                                if (library) LibraryScreen(
                                    notes, emptyList(), subjects, "", {}, emptyList(), emptySet(),
                                    onAdd = {}, onImport = {}, onEdit = {}, onDelete = {}, onOpen = { _, _ -> },
                                    onIndex = {}, onAssign = { _, _ -> }, search = { _, _ -> emptyList() }, onAi = {},
                                    onNoteAssignment = { if (form.value == null) form.value = it },
                                ) else PlannerScreen(
                                    subjects, emptyList(), homework, day.toEpochDay(), onDate = {}, todayMode = false,
                                    onAdd = {}, onEdit = { form.value = it }, onDelete = {}, onToggle = {},
                                    clock = remember { mutableStateOf(day.atTime(12, 0)) }, assignmentView = "ALL:DUE:dates",
                                )
                                form.value?.let { request ->
                                    EditSheet(request, subjects, day.toEpochDay(), onDismiss = { form.value = null },
                                        onSave = { dao.upsertHomework(it as HomeworkEntity) }, onAddSubject = {})
                                }
                            }
                        }
                    }
                }
                beforeSave(dao)
                compose.onNodeWithText("Сохранить").performScrollTo().assertIsEnabled().performClick()
                compose.waitUntil(20_000) { form.value == null }
            }
            return runBlocking {
                assertEquals(note, dao.allNotes().single())
                dao.allHomework().single()
            }
        } finally {
            database.close()
        }
    }
}
