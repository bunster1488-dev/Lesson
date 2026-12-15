package app.lesson.ui

import app.lesson.data.EffectiveStudySchedule
import app.lesson.data.LessonEntity
import app.lesson.data.MAX_HOMEWORK_DUE_DAY
import app.lesson.data.MIN_HOMEWORK_DUE_DAY
import app.lesson.data.ScheduleChangeEntity
import app.lesson.data.SubjectEntity
import app.lesson.data.TemporaryBellOverrideEntity
import java.time.LocalDate
import java.time.LocalDateTime

internal fun nextLessonSubject(kind: String, subjectId: Long): Long? =
    subjectId.takeIf { kind == "HOMEWORK" && it > 0L }

/** Reuse the resolved school timetable, not the original subject ID of a replaced lesson. */
internal class AssignmentLessonSchedule(
    lessons: List<LessonEntity>,
    private val subjects: List<SubjectEntity>,
    closed: Set<Long>,
    away: Set<Long>,
    overrides: Map<Long, TemporaryBellOverrideEntity>,
    changes: List<ScheduleChangeEntity>,
    schoolClass: String,
) {
    private val schedule = EffectiveStudySchedule(
        lessons, subjects, closed + away, overrides, changes, schoolClass, emptyList(),
    )

    fun nextDay(subjectId: Long, now: LocalDateTime): Long? {
        if (subjectId <= 0L || subjects.none { it.id == subjectId }) return null
        val today = now.toLocalDate().toEpochDay()
        if (today !in MIN_HOMEWORK_DUE_DAY..MAX_HOMEWORK_DUE_DAY) return null
        val minute = now.hour * 60 + now.minute
        // Preserve the editor's two-month lookahead, also allowing a later start today.
        for (day in today..minOf(today + 62L, MAX_HOMEWORK_DUE_DAY)) {
            val after = if (day == today) minute else -1
            if (schedule.on(LocalDate.ofEpochDay(day)).lessons.any {
                    it.subjectId == subjectId && it.time.start > after
                }) return day
        }
        return null
    }
}
