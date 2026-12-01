package app.lesson.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LessonTutorFastAnswersTest {
    @Test fun translatesNightGreetingUsingCurrentGermanLesson() {
        assertEquals(
            "Gute Nacht — «спокойной ночи».",
            LessonTutorFastAnswers.answer("Как будет спокойной ночи?", "Немецкий · 12:15–13:00")
        )
    }

    @Test fun answersExplicitLanguageWithoutLessonContext() {
        assertEquals(
            "Guten Morgen — «доброе утро».",
            LessonTutorFastAnswers.answer("Переведи доброе утро на немецком", null)
        )
    }

    @Test fun doesNotRedirectUnrelatedQuestionsIntoPhrasebook() {
        assertNull(LessonTutorFastAnswers.answer("Какие товары вы предпочитаете купить?", "Немецкий"))
    }
}
