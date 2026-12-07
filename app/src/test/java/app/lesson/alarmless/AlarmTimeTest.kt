package app.lesson.alarmless

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmTimeTest {
    @Test fun oneTimeAlarmUsesSelectedLocalDateAndDoesNotRollOver() {
        val zone = ZoneId.of("Europe/Chisinau")
        val date = LocalDate.of(2026, 12, 7)
        val alarm = AlarmLessEntity(daysMask = 0, dateEpochDay = date.toEpochDay(), minuteOfDay = 7 * 60)
        assertEquals(Instant.parse("2026-12-07T05:00:00Z"), AlarmTime.next(alarm, Instant.parse("2026-12-07T04:00:00Z"), zone))
        assertNull(AlarmTime.next(alarm, Instant.parse("2026-12-07T05:00:00Z"), zone))
        assertNull(AlarmTime.next(alarm.copy(enabled = false), Instant.parse("2026-12-07T04:00:00Z"), zone))
    }

    @Test fun weekdaysSkipTheWeekendAndSelectedDaysRemainLocalAfterTimeZoneChange() {
        val alarm = AlarmLessEntity(daysMask = AlarmTime.WEEKDAYS, minuteOfDay = 8 * 60)
        val friday = Instant.parse("2026-12-04T14:00:00Z")
        assertEquals(Instant.parse("2026-12-07T06:00:00Z"), AlarmTime.next(alarm, friday, ZoneId.of("Europe/Chisinau")))
        assertEquals(Instant.parse("2026-12-07T13:00:00Z"), AlarmTime.next(alarm, friday, ZoneId.of("America/New_York")))
        val beforeNewYorkAlarm = Instant.parse("2026-12-04T12:00:00Z")
        assertEquals(Instant.parse("2026-12-04T13:00:00Z"), AlarmTime.next(alarm, beforeNewYorkAlarm, ZoneId.of("America/New_York")))
    }

    @Test fun daylightSavingGapShiftsForwardAndRepeatedHourRingsOnce() {
        val zone = ZoneId.of("America/New_York")
        val alarm = AlarmLessEntity(minuteOfDay = 2 * 60 + 30)
        assertEquals(Instant.parse("2026-03-08T07:30:00Z"), AlarmTime.next(alarm, Instant.parse("2026-03-08T04:00:00Z"), zone))
        val overlap = alarm.copy(minuteOfDay = 90)
        assertEquals(Instant.parse("2026-11-01T05:30:00Z"), AlarmTime.next(overlap, Instant.parse("2026-11-01T04:00:00Z"), zone))
        assertEquals(Instant.parse("2026-11-02T06:30:00Z"), AlarmTime.next(overlap, Instant.parse("2026-11-01T05:31:00Z"), zone))
    }

    @Test fun timeZoneMoveDoesNotRepeatAnAlreadyDeliveredLocalDay() {
        val zone = ZoneId.of("America/New_York")
        val alarm = AlarmLessEntity(minuteOfDay = 8 * 60)
        val deliveredDay = LocalDate.of(2026, 12, 7).toEpochDay()
        val afterMove = Instant.parse("2026-12-07T09:00:00Z")
        assertEquals(Instant.parse("2026-12-08T13:00:00Z"), AlarmTime.next(alarm, afterMove, zone, deliveredDay))
    }

    @Test fun correctAnswerIgnoresCaseAndSpacingButRequiresMatchingContent() {
        assertTrue(matchesAlarmAnswer("  BONJOUR\n monsieur ", "Bonjour monsieur"))
        assertTrue(matchesAlarmAnswer("（Ａ＋１）", "(a+1)"))
        assertFalse(matchesAlarmAnswer("", "bonjour"))
        assertFalse(matchesAlarmAnswer("bonsoir", "bonjour"))
    }
}
