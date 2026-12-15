package app.lesson.system

import app.lesson.data.LessonEntity
import app.lesson.data.ScheduleChangeEntity
import app.lesson.data.TemporaryBellOverrideEntity
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class LessonBackgroundScheduleTest {
    @Test fun changedDayIsResolvedOnceForBothProgressAndBoundary() {
        val now = LocalDateTime.of(2026, 1, 5, 8, 3, 25)
        val today = now.toLocalDate().toEpochDay()
        val visited = mutableListOf<Long>()
        val closures = object : Set<Long> by emptySet() {
            override fun contains(element: Long): Boolean {
                visited += element
                return false
            }
        }
        val lessons = listOf(LessonEntity(1, 1, 1, 480), LessonEntity(2, 1, 1, 540))
        val changes = listOf(
            ScheduleChangeEntity(epochDay = today, className = "7A", lessonNumber = 1, kind = "CANCELLED"),
            ScheduleChangeEntity(epochDay = today, className = "7A", lessonNumber = 2, kind = "REPLACEMENT", room = "3"),
            ScheduleChangeEntity(epochDay = today, className = "7B", lessonNumber = 2, kind = "CANCELLED"),
        )
        val bells = mapOf(today to TemporaryBellOverrideEntity(today, lessonMinutes = 30, breakMinutes = 5))
        val next = LessonBackgroundSchedule.nextBoundaryMillis(lessons, closures, now, bells, changes, " 7a ")
        assertEquals(now.toLocalDate().atTime(8, 35).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), next)
        assertEquals(listOf(today), visited)
    }

    @Test fun earlyDismissalSkipsLaterLessonsAndResolvesFutureCancellations() {
        val now = LocalDateTime.of(2026, 1, 5, 8, 49, 59)
        val today = now.toLocalDate()
        val lessons = listOf(
            LessonEntity(1, 1, 1, 480), LessonEntity(2, 1, 1, 540),
            LessonEntity(3, 1, 2, 480), LessonEntity(4, 1, 3, 600),
        )
        val changes = listOf(
            ScheduleChangeEntity(epochDay = today.toEpochDay(), className = "7A", lessonNumber = 1, kind = "HOME"),
            ScheduleChangeEntity(epochDay = today.plusDays(1).toEpochDay(), className = "7A", lessonNumber = 1, kind = "CANCELLED"),
        )
        val next = LessonBackgroundSchedule.nextBoundaryMillis(lessons, emptySet(), now, scheduleChanges = changes, schoolClass = "7A")
        assertEquals(today.plusDays(2).atTime(10, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), next)
    }

    @Test fun closerBoundaryWinsOverProgressTick() {
        val now = LocalDateTime.of(2026, 1, 5, 8, 31, 59)
        val lessons = listOf(LessonEntity(1, 1, 1, 480, 60), LessonEntity(2, 1, 1, 513))
        val expected = now.toLocalDate().atTime(8, 33).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(expected, LessonBackgroundSchedule.nextBoundaryMillis(lessons, emptySet(), now))
    }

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

    @Test fun blockedLessonNotificationsSkipOnlyProgressTicksAndKeepWidgetBoundaries() {
        val day = LocalDateTime.of(2026, 11, 30, 8, 7, 20).toLocalDate()
        val lessons = listOf(LessonEntity(1, 1, 1, 480, 45), LessonEntity(2, 1, 1, 540, 45))
        fun millis(hour: Int, minute: Int) =
            day.atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val inClass = day.atTime(8, 7, 20)
        val onBreak = day.atTime(8, 50, 20)
        assertEquals(millis(8, 45), LessonBackgroundSchedule.nextBoundaryMillis(lessons, emptySet(), inClass) { false })
        assertEquals(millis(9, 0), LessonBackgroundSchedule.nextBoundaryMillis(lessons, emptySet(), onBreak) { false })
        assertEquals(millis(8, 10), LessonBackgroundSchedule.nextBoundaryMillis(lessons, emptySet(), inClass) { true })
        assertEquals(millis(8, 55), LessonBackgroundSchedule.nextBoundaryMillis(lessons, emptySet(), onBreak) { true })
    }

    @Test fun beforeFirstClassSchedulesStartWithoutQueryingNotificationService() {
        val now = LocalDateTime.of(2026, 11, 30, 7, 40)
        val lessons = listOf(LessonEntity(1, 1, 1, 480, 45))
        val expected = now.toLocalDate().atTime(8, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(expected, LessonBackgroundSchedule.nextBoundaryMillis(lessons, emptySet(), now) {
            error("No progress is visible before the first class")
        })
    }
}
