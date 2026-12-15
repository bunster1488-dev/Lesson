package app.lesson

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.data.*
import app.lesson.ui.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real Planner actions, full sheet, and Room writes. No device clock, calendar, or account changes. */
@RunWith(AndroidJUnit4::class)
class WinterBreakAssignmentUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var database: LessonDatabase
    private val dao get() = database.dao()
    private val now = Instant.parse("2026-12-24T12:00:00Z")
        .atZone(ZoneId.of("Europe/Chisinau")).toLocalDateTime()
    private val today = now.toLocalDate().toEpochDay()
    private val firstClass = LocalDate.of(2027, 1, 11)
    private val words = Words("ru")
    private val writes = AtomicInteger()
    private val original = HomeworkEntity(
        id = 19, subjectId = 1, text = "Построй график", dueEpochDay = today,
        importance = 2, stepsJson = HomeworkSteps.encode(listOf(HomeworkStep("Оси", done = true))),
    )

    @Before fun startPlanner() {
        database = Room.inMemoryDatabaseBuilder(compose.activity.applicationContext, LessonDatabase::class.java).build()
        val subject = SubjectEntity(1, "Алгебра")
        val lesson = LessonEntity(1, 1, 1, 9 * 60)
        val closed = runBlocking {
            dao.upsertSubject(subject)
            dao.upsertLesson(lesson)
            dao.upsertHomework(original)
            for (day in (today + 1) until firstClass.toEpochDay()) dao.closeLessonDay(LessonDayClosureEntity(day))
            dao.allLessonDayClosures().map { it.epochDay }.toSet()
        }
        assertEquals(17, closed.size)
        val tasks = dao.observeHomework()
        val changes = dao.observeScheduleChanges()
        val subjects = listOf(subject)
        val lessons = listOf(lesson)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides words) {
                LessonTheme(Preferences(reducedMotion = true, haptics = false)) {
                    var form by remember { mutableStateOf<EditRequest?>(null) }
                    val clock = remember { mutableStateOf(now) }
                    val scope = rememberCoroutineScope()
                    val assignments by tasks.collectAsState(initial = listOf(original))
                    val exceptions by changes.collectAsState(initial = emptyList())
                    PlannerScreen(
                        subjects, lessons, assignments, today, onDate = {}, todayMode = false,
                        onAdd = {}, onEdit = { form = it }, onDelete = {}, onToggle = {},
                        clock = clock, closedLessonDays = closed, schoolClass = "7A",
                        scheduleChanges = exceptions, assignmentView = "ALL:DUE:dates",
                        onAssignmentDeadline = { task, day ->
                            writes.incrementAndGet()
                            scope.launch { dao.setHomeworkDueDay(task.id, day) }
                        },
                    )
                    form?.let { request ->
                        EditSheet(
                            request, subjects, today, onDismiss = { form = null },
                            onSave = {
                                writes.incrementAndGet()
                                dao.upsertHomework(it as HomeworkEntity)
                            },
                            onAddSubject = {},
                            nextHomeworkLessonDay = { id ->
                                rememberNextAssignmentLesson(
                                    id, clock.value, lessons, subjects, closed, emptySet(),
                                    emptyMap(), exceptions, "7A",
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    @After fun close() { if (::database.isInitialized) database.close() }

    private fun row() {
        compose.onNodeWithTag("planner-list").performScrollToKey("homework-${original.id}")
    }

    private fun openFull() {
        row()
        compose.onNode(hasText(original.text) and hasClickAction()).assertIsDisplayed().performClick()
    }

    // The menu, picker, and sheet live in separate windows. Use their real accessibility actions
    // rather than injecting app-window coordinates into a popup.
    private fun SemanticsNodeInteraction.activate() {
        assertIsDisplayed().assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick) {
            assertTrue(it())
        }
    }

    private fun openQuick() {
        row()
        compose.onNodeWithTag("assignment-actions-${original.id}").assertIsDisplayed().performClick()
        compose.onNodeWithText("Перенести срок").activate()
    }

    private fun dateLabel(day: LocalDate) = day.format(DateTimeFormatter.ofPattern("d MMM yyyy", words.locale))
    private fun nextLabel(day: LocalDate) = "К следующему уроку · " + dateLabel(day)

    // The calculation deliberately runs on Dispatchers.Default; Compose idleness alone isn't enough.

    private fun awaitText(label: String): SemanticsNodeInteraction {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().size == 1 }
        return compose.onNodeWithText(label)
    }

    private fun waitFor(label: String): SemanticsNodeInteraction =
        awaitText(label).performScrollTo().assertIsDisplayed()

    private fun chooseNextInFullEditor() {
        val label = "К следующему уроку"
        val chip = awaitText(label)
        // Bring the row into the sheet's vertical viewport first. performScrollTo() only
        // scrolls the nearest scrollable ancestor, which for the chip is the horizontal row.
        val shortcuts = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange) and
            hasAnyDescendant(hasText(label) and hasClickAction())
        compose.onNode(shortcuts).performScrollTo().assertIsDisplayed()
        chip.performScrollTo().activate()
    }

    private fun assertUnchanged() {
        compose.waitForIdle()
        assertEquals(0, writes.get())
        assertEquals(listOf(original), runBlocking { dao.allHomework() })
    }

    private fun assertSavedAndReopen(day: LocalDate) {
        val expected = original.copy(dueEpochDay = day.toEpochDay())
        // Wait for the real Room observer and Planner group to catch up before reopening.
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Позже · " + dateLabel(day)).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText(words.save).fetchSemanticsNodes().isEmpty()
        }
        assertEquals(listOf(expected), runBlocking { dao.allHomework() })
        assertEquals(1, writes.get())
        openFull()
        compose.onNode(hasSetTextAction() and hasText(day.toString())).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(words.cancel).performScrollTo().activate()
        assertEquals(1, writes.get())
        assertEquals(listOf(expected), runBlocking { dao.allHomework() })
    }

    @Test fun quickActionPreviewsJanuaryElevenAndWaitsForPickerSave() {
        openQuick()
        waitFor(nextLabel(firstClass)).activate()
        compose.onNodeWithText(words.save).assertIsDisplayed()
        assertUnchanged()
        compose.onNodeWithText(words.cancel).activate()
        waitFor(nextLabel(firstClass))
        assertUnchanged()
        compose.onNodeWithText(nextLabel(firstClass)).activate()
        compose.onNodeWithText(words.save).activate()
        assertSavedAndReopen(firstClass)
    }

    @Test fun fullEditorDiscardsDraftThenSavesJanuaryElevenOnlyOnce() {
        openFull()
        chooseNextInFullEditor()
        compose.onNode(hasSetTextAction() and hasText(firstClass.toString())).assertExists()
        assertUnchanged()
        compose.onNodeWithText(words.cancel).performScrollTo().activate()
        compose.onNodeWithText("Не сохранять").activate()
        assertUnchanged()
        openFull()
        compose.onNode(hasSetTextAction() and hasText(now.toLocalDate().toString())).assertExists()
        chooseNextInFullEditor()
        compose.onNodeWithText(words.save).performScrollTo().activate()
        assertSavedAndReopen(firstClass)
    }

    @Test fun cancellationRefreshesOpenQuickActionWithoutSavingAnObsoleteDate() {
        openQuick()
        waitFor(nextLabel(firstClass))
        runBlocking {
            dao.upsertScheduleChange(ScheduleChangeEntity(
                epochDay = firstClass.toEpochDay(), className = "7A", lessonNumber = 1,
                kind = "CANCELLED", createdAt = 0L,
            ))
        }
        val later = firstClass.plusWeeks(1)
        waitFor(nextLabel(later))
        compose.onNodeWithText(nextLabel(firstClass)).assertDoesNotExist()
        assertUnchanged()
        compose.onNodeWithText(nextLabel(later)).activate()
        compose.onNodeWithText(words.save).activate()
        assertSavedAndReopen(later)
    }
}
