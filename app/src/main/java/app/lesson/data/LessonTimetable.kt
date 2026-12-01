package app.lesson.data

import java.time.LocalDate
import java.time.LocalDateTime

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

    fun lessonsOn(
        lessons: List<LessonEntity>,
        date: LocalDate,
        dayClosed: Boolean = false,
        temporaryOverride: TemporaryBellOverrideEntity? = null
    ): List<LessonEntity> {
        if (dayClosed) return emptyList()
        val week = alternatingWeek(date)
        val daily = lessons.filter {
            it.dayOfWeek == date.dayOfWeek.value &&
                (it.recurrence == LessonRecurrence.WEEKLY || it.recurrence == week)
        }.sortedBy { it.startMinute }
        if (temporaryOverride == null || daily.isEmpty()) return daily
        val firstStart = daily.first().startMinute
        val stride = temporaryOverride.lessonMinutes + temporaryOverride.breakMinutes
        return daily.mapIndexedNotNull { index, lesson ->
            val start = firstStart + index * stride
            if (start + temporaryOverride.lessonMinutes > 1440) null
            else lesson.copy(startMinute = start, durationMinutes = temporaryOverride.lessonMinutes)
        }
    }

    fun currentOrNext(dayLessons: List<LessonEntity>, minute: Int): LessonEntity? =
        dayLessons.firstOrNull { it.startMinute + it.durationMinutes > minute }

    /** Progress with second precision for active timers and notification bars. */
    fun progressAt(lesson: LessonEntity, minute: Int, second: Int): Float {
        val elapsedSeconds = minute * 60 + second - lesson.startMinute * 60
        return (elapsedSeconds.toFloat() / (lesson.durationMinutes * 60)).coerceIn(0f, 1f)
    }

    /** Next school-day start/end boundary used to arm a single low-power background alarm. */
    fun nextBoundary(
        lessons: List<LessonEntity>,
        closedDays: Set<Long>,
        now: LocalDateTime,
        temporaryOverrides: Map<Long, TemporaryBellOverrideEntity> = emptyMap()
    ): LocalDateTime? =
        (0L..14L).asSequence().flatMap { offset ->
            val date = now.toLocalDate().plusDays(offset)
            lessonsOn(lessons, date, date.toEpochDay() in closedDays, temporaryOverrides[date.toEpochDay()]).asSequence().flatMap { lesson ->
                sequenceOf(
                    date.atStartOfDay().plusMinutes(lesson.startMinute.toLong()),
                    date.atStartOfDay().plusMinutes((lesson.startMinute + lesson.durationMinutes).toLong())
                )
            }
        }.filter { it.isAfter(now) }.minOrNull()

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
