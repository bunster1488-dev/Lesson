package app.lesson.data

import app.lesson.ui.ExtraClassEntry

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale

internal data class StudyMinutes(val start: Int, val end: Int) {
    init {
        require(start in 0..1439 && end in (start + 1)..1440)
    }

    val length get() = end - start
    fun elapsed(minute: Int) = (minute - start).coerceIn(0, length)
    fun overlap(other: StudyMinutes) = (minOf(end, other.end) - maxOf(start, other.start)).coerceAtLeast(0)
}

internal data class StudySchoolLesson(val time: StudyMinutes, val subjectId: Long?, val subject: String)

internal data class StudySchoolDay(
    val date: LocalDate,
    val lessons: List<StudySchoolLesson>,
    val cancelledSlots: List<StudyMinutes> = emptyList(),
    val extras: List<StudyMinutes> = emptyList(),
)

internal data class SubjectStudyTime(val id: Long, val label: String, val minutes: Int, val lessons: Int)

internal data class SchoolDayTime(
    val date: LocalDate,
    val lessonMinutes: Int,
    val breakMinutes: Int,
    val windowMinutes: Int,
    val extraMinutes: Int,
    val elapsedMinutes: Int,
    val lessonCount: Int,
    val breakCount: Int,
    val subjects: List<SubjectStudyTime>,
) {
    val schoolMinutes get() = lessonMinutes + breakMinutes + windowMinutes
    val remainingMinutes get() = schoolMinutes - elapsedMinutes
}

internal enum class StudyPeriod {
    DAY, WEEK, MONTH, QUARTER, SCHOOL_YEAR, CUSTOM;

    fun dates(today: LocalDate): ClosedRange<LocalDate> = when (this) {
        DAY, CUSTOM -> today..today
        WEEK -> today.minusDays((today.dayOfWeek.value - 1).toLong()).let { it..it.plusDays(6) }
        MONTH -> today.withDayOfMonth(1)..today.with(TemporalAdjusters.lastDayOfMonth())
        QUARTER -> LocalDate.of(today.year, (today.monthValue - 1) / 3 * 3 + 1, 1)
            .let { it..it.plusMonths(3).minusDays(1) }
        SCHOOL_YEAR -> LocalDate.of(if (today.monthValue >= 9) today.year else today.year - 1, 9, 1)
            .let { it..it.plusYears(1).minusDays(1) }
    }
}

internal data class SchoolTimeSummary(
    val days: List<SchoolDayTime>,
    val historicalDaysMissing: Int,
    val weeksInPeriod: Int,
) {
    val schoolMinutes get() = days.sumOf(SchoolDayTime::schoolMinutes)
    val lessonMinutes get() = days.sumOf(SchoolDayTime::lessonMinutes)
    val breakMinutes get() = days.sumOf(SchoolDayTime::breakMinutes)
    val windowMinutes get() = days.sumOf(SchoolDayTime::windowMinutes)
    val extraMinutes get() = days.sumOf(SchoolDayTime::extraMinutes)
    val elapsedMinutes get() = days.sumOf(SchoolDayTime::elapsedMinutes)
    val remainingMinutes get() = schoolMinutes - elapsedMinutes
    val lessonCount get() = days.sumOf(SchoolDayTime::lessonCount)
    val breakCount get() = days.sumOf(SchoolDayTime::breakCount)
    val schoolDays get() = days.count { it.lessonCount > 0 }
    val averageSchoolDay get() = schoolMinutes / schoolDays.coerceAtLeast(1)
    val averageWeek get() = if (historicalDaysMissing == 0) schoolMinutes / weeksInPeriod else null
    val busiestDay get() = days.filter { it.lessonCount > 0 }.maxByOrNull(SchoolDayTime::schoolMinutes)
    val lightestDay get() = days.filter { it.lessonCount > 0 }.minByOrNull(SchoolDayTime::schoolMinutes)
    val subjects get() = days.flatMap(SchoolDayTime::subjects).groupBy(SubjectStudyTime::id).values.map { entries ->
        entries.last().copy(minutes = entries.sumOf(SubjectStudyTime::minutes), lessons = entries.sumOf(SubjectStudyTime::lessons))
    }.sortedByDescending(SubjectStudyTime::minutes)
}

internal class EffectiveStudySchedule(
    lessons: List<LessonEntity>,
    subjects: List<SubjectEntity>,
    private val closed: Set<Long>,
    private val overrides: Map<Long, TemporaryBellOverrideEntity>,
    changes: List<ScheduleChangeEntity>,
    private val schoolClass: String,
    private val extras: List<ExtraClassEntry>,
) {
    private val subjectsById = subjects.associateBy(SubjectEntity::id)
    private val subjectsByName = subjects.groupBy { it.name.trim().lowercase(Locale.ROOT) }
    private val timetable = LessonTimetable.index(lessons)
    private val changesByDay = changes.groupBy(ScheduleChangeEntity::epochDay)
    private val subjectsForChanges = subjectsById.values.toList()

    fun on(date: LocalDate): StudySchoolDay {
        val day = date.toEpochDay()
        val planned = timetable.lessonsOn(date, day in closed, overrides[day])
        val effective = ScheduleChangeResolver.effective(planned, subjectsForChanges, date, schoolClass, changesByDay[day].orEmpty())
        val slots = effective.lessons.map { lesson ->
            val replacement = effective.replacementSubjectsByLessonId[lesson.id]
            val subject = if (replacement == null) subjectsById[lesson.subjectId]
                else subjectsByName[replacement.name.trim().lowercase(Locale.ROOT)]?.singleOrNull()
            StudySchoolLesson(lesson.studyTime(), subject?.id, replacement?.name ?: subject?.name.orEmpty())
        }
        val cancelled = effective.appliedChanges.filter { it.kind == "CANCELLED" }.flatMap { change ->
            planned.subList(
                (change.lessonNumber - 1).coerceIn(0, planned.size),
                change.throughLessonNumber.coerceIn(0, planned.size),
            ).map(LessonEntity::studyTime)
        }
        return StudySchoolDay(date, slots, cancelled, extras.mapNotNull { extra ->
            extra.timeOn(day)?.let { StudyMinutes(it.startMinute, it.endMinute) }
        })
    }
}

private fun LessonEntity.studyTime() = StudyMinutes(startMinute, startMinute + durationMinutes)

internal object StudyTime {
    fun day(schedule: StudySchoolDay, now: LocalDateTime): SchoolDayTime {
        val taught = merge(schedule.lessons.map(StudySchoolLesson::time))
        val gaps = taught.zipWithNext { first, second -> StudyMinutes(first.end, second.start) }
        val windows = merge(schedule.cancelledSlots)
        val breaks = gaps.flatMap { gap -> breakSegments(gap, windows) }
        val breakMinutes = breaks.sumOf(StudyMinutes::length)
        val schoolSpan = if (taught.isEmpty()) null else StudyMinutes(taught.first().start, taught.last().end)
        val extraMinutes = merge(schedule.extras).sumOf { extra -> extra.length - (schoolSpan?.overlap(extra) ?: 0) }
        val minute = when {
            schedule.date < now.toLocalDate() -> 1440
            schedule.date > now.toLocalDate() -> 0
            else -> now.hour * 60 + now.minute
        }
        return SchoolDayTime(
            schedule.date, taught.sumOf(StudyMinutes::length), breakMinutes,
            gaps.sumOf(StudyMinutes::length) - breakMinutes, extraMinutes, schoolSpan?.elapsed(minute) ?: 0,
            schedule.lessons.size, breaks.size, bySubject(schedule.lessons),
        )
    }

    private fun breakSegments(gap: StudyMinutes, windows: List<StudyMinutes>): List<StudyMinutes> = buildList {
        var start = gap.start
        for (window in windows) {
            if (window.end <= start) continue
            if (window.start >= gap.end) break
            if (start < window.start) add(StudyMinutes(start, window.start))
            start = window.end
        }
        if (start < gap.end) add(StudyMinutes(start, gap.end))
    }

    fun period(
        dates: ClosedRange<LocalDate>,
        now: LocalDateTime,
        captured: List<StudySchoolDay>,
        effective: EffectiveStudySchedule,
    ): SchoolTimeSummary {
        require(dates.start <= dates.endInclusive)
        val today = now.toLocalDate()
        val past = captured.filter { it.date in dates && it.date < today }.distinctBy(StudySchoolDay::date)
        val plannedStart = maxOf(today, dates.start)
        val planned = generateSequence(plannedStart) { it.plusDays(1) }
            .takeWhile { it <= dates.endInclusive }.map(effective::on).toList()
        val pastEnd = minOf(today.toEpochDay() - 1, dates.endInclusive.toEpochDay())
        val elapsedDays = (pastEnd - dates.start.toEpochDay() + 1).coerceAtLeast(0)
        val firstWeek = dates.start.toEpochDay() - dates.start.dayOfWeek.value + 1
        val lastWeek = dates.endInclusive.toEpochDay() - dates.endInclusive.dayOfWeek.value + 1
        return SchoolTimeSummary(
            (past + planned).sortedBy(StudySchoolDay::date).map { day(it, now) },
            (elapsedDays - past.size).toInt(), ((lastWeek - firstWeek) / 7 + 1).toInt(),
        )
    }

    private fun bySubject(lessons: List<StudySchoolLesson>): List<SubjectStudyTime> {
        val totals = mutableMapOf<Long, Int>()
        val boundaries = lessons.flatMap { listOf(it.time.start, it.time.end) }.distinct().sorted()
        boundaries.zipWithNext { start, end ->
            val active = lessons.filter { it.time.start < end && start < it.time.end }
            val subjectId = active.map(StudySchoolLesson::subjectId).distinct().singleOrNull()
            if (subjectId != null) totals[subjectId] = totals.getOrDefault(subjectId, 0) + end - start
        }
        return lessons.groupBy(StudySchoolLesson::subjectId).mapNotNull { (id, lessonsForSubject) ->
            id?.let {
                SubjectStudyTime(it, lessonsForSubject.first().subject, totals.getOrDefault(it, 0), lessonsForSubject.size)
            }
        }
    }

    private fun merge(intervals: List<StudyMinutes>): List<StudyMinutes> = buildList {
        for (interval in intervals.sortedBy(StudyMinutes::start)) {
            val previous = lastOrNull()
            if (previous != null && interval.start <= previous.end) {
                set(lastIndex, StudyMinutes(previous.start, maxOf(previous.end, interval.end)))
            } else add(interval)
        }
    }
}
