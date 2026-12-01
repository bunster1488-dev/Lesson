package app.lesson.system

import app.lesson.data.LessonEntity
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class LessonBackgroundScheduleTest {
    @Test fun armsFiveMinuteTickDuringBreakSoProgressNotificationAdvances() {
        val now = LocalDateTime.of(2026, 11, 30, 8, 50, 20)
        val lessons = listOf(
            LessonEntity(1, 1, 1, 8 * 60, 45),
            LessonEntity(2, 1, 1, 9 * 60, 45)
        )
        val expected = now.withSecond(0).withNano(0).plusMinutes(5).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(expected, LessonBackgroundSchedule.nextBoundaryMillis(lessons, emptySet(), now))
    }

    @Test fun activeLessonAlsoRefreshesProgressInFiveMinuteSteps() {
        val now = LocalDateTime.of(2026, 11, 30, 8, 7, 20)
        val lessons = listOf(LessonEntity(1, 1, 1, 8 * 60, 45))
        val expected = now.withSecond(0).withNano(0).plusMinutes(3).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(expected, LessonBackgroundSchedule.nextBoundaryMillis(lessons, emptySet(), now))
    }
}
