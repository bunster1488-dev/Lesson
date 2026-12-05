package app.lesson.ui

import app.lesson.data.HomeworkEntity
import app.lesson.data.NO_HOMEWORK_DEADLINE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class AssignmentListsTest {
    private val today = LocalDate.of(2026, 12, 4).toEpochDay()

    @Test fun activeScopesRespectDueDateImportanceAndCompletion() {
        val past = homework(today - 1)
        val todayTask = homework(today)
        val future = homework(today + 8)
        val important = homework(today + 2, importance = 2)
        val undated = homework(NO_HOMEWORK_DEADLINE)
        val completedToday = homework(today, completed = true)

        assertTrue(AssignmentList.TODAY.includes(todayTask, today))
        assertFalse(AssignmentList.TODAY.includes(completedToday, today))
        assertFalse(AssignmentList.TODAY.includes(past, today))

        assertTrue(AssignmentList.SCHEDULED.includes(todayTask, today))
        assertTrue(AssignmentList.SCHEDULED.includes(future, today))
        assertFalse(AssignmentList.SCHEDULED.includes(past, today))
        assertFalse(AssignmentList.SCHEDULED.includes(undated, today))
        assertFalse(AssignmentList.SCHEDULED.includes(completedToday, today))

        assertTrue(AssignmentList.IMPORTANT.includes(important, today))
        assertFalse(AssignmentList.IMPORTANT.includes(todayTask, today))
        assertFalse(AssignmentList.IMPORTANT.includes(completed(today + 2, importance = 3), today))

        assertTrue(AssignmentList.OVERDUE.includes(past, today))
        assertFalse(AssignmentList.OVERDUE.includes(todayTask, today))
        assertFalse(AssignmentList.OVERDUE.includes(undated, today))
        assertFalse(AssignmentList.OVERDUE.includes(completed(today - 1), today))

        assertTrue(AssignmentList.COMPLETED.includes(completedToday, today))
        assertFalse(AssignmentList.COMPLETED.includes(todayTask, today))
        listOf(past, todayTask, future, important, undated, completedToday).forEach {
            assertTrue(AssignmentList.ALL.includes(it, today))
        }
    }

    @Test fun bucketsHaveInclusiveWeekEndAndDistinctUndatedBucket() {
        assertEquals(AssignmentBucket.OVERDUE, AssignmentBucket.of(today - 1, today))
        assertEquals(AssignmentBucket.TODAY, AssignmentBucket.of(today, today))
        assertEquals(AssignmentBucket.TOMORROW, AssignmentBucket.of(today + 1, today))
        assertEquals(AssignmentBucket.WEEK, AssignmentBucket.of(today + 2, today))
        assertEquals(AssignmentBucket.WEEK, AssignmentBucket.of(today + 7, today))
        assertEquals(AssignmentBucket.LATER, AssignmentBucket.of(today + 8, today))
        assertEquals(AssignmentBucket.UNDATED, AssignmentBucket.of(NO_HOMEWORK_DEADLINE, today))
    }

    @Test fun scopesUseTheCallersCivilDayAcrossTimeZones() {
        // At this instant it is already March 1 in UTC, but still February 28 in Los Angeles.
        val instant = Instant.parse("2025-03-01T00:30:00Z")
        val utcDay = instant.atZone(ZoneId.of("UTC")).toLocalDate().toEpochDay()
        val losAngelesDay = instant.atZone(ZoneId.of("America/Los_Angeles")).toLocalDate().toEpochDay()
        val februaryTwentyEight = LocalDate.of(2025, 2, 28).toEpochDay()
        val homeworkDueFeb28 = homework(februaryTwentyEight)

        assertFalse(AssignmentList.TODAY.includes(homeworkDueFeb28, utcDay))
        assertTrue(AssignmentList.TODAY.includes(homeworkDueFeb28, losAngelesDay))
        assertEquals(AssignmentBucket.OVERDUE, AssignmentBucket.of(februaryTwentyEight, utcDay))
        assertEquals(AssignmentBucket.TODAY, AssignmentBucket.of(februaryTwentyEight, losAngelesDay))
    }

    private fun homework(day: Long, completed: Boolean = false, importance: Int = 1) =
        HomeworkEntity(subjectId = 1, text = "Practice", dueEpochDay = day, completed = completed, importance = importance)

    private fun completed(day: Long, importance: Int = 1) = homework(day, completed = true, importance = importance)
}
