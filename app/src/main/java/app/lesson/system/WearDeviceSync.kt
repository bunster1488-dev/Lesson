package app.lesson.system

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import androidx.room.withTransaction
import app.lesson.data.LessonDatabase
import app.lesson.lesscards.LessCardsRating
import app.lesson.lesscards.LessCardsSchedule
import kotlinx.coroutines.CancellationException
import java.io.StringReader
import org.json.JSONObject
import java.nio.ByteBuffer
import java.time.LocalDate
import java.time.LocalDateTime

/** Versioned commands sent to Lesson by the same verified XMS peer as chat. */
internal object WearDeviceSync {
    const val MAX_SCHEDULED = 5
    private val id = Regex("[0-9]{13}-[a-f0-9]{16}")
    private val uuid = Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
    private val revision = Regex("[a-f0-9]{24}")
    val reminderActions = setOf("REMINDER_COMPLETE", "REMINDER_SNOOZE", "REMINDER_DISABLE")
    private val cardActions = setOf("CARDS_NEXT", "CARDS_REVIEW")

    data class Request(val type: String, val id: String, val payload: JSONObject)

    fun decode(data: ByteArray): Request? = runCatching {
        if (data.size !in 1..WearScheduleWire.MAX_FRAME_BYTES) return null
        val raw = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString()
        if (!uniqueKeys(raw)) return null
        val body = JSONObject(raw)
        if (body.get("schemaVersion") !is Int || body.getInt("schemaVersion") != 1) return null
        val requestId = body.get("requestId") as? String ?: return null
        if (!id.matches(requestId)) return null
        val type = body.get("messageType") as? String ?: return null
        val envelope = setOf("schemaVersion", "messageType", "requestId")
        val fields = when (type) {
            "NOTE_LIST" -> setOf("index")
            "NOTE_UPDATE" -> setOf("noteId", "base", "deleted", "title", "text")
            "CARDS_NEXT" -> emptySet()
            in WearCreate.actions -> WearCreate.fields(type)
            "LESSON_PROMPTS" -> emptySet()
            "LESSON_PAGE" -> setOf("token", "offset")
            "CARDS_REVIEW" -> setOf("cardId", "expectedReviews", "rating")
            "STATE_SYNC" -> setOf("kind", "index")
            "ALARM_UPDATE" -> setOf("alarmId", "baseRevision", "editOccurrenceId", "when")
            "ALARM_DISMISS", "ALARM_SNOOZE" -> setOf("alarmId", "occurrenceId")
            in reminderActions -> setOf("reminderId", "occurrence")
            "FLASHCARD_REVIEW" -> setOf("alarmId", "occurrenceId", "cardId", "expectedReviews", "rating") +
                (if (body.has("answer")) setOf("answer") else emptySet())
            else -> return null
        }
        if (body.keys().asSequence().toSet() != envelope + fields) return null
        if (type in WearCreate.actions) {
            if (!WearCreate.valid(type, body)) return null
        } else if (type == "LESSON_PAGE") {
            if (!uuid.matches(body.get("token") as? String ?: return null) ||
                (body.get("offset") as? Int)?.let { it in 0..14_400 && it % 600 == 0 } != true) return null
        } else if (type == "LESSON_PROMPTS") {
            // No fields beyond the authenticated device envelope.
        } else if (type in cardActions) {
            if (type == "CARDS_REVIEW" &&
                ((body.get("cardId") as? String)?.toLongOrNull()?.let { it > 0 } != true ||
                    (body.get("expectedReviews") as? String)?.toLongOrNull()?.let { it >= 0 } != true ||
                    LessCardsRating.entries.none { it.name == body.get("rating") })) return null
        } else if (type == "STATE_SYNC") {
            if (body.get("kind") !in setOf("ALARM", "REMINDER") ||
                (body.get("index") as? Int)?.let { it in 0 until MAX_SCHEDULED } != true) return null
        } else if (type == "ALARM_UPDATE") {
            if (!uuid.matches(body.get("alarmId") as? String ?: return null) ||
                !uuid.matches(body.get("editOccurrenceId") as? String ?: return null)) return null
            val base = body.get("baseRevision") as? String ?: return null
            val version = base.toLongOrNull() ?: return null
            if (version <= 0 || base != version.toString()) return null
            val time = body.get("when") as? String ?: return null
            if (time.length != 16 || LocalDateTime.parse(time).toString() != time) return null
        } else if (type == "NOTE_LIST") {
            if ((body.get("index") as? Int)?.let { it in 0 until WearStudyStore.MAX_ITEMS } != true) return null
        } else if (type == "NOTE_UPDATE") {
            if (!uuid.matches(body.get("noteId") as? String ?: return null)) return null
            val base = body.get("base") as? String ?: return null
            if (base.isNotEmpty() && !revision.matches(base)) return null
            val removed = body.get("deleted") as? Boolean ?: return null
            val title = body.get("title") as? String ?: return null
            val text = body.get("text") as? String ?: return null
            if (removed && (title.isNotEmpty() || text.isNotEmpty()) ||
                title.length > WearStudyStore.MAX_TITLE || text.length > 120) return null
        } else if (type in reminderActions) {
            if (!uuid.matches(body.get("reminderId") as? String ?: return null) ||
                (body.get("occurrence") as? Long)?.let { it in 946_684_800_000L..7_289_654_400_000L } != true) return null
        } else {
            if (!uuid.matches(body.get("alarmId") as? String ?: return null) ||
                !uuid.matches(body.get("occurrenceId") as? String ?: return null)) return null
            if (type == "FLASHCARD_REVIEW") {
                if ((body.get("cardId") as? String)?.toLongOrNull()?.let { it > 0 } != true ||
                    (body.get("expectedReviews") as? String)?.toLongOrNull()?.let { it >= 0 } != true ||
                    body.get("rating") !in setOf("AGAIN", "HARD", "GOOD", "EASY")) return null
                if (body.has("answer")) {
                    val answer = body.get("answer") as? String ?: return null
                    if (answer.length > 60 || answer.any { it.isISOControl() }) return null
                }
            }
        }
        Request(type, requestId, body)
    }.getOrNull()

    private fun uniqueKeys(raw: String): Boolean = JsonReader(StringReader(raw)).use { reader ->
        val found = mutableSetOf<String>()
        reader.beginObject()
        while (reader.hasNext()) {
            if (!found.add(reader.nextName()) || reader.peek() !in setOf(JsonToken.BOOLEAN, JsonToken.STRING, JsonToken.NUMBER)) {
                return false
            }
            reader.skipValue()
        }
        reader.endObject()
        reader.peek() == JsonToken.END_DOCUMENT
    }

    suspend fun reply(context: Context, request: Request): String {
        val list = request.type == "NOTE_LIST"
        val responseType = when (request.type) {
            "NOTE_LIST" -> "NOTE_ITEM"
            "NOTE_UPDATE" -> "NOTE_ACK"
            in WearCreate.actions -> "CREATE_ACK"
            "LESSON_PROMPTS", "LESSON_PAGE" -> request.type
            in cardActions -> "CARDS_ITEM"
            "STATE_SYNC" -> "STATE_SYNC"
            "ALARM_UPDATE" -> "ALARM_UPDATE_ACK"
            "FLASHCARD_REVIEW" -> "REVIEW_ACK"
            in reminderActions -> "REMINDER_ACK"
            else -> "ALARM_ACK"
        }
        val response = JSONObject().put("schemaVersion", 1).put("messageType", responseType).put("requestId", request.id)
        val store = WearStudyStore(context)
        val payload = request.payload
        try {
            if (request.type in WearCreate.actions) {
                return response.put("status", WearCreate.status(context, request)).toString()
            }
            if (request.type == "LESSON_PROMPTS" || request.type == "LESSON_PAGE") {
                if (!WearChatPhone.enabled(context)) return response.put("status", "SHARING_OFF").toString()
                return if (request.type == "LESSON_PAGE") {
                    WearLessonContext.pageChunk(context, payload, response)
                } else WearLessonContext(context).prompts(response)
            }
            if (request.type in cardActions) {
                if (!WearConnection.enabled(context)) return response.put("status", "SHARING_OFF").toString()
                return replyCards(context, request, response)
            }
            if (request.type !in setOf("NOTE_LIST", "NOTE_UPDATE")) return WearScheduledState.reply(context, request, response)
            if (!WearConnection.enabled(context)) return response.put("status", "SHARING_OFF").toString()
            if (list) {
                val notes = store.bandNotes()
                val index = payload.getInt("index")
                response.put("status", "OK").put("index", index).put("count", notes.size)
                notes.getOrNull(index)?.let { note ->
                    response.put("note", JSONObject().put("id", note.id).put("title", note.title).put("text", note.text)
                        .put("revision", note.revision).put("createdAt", note.createdAt).put("updatedAt", note.updatedAt))
                }
            } else {
                val removed = payload.getBoolean("deleted")
                val noteId = payload.getString("noteId")
                val status = store.applyBandNote(noteId, payload.getString("base"),
                    payload.getString("title").takeUnless { removed }, payload.getString("text").takeUnless { removed }, request.id)
                response.put("status", status)
                if (status == "OK" && !removed) store.bandNotes().firstOrNull { it.id == noteId }?.let {
                    response.put("revision", it.revision)
                }
            }
            val frame = response.toString()
            if (frame.toByteArray(Charsets.UTF_8).size <= WearScheduleWire.MAX_FRAME_BYTES) return frame
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The watch retains its queued change when Android cannot save or return it.
        }
        return JSONObject().put("schemaVersion", 1).put("messageType", response.getString("messageType"))
            .put("requestId", request.id).put("status", "ERROR").toString()
    }

    private suspend fun replyCards(context: Context, request: Request, response: JSONObject): String {
        val database = LessonDatabase.get(context)
        val cards = database.lessCardsDao()
        val today = LocalDate.now().toEpochDay()
        return database.withTransaction {
            var previous = 0L
            var status = "OK"
            if (request.type == "CARDS_REVIEW") {
                val payload = request.payload
                previous = payload.getString("cardId").toLong()
                val expectedReviews = payload.getString("expectedReviews").toLong()
                val rating = LessCardsRating.valueOf(payload.getString("rating"))
                val current = cards.cardForContext(previous)
                status = if (current == null || current.reviewCount != expectedReviews || current.dueEpochDay > today) {
                    "CONFLICT"
                } else {
                    val next = LessCardsSchedule.review(current, today, rating)
                    val changed = cards.recordReview(current.id, today, next.nextDay(today, rating),
                        next.interval, next.stability, next.difficulty, next.lapseCount, expectedReviews)
                    if (changed == 1) "OK" else "CONFLICT"
                }
            }
            response.put("status", status)
            cards.nextWearReview(today, previous)?.let { card ->
                response.put("card", JSONObject().put("id", card.id.toString())
                    .put("reviews", card.reviewCount.toString())
                    .put("front", preview(card.front)).put("back", preview(card.back)))
            }
            response.toString()
        }
    }

    private fun preview(text: String): String {
        val clean = text.replace(Regex("[\\p{Cc}]+"), " ").trim()
        if (clean.length <= 60) return clean
        return clean.take(59).trimEnd().trimEnd { it.isHighSurrogate() } + "…"
    }
}
