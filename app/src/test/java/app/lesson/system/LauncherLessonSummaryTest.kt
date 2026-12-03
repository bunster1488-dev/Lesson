package app.lesson.system

import app.lesson.data.LessonEntity
import app.lesson.data.LessonTimetable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LauncherLessonSummaryTest {
    private val lessons = listOf(
        LessonEntity(1L, 1L, 1, 480, 45),
        LessonEntity(2L, 2L, 1, 540, 45),
        LessonEntity(3L, 3L, 1, 600, 45),
    )

    @Test fun activeLessonCountsOnlyFollowingClasses() {
        val summary = at(560)
        assertEquals(2, summary.position)
        assertEquals(1, summary.remaining)
        assertEquals(lessons.drop(2), summary.following)
    }

    @Test fun breakCountsTheUpcomingLessonAndThoseAfterIt() {
        val summary = at(525)
        assertEquals(2, summary.position)
        assertEquals(2, summary.remaining)
        assertEquals(lessons.drop(2), summary.following)
    }

    @Test fun afterTheLastLessonThereIsNoPositionOrUpcomingSubject() {
        val summary = at(645)
        assertNull(summary.position)
        assertEquals(0, summary.remaining)
        assertEquals(emptyList<LessonEntity>(), summary.following)
    }

    private fun at(minute: Int) = launcherLessonSummary(lessons, LessonTimetable.contextState(lessons, minute))
}
