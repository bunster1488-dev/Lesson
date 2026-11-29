package app.lesson.ai

import org.json.JSONArray
import org.json.JSONObject

internal enum class AiSessionPhase { IDLE, PREPARING, GENERATING, STOPPING, COMPLETED, CANCELLED, FAILED }

internal data class LessonStudyTurn(val question: String, val answer: String)
internal data class LessonStudySession(
    val key: String,
    val subjectId: Long,
    val context: String,
    val turns: List<LessonStudyTurn> = emptyList(),
    val draft: String = "",
    val pendingQuestion: String = "",
    val partialAnswer: String = ""
)

/** Small explicit reducer: only three valid, separately completed downward swipes open quick access. */
internal class TripleDownSwipeCounter(private val sequenceTimeoutMs: Long = 4_000L) {
    var count: Int = 0
        private set
    private var lastSwipeAt = Long.MIN_VALUE

    fun record(downwardSwipe: Boolean, atMillis: Long): Boolean {
        if (!downwardSwipe || atMillis < lastSwipeAt) {
            reset()
            return false
        }
        if (lastSwipeAt == Long.MIN_VALUE || atMillis - lastSwipeAt > sequenceTimeoutMs) count = 0
        lastSwipeAt = atMillis
        count += 1
        if (count == 3) {
            reset()
            return true
        }
        return false
    }

    fun reset() { count = 0; lastSwipeAt = Long.MIN_VALUE }
}

internal object LessonStudySessionCodec {
    fun encode(sessions: List<LessonStudySession>): String = JSONObject().put("sessions", JSONArray().apply {
        sessions.takeLast(8).forEach { session ->
            put(JSONObject().put("key", session.key.take(200)).put("subjectId", session.subjectId)
                .put("context", session.context.take(500)).put("draft", session.draft.take(4000))
                .put("pendingQuestion", session.pendingQuestion.take(4000))
                .put("partialAnswer", session.partialAnswer.take(8000))
                .put("turns", JSONArray().apply {
                    session.turns.takeLast(12).forEach { put(JSONObject().put("q", it.question.take(4000)).put("a", it.answer.take(8000))) }
                }))
        }
    }).toString()

    fun decodeAll(raw: String?): List<LessonStudySession> = runCatching {
        if (raw.isNullOrBlank() || raw.length > 1_500_000) return emptyList()
        val root = JSONObject(raw)
        val entries = root.optJSONArray("sessions") ?: JSONArray().put(root) // accept an early single-session draft
        List(minOf(entries.length(), 8)) { entries.getJSONObject(it) }.mapNotNull(::decodeEntry)
    }.getOrDefault(emptyList())

    private fun decodeEntry(json: JSONObject): LessonStudySession? = runCatching {
        val key = json.getString("key")
        val subjectId = json.getLong("subjectId")
        if (key.isBlank() || subjectId <= 0) return null
        val turns = json.optJSONArray("turns") ?: JSONArray()
        LessonStudySession(key, subjectId, json.optString("context").take(500),
            List(minOf(turns.length(), 12)) { index ->
                val turn = turns.getJSONObject(index)
                LessonStudyTurn(turn.optString("q").take(4000), turn.optString("a").take(8000))
            }.filter { it.question.isNotBlank() && it.answer.isNotBlank() },
            json.optString("draft").take(4000), json.optString("pendingQuestion").take(4000),
            json.optString("partialAnswer").take(8000))
    }.getOrNull()
}
