package app.lesson.lessupdate

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LessUpdateRulesTest {
    private val zone = ZoneId.of("Europe/Chisinau")
    private fun at(date: String, time: String) = ZonedDateTime.of(LocalDate.parse(date), LocalTime.parse(time), zone)

    @Test fun onceRetriesOnlyBeforeItsTime() {
        val value = StudyReminder(title = "Read", date = LocalDate.of(2026, 12, 7), time = LocalTime.of(19, 0))
        assertEquals(at("2026-12-07", "19:00"), value.next(at("2026-12-07", "18:15")))
        assertNull(value.next(at("2026-12-07", "19:00")))
        assertNull(value.copy(enabled = false).next(at("2026-12-07", "18:15")))
    }

    @Test fun selectedWeekdaysContinueAcrossWeeksAndStartDate() {
        val value = StudyReminder(title = "Review", date = LocalDate.of(2026, 12, 8), time = LocalTime.of(19, 0), days = 1)
        assertEquals(at("2026-12-14", "19:00"), value.next(at("2026-12-06", "12:00")))
        assertEquals(at("2026-12-21", "19:00"), value.next(at("2026-12-14", "19:01")))
    }

    @Test fun deliveringOnceCannotReplayAfterClockIsSetBack() {
        val day = LocalDate.of(2026, 12, 7)
        val value = StudyReminder(title = "Vocabulary", date = day, time = LocalTime.of(19, 0), days = 127,
            delivered = at("2026-12-07", "19:00").toInstant().toEpochMilli())
        assertEquals(at("2026-12-08", "19:00"), value.next(at("2026-12-07", "18:00")))
    }

    @Test fun localRepeatRetainsTimeAcrossDaylightSaving() {
        val value = StudyReminder(title = "Review", date = LocalDate.of(2026, 3, 28), time = LocalTime.of(8, 0), days = 127)
        val today = at("2026-03-28", "08:00")
        val tomorrow = value.next(today)!!
        assertEquals(LocalTime.of(8, 0), tomorrow.toLocalTime())
        assertEquals(23, java.time.Duration.between(today, tomorrow).toHours())
    }

    @Test fun snoozingACompletedOneShotKeepsOnlyItsSnoozedDelivery() {
        val due = at("2026-12-07", "18:00")
        val delivered = due.toInstant().toEpochMilli()
        val snoozed = due.plusMinutes(5)
        val value = StudyReminder(title = "Review", date = due.toLocalDate(), time = due.toLocalTime(),
            enabled = false, delivered = delivered, handledOccurrence = delivered,
            snoozedUntil = snoozed.toInstant().toEpochMilli())
        assertEquals(snoozed, value.nextDelivery(due))
        assertNull(value.nextDelivery(snoozed))
        assertEquals(false, value.isActionable)
    }
}
