package app.lesson.data

import java.time.LocalDate

enum class LessonRecurrence { WEEKLY, WEEK_A, WEEK_B }

sealed interface LessonContextState {
    data object Empty : LessonContextState
    data object Finished : LessonContextState
    data class Upcoming(
        val lesson: LessonEntity,
        val minutesUntilStart: Int,
        val laterLessons: Int
    ) : LessonContextState
    data class Active(
        val lesson: LessonEntity,
        val elapsedMinutes: Int,
        val remainingMinutes: Int,
        val progress: Float,
        val nextLesson: LessonEntity?,
        val laterLessons: Int
    ) : LessonContextState
}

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

    /** Resolves the clock-driven state for one already-filtered day; end times are exclusive. */
    fun contextState(dayLessons: List<LessonEntity>, minute: Int): LessonContextState {
        if (dayLessons.isEmpty()) return LessonContextState.Empty
        val currentIndex = dayLessons.indexOfFirst { minute >= it.startMinute && minute < it.startMinute + it.durationMinutes }
        if (currentIndex >= 0) {
            val lesson = dayLessons[currentIndex]
            val elapsed = minute - lesson.startMinute
            val remaining = lesson.durationMinutes - elapsed
            return LessonContextState.Active(
                lesson = lesson,
                elapsedMinutes = elapsed,
                remainingMinutes = remaining,
                progress = (elapsed.toFloat() / lesson.durationMinutes).coerceIn(0f, 1f),
                nextLesson = dayLessons.getOrNull(currentIndex + 1),
                laterLessons = (dayLessons.size - currentIndex - 1).coerceAtLeast(0)
            )
        }
        val nextIndex = dayLessons.indexOfFirst { it.startMinute > minute }
        if (nextIndex < 0) return LessonContextState.Finished
        return LessonContextState.Upcoming(
            lesson = dayLessons[nextIndex],
            minutesUntilStart = dayLessons[nextIndex].startMinute - minute,
            laterLessons = dayLessons.size - nextIndex - 1
        )
    }
}
