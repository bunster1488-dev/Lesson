package app.lesson.ai

import androidx.room.Room
import app.lesson.data.HomeworkEntity
import app.lesson.data.LessonDatabase
import app.lesson.data.SubjectEntity
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDeckEntity
import app.lesson.lesscards.LessCardsRating
import app.lesson.lesscards.LessCardsSchedule
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class SmartTodayDataTest {
    @Test fun usesScopedLocalFactsAndWritesOnlyExplicitCurrentActions() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val database = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).build()
        val packs = StudyPackStore(context)
        val packId = "smart-today-fractions"
        val date = LocalDate.now()
        val day = date.toEpochDay()
        try {
            withTimeout(15_000) {
                val data = SmartTodayData(context, database)
                assertTrue(data.candidates(1, date).first().isEmpty())

                val dao = database.dao()
                dao.upsertSubject(SubjectEntity(1, "Mathematics"))
                dao.upsertSubject(SubjectEntity(2, "History"))
                val fullText = "Read and solve the problems. ".repeat(10) + "Local appendix."
                val homework = HomeworkEntity(11, 1, fullText, day)
                dao.upsertHomework(homework)
                dao.upsertHomework(HomeworkEntity(12, 2, "Read chapter three", day))
                val card = LessCardsCardEntity(21, 31, "One-half plus one-quarter?", "Three-quarters", day)
                val cards = database.lessCardsDao()
                cards.upsertDeck(LessCardsDeckEntity(31, "Mathematics"))
                cards.upsertDeck(LessCardsDeckEntity(32, "Unlinked practice"))
                cards.upsertCard(card)
                cards.upsertCard(LessCardsCardEntity(22, 32, "An unlinked question", "An answer", day))

                val quiz = AiBlock(AiBlockKind.QUIZ, AiBlockContent.Quiz(
                    "One-half plus one-quarter?", listOf("3/4", "1/4"), correctIndex = 0,
                ), sourceId = null, quote = null)
                packs.save(StudyPack(packId, "Fractions", AiStudyContext(subject = "Mathematics"), "", listOf(quiz),
                    attempts = listOf(StudyPackAttempt(0, listOf("1"), StudyPackVerdict.INCORRECT))))

                val scoped = data.candidates(1, date, "en").first()
                assertEquals(setOf("homework:11", "card:21", "pack:$packId:0"), scoped.map { it.id }.toSet())
                assertTrue(scoped.all { it.subjectId == 1L })
                val assignment = scoped.single { it.kind == SmartKind.HOMEWORK }
                assertEquals(fullText, assignment.instructions)
                val providerInput = SmartTodayRules.input(SmartOptions(subjectId = 1), 15, scoped)
                assertFalse(providerInput.contains("Local appendix."))
                assertFalse(providerInput.contains(card.back))
                assertEquals(SmartOutcome.PENDING, data.complete(assignment, null, null))
                assertFalse(requireNotNull(dao.homeworkForContext(homework.id)).completed)
                dao.upsertHomework(homework.copy(importance = 3))
                assertEquals(SmartOutcome.UNAVAILABLE, data.complete(assignment, null, null, markHomework = true))
                val latest = data.candidates(1, date).first().single { it.kind == SmartKind.HOMEWORK }
                assertEquals(SmartOutcome.DONE, data.complete(latest, null, null, markHomework = true))
                assertTrue(requireNotNull(dao.homeworkForContext(homework.id)).completed)

                val review = scoped.single { it.kind == SmartKind.CARDS }
                assertEquals(SmartOutcome.DONE, data.complete(review, null, LessCardsRating.GOOD))
                val savedCard = requireNotNull(cards.cardForContext(card.id))
                val expected = LessCardsSchedule.review(card, savedCard.lastReviewEpochDay, LessCardsRating.GOOD)
                assertEquals(expected.nextDay(savedCard.lastReviewEpochDay, LessCardsRating.GOOD), savedCard.dueEpochDay)
                assertEquals(1L, savedCard.reviewCount)
                assertEquals(SmartOutcome.UNAVAILABLE, data.complete(review, null, LessCardsRating.GOOD))

                val mistake = scoped.single { it.kind == SmartKind.MISTAKES }
                assertEquals(SmartOutcome.CORRECT, data.complete(mistake, listOf("0"), null))
                assertEquals(StudyPackVerdict.CORRECT, packs.packs.first().single { it.id == packId }.attempts.last().verdict)
                assertEquals(SmartOutcome.UNAVAILABLE, data.complete(mistake, listOf("0"), null))
                assertTrue(data.candidates(1, date).first().isEmpty())
            }
        } finally {
            try {
                packs.delete(packId)
            } finally {
                database.close()
            }
        }
    }
}
