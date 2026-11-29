package app.lesson

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.*
import app.lesson.ui.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicBoolean

/** Runs real Compose editors and real Room writes in an isolated test database. */
@RunWith(AndroidJUnit4::class)
class EditorAndHomeworkTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var db: LessonDatabase
    private val date = LocalDate.of(2026, 11, 28).toEpochDay()

    @Before fun createDatabase() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,
            LessonDatabase::class.java).build()
    }
    @After fun closeDatabase() { db.close() }

    @Test fun todayTimetableFollowsTheClockAcrossMidnight() {
        val before = LocalDateTime.of(2026, 11, 29, 23, 59)
        val clock = mutableStateOf(before)
        val subjects = listOf(SubjectEntity(1, "Sunday class"), SubjectEntity(2, "Monday class"))
        val lessons = listOf(
            LessonEntity(1, 1, 7, 23 * 60, 60, room = "Sunday classroom"),
            LessonEntity(2, 2, 1, 0, 45, room = "Monday classroom")
        )
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(
                        subjects, lessons, emptyList(), before.toLocalDate().toEpochDay(),
                        onDate = {}, todayMode = true, onAdd = {}, onEdit = {}, onDelete = {},
                        onToggle = {}, clock = clock
                    )
                }
            }
        }
        compose.onNodeWithText("Sunday classroom").assertIsDisplayed()
        compose.runOnIdle { clock.value = before.plusMinutes(1) }
        compose.onNodeWithText("Monday classroom").assertIsDisplayed()
        compose.onNodeWithText("Sunday classroom").assertDoesNotExist()
    }

    @Test fun editorPersistsAlternatingWeekAndTeacher() {
        val subject = SubjectEntity(1, "Mathematics")
        runBlocking { db.dao().upsertSubject(subject) }
        val saved = AtomicBoolean(false)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    EditSheet(EditRequest("lesson"), listOf(subject), date, {}, { value ->
                        db.dao().upsertLesson(value as LessonEntity)
                        saved.set(true)
                    }, {})
                }
            }
        }
        compose.onNodeWithText("Week B").performScrollTo().performClick()
        compose.onNodeWithText("Teacher (optional)").performScrollTo().performTextInput("Éva Павлова")
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.waitUntil(10_000) { saved.get() }
        val lesson = runBlocking { db.dao().allLessons().single() }
        assertEquals(LessonRecurrence.WEEK_B, lesson.recurrence)
        assertEquals("Éva Павлова", lesson.teacher)
    }

    @Test fun subjectEditorValidatesAndPersistsUnicodeNameAfterStateRestore() {
        val saved = AtomicBoolean(false)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    EditSheet(EditRequest("subject"), emptyList(), date, {}, { value ->
                        db.dao().upsertSubject(value as SubjectEntity)
                        saved.set(true)
                    }, {})
                }
            }
        }
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Subject name").performTextInput("Învățământ — Алгебра")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Învățământ — Алгебра").assertExists()
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        compose.waitUntil(10000) { saved.get() }
        runBlocking { assertEquals("Învățământ — Алгебра", db.dao().allSubjects().single().name) }
    }

    @Test fun assignmentEditorSavesRealHomeworkWithSelectedSubjectAndDate() {
        val subject = SubjectEntity(1, "Matematică")
        runBlocking { db.dao().upsertSubject(subject) }
        val saved = AtomicBoolean(false)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    EditSheet(EditRequest("homework"), listOf(subject), date, {}, { value ->
                        db.dao().upsertHomework(value as HomeworkEntity)
                        saved.set(true)
                    }, {})
                }
            }
        }
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("What needs to be done?").performTextInput("Read pages 8–10")
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        compose.waitUntil(10000) { saved.get() }
        runBlocking {
            val task = db.dao().allHomework().single()
            assertEquals("Read pages 8–10", task.text)
            assertEquals(1L, task.subjectId)
            assertEquals(date, task.dueEpochDay)
            assertFalse(task.completed)
        }
    }

    @Test fun completedAssignmentsRemainAccessibleThroughDoneFilter() {
        val subject = SubjectEntity(1, "Matematică")
        runBlocking {
            db.dao().upsertSubject(subject)
            db.dao().upsertHomework(HomeworkEntity(1, 1, "Read pages 8–10", date))
        }
        compose.setContent {
            val tasks by db.dao().observeHomework().collectAsState(initial = emptyList())
            val scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(listOf(subject), emptyList(), tasks, date, {}, false,
                        {}, {}, {}, { task -> scope.launch { db.dao().setHomeworkCompleted(task.id, !task.completed) } })
                }
            }
        }
        compose.onNodeWithContentDescription("Read pages 8–10").performScrollTo().performClick()
        compose.waitUntil(10000) { runBlocking { db.dao().allHomework().single().completed } }
        compose.onNodeWithText("Done", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithContentDescription("Read pages 8–10").performScrollTo().assertIsOn()
        compose.onNodeWithContentDescription("Read pages 8–10").performClick()
        compose.waitUntil(10000) { runBlocking { !db.dao().allHomework().single().completed } }
        runBlocking { assertEquals(1, db.dao().allHomework().size) }
    }
}
