package app.lesson.data

import java.time.LocalDate

enum class LessonRecurrence { WEEKLY, WEEK_A, WEEK_B }

object LessonTimetable {
    // Monday, 2026-01-05 starts week A. The cycle continues across calendar years.
    private val weekAEpochDay = LocalDate.of(2026, 1, 5).toEpochDay()

    fun alternatingWeek(date: LocalDate): LessonRecurrence {
        val weeks = Math.floorDiv(date.toEpochDay() - weekAEpochDay, 7L)
        return if (weeks % 2 == 0L) LessonRecurrence.WEEK_A else LessonRecurrence.WEEK_B
    }

    fun lessonsOn(lessons: List<LessonEntity>, date: LocalDate, dayClosed: Boolean = false): List<LessonEntity> {
        if (dayClosed) return emptyList()
        val week = alternatingWeek(date)
        return lessons.filter {
            it.dayOfWeek == date.dayOfWeek.value &&
                (it.recurrence == LessonRecurrence.WEEKLY || it.recurrence == week)
        }.sortedBy { it.startMinute }
    }

    fun currentOrNext(dayLessons: List<LessonEntity>, minute: Int): LessonEntity? =
        dayLessons.firstOrNull { it.startMinute + it.durationMinutes > minute }
}
