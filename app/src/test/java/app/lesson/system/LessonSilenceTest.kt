package app.lesson.system

import app.lesson.data.LessonEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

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
}
