package app.lesson.diary

import app.lesson.data.MAX_HOMEWORK_DUE_DAY
import app.lesson.data.MIN_HOMEWORK_DUE_DAY
import app.lesson.data.parseLessonDate
import java.time.LocalDate

internal data class DiaryDraft(
    val lessons: List<DiaryRow>,
    val homework: List<DiaryRow>,
    val grades: List<DiaryRow>,
    val gradeScale: Int,
    val omitted: Int = 0,
    val subjectRows: List<DiaryRow> = emptyList(),
    val knownSubjectNames: Set<String>? = null,
    val importLessonsInitially: Boolean = true,
) {
    val size get() = lessons.size + homework.size + grades.size + subjectRows.size

    fun toPlan(): DiaryImportPlan {
        val newSubjects = subjectRows.map { it.subject.trim().take(200) }.filter(DiaryLayout::filled).distinctBy(::diarySubjectKey)
        val allowedSubjects = knownSubjectNames?.let { (it + newSubjects).mapTo(hashSetOf(), ::diarySubjectKey) }
        fun acceptsSubject(name: String) = DiaryLayout.filled(name) &&
            (allowedSubjects == null || diarySubjectKey(name.take(200)) in allowedSubjects)
        return DiaryImportPlan(
            lessons.mapNotNull { row ->
                val start = diaryMinute(row.start)
                val end = diaryMinute(row.end)
                val day = row.weekday
                if (!acceptsSubject(row.subject) || day == null || day !in 1..7 || start == null || end == null || end <= start)
                    return@mapNotNull null
                LessonProposal(row.subject.trim().take(200), day, start, end - start, row.room.trim().take(200), row.teacher)
            },
            homework.mapNotNull { row ->
                val day = validDay(row.date) ?: return@mapNotNull null
                if (!acceptsSubject(row.subject) || !DiaryLayout.filled(row.homework)) return@mapNotNull null
                HomeworkProposal(row.subject.trim().take(200), row.homework.trim().take(20000), day, row.kind, row.importance)
            },
            grades.mapNotNull { row ->
                val day = validDay(row.date) ?: return@mapNotNull null
                val parts = row.grade.trim().split('/')
                val value = parts.first().replace(',', '.').toDoubleOrNull() ?: return@mapNotNull null
                val max = when (parts.size) {
                    1 -> if (gradeScale == 5 && value > 5 && value <= 10) 10.0 else gradeScale.toDouble()
                    2 -> parts[1].trim().replace(',', '.').toDoubleOrNull() ?: return@mapNotNull null
                    else -> return@mapNotNull null
                }
                if (!acceptsSubject(row.subject) || !max.isFinite() || max <= 0 || !value.isFinite() || value !in 0.0..max)
                    return@mapNotNull null
                GradeProposal(row.subject.trim().take(200), value, max, day, row.gradeLabel)
            },
            omitted = omitted,
            subjects = newSubjects,
            requireKnownSubjects = knownSubjectNames != null,
        )
    }

    companion object {
        fun fromRows(rows: List<DiaryRow>, hasSchedule: Boolean, gradeScale: Int, knownSubjectNames: Set<String>? = null): DiaryDraft {
            val filled = rows.take(80)
            val knownKeys = knownSubjectNames?.mapTo(hashSetOf(), ::diarySubjectKey)
            val lessons = filled.filter { row ->
                DiaryLayout.filled(row.subject) && (!hasSchedule ||
                    (knownKeys != null && row.scheduleSubject == null && diaryMinute(row.start) != null && diaryMinute(row.end) != null))
            }.distinctBy { Triple(it.weekday, it.number, diarySubjectKey(it.subject)) }
            return DiaryDraft(
                lessons = lessons,
                homework = filled.filter { DiaryLayout.filled(it.homework) },
                grades = filled.filter { DiaryLayout.filled(it.grade) },
                gradeScale = gradeScale,
                subjectRows = if (knownKeys == null) emptyList() else filled.filter {
                    DiaryLayout.filled(it.subject) && diarySubjectKey(it.subject) !in knownKeys
                }.distinctBy { diarySubjectKey(it.subject) },
                knownSubjectNames = knownSubjectNames,
                importLessonsInitially = !hasSchedule && (knownKeys == null || lessons.any {
                    diaryMinute(it.start) != null && diaryMinute(it.end) != null
                }),
            )
        }

        internal fun validDay(input: String) = parseLessonDate(input)?.toEpochDay()
            ?.takeIf { it in MIN_HOMEWORK_DUE_DAY..MAX_HOMEWORK_DUE_DAY }
    }
}

internal fun reconcileDiarySubject(
    row: DiaryRow, reference: LocalDate, subjectAt: (LocalDate, Int) -> String?,
): DiaryRow {
    val number = row.number?.takeIf { it > 0 } ?: return row
    val date = DiaryDraft.validDay(row.date)?.let(LocalDate::ofEpochDay)
    val name = if (date != null && !row.dateSuggested) {
        subjectAt(date, number)
    } else {
        val weekday = row.weekday ?: return row
        val sample = date ?: reference.plusDays((weekday - reference.dayOfWeek.value).toLong())
        val first = subjectAt(sample, number)
        first?.takeIf { it.equals(subjectAt(sample.plusWeeks(1), number), ignoreCase = true) }
    }
    return row.copy(scheduleSubject = name)
}

internal fun diaryMinute(value: String): Int? {
    val parts = value.trim().split(':')
    if (parts.size != 2 || parts[0].length !in 1..2 || parts[1].length != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour == 24 && minute == 0) return 1440
    return (hour * 60 + minute).takeIf { hour in 0..23 && minute in 0..59 }
}
