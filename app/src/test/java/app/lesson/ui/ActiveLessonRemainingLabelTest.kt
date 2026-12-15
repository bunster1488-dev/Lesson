package app.lesson.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ActiveLessonRemainingLabelTest {
    @Test fun completedLessonIsNotInItsLastMinute() {
        for (seconds in listOf(-1, 0)) {
            labels(seconds, "Lesson over", "УРОК ОКОНЧЕН", "LECȚIA S-A ÎNCHEIAT")
        }
    }

    @Test fun everyPositiveSubMinuteValueAvoidsZeroMinutes() {
        for (seconds in 1..59) {
            labels(seconds, "Less than a minute left", "МЕНЬШЕ МИНУТЫ", "MAI PUȚIN DE UN MINUT")
        }
    }

    @Test fun oneWholeMinuteUsesSingularUntilTwoMinutes() {
        for (seconds in 60..119) {
            labels(seconds, "1 minute remaining", "ОСТАЛАСЬ 1 МИНУТА", "MAI E UN MINUT")
        }
    }

    @Test fun longerDurationsStillShowWholeMinutes() {
        labels(120, "2 minutes remaining", "ОСТАЛОСЬ 2 МИН", "MAI SUNT 2 MIN")
        labels(1956, "32 minutes remaining", "ОСТАЛОСЬ 32 МИН", "MAI SUNT 32 MIN")
        labels(21 * 60, "21 minutes remaining", "ОСТАЛАСЬ 21 МИНУТА", "MAI SUNT 21 MIN")
        labels(11 * 60, "11 minutes remaining", "ОСТАЛОСЬ 11 МИН", "MAI SUNT 11 MIN")
        assertEquals("ОСТАЛОСЬ 111 МИН", Words("ru").activeLessonRemainingLabel(111 * 60))
    }

    private fun labels(seconds: Int, en: String, ru: String, ro: String) {
        assertEquals("en $seconds", en, Words("en").activeLessonRemainingLabel(seconds))
        assertEquals("ru $seconds", ru, Words("ru").activeLessonRemainingLabel(seconds))
        assertEquals("ro $seconds", ro, Words("ro").activeLessonRemainingLabel(seconds))
    }
}
