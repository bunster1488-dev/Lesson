package app.lesson.ai

import org.json.JSONArray
import org.json.JSONObject

internal enum class AiSessionPhase { IDLE, PREPARING, GENERATING, STOPPING, COMPLETED, CANCELLED, FAILED }

internal data class LessonStudyTurn(val question: String, val answer: String, val attachmentNames: List<String> = emptyList())
internal data class LessonStudySession(
    val key: String,
    val subjectId: Long,
    val context: String,
    val turns: List<LessonStudyTurn> = emptyList(),
    val draft: String = "",
    val pendingQuestion: String = "",
    val partialAnswer: String = "",
    val pendingAttachments: List<AiChatAttachment> = emptyList(),
    val aiContext: AiStudyContext = AiStudyContext(),
)

/** Counts three separate valid swipes; direction is validated by the gesture handler. */
internal class TripleSwipeCounter(private val sequenceTimeoutMs: Long = 3_000L) {
    var count: Int = 0
        private set
    private var lastSwipeAt = Long.MIN_VALUE

    fun record(validSwipe: Boolean, atMillis: Long): Boolean {
        if (!validSwipe || atMillis < lastSwipeAt) {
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
                .put("aiContext", AiContextCodec.encode(session.aiContext))
                .put("context", session.context.take(500)).put("draft", session.draft.take(4000))
                .put("pendingQuestion", session.pendingQuestion.take(4000))
                .put("partialAnswer", session.partialAnswer.take(8000))
                .put("pendingAttachments", JSONArray().apply { session.pendingAttachments.take(5).forEach { put(attachmentJson(it)) } })
                .put("turns", JSONArray().apply {
                    session.turns.takeLast(12).forEach { turn ->
                        put(JSONObject().put("q", turn.question.take(4000)).put("a", turn.answer.take(8000))
                            .put("attachments", JSONArray(turn.attachmentNames.take(5).map { it.take(160) }))
                        )
                    }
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
                LessonStudyTurn(turn.optString("q").take(4000), turn.optString("a").take(8000),
                    turn.optJSONArray("attachments")?.let { names -> List(minOf(names.length(), 5)) { names.optString(it).take(160) } }.orEmpty())
            }.filter { it.question.isNotBlank() && it.answer.isNotBlank() },
            json.optString("draft").take(4000), json.optString("pendingQuestion").take(4000),
            json.optString("partialAnswer").take(8000),
            json.optJSONArray("pendingAttachments")?.let { attachments -> List(minOf(attachments.length(), 5)) { attachments.optJSONObject(it)?.let(::decodeAttachment) }.filterNotNull() }.orEmpty(),
            AiContextCodec.decode(json.optJSONObject("aiContext")))
    }.getOrNull()

    private fun attachmentJson(attachment: AiChatAttachment) = JSONObject()
        .put("uri", attachment.uri.take(2048)).put("name", attachment.name.take(160)).put("mime", attachment.mimeType.take(120)).put("pdfPage", attachment.pdfPage)

    private fun decodeAttachment(json: JSONObject): AiChatAttachment? {
        val uri = json.optString("uri").take(2048)
        val name = json.optString("name").take(160)
        val mime = json.optString("mime").take(120)
        return AiChatAttachment(uri, name, mime, json.optInt("pdfPage").takeIf { it > 0 }).takeIf { uri.startsWith("content://") && name.isNotBlank() && mime.isNotBlank() }
    }
}
