package app.lesson.system

import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.StringReader
import java.nio.ByteBuffer
import java.net.URI

internal enum class WearChatAction {
    OPEN, CURRENT_LESSON, NEXT_HOMEWORK, EXPLAIN, DEFINITIONS, QUIZ, FLASHCARDS, SUMMARY, STUDY_PACK, PLAN_TODAY, CONTINUE, CUSTOM,
    MODEL_LIST, MODEL_SELECT, NETWORK_HELP,
}

internal enum class WearChatStatus(val terminal: Boolean = true) {
    QUEUED(false), RUNNING(false), DISABLED, BUSY, CONTEXT_CHANGED, NEED_CONTEXT, NO_MODEL, CANCELLED, TIMEOUT, FAILED, INTERRUPTED,
}

internal sealed interface WearChatIncoming {
    val requestId: String
    val selectionId: Long?
    val threadId: String?

    data class Request(
        override val requestId: String, override val selectionId: Long?, val action: WearChatAction,
        override val threadId: String? = null, val text: String? = null,
        val listId: String? = null, val choice: Int? = null,
    ) : WearChatIncoming
    data class Cancel(
        override val requestId: String, override val selectionId: Long?, override val threadId: String? = null,
    ) : WearChatIncoming
    data class Ack(
        override val requestId: String, override val selectionId: Long, override val threadId: String? = null,
    ) : WearChatIncoming
    data class QuizAnswer(
        override val requestId: String, override val selectionId: Long, val quizId: String, val choice: Int,
        override val threadId: String? = null,
    ) : WearChatIncoming
}

internal enum class WearChatKind { ANSWER, CONTEXT, QUIZ, CARD, EVALUATION, SHARED, MODELS }

internal object WearChatWire {
    const val MAX_FRAME_BYTES = WearScheduleWire.MAX_FRAME_BYTES
    const val REQUEST_RETENTION_MS = 24 * 60 * 60 * 1000L
    const val CHOICE_CHARS = 32
    const val QUESTION_CHARS = 120
    const val QUESTION_BYTES = 360
    private const val VERSION = 1
    private const val MAX_SELECTION_ID = 9_007_199_254_740_991L
    private val THREAD_ACTIONS = setOf(WearChatAction.CUSTOM, WearChatAction.MODEL_LIST,
        WearChatAction.MODEL_SELECT, WearChatAction.NETWORK_HELP)
    private val idPattern = Regex("[0-9]{13}-[a-f0-9]{16}")
    private val sharedIdPattern = Regex("p-[a-f0-9-]{36}")
    private val brokenSurrogate = Regex("[\uD800-\uDBFF](?![\uDC00-\uDFFF])|(?<![\uD800-\uDBFF])[\uDC00-\uDFFF]")

    fun decodeIncoming(bytes: ByteArray): WearChatIncoming? {
        if (bytes.size !in 1..MAX_FRAME_BYTES) return null
        return runCatching {
            val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            JsonReader(StringReader(text)).use { readIncoming(it) }
        }.getOrNull()
    }

    private fun readIncoming(reader: JsonReader): WearChatIncoming? {
        val fields = mutableMapOf<String, Any>()
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            if (name in fields) return null
            fields[name] = when (name) {
                "schemaVersion", "choice", "timestamp", "selectionId" -> {
                    if (reader.peek() != JsonToken.NUMBER) return null
                    reader.nextString().takeIf { it.all(Char::isDigit) }?.toLongOrNull() ?: return null
                }
                "messageType", "messageId", "requestId", "action", "quizId", "threadId", "text", "listId" -> {
                    if (reader.peek() != JsonToken.STRING) return null
                    reader.nextString()
                }
                else -> return null
            }
        }
        reader.endObject()
        if (reader.peek() != JsonToken.END_DOCUMENT || fields.remove("schemaVersion") != VERSION.toLong()) return null
        val id = fields.remove("requestId") as? String ?: return null
        val type = fields.remove("messageType") as? String ?: return null
        if (fields.remove("messageId") != "$type-$id") return null
        val timestamp = fields.remove("timestamp") as? Long ?: return null
        if (timestamp <= 0) return null
        val selection = fields.remove("selectionId") as? Long
        if (selection != null && !validSelection(selection)) return null
        val threadId = (fields.remove("threadId") as? String)?.also { if (!validThread(it)) return null }
        if (type == "CHAT_ACK" && isSharedId(id)) {
            return WearChatIncoming.Ack(id, selection ?: return null).takeIf { threadId == null && fields.isEmpty() }
        }
        val created = createdAt(id) ?: return null
        if (timestamp - created !in 0..REQUEST_RETENTION_MS) return null
        return when (type) {
            "CHAT_REQUEST" -> {
                val value = fields.remove("action")
                val action = WearChatAction.entries.firstOrNull { it.name == value } ?: return null
                if (action == WearChatAction.OPEN && threadId != null) return null
                if (selection == null && action != WearChatAction.OPEN) return null
                if (threadId == null && action in THREAD_ACTIONS) return null
                val question = if (action == WearChatAction.CUSTOM) {
                    (fields.remove("text") as? String)?.takeIf(::validQuestion) ?: return null
                } else null
                if (action == WearChatAction.MODEL_SELECT) {
                    val listId = (fields.remove("listId") as? String)?.takeIf(::validThread) ?: return null
                    val choice = (fields.remove("choice") as? Long)?.takeIf { it in 0..3 } ?: return null
                    WearChatIncoming.Request(id, selection, action, threadId, listId = listId, choice = choice.toInt())
                } else WearChatIncoming.Request(id, selection, action, threadId, question)
            }
            "CHAT_CANCEL" -> {
                if (threadId != null && selection == null) return null
                WearChatIncoming.Cancel(id, selection, threadId)
            }
            "CHAT_ACK" -> WearChatIncoming.Ack(id, selection ?: return null, threadId)
            "QUIZ_ANSWER" -> {
                val quizId = (fields.remove("quizId") as? String)?.takeIf(idPattern::matches) ?: return null
                val choice = (fields.remove("choice") as? Long)?.takeIf { it in 0..3 } ?: return null
                WearChatIncoming.QuizAnswer(id, selection ?: return null, quizId, choice.toInt(), threadId)
            }
            else -> null
        }?.takeIf { fields.isEmpty() }
    }

    fun createdAt(id: String): Long? =
        id.takeIf(idPattern::matches)?.substringBefore('-')?.toLongOrNull()

    fun isSharedId(id: String): Boolean = sharedIdPattern.matches(id)

    fun validSelection(id: Long): Boolean = id in 1..MAX_SELECTION_ID

    fun validThread(id: String): Boolean = createdAt(id)?.let { it > 0 } == true

    private fun validQuestion(value: String): Boolean =
        value.isNotBlank() && value == value.trim() && value.length <= QUESTION_CHARS &&
            value.none { it.isISOControl() || it == '\u2028' || it == '\u2029' } &&
            !brokenSurrogate.containsMatchIn(value) && value.toByteArray(Charsets.UTF_8).size <= QUESTION_BYTES

    fun contextChanged(selection: Long, enabled: Boolean = true): String =
        envelope(selection, "CHAT_CONTEXT", "CHAT_CONTEXT-$selection").put("enabled", enabled).toString()

    fun status(id: String, selection: Long, status: WearChatStatus, threadId: String? = null): String =
        requestEnvelope(id, selection, "CHAT_STATUS", status.name, threadId).put("status", status.name).toString()

    data class WebSource(val title: String, val url: String)

    fun webSource(title: String, url: String): WebSource? {
        if (url.length !in 1..250 || url.any { it.code !in 33..126 }) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) return null
        return normalize(title, 48).takeIf(String::isNotBlank)?.let { WebSource(it, url) }
    }

    fun response(
        id: String, selection: Long, text: String, kind: WearChatKind = WearChatKind.ANSWER,
        choices: List<String> = emptyList(), cardBack: String? = null, threadId: String? = null, webSource: WebSource? = null,
        textbookPage: Pair<String, Int>? = null,
    ): String {
        require((kind == WearChatKind.CARD) == (cardBack != null))
        val options = choices.map { normalize(it, CHOICE_CHARS) }
        require(when (kind) {
            WearChatKind.QUIZ -> options.size in 2..4 && validOptions(options)
            WearChatKind.MODELS -> threadId != null && options.size in 1..4 && validOptions(options)
            else -> options.isEmpty()
        })
        val packet = requestEnvelope(id, selection, "CHAT_RESPONSE", threadId = threadId).put("kind", kind.name)
        if (textbookPage != null) {
            require(kind == WearChatKind.ANSWER && textbookPage.second > 0)
            packet.put("bookToken", textbookPage.first).put("bookPage", textbookPage.second)
        }
        if (webSource != null) {
            require(kind == WearChatKind.ANSWER)
            val verified = requireNotNull(this.webSource(webSource.title, webSource.url))
            packet.put("sourceTitle", verified.title).put("sourceUrl", verified.url)
        }
        if (options.isNotEmpty()) packet.put("choices", JSONArray(options))
        var back = cardBack?.let { normalize(it, 120) }
        var fitted = normalize(text, when (kind) {
            WearChatKind.QUIZ -> 96
            WearChatKind.CARD, WearChatKind.MODELS -> 120
            else -> 512
        })
        require(fitted.isNotBlank() && (back == null || back.isNotBlank()))
        while (true) {
            val frame = packet.put("text", fitted)
                .apply { back?.let { put("cardBack", it) } }
                .put("moreOnPhone", text.trim().length > fitted.length ||
                    (cardBack?.trim()?.length ?: 0) > (back?.length ?: 0) ||
                    choices.zip(options).any { (original, short) -> original.trim().length > short.length })
                .toString()
            if (frame.toByteArray(Charsets.UTF_8).size <= MAX_FRAME_BYTES) return frame
            if (back != null && back.length > fitted.length) back = normalize(back, back.length - 1)
            else fitted = normalize(fitted, fitted.length - 1)
            check(fitted.isNotBlank())
        }
    }

    private fun validOptions(options: List<String>): Boolean =
        options.none(String::isBlank) && options.distinct().size == options.size

    fun normalize(value: String, max: Int): String =
        WearScheduleWire.shortText(brokenSurrogate.replace(value, ""), max)

    private fun requestEnvelope(
        id: String, selection: Long, type: String, suffix: String? = null, threadId: String? = null,
    ): JSONObject {
        require(createdAt(id) != null || isSharedId(id))
        val messageId = if (suffix == null) "$type-$id" else "$type-$id-$suffix"
        return envelope(selection, type, messageId).put("requestId", id).apply {
            threadId?.let { require(validThread(it)); put("threadId", it) }
        }
    }

    private fun envelope(selection: Long, type: String, messageId: String): JSONObject {
        require(validSelection(selection))
        return JSONObject().put("schemaVersion", VERSION).put("messageType", type).put("messageId", messageId)
            .put("selectionId", selection).put("timestamp", System.currentTimeMillis())
    }
}
