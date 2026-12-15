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

    @Test fun homeAfterLessonKeepsThatLessonAndRemovesEverythingAfterIt() {
        val change = ScheduleChangeEntity(epochDay = date.toEpochDay(), className = "7A", lessonNumber = 2, kind = "HOME")
        val result = ScheduleChangeResolver.effective(lessons, listOf(subject), date, "7A", listOf(change))
        assertEquals(listOf(1L, 2L), result.lessons.map { it.id })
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
        assertEquals("Physics", result.replacementSubjectsByLessonId[1L]?.name)
        assertTrue(result.replacementSubjectsByLessonId[2L] == null)
    }

    @Test fun backgroundResolutionKeepsUnnamedReplacementWithoutSubjectCatalog() {
        val change = ScheduleChangeEntity(
            epochDay = date.toEpochDay(), className = "7A", lessonNumber = 2, kind = "REPLACEMENT",
            room = "24", teacher = "Popescu"
        )
        val result = ScheduleChangeResolver.effective(lessons, emptyList(), date, "7A", listOf(change))
        assertEquals(listOf(lessons[0], lessons[1].copy(room = "24", teacher = "Popescu"), lessons[2]), result.lessons)
        assertTrue(result.replacementSubjectsByLessonId.isEmpty())
        assertEquals(setOf(2L), result.changedLessonIds)
        assertEquals(listOf(change), result.appliedChanges)
    }

    @Test fun replacementUsesExistingSubjectOrExplicitLabelWhenAvailable() {
        val change = ScheduleChangeEntity(
            epochDay = date.toEpochDay(), className = "7A", lessonNumber = 1, kind = "REPLACEMENT",
            replacementSubject = "  "
        )
        val fallback = ScheduleChangeResolver.effective(lessons, listOf(subject), date, "7A", listOf(change))
        assertEquals("Math", fallback.replacementSubjectsByLessonId[1L]?.name)
        val named = change.copy(replacementSubject = "Fizică")
        val background = ScheduleChangeResolver.effective(lessons, emptyList(), date, "7A", listOf(named))
        assertEquals("Fizică", background.replacementSubjectsByLessonId[1L]?.name)
        assertEquals(subject.id, background.lessons.first().subjectId)
    }

    @Test fun replacementOnlyChangesTheSelectedOccurrenceWhenSubjectRepeats() {
        val repeated = lessons + LessonEntity(id = 4, subjectId = 1, dayOfWeek = 1, startMinute = 700)
        val change = ScheduleChangeEntity(epochDay = date.toEpochDay(), className = "7A", lessonNumber = 2, kind = "REPLACEMENT", replacementSubject = "Physics")
        val result = ScheduleChangeResolver.effective(repeated, listOf(subject), date, "7A", listOf(change))
        assertEquals(setOf(2L), result.replacementSubjectsByLessonId.keys)
        assertEquals("Math", subject.name)
    }

    @Test fun parserRecognizesNextDayCancellationRangeAndGoHome() {
        val parsed = ScheduleChangeParser.parse("Завтра\n7А: уроки 2-3 отменены\nВсем домой после последнего урока", "7Б", date, 6)
        assertEquals(2, parsed.size)
        assertEquals(date.plusDays(1).toEpochDay(), parsed.first().epochDay)
        assertEquals("7А", parsed.first().className)
        assertEquals(3, parsed.first().throughLessonNumber)
        assertTrue(parsed.any { it.kind == "HOME" && it.lessonNumber == 6 })
    }

    @Test fun parserUsesSelectedDaysLessonCountForGoHome() {
        val parsed = ScheduleChangeParser.parse("После последнего урока домой", "7А", date, lessonCount = 2)
        assertEquals(2, parsed.single().lessonNumber)
    }
}
