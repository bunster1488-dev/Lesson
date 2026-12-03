package app.lesson.ui

import app.lesson.data.HomeworkEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeworkCompletionTest {
    private val today = 20_000L

    @Test fun celebrationNeedsAtLeastOneHomeworkDueToday() {
        assertFalse(allHomeworkDoneToday(emptyList(), today))
        assertFalse(allHomeworkDoneToday(listOf(homework(today + 1, true)), today))
    }

    @Test fun pendingHomeworkTodayPreventsCelebration() {
        assertFalse(allHomeworkDoneToday(listOf(homework(today, true), homework(today, false)), today))
    }

    @Test fun futureHomeworkAndExamsDoNotBlockFinishedHomeworkToday() {
        val tasks = listOf(homework(today, true), homework(today + 1, false), homework(today, false, "EXAM"))
        assertTrue(allHomeworkDoneToday(tasks, today))
    }

    private fun homework(day: Long, done: Boolean, kind: String = "HOMEWORK") =
        HomeworkEntity(subjectId = 1, text = "Practice", dueEpochDay = day, completed = done, kind = kind)
}
