package app.lesson.system

import android.content.Context
import androidx.room.withTransaction
import app.lesson.alarmless.AlarmChangeStatus
import app.lesson.alarmless.AlarmLessEntity
import app.lesson.alarmless.AlarmLessStore
import app.lesson.data.LessonDatabase
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDeckEntity
import app.lesson.lessupdate.LessUpdateStore
import app.lesson.lessupdate.StudyReminder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal object WearCreate {
    private val lock = Mutex()
    val actions = setOf("ALARM_CREATE", "REMINDER_CREATE", "CARD_CREATE")
    fun fields(type: String) = if (type == "CARD_CREATE") setOf("deck", "front", "back") else setOf("title", "when")

    fun valid(type: String, body: JSONObject): Boolean {
        fun text(key: String, limit: Int): Boolean = (body.get(key) as? String)?.let { value ->
            value.isNotBlank() && value.length <= limit && value.none(Char::isISOControl)
        } == true
        return if (type == "CARD_CREATE") text("deck", 40) && text("front", 68) && text("back", 68)
        else text("title", 40) && (body.get("when") as? String)?.let(::parseDate) != null
    }

    private fun parseDate(value: String): LocalDateTime? = if (value.matches(Regex("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}"))) {
        runCatching { LocalDateTime.parse(value) }.getOrNull()?.takeIf { it.year in 2000..2200 }
    } else null

    suspend fun status(context: Context, request: WearDeviceSync.Request): String = lock.withLock {
        val body = request.payload
        if (request.type == "CARD_CREATE") {
            if (!WearBridgeProvider.enabled(context)) return@withLock "SHARING_OFF"
            val db = LessonDatabase.get(context)
            return@withLock db.withTransaction {
                val dao = db.lessCardsDao()
                val name = body.getString("deck").trim()
                val deck = dao.allDecks().firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
                    ?: dao.upsertDeck(LessCardsDeckEntity(name = name))
                val front = body.getString("front").trim()
                val back = body.getString("back").trim()
                if (!dao.containsText(deck, front, back)) {
                    dao.upsertCard(LessCardsCardEntity(deckId = deck, front = front, back = back,
                        dueEpochDay = LocalDate.now().toEpochDay()))
                }
                "OK"
            }
        }
        if (!WearBridgeProvider.scheduledEnabled(context)) return@withLock "SHARING_OFF"
        val id = UUID.nameUUIDFromBytes("wear:${request.type}:${request.id}".toByteArray()).toString()
        val planned = parseDate(body.getString("when")) ?: return@withLock "INVALID"
        val now = ZonedDateTime.now()
        val title = body.getString("title").trim()
        if (request.type == "ALARM_CREATE") {
            val store = AlarmLessStore.get(context)
            val existing = store.alarm(id)
            if (existing != null) return@withLock if (existing.enabled && store.canDeliverStandardAlarm()) "OK" else "ACCESS_REQUIRED"
            if (!planned.atZone(now.zone).isAfter(now)) return@withLock "INVALID"
            val result = store.save(AlarmLessEntity(id = id, title = title, dateEpochDay = planned.toLocalDate().toEpochDay(),
                minuteOfDay = planned.hour * 60 + planned.minute, daysMask = 0))
            return@withLock when (result.status) {
                AlarmChangeStatus.SCHEDULED -> "OK"
                AlarmChangeStatus.ACCESS_REQUIRED -> "ACCESS_REQUIRED"
                else -> "INVALID"
            }
        }
        val store = LessUpdateStore.get(context)
        store.initialize()
        if (store.reminders.value.any { it.id == id }) return@withLock "OK"
        if (!planned.atZone(now.zone).isAfter(now)) return@withLock "INVALID"
        store.save(StudyReminder(id = id, title = title, date = planned.toLocalDate(), time = planned.toLocalTime()))
        "OK"
    }
}
