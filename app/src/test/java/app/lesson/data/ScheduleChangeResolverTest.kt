package app.lesson.data

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleChangeResolverTest {
    private val date = LocalDate.of(2026, 11, 30)
    private val subject = SubjectEntity(1, "Math")
    private val lessons = listOf(1, 2, 3).map { n ->
        LessonEntity(id = n.toLong(), subjectId = 1, dayOfWeek = 1, startMinute = 480 + (n - 1) * 55, durationMinutes = 45)
    }

    @Test fun homeAfterLessonRemovesThatLessonAndEverythingAfterIt() {
        val change = ScheduleChangeEntity(epochDay = date.toEpochDay(), className = "7A", lessonNumber = 2, kind = "HOME")
        val result = ScheduleChangeResolver.effective(lessons, listOf(subject), date, "7A", listOf(change))
        assertEquals(listOf(1L), result.lessons.map { it.id })
    }

    @Test fun cancellationRangeAndClassIsolationAreRespected() {
        val change = ScheduleChangeEntity(epochDay = date.toEpochDay(), className = "7A", lessonNumber = 2, throughLessonNumber = 3, kind = "CANCELLED")
        assertEquals(listOf(1L), ScheduleChangeResolver.effective(lessons, listOf(subject), date, "7A", listOf(change)).lessons.map { it.id })
        assertEquals(3, ScheduleChangeResolver.effective(lessons, listOf(subject), date, "7B", listOf(change)).lessons.size)
    }

    @Test fun replacementChangesDisplayedSubjectButRetainsRealSubjectId() {
        val change = ScheduleChangeEntity(epochDay = date.toEpochDay(), className = "7A", lessonNumber = 1, kind = "REPLACEMENT", replacementSubject = "Physics")
        val result = ScheduleChangeResolver.effective(lessons, listOf(subject), date, "7A", listOf(change))
        assertEquals(1L, result.lessons.first().subjectId)
        assertEquals("Physics", result.syntheticSubjects.single().name)
    }

    @Test fun parserRecognizesNextDayCancellationRangeAndGoHome() {
        val parsed = ScheduleChangeParser.parse("Завтра\n7А: уроки 2-3 отменены\nВсем домой после последнего урока", "7Б", date, 6)
        assertEquals(2, parsed.size)
        assertEquals(date.plusDays(1).toEpochDay(), parsed.first().epochDay)
        assertEquals("7А", parsed.first().className)
        assertEquals(3, parsed.first().throughLessonNumber)
        assertTrue(parsed.any { it.kind == "HOME" && it.lessonNumber == 6 })
    }
}
