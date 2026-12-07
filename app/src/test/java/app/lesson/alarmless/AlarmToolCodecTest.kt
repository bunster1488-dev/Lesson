package app.lesson.alarmless

import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AlarmToolCodecTest {
    @Test fun validOneOffAndWeekdayDraftsDecodeWithoutApplyingAnAlarm() {
        val once = decode("proposeAlarm", """"settings":{"time":"07:15","date":"2027-01-01"}""") as AlarmToolCall.ProposeAlarm
        assertEquals(435, once.alarm.minuteOfDay)
        assertEquals(LocalDate.of(2027, 1, 1).toEpochDay(), once.alarm.dateEpochDay)
        assertEquals(0, once.alarm.daysMask)
        assertEquals(0L, once.alarm.revision)
        val weekdays = decode("proposeAlarm", """"settings":{"time":"08:00","days":[1,2,3,4,5],"mode":"CARDS","cardCount":3,"deckId":5}""") as AlarmToolCall.ProposeAlarm
        assertEquals(AlarmTime.WEEKDAYS, weekdays.alarm.daysMask)
        assertEquals(5L, weekdays.alarm.deckId)
        assertEquals(3, weekdays.alarm.cardCount)
    }

    @Test fun partialUpdatePreservesUnspecifiedSettingsAndCanClearDeck() {
        val result = decode("configureAlarmLearningMode", """"alarmId":"$id","revision":3,"settings":{"cardCount":5,"deckId":null}""") as AlarmToolCall.ConfigureAlarmLearningMode
        val alarm = AlarmLessEntity(id = id, revision = 3, mode = "CARDS", title = "English", deckId = 5, cardCount = 3)
        assertEquals(alarm.copy(cardCount = 5, deckId = null), result.patch.apply(alarm))
    }

    @Test fun invalidOperationsAndFieldsDoNotProduceAnExecutableTool() {
        assertNull(decode("configureAlarmLearningMode", """"alarmId":"$id","revision":3,"settings":{"time":"08:00"}"""))
        assertNull(decode("disableAlarm", """"alarmId":"$id","revision":"3""""))
        assertNull(decode("proposeAlarm", """"settings":{"time":"24:00","days":[1]}"""))
        assertNull(decode("proposeAlarm", """"settings":{"time":"08:00","days":[1,1]}"""))
        assertNull(decode("proposeAlarm", """"settings":{"time":"08:00","days":[1],"cardCount":2.5}"""))
        assertNull(decode("proposeAlarm", """"settings":{"time":"08:00","date":"2027-01-01","days":[1]}"""))
        assertNull(decode("snoozeAlarm", """"alarmId":"$id","occurrenceId":"unverified""""))
        assertTrue(decode("listAlarms") is AlarmToolCall.ListAlarms)
    }

    private fun decode(operation: String, fields: String = ""): AlarmToolCall? {
        val json = """{"kind":"ALARM_TOOL","operation":"$operation"${if (fields.isEmpty()) "" else ",$fields"}}"""
        return AlarmToolCodec.decode(JSONObject(json))
    }

    companion object { private const val id = "e988817f-ece4-468b-9b4c-37e894ea8a36" }
}
