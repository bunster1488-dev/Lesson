package app.lesson.data

import java.time.LocalDate
import java.util.Locale

data class EffectiveDaySchedule(
    val lessons: List<LessonEntity>,
    val syntheticSubjects: List<SubjectEntity>,
    val changedLessonIds: Set<Long>,
    val appliedChanges: List<ScheduleChangeEntity>
)

object ScheduleChangeResolver {
    fun effective(
        lessons: List<LessonEntity>,
        subjects: List<SubjectEntity>,
        date: LocalDate,
        className: String,
        changes: List<ScheduleChangeEntity>
    ): EffectiveDaySchedule {
        val day = lessons.sortedWith(compareBy<LessonEntity> { it.startMinute }.thenBy { it.id })
        val normalizedClass = className.trim().uppercase(Locale.ROOT)
        if (normalizedClass.isBlank()) return EffectiveDaySchedule(day, emptyList(), emptySet(), emptyList())
        val applicable = changes.filter {
            it.epochDay == date.toEpochDay() && it.className.trim().uppercase(Locale.ROOT) == normalizedClass
        }.sortedBy { it.lessonNumber }
        if (applicable.isEmpty()) return EffectiveDaySchedule(day, emptyList(), emptySet(), emptyList())

        val bySlot = applicable.associateBy { it.lessonNumber }
        val removed = mutableSetOf<Long>()
        val syntheticSubjects = mutableListOf<SubjectEntity>()
        val changedIds = mutableSetOf<Long>()
        val effective = mutableListOf<LessonEntity>()
        var goHomeFrom: Int? = null
        var cancelledThrough = 0
        day.forEachIndexed { index, lesson ->
            val number = index + 1
            if (goHomeFrom != null && number >= goHomeFrom!!) {
                removed += lesson.id
                return@forEachIndexed
            }
            if (number <= cancelledThrough) {
                removed += lesson.id
                return@forEachIndexed
            }
            val change = bySlot[number]
            when (change?.kind) {
                "HOME" -> {
                    goHomeFrom = number
                    removed += lesson.id
                }
                "CANCELLED" -> { cancelledThrough = change.throughLessonNumber; removed += lesson.id }
                "REPLACEMENT" -> {
                    val oldSubject = subjects.firstOrNull { it.id == lesson.subjectId }
                    val newName = change.replacementSubject.ifBlank { oldSubject?.name.orEmpty() }
                    syntheticSubjects += SubjectEntity(lesson.subjectId, newName, oldSubject?.color ?: 0xFFE7E7E9.toInt())
                    effective += lesson.copy(room = change.room.ifBlank { lesson.room }, teacher = change.teacher.ifBlank { lesson.teacher })
                    changedIds += lesson.id
                }
                "ROOM_CHANGE" -> {
                    effective += lesson.copy(room = change.room.ifBlank { lesson.room }, teacher = change.teacher.ifBlank { lesson.teacher })
                    changedIds += lesson.id
                }
                else -> effective += lesson
            }
        }
        return EffectiveDaySchedule(effective, syntheticSubjects, changedIds, applicable)
    }
}
