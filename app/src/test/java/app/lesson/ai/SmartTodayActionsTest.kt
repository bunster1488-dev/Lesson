package app.lesson.ai

import androidx.room.Room
import app.lesson.data.HomeworkEntity
import app.lesson.data.HomeworkSteps
import app.lesson.data.LessonDatabase
import app.lesson.data.NO_HOMEWORK_DEADLINE
import app.lesson.data.SubjectEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class SmartTodayActionsTest {
    private lateinit var database: LessonDatabase
    private lateinit var actions: SmartTodayActions
    private val math = SubjectEntity(1, "Математика")
    private val assignment = HomeworkEntity(10, math.id, "Решить номера 215, 216 и 217", NO_HOMEWORK_DEADLINE)

    @Before fun setup() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LessonDatabase::class.java).build()
        actions = SmartTodayActions(database)
        runBlocking {
            database.dao().upsertSubject(math)
            database.dao().upsertHomework(assignment)
        }
    }

    @After fun close() = database.close()

    @Test fun partialNumbersAreSavedInPlannerAndUndoRestoresTheOriginal() = runBlocking {
        val result = AiResponseValidator.parse(
            """{"blocks":[{"kind":"HOMEWORK_ACTION","action":"PARTIAL","subjectId":1,"targetId":10,"exercises":["215","216"]}]}""",
            AiPromptRegistry[AiMode.HOMEWORK_ACTION_RESOLVER], emptyList(),
        )
        val preview = requireNotNull(actions.previewHomework(result))
        assertEquals(assignment, database.dao().homeworkForContext(assignment.id))
        assertFalse(preview.allStepsDone)
        val receipt = requireNotNull(actions.applyHomework(preview))
        val task = requireNotNull(database.dao().homeworkForContext(assignment.id))
        assertEquals(assignment.text, task.text)
        assertFalse(task.completed)
        assertEquals(
            mapOf("№ 215" to true, "№ 216" to true, "№ 217" to false),
            HomeworkSteps.decode(task.stepsJson).associate { it.text to it.done },
        )
        assertNull(actions.applyHomework(preview))
        assertTrue(actions.undoHomework(receipt))
        assertEquals(assignment, database.dao().homeworkForContext(assignment.id))
        assertFalse(actions.undoHomework(receipt))
    }

    @Test fun appends218WithoutLosingProgressAndOnlyExplicitCompletionMarksTheRecord() = runBlocking {
        val all = requireNotNull(actions.previewHomework(proposal(AiHomeworkIntent.PARTIAL, "215", "216", "217")))
        assertTrue(all.allStepsDone)
        assertFalse(requireNotNull(actions.applyHomework(all)).after.completed)

        val plus218 = requireNotNull(actions.previewHomework(proposal(AiHomeworkIntent.UPDATE, "218")))
        val updated = requireNotNull(actions.applyHomework(plus218)).after
        assertEquals(assignment.text + "\n№ 218", updated.text)
        assertEquals(listOf(true, true, true, false), HomeworkSteps.decode(updated.stepsJson).map { it.done })
        assertNull(actions.previewHomework(proposal(AiHomeworkIntent.UPDATE, "218")))
        assertNull(actions.previewHomework(proposal(AiHomeworkIntent.ADD, "218")))

        val finish = requireNotNull(actions.previewHomework(proposal(AiHomeworkIntent.COMPLETE)))
        assertTrue(requireNotNull(actions.applyHomework(finish)).after.completed)
        assertTrue(HomeworkSteps.decode(database.dao().allHomework().single().stepsJson).all { it.done })
    }

    @Test fun refusesAmbiguousOrStaleHomeworkAndAddsNewRecordsWithTheirRealIds() = runBlocking {
        val duplicate = assignment.copy(id = 11)
        database.dao().upsertHomework(duplicate)
        val ambiguous = proposal(AiHomeworkIntent.PARTIAL, "215")
        assertNull(actions.previewHomework(ambiguous))
        val active = requireNotNull(actions.previewHomework(ambiguous, activeHomeworkId = assignment.id))
        database.dao().upsertHomework(assignment.copy(text = "Решить № 216"))
        assertNull(actions.applyHomework(active))
        val preview = requireNotNull(actions.previewHomework(proposal(AiHomeworkIntent.ADD, "218")))
        val added = requireNotNull(actions.applyHomework(preview))
        assertTrue(added.after.id > 0)
        assertEquals("№ 218", database.dao().homeworkForContext(added.after.id)?.text)
        assertNull(actions.applyHomework(preview))
        assertTrue(actions.undoHomework(added))
        assertNull(database.dao().homeworkForContext(added.after.id))
    }

    @Test fun typedVocabularyCardRequestKeepsItsFocusAndStudiedWords() = runBlocking {
        val request = "Создай карточки из изученных английских слов"
        val study = ChatTurn("practice", "Я запомнил cat — кошка и bank — берег.",
            "Правильно, здесь bank означает берег реки.", AiStudyContext(subject = "Английский"))
        assertTrue(flashcardRequestWords.containsMatchIn(request))
        val input = JSONObject(actions.flashcardsInput(listOf(study), "ru", compact = true, request = request))
        assertEquals(request, input.getString("request"))
        val exchange = input.getJSONArray("learnedExchanges").getJSONObject(0)
        assertEquals(study.question, exchange.getString("student"))
        assertEquals(study.answer, exchange.getString("tutor"))
        assertTrue(database.lessCardsDao().allCards().isEmpty())
    }

    @Test fun previewsDeckDuplicatesAndSavesOnlyActualNewFsrsCards() = runBlocking {
        val dog = StudyPackCardDraft("  Dog ", "собака")
        val duplicate = StudyPackCardDraft("ＤＯＧ", "alt")
        val invalid = StudyPackCardDraft("No definition", "")
        assertNull(actions.saveCards(listOf(invalid), null, "English"))
        assertTrue(database.lessCardsDao().allDecks().isEmpty())
        val preview = actions.previewCards(listOf(dog, duplicate), null, "English")
        assertEquals(setOf(1), preview.duplicateIndexes)
        assertTrue(preview.canSave)
        val first = requireNotNull(actions.saveCards(listOf(dog, duplicate), null, "English"))
        assertEquals(1, first.count)
        val saved = requireNotNull(database.lessCardsDao().cardForContext(first.insertedIds.single()))
        assertEquals("Dog", saved.front)
        assertEquals(LocalDate.now().toEpochDay(), saved.dueEpochDay)
        assertEquals(0L, saved.reviewCount)
        val replay = requireNotNull(actions.saveCards(listOf(duplicate), null, "english"))
        assertEquals(first.deckId, replay.deckId)
        assertEquals(0, replay.count)
        assertEquals(1, database.lessCardsDao().allDecks().size)
        assertEquals(1, database.lessCardsDao().allCards().size)
    }

    private fun proposal(action: AiHomeworkIntent, vararg numbers: String) = AiBlockContent.HomeworkAction(
        action, math.id, assignment.id.takeUnless { action == AiHomeworkIntent.ADD }, "", numbers.toList(), null,
    )
}
