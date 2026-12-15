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
        return applyBellOverride(daily, temporaryOverride)
    }

    internal fun applyBellOverride(
        daily: List<LessonEntity>,
        temporaryOverride: TemporaryBellOverrideEntity?,
    ): List<LessonEntity> {
        if (temporaryOverride == null || daily.isEmpty()) return daily
        val firstStart = daily.first().startMinute
        val stride = temporaryOverride.lessonMinutes + temporaryOverride.breakMinutes
        return daily.mapIndexedNotNull { index, lesson ->
            val start = firstStart + index * stride
            if (start + temporaryOverride.lessonMinutes > 1440) null
            else lesson.copy(startMinute = start, durationMinutes = temporaryOverride.lessonMinutes)
        }
    }

    /** A recurring schedule reused across many calendar dates. */
    internal fun index(lessons: List<LessonEntity>): LessonTimetableIndex = LessonTimetableIndex(lessons)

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
    ): LocalDateTime? {
        val schedule = index(lessons)
        return nextBoundary(now) { date ->
            val epochDay = date.toEpochDay()
            schedule.lessonsOn(date, epochDay in closedDays, temporaryOverrides[epochDay])
        }
    }

    internal fun nextBoundary(now: LocalDateTime, lessonsOn: (LocalDate) -> List<LessonEntity>): LocalDateTime? {
        val today = now.toLocalDate()
        for (offset in 0L..14L) {
            val date = today.plusDays(offset)
            val after = if (offset == 0L) now.hour * 60 + now.minute else -1
            var earliest = Int.MAX_VALUE
            // Overlapping lessons may end out of order, but none ends after midnight.
            for (lesson in lessonsOn(date)) {
                val start = lesson.startMinute
                val end = start + lesson.durationMinutes
                if (start > after && start < earliest) earliest = start
                if (end > after && end < earliest) earliest = end
            }
            if (earliest != Int.MAX_VALUE) return date.atStartOfDay().plusMinutes(earliest.toLong())
        }
        return null
    }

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

internal class LessonTimetableIndex(lessons: List<LessonEntity>, useNative: Boolean = true) {
    private val buckets = buildBuckets(lessons.toList(), useNative)

    fun lessonsOn(
        date: LocalDate,
        dayClosed: Boolean = false,
        temporaryOverride: TemporaryBellOverrideEntity? = null,
    ): List<LessonEntity> {
        if (dayClosed) return emptyList()
        val weekStart = if (LessonTimetable.alternatingWeek(date) == LessonRecurrence.WEEK_A) 0 else 7
        return LessonTimetable.applyBellOverride(buckets[weekStart + date.dayOfWeek.value - 1], temporaryOverride)
    }

    private fun buildBuckets(lessons: List<LessonEntity>, useNative: Boolean): Array<List<LessonEntity>> {
        if (useNative) NativeTimetable.buckets(lessons)?.let { return it }
        val buckets = Array(14) { mutableListOf<LessonEntity>() }
        for (lesson in lessons.sortedBy(LessonEntity::startMinute)) {
            val day = lesson.dayOfWeek - 1
            if (lesson.recurrence != LessonRecurrence.WEEK_B) buckets[day].add(lesson)
            if (lesson.recurrence != LessonRecurrence.WEEK_A) buckets[day + 7].add(lesson)
        }
        return Array(buckets.size) { buckets[it].toList() }
    }
}
