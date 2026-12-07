package app.lesson.diary

import app.lesson.data.MAX_HOMEWORK_DUE_DAY
import app.lesson.data.MIN_HOMEWORK_DUE_DAY

internal data class DiaryDraft(
    val lessons: List<DiaryRow>,
    val homework: List<DiaryRow>,
    val grades: List<DiaryRow>,
    val gradeScale: Int,
    val omitted: Int = 0,
) {
    val size get() = lessons.size + homework.size + grades.size

    fun toPlan(): DiaryImportPlan = DiaryImportPlan(
        lessons.mapNotNull { row ->
            val start = diaryMinute(row.start)
            val end = diaryMinute(row.end)
            val day = row.weekday
            if (!DiaryLayout.filled(row.subject) || day == null || day !in 1..7 || start == null || end == null || end <= start)
                return@mapNotNull null
            LessonProposal(row.subject.trim().take(200), day, start, end - start, row.room.trim().take(200), row.teacher)
        },
        homework.mapNotNull { row ->
            val day = validDay(row.date) ?: return@mapNotNull null
            if (!DiaryLayout.filled(row.subject) || !DiaryLayout.filled(row.homework)) return@mapNotNull null
            HomeworkProposal(row.subject.trim().take(200), row.homework.trim().take(20000), day, row.kind, row.importance)
        },
        grades.mapNotNull { row ->
            val day = validDay(row.date) ?: return@mapNotNull null
            val parts = row.grade.trim().split('/')
            val value = parts.first().replace(',', '.').toDoubleOrNull() ?: return@mapNotNull null
            val max = when (parts.size) {
                1 -> gradeScale.toDouble()
                2 -> parts[1].trim().replace(',', '.').toDoubleOrNull() ?: return@mapNotNull null
                else -> return@mapNotNull null
            }
            if (!DiaryLayout.filled(row.subject) || !max.isFinite() || max <= 0 || !value.isFinite() || value !in 0.0..max)
                return@mapNotNull null
            GradeProposal(row.subject.trim().take(200), value, max, day, row.gradeLabel)
        },
        omitted = omitted,
    )

    companion object {
        fun fromRows(rows: List<DiaryRow>, hasSchedule: Boolean, gradeScale: Int): DiaryDraft {
            val filled = rows.take(80)
            return DiaryDraft(
                lessons = if (hasSchedule) emptyList() else filled.filter { DiaryLayout.filled(it.subject) }
                    .distinctBy { Triple(it.weekday, it.number, it.subject) },
                homework = filled.filter { DiaryLayout.filled(it.homework) },
                grades = filled.filter { DiaryLayout.filled(it.grade) },
                gradeScale = gradeScale,
            )
        }

        internal fun validDay(input: String) = DiaryLayout.date(input)?.toEpochDay()
            ?.takeIf { it in MIN_HOMEWORK_DUE_DAY..MAX_HOMEWORK_DUE_DAY }
    }
}

internal fun diaryMinute(value: String): Int? {
    val parts = value.trim().split(':')
    if (parts.size != 2 || parts[0].length !in 1..2 || parts[1].length != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour == 24 && minute == 0) return 1440
    return (hour * 60 + minute).takeIf { hour in 0..23 && minute in 0..59 }
}
