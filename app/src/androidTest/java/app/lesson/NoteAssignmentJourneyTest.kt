package app.lesson

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.data.*
import app.lesson.ui.*
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The real library menu and editor, with writes isolated to this test's in-memory Room. */
@RunWith(AndroidJUnit4::class)
class NoteAssignmentJourneyTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var database: LessonDatabase
    private val dao get() = database.dao()
    private val source = NoteEntity(41, "Клетка", "Повтори § 7.\nНарисуй ядро.")
    private val subjects = listOf(SubjectEntity(1, "Математика"), SubjectEntity(2, "Биология"))
    private val writes = AtomicInteger()

    @Before fun open() {
        database = Room.inMemoryDatabaseBuilder(compose.activity.applicationContext, LessonDatabase::class.java).build()
    }

    @After fun close() { database.close() }

    private fun library(language: String, note: NoteEntity = source) {
        val notes = runBlocking {
            subjects.forEach { dao.upsertSubject(it) }
            dao.upsertNote(note)
            dao.allNotes()
        }
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words(language)) {
                LessonTheme(Preferences()) {
                    var form by rememberSaveable { mutableStateOf<EditRequest?>(null) }
                    LibraryScreen(
                        notes = notes, books = emptyList(), subjects = subjects, query = "", onQuery = {},
                        indexes = emptyList(), indexingIds = emptySet(), onAdd = {}, onImport = {},
                        onEdit = { error("Opening an assignment should not edit the note") },
                        onDelete = { error("Creating a draft should not delete the note") },
                        onOpen = { _, _ -> }, onIndex = {}, onAssign = { _, _ -> },
                        search = { _, _ -> emptyList() }, onAi = {},
                        onNoteAssignment = { if (form == null) form = it },
                    )
                    form?.let { request ->
                        EditSheet(request, subjects, LocalDate.of(2026, 12, 7).toEpochDay(),
                            onDismiss = { form = null },
                            onSave = { value ->
                                dao.upsertHomework(value as HomeworkEntity)
                                writes.incrementAndGet()
                            },
                            onAddSubject = {},
                        )
                    }
                }
            }
        }
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
            .performScrollToKey("note-" + note.id)
    }

    private fun openDraft(actions: String = "Действия", create: String = "В задание") {
        compose.onNodeWithContentDescription(actions).assertIsDisplayed().performClick()
        compose.onNodeWithText(create).assertIsDisplayed().performClick()
    }

    @Test fun backAndCancelLeaveNoAssignmentAndDoNotChangeTheNote() {
        library("ru")
        openDraft()
        compose.onNodeWithText("Сохранить").assertIsNotEnabled()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Сохранить").assertDoesNotExist()
        openDraft()
        compose.onNodeWithText("Отмена").performClick()
        compose.onNodeWithText("Сохранить").assertDoesNotExist()
        assertEquals(0, writes.get())
        runBlocking {
            assertTrue(dao.allHomework().isEmpty())
            assertEquals(source, dao.allNotes().single())
        }
    }

    @Test fun selectedSubjectAndEditedTextSaveOnlyOnceWithoutInventingADeadline() {
        library("ru")
        openDraft()
        val combined = source.title + "\n" + source.text
        val edited = combined + "\nПодпиши рисунок."
        compose.onNode(hasSetTextAction() and hasText(combined)).performTextReplacement(edited)
        compose.onNodeWithText("Сохранить").assertIsNotEnabled()
        compose.onNodeWithText("Предмет").performScrollTo().performClick()
        compose.onNodeWithText("Биология").performClick()
        compose.onNodeWithText("Без срока").performScrollTo().assertIsSelected()
        assertEquals(0, writes.get())
        compose.onNodeWithText("Сохранить").performScrollTo().assertIsEnabled().performTouchInput { doubleClick() }
        compose.waitUntil(10_000) { writes.get() > 0 }
        compose.onNodeWithText("Сохранить").assertDoesNotExist()
        assertEquals(1, writes.get())
        runBlocking {
            val saved = dao.allHomework().single()
            assertEquals(2L, saved.subjectId)
            assertEquals(edited, saved.text)
            assertEquals(NO_HOMEWORK_DEADLINE, saved.dueEpochDay)
            assertFalse(saved.completed)
            assertEquals(source, dao.allNotes().single())
        }
    }

    @Test fun titleOnlyNoteInRomanianHasNoExtraTextOrDate() {
        val note = source.copy(title = "Recitește lecția", text = "")
        library("ro", note)
        openDraft("Mai multe acțiuni", "Creează o temă")
        compose.onNode(hasSetTextAction() and hasText(note.title)).assertExists()
        compose.onNodeWithText("Fără termen").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Salvează").assertIsNotEnabled()
    }

    @Test fun longNoteNeedsConsentAndCannotSplitASurrogatePair() {
        val start = "x".repeat(19_996)
        val note = source.copy(title = "AB", text = start + "🌿 end")
        library("en", note)
        openDraft("More actions", "Create assignment")
        compose.onNodeWithText("Copy the beginning?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Save").assertDoesNotExist()
        openDraft("More actions", "Create assignment")
        compose.onNodeWithText("Copy beginning").performClick()
        compose.onNode(hasSetTextAction() and hasText("AB\n" + start)).assertExists()
        assertEquals(0, writes.get())
        runBlocking { assertEquals(note, dao.allNotes().single()) }
    }
}
