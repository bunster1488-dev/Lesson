package app.lesson.system

import app.lesson.data.LessonEntity
import app.lesson.data.LessonTimetable
import app.lesson.data.ScheduleChangeEntity
import app.lesson.data.TemporaryBellOverrideEntity
import app.lesson.ui.Preferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class LessonSilenceTest {
    @Test fun schedulesStartAndEndBoundariesAndSkipsClosedDays() {
        val monday = LocalDate.of(2026, 11, 30)
        val lesson = LessonEntity(subjectId = 1, dayOfWeek = 1, startMinute = 8 * 60, durationMinutes = 45)
        val beforeStart = LocalDateTime.of(2026, 11, 30, 7, 59, 30)
        assertEquals(30_000L, LessonSilence.nextBoundaryDelayMillis(listOf(lesson), emptySet(), beforeStart))
        val during = LocalDateTime.of(2026, 11, 30, 8, 15)
        assertEquals(30 * 60_000L, LessonSilence.nextBoundaryDelayMillis(listOf(lesson), emptySet(), during))
        val nextWeek = LocalDateTime.of(2026, 11, 30, 8, 15)
        val expected = Duration.between(nextWeek, LocalDate.of(2026, 12, 7).atTime(8, 0)).toMillis()
        assertEquals(expected, LessonSilence.nextBoundaryDelayMillis(listOf(lesson), setOf(monday.toEpochDay()), nextWeek))
        assertNull(LessonSilence.nextBoundaryDelayMillis(emptyList(), emptySet(), during))
    }

    private val profile = Preferences(silenceDuringLessons = true, schoolClass = "7A")
    private val monday = LocalDate.of(2027, 1, 11)
    private val lesson = LessonEntity(1, 1, 1, 9 * 60)
    private val morning = listOf(lesson, lesson.copy(id = 2, startMinute = 10 * 60))
    private fun change(kind: String) = ScheduleChangeEntity(
        epochDay = monday.toEpochDay(), className = "7A", lessonNumber = 1, kind = kind, createdAt = 0L,
    )

    private fun elapsed(from: LocalDateTime, to: LocalDateTime): Long {
        val zone = ZoneId.systemDefault()
        return Duration.between(from.atZone(zone), to.atZone(zone)).toMillis()
    }

    @Test fun longClosureRechecksBeforeTheNextHorizonWithoutChangingWidgetOrTimetablePolicy() {
        val start = LocalDate.of(2026, 12, 24).atTime(14, 0)
        val closed = (start.toLocalDate().toEpochDay() + 1 until monday.toEpochDay()).toSet()
        val lessons = listOf(lesson)
        assertEquals(17, closed.size)
        assertNull(LessonTimetable.nextBoundary(lessons, closed, start))
        assertNull(LessonBackgroundSchedule.nextBoundaryMillis(lessons, closed, start))
        val retry = LocalDate.of(2027, 1, 7).atStartOfDay()
        assertEquals(LessonSilence.Transition(false, elapsed(start, retry)),
            LessonSilence.transition(profile, lessons, closed, start))
        assertEquals(LessonSilence.Transition(false, elapsed(retry, monday.atTime(9, 0))),
            LessonSilence.transition(profile, lessons, closed, retry))
        assertEquals(LessonSilence.Transition(false, elapsed(retry, monday.plusWeeks(1).atTime(9, 0))),
            LessonSilence.transition(profile, lessons, closed, retry, changes = listOf(change("CANCELLED"))))
    }

    @Test fun classCancellationAndReversalChangeBothActiveStateAndFollowingBoundary() {
        val now = monday.atTime(9, 10)
        val cancelled = listOf(change("CANCELLED"))
        val inClass = LessonSilence.Transition(true, 35 * 60_000L)
        assertEquals(inClass, LessonSilence.transition(profile, morning, emptySet(), now))
        assertEquals(LessonSilence.Transition(false, 50 * 60_000L),
            LessonSilence.transition(profile.copy(schoolClass = " 7a "), morning, emptySet(), now, changes = cancelled))
        assertEquals(inClass, LessonSilence.transition(profile.copy(schoolClass = "7B"), morning, emptySet(), now, changes = cancelled))
        assertEquals(inClass, LessonSilence.transition(profile, morning, emptySet(), now, changes = emptyList()))
    }

    @Test fun replacementKeepsTheLessonButEarlyDismissalRemovesSubsequentSlots() {
        val replacement = change("REPLACEMENT").copy(replacementSubject = "Biology")
        assertEquals(LessonSilence.Transition(true, 35 * 60_000L),
            LessonSilence.transition(profile, morning, emptySet(), monday.atTime(9, 10), changes = listOf(replacement)))
        val dismissed = monday.atTime(10, 1)
        assertEquals(LessonSilence.Transition(false, elapsed(dismissed, monday.plusWeeks(1).atTime(9, 0))),
            LessonSilence.transition(profile, morning, emptySet(), dismissed, changes = listOf(change("HOME"))))
    }

    @Test fun awayAndTemporaryBellsMatchTheCurrentClassWithoutProgressTicks() {
        val day = monday.toEpochDay()
        val now = monday.atTime(9, 37)
        val bells = mapOf(day to TemporaryBellOverrideEntity(day, lessonMinutes = 30, breakMinutes = 5))
        assertEquals(LessonSilence.Transition(true, 28 * 60_000L),
            LessonSilence.transition(profile, morning, emptySet(), now, bells))
        assertEquals(LessonSilence.Transition(false, elapsed(now, monday.plusWeeks(1).atTime(9, 0))),
            LessonSilence.transition(profile.copy(awayDays = setOf(day)), morning, emptySet(), now, bells))
    }

    @Test fun disabledOrEmptyScheduleNeverQueuesAnotherCheckAndReenablingStillWorks() {
        val off = LessonSilence.Transition(false, null)
        val now = monday.atTime(9, 0)
        assertEquals(off, LessonSilence.transition(profile.copy(silenceDuringLessons = false), morning, emptySet(), now))
        assertEquals(off, LessonSilence.transition(profile, emptyList(), emptySet(), now))
        assertEquals(LessonSilence.Transition(true, 45 * 60_000L),
            LessonSilence.transition(profile, morning, emptySet(), now))
    }
}
