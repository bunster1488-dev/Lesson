package app.lesson.system

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import androidx.compose.ui.graphics.toArgb
import androidx.room.withTransaction
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonEntity
import app.lesson.data.LessonRecurrence
import app.lesson.data.StudyAnalyticsRepository
import app.lesson.data.SubjectEntity
import app.lesson.ui.ExtraClassEntry
import app.lesson.ui.ExtraClassRepeat
import app.lesson.ui.PreferencesStore
import app.lesson.ui.SubjectColors
import java.time.LocalDate
import java.io.StringReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.json.JSONObject

internal object WearScheduleEdit {
    private const val TYPE = "SCHEDULE_EDIT"
    private val uuid = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
    private val checksum = Regex("[0-9a-f]{8}")
    private val rgbColor = Regex("#[0-9a-fA-F]{6}")
    private val rowRef = Regex("[1-9][0-9]{0,18}")
    private val commonFields = setOf("schemaVersion", "messageType", "messageId", "checksum", "date", "action")

    enum class Action { ADD, UPDATE, DELETE, SWAP, MOVE, COLOR, UPDATE_EXTRA, DELETE_EXTRA }
    enum class Status { SAVED, STALE, DISABLED, CONFLICT, FAILED }
    data class Request(
        val id: String, val checksum: String, val date: LocalDate, val action: Action,
        val row: String? = null, val other: String? = null, val subject: String? = null,
        val start: Int? = null, val end: Int? = null, val color: Int? = null,
    )

    private fun settings(context: Context) = context.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)
    fun enabled(context: Context): Boolean = settings(context).getBoolean("schedule-edit", false)
    fun setEnabled(context: Context, enabled: Boolean) {
        if (!settings(context).edit().putBoolean("schedule-edit", enabled).commit()) return
        WearScheduleSync.syncIfEnabled(context, force = true)
        if (enabled) WearBridgeProvider.startChatRelay(context)
        else if (!WearChatPhone.enabled(context)) WearBridgeProvider.stopChatRelay(context, WearChatPhone.selection(context).id)
    }

    fun decode(data: ByteArray): Request? {
        if (data.size !in 1..WearScheduleWire.MAX_FRAME_BYTES) return null
        return runCatching {
            val text = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)).toString()
            val value = JsonReader(StringReader(text)).use(::strictRecord) ?: return null
            if (value.opt("schemaVersion") != 1 || value.opt("messageType") != TYPE) return null
            val id = (value.opt("messageId") as? String)?.takeIf(uuid::matches) ?: return null
            val digest = (value.opt("checksum") as? String)?.takeIf(checksum::matches) ?: return null
            val dateText = value.opt("date") as? String ?: return null
            val date = LocalDate.parse(dateText)
            if (date.toString() != dateText || dateText.length != 10) return null
            val action = Action.entries.firstOrNull { it.name == value.opt("action") } ?: return null
            val expected = commonFields + when (action) {
                Action.ADD -> setOf("subject", "start", "end")
                Action.UPDATE, Action.UPDATE_EXTRA ->
                    setOf("row", "start", "end") + if (value.has("subject")) setOf("subject") else emptySet()
                Action.DELETE, Action.DELETE_EXTRA -> setOf("row")
                Action.SWAP, Action.MOVE -> setOf("row", "other")
                Action.COLOR -> setOf("row", "color")
            }
            if (value.keys().asSequence().toSet() != expected) return null
            val row = if ("row" in expected) (value.opt("row") as? String)?.takeIf(::validRef) ?: return null else null
            val other = if ("other" in expected) (value.opt("other") as? String)?.takeIf(::validRef) ?: return null else null
            if (other != null && other == row) return null
            if (action == Action.COLOR) {
                val rgb = (value.opt("color") as? String)?.takeIf(rgbColor::matches) ?: return null
                val color = rgb.substring(1).toInt(16) or 0xFF000000.toInt()
                if (SubjectColors.none { it.toArgb() == color }) return null
                return Request(id, digest, date, action, row, color = color)
            }
            if (action == Action.DELETE || action == Action.DELETE_EXTRA || action == Action.SWAP || action == Action.MOVE) {
                return Request(id, digest, date, action, row, other)
            }
            val subject = if ("subject" in expected) {
                (value.opt("subject") as? String)?.takeIf { it.isNotBlank() && WearScheduleWire.shortText(it, 40) == it }
                    ?: return null
            } else null
            val start = (value.opt("start") as? Int)?.takeIf { it in 0..1439 } ?: return null
            val end = (value.opt("end") as? Int)?.takeIf { it in start + 1..1440 } ?: return null
            Request(id, digest, date, action, row, other, subject, start, end)
        }.getOrNull()
    }

    private fun strictRecord(reader: JsonReader): JSONObject? {
        val value = JSONObject()
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            if (value.has(name)) return null
            val entry: Any = when (reader.peek()) {
                JsonToken.STRING -> reader.nextString()
                JsonToken.NUMBER -> reader.nextString().takeIf { it.all(Char::isDigit) }?.toIntOrNull() ?: return null
                else -> return null
            }
            value.put(name, entry)
        }
        reader.endObject()
        return value.takeIf { reader.peek() == JsonToken.END_DOCUMENT }
    }

    private fun validRef(value: String) = rowRef.matches(value) && value.toLongOrNull() != null

    suspend fun apply(context: Context, request: Request): Status {
        if (!enabled(context) || !WearBridgeProvider.enabled(context)) return Status.DISABLED
        val db = LessonDatabase.get(context)
        try {
            val result = db.withTransaction {
                val preferencesStore = PreferencesStore(context)
                val preferences = preferencesStore.flow.first()
                val body = WearScheduleSync.snapshot(context, preferences)
                if (!enabled(context) || !WearBridgeProvider.enabled(context)) return@withTransaction Status.DISABLED
                if (WearScheduleWire.checksum(body) != request.checksum) return@withTransaction Status.STALE
                val days = JSONObject(body).getJSONArray("days")
                val day = (0 until days.length()).map(days::getJSONObject)
                    .firstOrNull { it.getString("date") == request.date.toString() } ?: return@withTransaction Status.STALE
                val visible = day.getJSONArray("lessons")
                if (request.action == Action.UPDATE_EXTRA || request.action == Action.DELETE_EXTRA) {
                    if (day.optBoolean("closed") || !(day.optBoolean("editable") || day.optBoolean("extraEditable"))) {
                        return@withTransaction Status.CONFLICT
                    }
                    val extraId = request.row?.toLongOrNull() ?: return@withTransaction Status.STALE
                    val eligible = (0 until visible.length()).any {
                        val lesson = visible.getJSONObject(it)
                        lesson.optBoolean("extra") && (lesson.optString("extraEditId") == request.row ||
                            lesson.optJSONObject("extraEdit")?.optString("id") == request.row)
                    }
                    if (!eligible) return@withTransaction Status.STALE
                    val current = preferences.extraClasses.singleOrNull { it.id == extraId }
                        ?: return@withTransaction Status.STALE
                    val edited = if (request.action == Action.DELETE_EXTRA) null
                    else editExtraClass(current, request) ?: return@withTransaction Status.STALE
                    val updated = preferencesStore.replaceExtraClass(current, edited, request.date.toEpochDay()) {
                        enabled(context) && WearBridgeProvider.enabled(context)
                    }
                    return@withTransaction when {
                        updated -> Status.SAVED
                        !enabled(context) || !WearBridgeProvider.enabled(context) -> Status.DISABLED
                        else -> Status.STALE
                    }
                }
                if (!day.optBoolean("editable")) return@withTransaction Status.CONFLICT
                val editable = (0 until visible.length()).mapNotNull { visible.getJSONObject(it).optString("editId").toLongOrNull() }
                val dao = db.dao()
                val all = dao.allLessons()
                val row = if (request.row != null) {
                    all.firstOrNull { it.id.toString() == request.row && it.id in editable } ?: return@withTransaction Status.STALE
                } else null
                when (request.action) {
                    Action.UPDATE_EXTRA, Action.DELETE_EXTRA -> error("Extra classes are stored separately")
                    Action.DELETE -> dao.deleteLesson(checkNotNull(row))
                    Action.SWAP -> {
                        val first = checkNotNull(row)
                        val second = all.firstOrNull { it.id.toString() == request.other && it.id in editable }
                            ?: return@withTransaction Status.STALE
                        if (first.recurrence != second.recurrence) return@withTransaction Status.CONFLICT
                        dao.upsertLesson(first.copy(startMinute = second.startMinute, durationMinutes = second.durationMinutes))
                        dao.upsertLesson(second.copy(startMinute = first.startMinute, durationMinutes = first.durationMinutes))
                    }
                    Action.MOVE -> {
                        val lessonsById = all.associateBy { it.id }
                        val ordered = editable.map(lessonsById::getValue)
                        val position = ordered.indexOfFirst { it.id.toString() == request.other }
                        if (position < 0) return@withTransaction Status.STALE
                        val moved = moveToPosition(ordered, checkNotNull(row), position, all)
                            ?: return@withTransaction Status.CONFLICT
                        moved.forEach { dao.upsertLesson(it) }
                    }
                    Action.COLOR -> {
                        val color = request.color?.takeIf { choice -> SubjectColors.any { it.toArgb() == choice } }
                            ?: return@withTransaction Status.CONFLICT
                        val subject = dao.allSubjects().firstOrNull { it.id == checkNotNull(row).subjectId }
                            ?: return@withTransaction Status.STALE
                        if (subject.color != color) dao.upsertSubject(subject.copy(color = color))
                    }
                    Action.ADD, Action.UPDATE -> {
                        val start = checkNotNull(request.start)
                        val end = checkNotNull(request.end)
                        val week = row?.recurrence ?: LessonRecurrence.WEEKLY
                        if (all.any { overlaps(it, row?.id, request.date.dayOfWeek.value, week, start, end) }) {
                            return@withTransaction Status.CONFLICT
                        }
                        val title = request.subject
                        val subjects = dao.allSubjects()
                        val current = subjects.firstOrNull { it.id == row?.subjectId }
                        val subjectId = if (current != null &&
                            (title == null || title == WearScheduleWire.shortText(current.name, 40))
                        ) {
                            current.id
                        } else {
                            val name = checkNotNull(title)
                            subjects.firstOrNull { it.name.equals(name, ignoreCase = row == null) }?.id
                                ?: dao.upsertSubject(SubjectEntity(name = name))
                        }
                        val edited = row?.copy(subjectId = subjectId, startMinute = start, durationMinutes = end - start)
                            ?: LessonEntity(subjectId = subjectId, dayOfWeek = request.date.dayOfWeek.value,
                                startMinute = start, durationMinutes = end - start)
                        if (edited != row) dao.upsertLesson(edited)
                    }
                }
                Status.SAVED
            }
            if (result == Status.SAVED) {
                runCatching { WearBridgeProvider.refreshCompanion(context, force = true) }
                if (request.action == Action.COLOR) return result
                runCatching { StudyAnalyticsRepository(context).captureToday() }.onFailure {
                    if (it is CancellationException) throw it
                }
                runCatching { LessonBackgroundSchedule.refresh(context) }.onFailure {
                    if (it is CancellationException) throw it
                }
            }
            return result
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return Status.FAILED
        }
    }

    internal fun editExtraClass(current: ExtraClassEntry, request: Request): ExtraClassEntry? {
        val date = request.date
        val previousSlot = current.timeOn(date.toEpochDay()) ?: return null
        val editedSlot = previousSlot.copy(startMinute = checkNotNull(request.start), endMinute = checkNotNull(request.end))
        val title = request.subject ?: current.title
        if (current.repeat == ExtraClassRepeat.ONCE || current.weeklyTimes.isEmpty()) {
            return current.copy(title = title, startMinute = editedSlot.startMinute, endMinute = editedSlot.endMinute)
        }
        val times = current.weeklyTimes + (date.dayOfWeek.value to editedSlot)
        val first = times.getValue(times.keys.min())
        return current.copy(title = title, weeklyTimes = times, startMinute = first.startMinute, endMinute = first.endMinute,
            approximateStart = first.approximateStart, approximateEnd = first.approximateEnd)
    }

    private fun moveToPosition(
        ordered: List<LessonEntity>, row: LessonEntity, position: Int, all: List<LessonEntity>,
    ): List<LessonEntity>? {
        val from = ordered.indexOf(row)
        if (from == position) return null
        val order = ordered.toMutableList()
        order.removeAt(from)
        order.add(position, row)
        val moved = (minOf(from, position)..maxOf(from, position)).map { index ->
            val slot = ordered[index]
            order[index].copy(startMinute = slot.startMinute, durationMinutes = slot.durationMinutes)
        }
        val byId = moved.associateBy { it.id }
        val next = all.map { byId[it.id] ?: it }
        return moved.takeUnless { moves ->
            moves.any { lesson ->
                next.any { overlaps(it, lesson.id, lesson.dayOfWeek, lesson.recurrence,
                    lesson.startMinute, lesson.startMinute + lesson.durationMinutes) }
            }
        }
    }

    private fun overlaps(lesson: LessonEntity, ignored: Long?, weekday: Int, repeat: LessonRecurrence, start: Int, end: Int) =
        lesson.id != ignored && lesson.dayOfWeek == weekday &&
            (repeat == LessonRecurrence.WEEKLY || lesson.recurrence == LessonRecurrence.WEEKLY || repeat == lesson.recurrence) &&
            lesson.startMinute < end && lesson.startMinute + lesson.durationMinutes > start

    fun response(request: Request, status: Status): String = JSONObject()
        .put("schemaVersion", 1).put("messageType", "SCHEDULE_EDIT_RESULT")
        .put("messageId", request.id).put("status", status.name).toString()
}
