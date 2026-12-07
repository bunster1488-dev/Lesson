package app.lesson.ai

import app.lesson.alarmless.AlarmLessEntity
import app.lesson.lessupdate.StudyReminder
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LessonChatSchedulingTest {
    @Test fun distinguishesSchedulingCommandsFromQuestionsAndOtherRequests() {
        listOf(
            "What is an alarm used for?", "Show me how to set an alarm at 07:30",
            "Do not set an alarm at 07:30.", "A story about a reminder every morning",
            "Что такое будильник?", "Alarmă: cum funcționează?", "Create a quiz about alarm clocks",
        ).forEach { assertNull(it, LessonChatScheduling.intent(it)) }
        listOf(
            "Can you set an alarm for tomorrow at 07:30?" to LessonChatScheduling.Module.ALARM,
            "Пожалуйста, напомни в 7 утра про геометрию" to LessonChatScheduling.Module.REMINDER,
            "Amintește-mi la 18:20 să repet româna" to LessonChatScheduling.Module.REMINDER,
            "Remind me to replace the battery in my alarm at 18:20" to LessonChatScheduling.Module.REMINDER,
            "Show my English deck every 5 minutes" to LessonChatScheduling.Module.LIVE,
            "Показывай мне английские слова каждые пять минут в течение часа" to LessonChatScheduling.Module.LIVE,
            "Давай повторять сложные слова через Live Updates" to LessonChatScheduling.Module.LIVE,
            "Включи повторение формул" to LessonChatScheduling.Module.LIVE,
        ).forEach { (question, module) -> assertEquals(question, module, LessonChatScheduling.intent(question)?.module) }
        assertEquals(LessonChatScheduling.Operation.SNOOZE, LessonChatScheduling.intent("Snooze my alarm")?.operation)
        assertEquals(LessonChatScheduling.Operation.LIST, LessonChatScheduling.intent("What alarms do I have?")?.operation)
    }

    @Test fun onlyAcceptsRequestedOperationAndResolvesTheRealAlarmIdLocally() {
        val alarm = AlarmLessEntity(revision = 1, title = "Private alarm")
        val intent = requireNotNull(LessonChatScheduling.intent("Disable my alarm"))
        val request = LessonChatScheduling.Request(intent, JSONObject().put("ref", 1), alarm = alarm)
        assertFalse(request.instructions().contains("Private alarm"))
        assertFalse(request.data.toString().contains(alarm.id))
        val valid = JSONObject("""{"module":"ALARM","tool":{"kind":"ALARM_TOOL","operation":"disableAlarm","ref":1}}""")
        val result = JSONObject(request.resolve(valid)).getJSONObject("tool")
        assertEquals(alarm.id, result.getString("alarmId"))
        assertEquals(alarm.revision, result.getLong("revision"))
        assertFalse(result.has("ref"))
        val wrongOperation = JSONObject("""{"module":"ALARM","tool":{"kind":"ALARM_TOOL","operation":"proposeDeleteAlarm","ref":1}}""")
        val wrongRef = JSONObject("""{"module":"ALARM","tool":{"kind":"ALARM_TOOL","operation":"disableAlarm","ref":2}}""")
        assertTrue(runCatching { request.resolve(wrongOperation) }.isFailure)
        assertTrue(runCatching { request.resolve(wrongRef) }.isFailure)
    }

    @Test fun dailyReminderWithLeadingTimeRequiresTheRequestedTimeAndRecurrence() {
        val command = "Каждый день в 18:00 напоминай мне повторять английские слова"
        val intent = requireNotNull(LessonChatScheduling.intent(command))
        assertEquals(LessonChatScheduling.Module.REMINDER, intent.module)
        assertEquals(LocalTime.of(18, 0), intent.dailyReminderTime)
        assertNull(LessonChatScheduling.intent("Каждый день в 18:00 не напоминай мне повторять"))
        val request = LessonChatScheduling.Request(intent, JSONObject())
        val proposal = """{"module":"REMINDER","op":"CREATE","title":"English","date":"2027-01-02","time":"18:00","days":127,"category":"CUSTOM"}"""
        assertTrue(request.resolve(JSONObject(proposal)).isNotBlank())
        assertTrue(runCatching { request.resolve(JSONObject(proposal).put("days", 0)) }.isFailure)
        assertTrue(runCatching { request.resolve(JSONObject(proposal).put("time", "19:00")) }.isFailure)
    }

    @Test fun schedulesMorningCardsAndScopesAnEditToTheRequestedCount() {
        val morning = requireNotNull(LessonChatScheduling.intent("Каждое утро в 8:00 давай мне три английские карточки"))
        assertEquals(LessonChatScheduling.Module.ALARM, morning.module)
        assertEquals(LocalTime.of(8, 0), morning.morningCardsTime)
        val create = LessonChatScheduling.Request(morning, JSONObject(), deckIds = setOf(7))
        val creation = """{"module":"ALARM","tool":{"kind":"ALARM_TOOL","operation":"proposeAlarm","settings":{"time":"08:00","days":[1,2,3,4,5,6,7],"mode":"CARDS","cardCount":3,"deckId":7}}}"""
        assertTrue(create.resolve(JSONObject(creation)).isNotBlank())
        val shortened = JSONObject(creation)
        shortened.getJSONObject("tool").getJSONObject("settings").put("cardCount", 2)
        assertTrue(runCatching { create.resolve(shortened) }.isFailure)

        val count = requireNotNull(LessonChatScheduling.intent("Измени количество карточек на пять"))
        assertEquals(LessonChatScheduling.Operation.UPDATE, count.operation)
        val savedAlarm = AlarmLessEntity(revision = 1, mode = "CARDS", deckId = 7)
        val edit = LessonChatScheduling.Request(count, JSONObject(), alarm = savedAlarm)
        val update = """{"module":"ALARM","tool":{"kind":"ALARM_TOOL","operation":"updateAlarm","ref":1,"settings":{"cardCount":5}}}"""
        val resolved = JSONObject(edit.resolve(JSONObject(update))).getJSONObject("tool")
        assertEquals(savedAlarm.id, resolved.getString("alarmId"))
        assertEquals(savedAlarm.revision, resolved.getLong("revision"))
        val unrelated = JSONObject(update)
        unrelated.getJSONObject("tool").getJSONObject("settings").put("title", "Changed")
        assertTrue(runCatching { edit.resolve(unrelated) }.isFailure)
    }

    @Test fun requiresAnExplicitClockAndKnownDeck() {
        val withTime = requireNotNull(LessonChatScheduling.intent("Remind me to study tomorrow at 18:25"))
        val withoutTime = requireNotNull(LessonChatScheduling.intent("Remind me to study tomorrow"))
        val candidate = """
            {"module":"REMINDER","op":"CREATE","title":"Study","date":"2027-01-02","time":"18:25","days":0,"category":"CUSTOM"}
        """.trimIndent()
        val proposed = JSONObject(candidate)
        assertTrue(LessonChatScheduling.Request(withTime, JSONObject()).resolve(proposed).isNotBlank())
        assertTrue(runCatching { LessonChatScheduling.Request(withoutTime, JSONObject()).resolve(JSONObject(candidate)) }.isFailure)
        assertTrue(runCatching {
            LessonChatScheduling.Request(withTime, JSONObject()).resolve(JSONObject(candidate).put("deckId", 42))
        }.isFailure)
    }

    @Test fun resolvesNamedCardAlarmWithoutSelectingAnUnrelatedAlarm() {
        val english = AlarmLessEntity(title = "Английский", revision = 1, mode = "CARDS")
        val french = AlarmLessEntity(title = "Французский", revision = 1, mode = "CARDS")
        val regular = AlarmLessEntity(title = "Подъём", revision = 1)
        val alarms = listOf(english, french, regular)
        assertEquals(english, LessonChatScheduling.cardCountTarget(alarms, "Измени количество карточек на пять в «Английский»"))
        assertNull(LessonChatScheduling.cardCountTarget(alarms, "Измени количество карточек на пять"))
        assertNull(LessonChatScheduling.cardCountTarget(listOf(english, regular), "Измени количество карточек в «Подъём»"))
        assertEquals(english, LessonChatScheduling.cardCountTarget(listOf(english, regular), "Измени количество карточек на пять"))
    }

    @Test fun changesWearDeliveryOnlyWhenRequestedAndPreservesExistingSetting() {
        val selected = StudyReminder(title = "Geometry", date = LocalDate.of(2027, 1, 2), time = LocalTime.of(18, 25),
            shareWithWear = false)
        val move = requireNotNull(LessonChatScheduling.intent("Move the reminder Geometry to 19:15"))
        val change = LessonChatScheduling.Request(move, JSONObject(), reminder = selected)
        val proposal = """{"module":"REMINDER","op":"UPDATE","ref":1,"time":"19:15"}"""
        val updated = JSONObject(change.resolve(JSONObject(proposal)))
        assertFalse(updated.has("wearDelivery"))
        assertTrue(runCatching { change.resolve(JSONObject(proposal).put("wearDelivery", true)) }.isFailure)

        val share = requireNotNull(LessonChatScheduling.intent("Turn on Wear delivery for my reminder Geometry"))
        val delivery = LessonChatScheduling.Request(share, JSONObject(), reminder = selected)
        val payload = """{"module":"REMINDER","op":"UPDATE","ref":1,"wearDelivery":true}"""
        assertTrue(JSONObject(delivery.resolve(JSONObject(payload))).getBoolean("wearDelivery"))
        assertTrue(runCatching { delivery.resolve(JSONObject(payload).put("wearDelivery", "true")) }.isFailure)
    }

    @Test fun reminderUpdateOnlyAppliesToItsOriginalConfiguration() {
        val selected = StudyReminder(title = "Geometry", date = LocalDate.of(2027, 1, 2), time = LocalTime.of(18, 25),
            details = "Original topic", days = 127, deckId = 7L)
        val intent = requireNotNull(LessonChatScheduling.intent("Move the reminder Geometry to 19:15"))
        val request = LessonChatScheduling.Request(intent, JSONObject().put("ref", 1), reminder = selected)
        val raw = """{"module":"REMINDER","op":"UPDATE","ref":1,"time":"19:15"}"""
        val proposal = JSONObject(request.resolve(JSONObject(raw)))
        assertTrue(LessonChatScheduling.matchesReminderUpdate(proposal, selected))
        assertTrue(LessonChatScheduling.matchesReminderUpdate(proposal, selected.copy(
            delivered = 1L, scheduledFor = 2L, snoozedUntil = 3L, handledOccurrence = 1L, missed = true,
        )))
        listOf(
            selected.copy(title = "Renamed"), selected.copy(details = "Updated topic"), selected.copy(days = 31),
            selected.copy(enabled = false), selected.copy(deckId = null), selected.copy(shareWithWear = false),
        ).forEach { assertFalse(LessonChatScheduling.matchesReminderUpdate(proposal, it)) }
        assertFalse(LessonChatScheduling.matchesReminderUpdate(proposal, null))
        val token = proposal.getString("expectedConfig")
        assertFalse(request.data.has("expectedConfig"))
        assertTrue(runCatching { request.resolve(JSONObject(raw).put("expectedConfig", token)) }.isFailure)
        proposal.remove("expectedConfig")
        assertFalse(LessonChatScheduling.matchesReminderUpdate(proposal, selected))
    }


    @Test fun studyCompletionCanOfferASuggestionOnlyWithStatedReviewAvailability() {
        val message = "I finished studying geometry. I can review tomorrow at 18:25."
        val now = LocalDateTime.of(2027, 1, 1, 12, 0)
        val intent = requireNotNull(LessonChatScheduling.studyFollowUp(message, now))
        assertEquals(LocalDateTime.of(2027, 1, 2, 18, 25), intent.reviewAt)
        val request = LessonChatScheduling.Request(intent, JSONObject())
        val proposal = """
            {"module":"REMINDER","op":"CREATE","title":"Review geometry","date":"2027-01-02","time":"18:25","days":0,"category":"CUSTOM"}
        """.trimIndent()
        assertTrue(request.resolve(JSONObject(proposal)).isNotBlank())
        assertTrue(runCatching { request.resolve(JSONObject(proposal).put("time", "19:00")) }.isFailure)
        assertTrue(runCatching { request.resolve(JSONObject(proposal).put("days", 127)) }.isFailure)
        assertNull(LessonChatScheduling.studyFollowUp("I finished studying geometry."))
        assertNull(LessonChatScheduling.studyFollowUp("I finished studying geometry. I can review tomorrow."))
        assertNull(LessonChatScheduling.studyFollowUp("I finished studying geometry. Can I review tomorrow at 18:25?"))
    }

    @Test fun maySuggestAStudyAlarmAtTheStatedWakeTimeWithoutChangingTheClock() {
        val now = LocalDateTime.of(2027, 1, 1, 12, 0)
        val message = "I finished studying geometry. I need to wake up tomorrow at 07:30."
        val intent = requireNotNull(LessonChatScheduling.studyFollowUp(message, now))
        assertEquals(LessonChatScheduling.Module.ALARM, intent.module)
        val request = LessonChatScheduling.Request(intent, JSONObject())
        val proposal = """{"module":"ALARM","tool":{"kind":"ALARM_TOOL","operation":"proposeAlarm","settings":{"mode":"CARDS","date":"2027-01-02","time":"07:30"}}}"""
        assertTrue(request.resolve(JSONObject(proposal)).isNotBlank())
        val wrong = JSONObject(proposal)
        wrong.getJSONObject("tool").getJSONObject("settings").put("time", "06:30")
        assertTrue(runCatching { request.resolve(wrong) }.isFailure)
    }

}
