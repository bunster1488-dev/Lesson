package app.lesson.data

import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LessonTimetableTest {
    @Test fun cachedScheduleMatchesDirectResolutionWithTiesWeekSwitchesAndOverrides() {
        val days = LocalDate.of(2025, 12, 21)
        val lessons = (1..35).map { index ->
            LessonEntity(
                id = index.toLong(), subjectId = 1, dayOfWeek = index % 7 + 1,
                startMinute = 1200 + (index % 3) * 15,
                recurrence = LessonRecurrence.entries[index % 3], durationMinutes = 30,
            )
        }.reversed()
        val schedule = LessonTimetable.index(lessons)
        repeat(40) { offset ->
            val date = days.plusDays(offset.toLong())
            val closed = offset % 5 == 0
            val bell = TemporaryBellOverrideEntity(date.toEpochDay(), 120, 20).takeIf { offset % 2 == 0 }
            assertEquals(
                LessonTimetable.lessonsOn(lessons, date, closed, bell),
                schedule.lessonsOn(date, closed, bell),
            )
        }
    }

    @Test fun backgroundAlarmTargetsOnlyTheNextLessonBoundary() {
        val monday = LocalDate.of(2026, 11, 30)
        val lessons = listOf(
            LessonEntity(id = 1, subjectId = 1, dayOfWeek = 1, startMinute = 9 * 60, durationMinutes = 45),
            LessonEntity(id = 2, subjectId = 1, dayOfWeek = 1, startMinute = 10 * 60, durationMinutes = 45)
        )
        assertEquals(LocalDateTime.of(2026, 11, 30, 9, 0), LessonTimetable.nextBoundary(lessons, emptySet(), LocalDateTime.of(2026, 11, 30, 8, 30)))
        assertEquals(LocalDateTime.of(2026, 11, 30, 9, 45), LessonTimetable.nextBoundary(lessons, emptySet(), LocalDateTime.of(2026, 11, 30, 9, 20)))
        assertEquals(LocalDateTime.of(2026, 12, 7, 9, 0), LessonTimetable.nextBoundary(lessons, setOf(monday.toEpochDay()), LocalDateTime.of(2026, 11, 30, 8, 30)))
    }

    @Test fun boundarySearchVisitsOnlyTheNecessaryDatesUpToAndIncludingDayFourteen() {
        val now = LocalDateTime.of(2026, 1, 5, 7, 59, 59)
        val lesson = LessonEntity(1, 1, 1, 480)
        val visited = mutableListOf<LocalDate>()
        fun resolve(firstDay: Long): LocalDateTime? = LessonTimetable.nextBoundary(now) { date ->
            visited += date
            if (date == now.toLocalDate().plusDays(firstDay)) listOf(lesson) else emptyList()
        }
        assertEquals(now.toLocalDate().atTime(8, 0), resolve(0))
        assertEquals(listOf(now.toLocalDate()), visited)
        visited.clear()
        assertEquals(now.toLocalDate().plusDays(14).atTime(8, 0), resolve(14))
        assertEquals(15, visited.size)
        visited.clear()
        assertNull(resolve(15))
        assertEquals((0L..14L).map { now.toLocalDate().plusDays(it) }, visited)
    }

    @Test fun boundaryUsesStrictlyFutureMinutesAcrossOverlapsAndMidnight() {
        val date = LocalDate.of(2026, 1, 5)
        val lessons = listOf(
            LessonEntity(1, 1, 1, 480, 90),
            LessonEntity(2, 1, 1, 500, 15),
            LessonEntity(3, 1, 1, 500, 30),
            LessonEntity(4, 1, 1, 1430, 10),
        )
        assertEquals(date.atTime(8, 20), LessonTimetable.nextBoundary(lessons, emptySet(), date.atTime(8, 19, 59)))
        assertEquals(date.atTime(8, 35), LessonTimetable.nextBoundary(lessons, emptySet(), date.atTime(8, 20)))
        assertEquals(date.atTime(8, 50), LessonTimetable.nextBoundary(lessons, emptySet(), date.atTime(8, 35, 0, 1)))
        assertEquals(date.plusDays(1).atStartOfDay(), LessonTimetable.nextBoundary(lessons, emptySet(), date.atTime(23, 59, 59)))
    }

    @Test fun boundaryRespectsAlternatingWeeksClosuresAndFutureMidnightStarts() {
        val monday = LocalDate.of(2026, 1, 5)
        val now = monday.atTime(10, 0)
        val weekA = LessonEntity(1, 1, 1, 0, recurrence = LessonRecurrence.WEEK_A)
        val weekB = weekA.copy(id = 2, recurrence = LessonRecurrence.WEEK_B, startMinute = 540)
        val lessons = listOf(weekA, weekB)
        val closed = setOf(monday.plusDays(7).toEpochDay())
        assertEquals(monday.plusDays(7).atTime(9, 0), LessonTimetable.nextBoundary(lessons, emptySet(), now))
        assertEquals(monday.plusDays(14).atStartOfDay(), LessonTimetable.nextBoundary(lessons, closed, now))
        assertNull(LessonTimetable.nextBoundary(lessons, closed + monday.plusDays(14).toEpochDay(), now))
    }

    @Test fun oneOffBellOverrideShortensLessonsAndRecalculatesBreaksForSelectedDates() {
        val monday = LocalDate.of(2026, 11, 30)
        val lessons = listOf(
            LessonEntity(id = 1, subjectId = 1, dayOfWeek = 1, startMinute = 9 * 60, durationMinutes = 45),
            LessonEntity(id = 2, subjectId = 1, dayOfWeek = 1, startMinute = 9 * 60 + 50, durationMinutes = 45),
            LessonEntity(id = 3, subjectId = 1, dayOfWeek = 1, startMinute = 10 * 60 + 40, durationMinutes = 45)
        )
        val override = TemporaryBellOverrideEntity(monday.toEpochDay(), lessonMinutes = 30, breakMinutes = 5)
        val changed = LessonTimetable.lessonsOn(lessons, monday, temporaryOverride = override)
        assertEquals(listOf(540, 575, 610), changed.map { it.startMinute })
        assertEquals(listOf(30, 30, 30), changed.map { it.durationMinutes })
        assertEquals(3, LessonTimetable.lessonsOn(lessons, monday.plusDays(7)).size)
    }

    @Test fun fixedAnchorDefinesMondayToSundayWeeksOnBothSides() {
        assertEquals(LessonRecurrence.WEEK_B, LessonTimetable.alternatingWeek(LocalDate.of(2026, 1, 4)))
        assertEquals(LessonRecurrence.WEEK_A, LessonTimetable.alternatingWeek(LocalDate.of(2026, 1, 5)))
        assertEquals(LessonRecurrence.WEEK_A, LessonTimetable.alternatingWeek(LocalDate.of(2026, 1, 11)))
        assertEquals(LessonRecurrence.WEEK_B, LessonTimetable.alternatingWeek(LocalDate.of(2026, 1, 12)))
    }

    @Test fun alternatingWeeksContinueAfterAnIsoWeek53() {
        val monday = LocalDate.of(2020, 12, 28)
        val weekly = LessonEntity(id = 1, subjectId = 1, dayOfWeek = 1, startMinute = 540)
        val weekA = weekly.copy(id = 2, startMinute = 480, recurrence = LessonRecurrence.WEEK_A)
        val weekB = weekA.copy(id = 3, recurrence = LessonRecurrence.WEEK_B)
        val lessons = listOf(weekly, weekA, weekB)
        assertEquals(listOf(weekA, weekly), LessonTimetable.lessonsOn(lessons, monday))
        assertEquals(listOf(weekB, weekly), LessonTimetable.lessonsOn(lessons, monday.plusWeeks(1)))
        assertEquals(listOf(weekA, weekly), LessonTimetable.lessonsOn(lessons, monday.plusWeeks(2)))
        assertEquals(emptyList<LessonEntity>(), LessonTimetable.lessonsOn(lessons, monday.plusDays(1)))
    }

    @Test fun currentOrNextUsesOnlyTheResolvedDayAndAnExclusiveEnd() {
        val date = LocalDate.of(2026, 1, 5)
        val current = LessonEntity(id = 1, subjectId = 1, dayOfWeek = 1, startMinute = 480)
        val excludedNext = current.copy(id = 2, startMinute = 525, recurrence = LessonRecurrence.WEEK_B)
        val next = current.copy(id = 3, startMinute = 540, recurrence = LessonRecurrence.WEEK_A)
        val lessons = LessonTimetable.lessonsOn(listOf(next, excludedNext, current), date)
        assertEquals(current, LessonTimetable.currentOrNext(lessons, 480))
        assertEquals(next, LessonTimetable.currentOrNext(lessons, 525))
        assertNull(LessonTimetable.currentOrNext(lessons, 585))
    }

    @Test fun contextStateTracksUpcomingActiveBreakAndFinishedLessons() {
        val first = LessonEntity(1, 1, 1, 540, 45)
        val second = LessonEntity(2, 1, 1, 600, 40)
        assertEquals(LessonContextState.Empty, LessonTimetable.contextState(emptyList(), 550))
        assertEquals(LessonContextState.Upcoming(first, 5, 1), LessonTimetable.contextState(listOf(first, second), 535))
        val active = LessonTimetable.contextState(listOf(first, second), 555) as LessonContextState.Active
        assertEquals(first, active.lesson)
        assertEquals(15, active.elapsedMinutes)
        assertEquals(30, active.remainingMinutes)
        assertEquals(1f / 3f, active.progress, 0.0001f)
        assertEquals(second, active.nextLesson)
        assertEquals(1, active.laterLessons)
        assertEquals(LessonContextState.Upcoming(second, 15, 0), LessonTimetable.contextState(listOf(first, second), 585))
        assertEquals(LessonContextState.Finished, LessonTimetable.contextState(listOf(first, second), 640))
    }

    @Test fun liveProgressUsesSecondsAndStaysWithinTheBar() {
        val lesson = LessonEntity(1, 1, 1, 9 * 60, 45)
        assertEquals(0f, LessonTimetable.progressAt(lesson, 9 * 60, 0), 0.0001f)
        assertEquals(.5f, LessonTimetable.progressAt(lesson, 9 * 60 + 22, 30), 0.0001f)
        assertEquals(1f, LessonTimetable.progressAt(lesson, 10 * 60, 0), 0.0001f)
    }
}
