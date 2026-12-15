package app.lesson.ui

import app.lesson.data.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/** Explicit closures, not a hard-coded school calendar or a reset of the A/B cycle in January. */
class WinterBreakFixtureTest {
    private val now = Instant.parse("2026-12-24T12:00:00Z")
        .atZone(ZoneId.of("Europe/Chisinau")).toLocalDateTime()
    private val closed = (day("2026-12-25")..day("2027-01-10")).toSet()
    private val math = LessonEntity(1, 1, 1, 9 * 60)
    private val biology = LessonEntity(2, 2, 2, 9 * 60)
    private val subjects = listOf(SubjectEntity(1, "Math"), SubjectEntity(2, "Biology"))
    private val cancellation = change("2027-01-11", "CANCELLED")

    private fun day(date: String) = LocalDate.parse(date).toEpochDay()

    private fun change(date: String, kind: String, subject: String = "") = ScheduleChangeEntity(
        epochDay = day(date), className = "7A", lessonNumber = 1, kind = kind,
        replacementSubject = subject, createdAt = 0L,
    )

    private fun resolve(
        lessons: List<LessonEntity> = listOf(math),
        changes: List<ScheduleChangeEntity> = emptyList(),
    ) = AssignmentLessonSchedule(
        lessons, subjects, closed, emptySet(), emptyMap(), changes, "7A",
    ).nextDay(1, now)

    @Test fun skipsSeventeenClosedDaysAndYearBoundary() {
        assertEquals(17, closed.size)
        assertEquals(day("2027-01-11"), resolve())
    }

    @Test fun cancelledReturnFallsBackToNextMonday() {
        assertEquals(day("2027-01-18"), resolve(changes = listOf(cancellation)))
    }

    @Test fun existingTuesdaySlotReassignedToMathCountsAfterMondayCancellation() {
        val makeup = change("2027-01-12", "REPLACEMENT", "Math")
        assertEquals(day("2027-01-12"), resolve(listOf(math, biology), listOf(cancellation, makeup)))
    }

    @Test fun weekParityUsesCycleAnchorInsteadOfResettingAtNewYear() {
        assertEquals(day("2027-01-11"), resolve(listOf(math.copy(recurrence = LessonRecurrence.WEEK_B))))
        assertEquals(day("2027-01-18"), resolve(listOf(math.copy(recurrence = LessonRecurrence.WEEK_A))))
    }
}
