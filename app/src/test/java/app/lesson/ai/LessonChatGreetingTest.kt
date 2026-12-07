package app.lesson.ai

import app.lesson.data.HomeworkEntity
import app.lesson.data.NO_HOMEWORK_DEADLINE
import app.lesson.data.SubjectEntity
import app.lesson.ui.Words
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LessonChatGreetingTest {
    private val morning = LocalDateTime.of(2026, 12, 7, 8, 0)
    private val today = morning.toLocalDate().toEpochDay()
    private val subjects = listOf(SubjectEntity(1, "Химия"), SubjectEntity(2, "История"))

    @Test fun usesTheClosestOpenDeadlineAndOnlyItsSubjectName() {
        val tasks = listOf(
            HomeworkEntity(1, 2, "Private task", today, completed = true),
            HomeworkEntity(2, 1, "Private exam details", today + 1, kind = "EXAM"),
            HomeworkEntity(3, 2, "Distant task", today + 10),
        )
        val question = lessonChatGreeting(" Саша ", tasks, subjects, morning, "chat", Words("ru"))
        assertTrue(question.startsWith("Саша, "))
        assertTrue(question.contains("контрольн"))
        assertTrue(question.contains("Химия"))
        assertFalse(question.contains("Private"))
        assertFalse(question.contains("История"))
    }

    @Test fun handlesUnscheduledHomeworkAndNightWithoutExpectingWork() {
        val tasks = listOf(
            HomeworkEntity(1, 1, "No deadline", NO_HOMEWORK_DEADLINE),
            HomeworkEntity(2, 2, "Imminent test", today, kind = "EXAM"),
        )
        val late = lessonChatGreeting("Саша", tasks, subjects, morning.withHour(1), "a", Words("ru"))
        assertTrue(late.startsWith("Саша, "))
        assertFalse(late.contains("История"))
        val noDeadline = lessonChatGreeting("", tasks.take(1), subjects, morning, "b", Words("en"))
        assertFalse(noDeadline.contains("Химия"))
        assertTrue(noDeadline.endsWith('?'))
    }

    @Test fun variesBetweenDraftsAndKeepsTheQuestionStableWithinOne() {
        fun question(id: String) = lessonChatGreeting("", emptyList(), emptyList(), morning.withHour(19), id, Words("ro"))
        assertEquals(question("chat-a"), question("chat-a"))
        assertTrue((0..12).map { question("chat-$it") }.distinct().size >= 3)
        assertFalse(question("chat-b").startsWith(","))
    }
}
