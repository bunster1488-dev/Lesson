package app.lesson.ai

import android.content.Context
import app.lesson.visual.VisualSpec
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val Context.chatDataStore by preferencesDataStore("lesson-chats")

internal data class ChatTurn(
    val id: String, val question: String, val answer: String = "", val context: AiStudyContext = AiStudyContext(),
    val visual: VisualSpec? = null, val visualRequest: Boolean = false, val visualContext: VisualSpec? = null,
    val wearCloudProvider: String? = null,
    val attachments: List<AiChatAttachment> = emptyList(), val tutorOpening: Boolean = false,
    val quizRequest: Boolean = false, val quiz: ChatQuiz? = null,
    val flashcardRequest: Boolean = false, val cards: List<AiBlockContent.Card> = emptyList(),
    val interruption: String? = null,
    val scheduleProposal: String? = null,
    val scheduleOutcome: String? = null,
    val foundImages: List<ChatImageAttachment> = emptyList(),
)
internal data class ChatQuiz(
    val topic: String,
    val questions: List<AiBlockContent.Quiz>,
    val answers: List<Int> = emptyList(),
    val reported: Boolean = false,
) {
    val score get() = answers.zip(questions).count { (answer, question) -> answer == question.correctIndex }
    val completed get() = questions.isNotEmpty() && answers.size == questions.size
}

internal data class LessonChat(
    val id: String,
    val turns: List<ChatTurn>,
    val context: AiStudyContext = AiStudyContext(),
    val customTitle: String? = null,
) {
    val wearDay: LocalDate? get() = id.takeIf { it.startsWith(WEAR_CHAT_PREFIX) }
        ?.removePrefix(WEAR_CHAT_PREFIX)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val wearThread: Boolean get() = id.startsWith(WEAR_THREAD_PREFIX)
    val fromWear: Boolean get() = wearThread || wearDay != null
    val fromSmartToday: Boolean get() = id.startsWith("smart-today:")
    val title: String get() = customTitle ?: wearDay?.toString()
        ?: context.topic.ifBlank { turns.firstOrNull()?.question.orEmpty() }.lineSequence().first().take(72)
}

private const val WEAR_CHAT_PREFIX = "wear-day:"
private const val WEAR_THREAD_PREFIX = "wear-thread:"

internal fun wearChatId(requestTimeMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    WEAR_CHAT_PREFIX + Instant.ofEpochMilli(requestTimeMillis).atZone(zone).toLocalDate()

internal fun wearThreadChatId(threadId: String): String = WEAR_THREAD_PREFIX + threadId

internal class LessonChatStore(context: Context) {
    private val store = context.applicationContext.chatDataStore
    private val key = stringPreferencesKey("conversations")
    val chats = store.data.map { decode(JSONArray(it[key] ?: "[]")) }

    suspend fun saveTurn(chatId: String, turn: ChatTurn) = update(chatId) { chat ->
        val turns = if (chat.turns.any { it.id == turn.id }) chat.turns.map { if (it.id == turn.id) turn else it }
            else chat.turns + turn
        chat.copy(turns = turns)
    }
    suspend fun imageResults(chatId: String, turnId: String, answer: String, images: List<ChatImageAttachment>) =
        update(chatId) { chat ->
            chat.copy(turns = chat.turns.map {
                if (it.id == turnId) it.copy(answer = answer, foundImages = images.take(4), interruption = null) else it
            })
        }

    suspend fun saveScheduleOutcome(chatId: String, turnId: String, outcome: String) = update(chatId) { chat ->
        require(outcome.isNotBlank() && outcome.length <= 400)
        chat.copy(turns = chat.turns.map {
            if (it.id == turnId && it.scheduleProposal != null && it.scheduleOutcome == null) it.copy(scheduleOutcome = outcome)
            else it
        })
    }

    suspend fun setContext(chatId: String, context: AiStudyContext) = update(chatId) { it.copy(context = context) }

    suspend fun rename(chatId: String, name: String): Boolean {
        val title = cleanChatTitle(name) ?: return false
        var found = false
        store.edit { data ->
            val all = decode(JSONArray(data[key] ?: "[]"))
            val index = all.indexOfFirst { it.id == chatId }
            if (index >= 0) {
                found = true
                val updated = all.toMutableList()
                updated[index] = updated[index].copy(customTitle = title)
                data[key] = encode(updated).toString()
            }
        }
        return found
    }

    suspend fun addSource(chatId: String, source: AiSourceRef) = update(chatId) { chat ->
        val current = chat.context.sources
        val sources = if (current.any { it.id == source.id }) current else (current + source).takeLast(AiContextEngine.MAX_SELECTED)
        chat.copy(context = chat.context.copy(sources = sources))
    }

    suspend fun addOpening(chatId: String, turn: ChatTurn): Boolean {
        var inserted = false
        update(chatId) { chat ->
            if (chat.turns.isNotEmpty()) chat
            else chat.copy(turns = listOf(turn)).also { inserted = true }
        }
        return inserted
    }

    suspend fun answer(chatId: String, turnId: String, answer: String, visual: VisualSpec? = null, quiz: ChatQuiz? = null,
        cards: List<AiBlockContent.Card> = emptyList(), scheduleProposal: String? = null,
        usedSources: List<AiSourceRef>? = null) =
        update(chatId) { chat ->
            chat.copy(turns = chat.turns.map {
                if (it.id == turnId) it.copy(answer = answer, visual = visual, quiz = quiz, cards = cards, interruption = null,
                    scheduleProposal = scheduleProposal?.takeIf { candidate -> candidate.length <= 6_000 }, scheduleOutcome = null,
                    context = usedSources?.let { sources -> it.context.copy(sources = sources) } ?: it.context) else it
            })
        }

    suspend fun interrupt(chatId: String, turnId: String, partial: String, reason: String) =
        update(chatId) { chat ->
            chat.copy(turns = chat.turns.map {
                if (it.id == turnId) it.copy(answer = partial.ifBlank { it.answer }, interruption = reason) else it
            })
        }

    suspend fun answerQuizQuestion(chatId: String, turnId: String, questionIndex: Int, answer: Int) = update(chatId) { chat ->
        chat.copy(turns = chat.turns.map { turn ->
            val quiz = turn.quiz
            if (turn.id == turnId && quiz != null && questionIndex == quiz.answers.size &&
                quiz.questions.getOrNull(questionIndex)?.options?.indices?.contains(answer) == true) {
                turn.copy(quiz = quiz.copy(answers = quiz.answers + answer))
            } else turn
        })
    }

    suspend fun markQuizReported(chatId: String, turnId: String) = update(chatId) { chat ->
        chat.copy(turns = chat.turns.map { turn ->
            val quiz = turn.quiz
            if (turn.id == turnId && quiz?.completed == true) turn.copy(quiz = quiz.copy(reported = true)) else turn
        })
    }

    private suspend fun update(chatId: String, transform: (LessonChat) -> LessonChat) {
        store.edit { data ->
            val all = decode(JSONArray(data[key] ?: "[]"))
            val chat = all.firstOrNull { it.id == chatId } ?: LessonChat(chatId, emptyList())
            data[key] = encode(listOf(transform(chat)) + all.filterNot { it.id == chatId }).toString()
        }
    }

    suspend fun snapshot(): JSONArray = encode(chats.first())
    suspend fun restore(snapshot: JSONArray) {
        val validated = encode(decode(snapshot))
        store.edit { it[key] = validated.toString() }
    }

    companion object {
        fun decode(snapshot: JSONArray): List<LessonChat> = List(snapshot.length()) { index ->
            val chat = snapshot.getJSONObject(index)
            val turns = chat.getJSONArray("turns")
            LessonChat(chat.getString("id"), List(turns.length()) { turnIndex ->
                val turn = turns.getJSONObject(turnIndex)
                ChatTurn(turn.getString("id"), turn.getString("question"), turn.getString("answer"),
                    AiContextCodec.decode(turn.optJSONObject("context")),
                    turn.optJSONObject("visual")?.let { runCatching { VisualSpec.parse(it) }.getOrNull() },
                    turn.optBoolean("visualRequest"),
                    turn.optJSONObject("visualContext")?.let { runCatching { VisualSpec.parse(it) }.getOrNull() },
                    turn.optString("wearCloudProvider").takeIf(String::isNotEmpty),
                    attachments = decodeAttachments(turn.optJSONArray("attachments")),
                    tutorOpening = turn.optBoolean("tutorOpening"),
                    quizRequest = turn.optBoolean("quizRequest"),
                    quiz = turn.optJSONObject("quiz")?.let(::decodeQuiz),
                    flashcardRequest = turn.optBoolean("flashcardRequest"),
                    cards = decodeCards(turn.optJSONArray("cards")),
                    interruption = turn.optString("interruption").takeIf(String::isNotEmpty)?.take(80),
                    scheduleProposal = (turn.opt("scheduleProposal") as? String)?.takeIf { it.length in 1..6_000 },
                    scheduleOutcome = (turn.opt("scheduleOutcome") as? String)?.takeIf { it.length in 1..400 },
                    foundImages = turn.optJSONArray("images")?.let { items ->
                        (0 until minOf(items.length(), 4)).mapNotNull { index ->
                            runCatching { ChatImageAttachment.read(items.getJSONObject(index)) }.getOrNull()
                        }
                    }.orEmpty())
            }, AiContextCodec.decode(chat.optJSONObject("context")),
                (chat.opt("title") as? String)?.let(::cleanChatTitle))
        }.also { chats ->
            require(chats.distinctBy { it.id }.size == chats.size)
            require(chats.all { chat -> chat.turns.distinctBy { it.id }.size == chat.turns.size })
        }

        private fun encode(chats: List<LessonChat>): JSONArray = JSONArray().apply {
            chats.forEach { chat ->
                put(JSONObject().put("id", chat.id).put("title", chat.customTitle)
                    .put("context", AiContextCodec.encode(chat.context)).put("turns", JSONArray().apply {
                    chat.turns.forEach { turn ->
                        put(JSONObject().put("id", turn.id).put("question", turn.question).put("answer", turn.answer)
                            .put("context", AiContextCodec.encode(turn.context)).apply {
                                turn.visual?.let { put("visual", it.json()) }
                                turn.visualContext?.let { put("visualContext", it.json()) }
                                if (turn.visualRequest) put("visualRequest", true)
                                turn.wearCloudProvider?.let { put("wearCloudProvider", it) }
                                if (turn.tutorOpening) put("tutorOpening", true)
                                if (turn.quizRequest) put("quizRequest", true)
                                if (turn.flashcardRequest) put("flashcardRequest", true)
                                if (turn.cards.isNotEmpty()) put("cards", JSONArray(turn.cards.map {
                                    JSONObject().put("kind", AiBlockKind.CARD.name).put("front", it.front).put("back", it.back)
                                }))
                                turn.interruption?.let { put("interruption", it) }
                                turn.scheduleProposal?.let { put("scheduleProposal", it) }
                                turn.scheduleOutcome?.let { put("scheduleOutcome", it) }
                                if (turn.foundImages.isNotEmpty()) put("images", JSONArray(turn.foundImages.map { it.json() }))
                                if (turn.attachments.isNotEmpty()) put("attachments", JSONArray(turn.attachments.map {
                                    JSONObject().put("uri", it.uri).put("name", it.name).put("mimeType", it.mimeType)
                                }))
                                turn.quiz?.let { put("quiz", encodeQuiz(it)) }
                            })
                    }
                }))
            }
        }

        private fun decodeAttachments(value: JSONArray?): List<AiChatAttachment> {
            if (value == null) return emptyList()
            return (0 until minOf(value.length(), 5)).mapNotNull { index ->
                val item = value.optJSONObject(index) ?: return@mapNotNull null
                val uri = item.optString("uri")
                if (!uri.startsWith("content://") || uri.length > 8192) return@mapNotNull null
                val name = item.optString("name").take(160).takeIf(String::isNotBlank) ?: return@mapNotNull null
                val mime = item.optString("mimeType").take(120).takeIf(String::isNotBlank) ?: return@mapNotNull null
                AiChatAttachment(uri, name, mime)
            }
        }

        private fun encodeQuiz(quiz: ChatQuiz): JSONObject =
            JSONObject().put("topic", quiz.topic).put("answers", JSONArray(quiz.answers)).put("reported", quiz.reported).put("questions",
                JSONArray(quiz.questions.map {
                    JSONObject().put("kind", AiBlockKind.QUIZ.name).put("question", it.question)
                        .put("options", JSONArray(it.options)).put("correctIndex", it.correctIndex).apply {
                            if (it.explanation.isNotBlank()) put("explanation", it.explanation)
                        }
                }))

        private fun decodeQuiz(value: JSONObject): ChatQuiz? = runCatching {
            val raw = JSONObject().put("blocks", value.getJSONArray("questions")).toString()
            val questions = AiResponseValidator.parse(raw, AiPromptRegistry[AiMode.GENERATE_QUIZ], emptyList())
                .blocks.map { it.content as AiBlockContent.Quiz }
            require(questions.size in 1..4)
            val rawAnswers = value.getJSONArray("answers")
            require(rawAnswers.length() <= questions.size)
            val answers = List(rawAnswers.length()) { index ->
                (rawAnswers.get(index) as Int).also { require(it in questions[index].options.indices) }
            }
            ChatQuiz(value.optString("topic").take(240), questions, answers, value.optBoolean("reported"))
        }.getOrNull()

        private fun decodeCards(cards: JSONArray?): List<AiBlockContent.Card> {
            if (cards == null || cards.length() !in 1..8) return emptyList()
            return runCatching {
                val raw = JSONObject().put("blocks", cards).toString()
                AiResponseValidator.parse(raw, AiPromptRegistry[AiMode.GENERATE_FLASHCARDS], emptyList())
                    .blocks.map { it.content as AiBlockContent.Card }
            }.getOrDefault(emptyList())
        }
    }
}

private fun cleanChatTitle(value: String): String? =
    value.trim().takeIf { it.length in 1..72 && it.none(Char::isISOControl) }
