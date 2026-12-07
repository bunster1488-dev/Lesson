package app.lesson.system

import android.content.Context
import app.lesson.lessupdate.LessUpdateStore
import app.lesson.lessupdate.StudyReminder
import java.time.ZonedDateTime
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
class WearReminderSyncTest {
    private fun frame(type: String) = JSONObject().put("schemaVersion", 1).put("messageType", type)
        .put("requestId", "1796490481524-ab123456cd234567")

    private fun action(type: String, reminderId: String, occurrence: Long) =
        frame(type).put("reminderId", reminderId).put("occurrence", occurrence)

    private fun JSONObject.decode() = WearDeviceSync.decode(toString().toByteArray(Charsets.UTF_8))

    @Test fun reminderCommandsRequireExactIdAndIntegerOccurrence() {
        val id = "00000000-0000-0000-0000-000000000004"
        val occurrence = 1_796_490_481_524L
        assertNotNull(action("REMINDER_COMPLETE", id, occurrence).decode())
        assertNotNull(action("REMINDER_SNOOZE", id, occurrence).decode())
        assertNotNull(action("REMINDER_DISABLE", id, occurrence).decode())
        assertNull(action("REMINDER_COMPLETE", id, 0).decode())
        assertNull(action("REMINDER_COMPLETE", "invalid", occurrence).decode())
        assertNull(action("REMINDER_SNOOZE", id, occurrence).put("occurrence", occurrence.toString()).decode())
        assertNull(action("REMINDER_SNOOZE", id, occurrence).put("occurrence", occurrence + 0.5).decode())
        assertNull(action("REMINDER_COMPLETE", id, occurrence).put("alarmId", id).decode())
    }

    @Test fun reminderActionsValidateConsentAndOccurrenceAndReplaySafely() = runBlocking {
        val context: Context = RuntimeEnvironment.getApplication()
        val sharing = context.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)
        val store = LessUpdateStore.get(context)
        val due = ZonedDateTime.now().minusMinutes(1).withSecond(0).withNano(0)
        val occurrence = due.toInstant().toEpochMilli()
        val recurring = StudyReminder(title = "Recurring reminder", date = due.toLocalDate(), time = due.toLocalTime(),
            days = 127, delivered = occurrence)
        val oneShot = StudyReminder(title = "One-time reminder", date = due.toLocalDate(), time = due.toLocalTime(),
            delivered = occurrence, enabled = false)
        val privateReminder = StudyReminder(title = "Phone only", date = due.toLocalDate(),
            time = due.toLocalTime(), days = 127, delivered = occurrence, shareWithWear = false)
        val sync = frame("STATE_SYNC").put("kind", "REMINDER").put("index", 0)
        suspend fun reply(body: JSONObject) = JSONObject(WearDeviceSync.reply(context, checkNotNull(body.decode())))
        try {
            store.restore(listOf(recurring, oneShot, privateReminder))
            val snooze = action("REMINDER_SNOOZE", oneShot.id, occurrence)
            assertEquals("SHARING_OFF", reply(snooze).getString("status"))
            sharing.edit().putBoolean("scheduled-items", true).commit()
            assertTrue(reply(sync).getJSONObject("item").getBoolean("actionable"))
            assertEquals(2, reply(sync).getInt("count"))
            assertEquals("UNAVAILABLE", reply(action("REMINDER_COMPLETE", privateReminder.id, occurrence)).getString("status"))
            assertEquals(0L, store.reminders.value.single { it.id == privateReminder.id }.handledOccurrence)

            val wrongOccurrence = reply(action("REMINDER_COMPLETE", recurring.id, occurrence + 60_000))
            assertEquals("REMINDER_ACK", wrongOccurrence.getString("messageType"))
            assertEquals("UNAVAILABLE", wrongOccurrence.getString("status"))
            assertEquals("OK", reply(snooze).getString("status"))
            val snoozedUntil = store.reminders.value.single { it.id == oneShot.id }.snoozedUntil
            assertTrue(snoozedUntil > System.currentTimeMillis())
            assertEquals("OK", reply(snooze).getString("status"))
            assertEquals(snoozedUntil, store.reminders.value.single { it.id == oneShot.id }.snoozedUntil)
            assertEquals("UNAVAILABLE", reply(action("REMINDER_COMPLETE", oneShot.id, occurrence)).getString("status"))

            val complete = action("REMINDER_COMPLETE", recurring.id, occurrence)
            assertEquals("OK", reply(complete).getString("status"))
            assertEquals("OK", reply(complete).getString("status"))
            assertEquals(127, store.reminders.value.single { it.id == recurring.id }.days)
            val upcoming = reply(sync).getJSONObject("item")
            assertEquals(oneShot.id, upcoming.getString("id"))
            assertEquals(snoozedUntil, upcoming.getLong("time"))
            assertFalse(upcoming.getBoolean("actionable"))

            store.restore(listOf(recurring, oneShot, privateReminder))
            assertTrue(reply(sync).getJSONObject("item").getBoolean("repeating"))
            val disable = action("REMINDER_DISABLE", recurring.id, occurrence)
            assertEquals("UNAVAILABLE", reply(action("REMINDER_DISABLE", privateReminder.id, occurrence)).getString("status"))
            assertEquals("UNAVAILABLE", reply(action("REMINDER_DISABLE", oneShot.id, occurrence)).getString("status"))
            assertEquals("UNAVAILABLE", reply(action("REMINDER_DISABLE", recurring.id, occurrence - 60_000)).getString("status"))
            assertEquals("OK", reply(disable).getString("status"))
            assertEquals("OK", reply(disable).getString("status"))
            assertEquals("UNAVAILABLE", reply(action("REMINDER_SNOOZE", recurring.id, occurrence)).getString("status"))
            val disabled = store.reminders.value.single { it.id == recurring.id }
            assertFalse(disabled.enabled)
            assertEquals(127, disabled.days)
            assertEquals(0L, disabled.scheduledFor)
            assertEquals(1, reply(sync).getInt("count"))
        } finally {
            sharing.edit().remove("scheduled-items").commit()
            store.restore(emptyList())
        }
    }
}
