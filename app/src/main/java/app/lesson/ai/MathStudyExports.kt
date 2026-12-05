package app.lesson.ai

import android.content.Context
import androidx.room.withTransaction
import app.lesson.data.LessonDatabase
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDeckEntity
import app.lesson.math.MathResult
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.first

internal object MathStudyExports {
    suspend fun saveWorkedProblem(context: Context, problem: String, result: MathResult, subject: String, language: String) {
        require(result.verified && result.answer.isNotBlank())
        val store = StudyPackStore(context)
        val title = problem.trim().take(240)
        if (store.packs.first().any { it.title == title && it.context.subject == subject && it.context.topic == "LessCalc" }) return
        val topic = AiStudyContext(subject = subject, language = language, topic = "LessCalc")
        val blocks = listOf(AiBlock(AiBlockKind.FORMULA, AiBlockContent.Text(result.answer.take(1200)), null, null)) +
            result.steps.take(12).map { step ->
                AiBlock(AiBlockKind.PARAGRAPH, AiBlockContent.Text(
                    (step.before + " → " + step.after + "\n" + step.explanation +
                        step.conditions.joinToString(prefix = if (step.conditions.isEmpty()) "" else "\n")).take(1200)
                ), null, null)
            } + AiBlock(AiBlockKind.OPEN, AiBlockContent.Open(problem.trim().take(500),
                listOf(result.answer.take(400)), result.steps.lastOrNull()?.explanation?.take(600) ?: result.answer.take(600)),
                null, null, "LessCalc")
        store.save(StudyPack(UUID.randomUUID().toString(), title, topic, "", blocks))
    }

    suspend fun saveCard(context: Context, front: String, back: String, deckId: Long?, newName: String): Boolean {
        val db = LessonDatabase.get(context)
        return db.withTransaction {
            val dao = db.lessCardsDao()
            val target = if (deckId != null) deckId.also { require(dao.hasDeck(it)) }
                else dao.allDecks().firstOrNull { it.name == newName }?.id
                    ?: dao.upsertDeck(LessCardsDeckEntity(name = newName))
            val key = StudyPackRules.cardKey(front)
            if (dao.allCards().any { it.deckId == target && StudyPackRules.cardKey(it.front) == key }) false
            else {
                dao.upsertCard(LessCardsCardEntity(deckId = target, front = front.trim().take(4000),
                    back = back.trim().take(4000), dueEpochDay = LocalDate.now().toEpochDay()))
                true
            }
        }
    }
}
