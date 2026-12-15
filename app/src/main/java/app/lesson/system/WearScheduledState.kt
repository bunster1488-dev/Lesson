package app.lesson.system

import android.content.Context
import app.lesson.alarmless.AlarmLessStore
import app.lesson.alarmless.AlarmReviewOutcome
import app.lesson.alarmless.AlarmTime
import app.lesson.alarmless.matchesAlarmAnswer
import app.lesson.lesscards.LessCardsRating
import app.lesson.lessupdate.LessUpdateStore
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZonedDateTime

internal object WearScheduledState {
    suspend fun reply(context: Context, request: WearDeviceSync.Request, response: JSONObject): String {
        if (!WearConnection.scheduledEnabled(context)) return response.put("status", "SHARING_OFF").toString()
        val body = request.payload
        val alarms = AlarmLessStore.get(context)
        when (request.type) {
            "STATE_SYNC" -> {
                val index = body.getInt("index")
                val kind = body.getString("kind")
                response.put("kind", kind).put("index", index)
                if (kind == "ALARM") {
                    response.put("alarmEditVersion", 1)
                    val active = alarms.activeAlarms().take(WearDeviceSync.MAX_SCHEDULED)
                    val now = ZonedDateTime.now()
                    val activeIds = active.mapTo(mutableSetOf()) { it.alarmId }
                    val upcoming = if (active.size >= WearDeviceSync.MAX_SCHEDULED) emptyList() else alarms.allAlarms()
                        .mapNotNull { alarm ->
                            if (!alarm.enabled || alarm.id in activeIds) null
                            else AlarmTime.next(alarm, now.toInstant(), now.zone)?.let { alarm to it.toEpochMilli() }
                        }.sortedBy { it.second }.take(WearDeviceSync.MAX_SCHEDULED - active.size)
                    response.put("count", active.size + upcoming.size)
                    val occurrence = active.getOrNull(index)
                    val ringing = occurrence?.let { alarms.ringing(it.id) }
                    if (ringing != null) {
                        val alarm = ringing.alarm
                        val data = JSONObject().put("id", alarm.id).put("occurrenceId", occurrence.id)
                            .put("title", short(alarm.title, 45)).put("text", short(occurrence.reminderText, 40))
                            .put("time", occurrence.firedAt ?: occurrence.scheduledAt).put("mode", alarm.mode)
                            .put("vibrate", alarm.vibrate).put("requireCorrect", alarm.requireCorrect)
                        ringing.cards.firstOrNull { !it.completed }?.let { next ->
                            data.put("card", JSONObject().put("id", next.card.id.toString())
                                .put("expectedReviews", next.expectedReviews.toString())
                                .put("front", short(next.card.front, 42)).put("back", short(next.card.back, 42))
                                .put("fitsAnswer", next.card.back.length <= 60))
                        }
                        response.put("item", data)
                    } else if (index >= active.size) {
                        upcoming.getOrNull(index - active.size)?.let { (alarm, time) ->
                            val item = JSONObject().put("id", alarm.id).put("upcoming", true)
                                .put("title", short(alarm.title, 45)).put("text", short(alarm.reminder, 120)).put("time", time)
                            alarms.wearEditOccurrence(alarm)?.takeIf { it.scheduledAt == time }?.let { pending ->
                                // v1 clients reserve occurrenceId for an alarm already ringing.
                                item.put("baseRevision", alarm.revision.toString()).put("editOccurrenceId", pending.id)
                                    .put("when", LocalDateTime.ofInstant(Instant.ofEpochMilli(time), now.zone).toString())
                            }
                            response.put("item", item)
                        }
                    }
                } else {
                    val store = LessUpdateStore.get(context)
                    store.initialize()
                    val now = ZonedDateTime.now()
                    val nowMillis = now.toInstant().toEpochMilli()
                    val pending = store.reminders.value.filter { it.shareWithWear }.mapNotNull { reminder ->
                        val upcoming = reminder.nextDelivery(now)?.toInstant()?.toEpochMilli()
                        val recent = reminder.delivered.takeIf {
                            it > 0 && reminder.handledOccurrence != it && nowMillis - it in 0..3_600_000
                        }
                        (recent ?: upcoming)?.let { Triple(reminder, it, recent != null) }
                    }.sortedBy { it.second }.take(WearDeviceSync.MAX_SCHEDULED)
                    response.put("count", pending.size)
                    pending.getOrNull(index)?.let { (reminder, time, triggered) ->
                        response.put("item", JSONObject().put("id", reminder.id).put("title", short(reminder.title, 45))
                            .put("text", short(reminder.details, 120)).put("time", time).put("triggered", triggered)
                            .put("actionable", triggered && reminder.isActionable)
                            .put("repeating", reminder.enabled && reminder.days != 0))
                    }
                }
                response.put("status", "OK")
            }
            "ALARM_UPDATE" -> {
                val result = alarms.rescheduleFromWear(
                    body.getString("alarmId"), body.getString("baseRevision").toLong(),
                    body.getString("editOccurrenceId"), request.id, LocalDateTime.parse(body.getString("when")),
                ) { WearConnection.scheduledEnabled(context) }
                response.put("status", result.name)
            }
            in WearDeviceSync.reminderActions -> {
                val store = LessUpdateStore.get(context)
                val id = body.getString("reminderId")
                val occurrence = body.getLong("occurrence")
                val applied = when (request.type) {
                    "REMINDER_COMPLETE" -> store.complete(id, occurrence, fromWear = true)
                    "REMINDER_SNOOZE" -> store.snooze(id, occurrence, fromWear = true)
                    "REMINDER_DISABLE" -> store.disableRepeatFromWear(id, occurrence)
                    else -> false
                }
                response.put("status", if (applied) "OK" else "UNAVAILABLE")
            }
            "ALARM_SNOOZE", "ALARM_DISMISS", "FLASHCARD_REVIEW" -> {
                val alarmId = body.getString("alarmId")
                val occurrenceId = body.getString("occurrenceId")
                val applied = when (request.type) {
                    "ALARM_SNOOZE" -> alarms.snooze(alarmId, occurrenceId)
                    "ALARM_DISMISS" -> alarms.dismiss(alarmId, occurrenceId)
                    else -> {
                        val cardId = body.getString("cardId").toLong()
                        val expected = body.getString("expectedReviews").toLong()
                        val rating = LessCardsRating.valueOf(body.getString("rating"))
                        val answer = body.optString("answer").takeIf(String::isNotEmpty)
                        if (rating != LessCardsRating.AGAIN && alarms.alarm(alarmId)?.requireCorrect == true) {
                            val ringing = alarms.ringing(occurrenceId)
                            val card = ringing?.takeIf { it.alarm.id == alarmId }?.cards?.firstOrNull {
                                it.card.id == cardId && it.expectedReviews == expected && !it.completed
                            }
                            if (card != null && !matchesAlarmAnswer(answer.orEmpty(), card.card.back)) {
                                return response.put("status", "INVALID").toString()
                            }
                        }
                        alarms.submitReview(alarmId, occurrenceId, cardId, expected, rating, answer) != AlarmReviewOutcome.UNAVAILABLE
                    }
                }
                response.put("status", if (applied) "OK" else "UNAVAILABLE")
            }
        }
        var frame = response.toString()
        val item = response.optJSONObject("item")
        if (item != null && response.optString("kind") == "ALARM") {
            // Preserve the edit token and any review card. Only shorten displayed previews.
            for (key in listOf("text", "title")) {
                var preview = item.getString(key)
                while (preview.isNotEmpty() && frame.toByteArray(Charsets.UTF_8).size > WearScheduleWire.MAX_FRAME_BYTES) {
                    preview = short(preview, preview.length / 2)
                    item.put(key, preview)
                    frame = response.toString()
                }
            }
        }
        return if (frame.toByteArray(Charsets.UTF_8).size <= WearScheduleWire.MAX_FRAME_BYTES) frame
        else JSONObject().put("schemaVersion", 1).put("messageType", response.getString("messageType"))
            .put("requestId", request.id).put("status", "ERROR").toString()
    }

    private fun short(value: String, limit: Int) = WearChatWire.normalize(value, limit)
}
