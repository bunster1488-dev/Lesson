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

private val Context.chatDataStore by preferencesDataStore("lesson-chats")

internal data class ChatTurn(
    val id: String, val question: String, val answer: String = "", val context: AiStudyContext = AiStudyContext(),
    val visual: VisualSpec? = null, val visualRequest: Boolean = false, val visualContext: VisualSpec? = null,
)
internal data class LessonChat(val id: String, val turns: List<ChatTurn>, val context: AiStudyContext = AiStudyContext()) {
    val title: String get() = context.topic.ifBlank { turns.firstOrNull()?.question.orEmpty() }.lineSequence().first().take(72)
}

internal class LessonChatStore(context: Context) {
    private val store = context.applicationContext.chatDataStore
    private val key = stringPreferencesKey("conversations")
    val chats = store.data.map { decode(JSONArray(it[key] ?: "[]")) }

    suspend fun saveTurn(chatId: String, turn: ChatTurn) = update(chatId) { chat ->
        val turns = if (chat.turns.any { it.id == turn.id }) chat.turns.map { if (it.id == turn.id) turn else it }
            else chat.turns + turn
        chat.copy(turns = turns)
    }
    suspend fun setContext(chatId: String, context: AiStudyContext) = update(chatId) { it.copy(context = context) }

    suspend fun answer(chatId: String, turnId: String, answer: String, visual: VisualSpec? = null) = update(chatId) { chat ->
        chat.copy(turns = chat.turns.map { if (it.id == turnId) it.copy(answer = answer, visual = visual) else it })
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
                    turn.optJSONObject("visualContext")?.let { runCatching { VisualSpec.parse(it) }.getOrNull() })
            }, AiContextCodec.decode(chat.optJSONObject("context")))
        }.also { chats ->
            require(chats.distinctBy { it.id }.size == chats.size)
            require(chats.all { chat -> chat.turns.distinctBy { it.id }.size == chat.turns.size })
        }

        private fun encode(chats: List<LessonChat>): JSONArray = JSONArray().apply {
            chats.forEach { chat ->
                put(JSONObject().put("id", chat.id).put("context", AiContextCodec.encode(chat.context)).put("turns", JSONArray().apply {
                    chat.turns.forEach { turn ->
                        put(JSONObject().put("id", turn.id).put("question", turn.question).put("answer", turn.answer)
                            .put("context", AiContextCodec.encode(turn.context)).apply {
                                turn.visual?.let { put("visual", it.json()) }
                                turn.visualContext?.let { put("visualContext", it.json()) }
                                if (turn.visualRequest) put("visualRequest", true)
                            })
                    }
                }))
            }
        }
    }
}
