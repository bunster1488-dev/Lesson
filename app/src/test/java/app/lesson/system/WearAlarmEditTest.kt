package app.lesson.system

import android.content.Context
import app.lesson.alarmless.AlarmChangeStatus
import app.lesson.alarmless.AlarmLessEntity
import app.lesson.alarmless.AlarmLessStore
import app.lesson.alarmless.AlarmOccurrenceEntity
import app.lesson.data.LessonDatabase
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDeckEntity
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class WearAlarmEditTest {
    private fun frame(type: String) = JSONObject().put("schemaVersion", 1).put("messageType", type)
        .put("requestId", "1796490481524-ab123456cd234567")

    private fun sync() = frame("STATE_SYNC").put("kind", "ALARM").put("index", 0)
    private fun JSONObject.decode() = WearDeviceSync.decode(toString().toByteArray(Charsets.UTF_8))

    private suspend fun reply(context: Context, body: JSONObject): JSONObject {
        val raw = WearDeviceSync.reply(context, checkNotNull(body.decode()))
        assertTrue(raw.toByteArray(Charsets.UTF_8).size <= WearScheduleWire.MAX_FRAME_BYTES)
        return JSONObject(raw).also { result ->
            assertEquals(1, result.getInt("schemaVersion"))
            assertEquals(body.getString("requestId"), result.getString("requestId"))
        }
    }

    @Test fun strictTimeOnlyUpdateAndUnchangedLegacyRequests() {
        val alarm = UUID.randomUUID().toString()
        val occurrence = UUID.randomUUID().toString()
        fun update() = frame("ALARM_UPDATE").put("alarmId", alarm).put("editOccurrenceId", occurrence)
            .put("baseRevision", "1").put("when", "2030-08-14T07:25")
        assertNotNull(sync().decode())
        assertNotNull(frame("ALARM_DISMISS").put("alarmId", alarm).put("occurrenceId", occurrence).decode())
        assertNotNull(frame("ALARM_CREATE").put("title", "Wake").put("when", "2030-08-14T07:25").decode())
        assertNotNull(update().decode())
        assertNotNull(update().put("baseRevision", "9007199254740993").decode())
        for (bad in listOf(1, "0", "-2", "01", "+1", "9223372036854775808")) {
            assertNull(update().put("baseRevision", bad).decode())
        }
        for (bad in listOf("2030-02-29T07:25", "2030-08-14T07:25:00", "2030-08-14T07:25Z", "07:25")) {
            assertNull(update().put("when", bad).decode())
        }
        assertNull(update().put("alarmId", "invalid").decode())
        assertNull(update().put("editOccurrenceId", "invalid").decode())
        assertNull(update().put("title", "Truncated").decode())
        assertNull(update().put("enabled", true).decode())
        assertNull(update().put("schemaVersion", 2).decode())
        val duplicate = update().toString().dropLast(1) + ",\"baseRevision\":\"2\"}"
        assertNull(WearDeviceSync.decode(duplicate.toByteArray()))
    }

    @Test fun stateAdvertisesVersionAndOnlyPatchesTimeAfterConsent() = runBlocking {
        val context: Context = RuntimeEnvironment.getApplication()
        val sharing = context.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)
        val store = AlarmLessStore.get(context)
        val day = LocalDate.now().plusDays(2)
        val original = AlarmLessEntity(title = "学".repeat(120), reminder = "文".repeat(120), daysMask = 0,
            dateEpochDay = day.toEpochDay(), minuteOfDay = 420, vibrate = false, snoozeMinutes = 14)
        try {
            sharing.edit().putBoolean("scheduled-items", true).commit()
            val empty = reply(context, sync())
            assertEquals("OK", empty.getString("status"))
            assertEquals(0, empty.getInt("count"))
            assertEquals(1, empty.getInt("alarmEditVersion"))
            assertEquals(AlarmChangeStatus.SCHEDULED, store.save(original).status)
            val state = reply(context, sync())
            assertEquals("STATE_SYNC", state.getString("messageType"))
            assertEquals("OK", state.getString("status"))
            assertEquals(1, state.getInt("alarmEditVersion"))
            val item = state.getJSONObject("item")
            assertTrue(item.getBoolean("upcoming"))
            assertFalse(item.has("occurrenceId"))
            assertFalse(item.has("card"))
            assertEquals("1", item.get("baseRevision"))
            assertEquals(day.atTime(7, 0).toString(), item.getString("when"))
            assertTrue(item.getString("text").length < 120)
            val edit = frame("ALARM_UPDATE").put("alarmId", item.getString("id"))
                .put("baseRevision", item.getString("baseRevision"))
                .put("editOccurrenceId", item.getString("editOccurrenceId"))
                .put("when", day.atTime(8, 30).toString())
            sharing.edit().putBoolean("scheduled-items", false).commit()
            assertEquals("SHARING_OFF", reply(context, edit).getString("status"))
            assertEquals(original.copy(revision = 1), store.alarm(original.id))
            sharing.edit().putBoolean("scheduled-items", true).commit()
            repeat(2) {
                val ack = reply(context, edit)
                assertEquals("ALARM_UPDATE_ACK", ack.getString("messageType"))
                assertEquals("OK", ack.getString("status"))
            }
            assertEquals(original.copy(revision = 2, minuteOfDay = 510), store.alarm(original.id))
            assertEquals("2", reply(context, sync()).getJSONObject("item").get("baseRevision"))
            assertEquals("CONFLICT", reply(context, edit.put("when", day.atTime(8, 31).toString())).getString("status"))
        } finally {
            store.alarm(original.id)?.let { store.delete(it.id, it.revision) }
            sharing.edit().remove("scheduled-items").commit()
        }
    }

    @Test fun activeCardWithLongUtf8PreviewsRetainsReviewAndNeverOffersAnEditToken() = runBlocking {
        val context: Context = RuntimeEnvironment.getApplication()
        val sharing = context.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)
        val database = LessonDatabase.get(context)
        val alarms = database.alarmLessDao()
        val cards = database.lessCardsDao()
        val deck = cards.upsertDeck(LessCardsDeckEntity(name = "Study"))
        val alarm = AlarmLessEntity(revision = 1, title = "学".repeat(45), mode = "CARDS", deckId = deck, cardCount = 1)
        val now = System.currentTimeMillis()
        val active = AlarmOccurrenceEntity(alarmId = alarm.id, alarmRevision = 1, scheduledAt = now, firedAt = now,
            state = AlarmOccurrenceEntity.ACTIVE, reminderText = "文".repeat(40), requiredCount = -1)
        try {
            sharing.edit().putBoolean("scheduled-items", true).commit()
            cards.upsertCard(LessCardsCardEntity(id = Long.MAX_VALUE - 5, deckId = deck, front = "问".repeat(42),
                back = "答".repeat(90), dueEpochDay = LocalDate.now().toEpochDay(), reviewCount = Long.MAX_VALUE - 1))
            alarms.saveAlarm(alarm)
            alarms.saveOccurrence(active)
            val state = reply(context, sync())
            assertEquals("OK", state.getString("status"))
            assertEquals(1, state.getInt("alarmEditVersion"))
            val item = state.getJSONObject("item")
            assertEquals(active.id, item.getString("occurrenceId"))
            assertFalse(item.has("editOccurrenceId"))
            assertFalse(item.has("baseRevision"))
            val card = item.getJSONObject("card")
            assertEquals("问".repeat(42), card.getString("front"))
            assertEquals("答".repeat(42), card.getString("back"))
            assertEquals((Long.MAX_VALUE - 1).toString(), card.getString("expectedReviews"))
            assertFalse(card.getBoolean("fitsAnswer"))
        } finally {
            AlarmLessStore.get(context).delete(alarm.id, alarm.revision)
            cards.deleteDeck(deck)
            sharing.edit().remove("scheduled-items").commit()
        }
    }
}
