package app.lesson.ai

import app.lesson.data.SubjectEntity
import app.lesson.data.NO_HOMEWORK_DEADLINE
import app.lesson.ui.Words
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LessonChatAppActionsTest {
    @Test fun recognizesHomeworkCommandsAndPreservesTheOriginalText() {
        val samples = mapOf(
            "Please add homework for Math due tomorrow: Exercise 5." to "for Math due tomorrow: Exercise 5.",
            "Добавь домашнее задание по математике на завтра: Упр. № 5" to "по математике на завтра: Упр. № 5",
            "Добавь мне домашку по математике: Упр. № 5" to "по математике: Упр. № 5",
            "Te rog, adaugă o temă la Matematică pentru mâine: Exercițiul 5" to "la Matematică pentru mâine: Exercițiul 5",
        )
        samples.forEach { (message, request) ->
            assertEquals(message, LessonChatAppActions.Intent.Homework(request), LessonChatAppActions.intent(message))
        }
    }

    @Test fun recognizesExistingAppearanceSettingsInAllThreeLanguages() {
        val themeSamples = mapOf(
            "Change the theme to dark mode." to "amoled",
            "Поменяй тему на светлую" to "light",
            "Setează tema pe sistem" to "system",
        )
        themeSamples.forEach { (message, value) ->
            assertEquals(message, LessonChatAppActions.Intent.Theme(value), LessonChatAppActions.intent(message))
        }
        val accentSamples = mapOf(
            "Use a teal accent" to 6,
            "Сделай акцент зелёным" to 1,
            "Поменяй цвет на синий" to 2,
            "Change the color to blue" to 2,
            "Schimbă culoarea în albastru" to 2,
            "Schimbă culoarea de accent la albastru" to 2,
        )
        accentSamples.forEach { (message, value) ->
            assertEquals(message, LessonChatAppActions.Intent.Accent(value), LessonChatAppActions.intent(message))
        }
    }

    @Test fun ignoresNegationsAndRequestsForInformation() {
        listOf(
            "Do not add homework for Math due Friday: Exercise 5",
            "Tell me how to add homework for Math",
            "Add homework for Math due tomorrow?",
            "Не добавляй домашку по математике на завтра: упр. 5",
            "Покажи, как поменять тему",
            "Смени тему на светлую не сейчас",
            "Nu schimba tema pe întunecată",
            "Schimbă accentul la verde?",
            "Add a paragraph about homework",
        ).forEach { assertNull(it, LessonChatAppActions.intent(it)) }
    }

    @Test fun requestsClarificationWhenTheSubjectOrDateCannotBeResolved() {
        val today = LocalDate.of(2026, 12, 7)
        val subjects = listOf(SubjectEntity(1, "Math"), SubjectEntity(2, "Математика"), SubjectEntity(3, "Matematică"))
        val cases = listOf(
            Triple("Add homework for Physics due tomorrow: Exercise 5", "en", "Which subject"),
            Triple("Добавь домашку по математике на ближайший урок: Упражнение 5", "ru", "Когда нужно сдать"),
            Triple("Adaugă o temă la Matematică pentru 31.02.2027: Exercițiul 5", "ro", "Când trebuie predată"),
        )
        cases.forEach { (message, language, expectedText) ->
            val intent = checkNotNull(LessonChatAppActions.intent(message))
            val result = LessonChatAppActions.propose(intent, subjects, today, Words(language))
            assertNull(result.proposal)
            assertTrue(result.answer, result.answer.startsWith(expectedText))
        }
    }

    @Test fun preservesDueDatesAndDefaultsToNoDeadlineWhenTheDateIsOmitted() {
        val today = LocalDate.of(2026, 12, 7)
        val subject = SubjectEntity(5, "Математика")
        val cases = mapOf(
            "Добавь мне домашку по математике: Задача 5" to NO_HOMEWORK_DEADLINE,
            "Добавь домашку по математике без срока: Задача 5" to NO_HOMEWORK_DEADLINE,
            "Добавь домашку по математике на завтра: Задача 5" to today.plusDays(1).toEpochDay(),
            "Добавь домашку по математике к 12.12.2026: Задача 5" to LocalDate.of(2026, 12, 12).toEpochDay(),
        )
        cases.forEach { (message, dueDay) ->
            val intent = checkNotNull(LessonChatAppActions.intent(message))
            val raw = checkNotNull(LessonChatAppActions.propose(intent, listOf(subject), today, Words("ru")).proposal)
            val expected = LessonChatAppActions.Proposal.Homework(subject.id, subject.name, "Задача 5", dueDay)
            assertEquals(message, expected, LessonChatAppActions.decode(JSONObject(raw)))
        }
    }

    @Test fun homeworkRecordIdentityIsStableForRetriesAndScopedToTheChatTurn() {
        val id = LessonChatAppActions.homeworkId("chat-a", "turn-a")
        assertTrue(id in 1..9_007_199_254_740_991L)
        assertEquals(id, LessonChatAppActions.homeworkId("chat-a", "turn-a"))
        assertNotEquals(id, LessonChatAppActions.homeworkId("chat-a", "turn-b"))
        assertNotEquals(id, LessonChatAppActions.homeworkId("chat-b", "turn-a"))
    }
}
