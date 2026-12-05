package app.lesson.ui

import app.lesson.data.HomeworkEntity
import app.lesson.data.NO_HOMEWORK_DEADLINE

internal enum class AssignmentList {
    TODAY, SCHEDULED, IMPORTANT, OVERDUE, COMPLETED, ALL;

    fun includes(task: HomeworkEntity, today: Long): Boolean = when (this) {
        TODAY -> !task.completed && task.dueEpochDay == today
        SCHEDULED -> !task.completed && task.dueEpochDay >= today && task.dueEpochDay != NO_HOMEWORK_DEADLINE
        IMPORTANT -> !task.completed && task.importance > 1
        OVERDUE -> !task.completed && task.dueEpochDay < today
        COMPLETED -> task.completed
        ALL -> true
    }
}

internal enum class AssignmentBucket {
    OVERDUE, TODAY, TOMORROW, WEEK, LATER, UNDATED;

    companion object {
        fun of(day: Long, today: Long): AssignmentBucket = when {
            day == NO_HOMEWORK_DEADLINE -> UNDATED
            day < today -> OVERDUE
            day == today -> TODAY
            day == today + 1 -> TOMORROW
            day <= today + 7 -> WEEK
            else -> LATER
        }
    }
}

internal enum class AssignmentSort { DUE, PRIORITY, TITLE }

internal fun AssignmentList.label(w: Words): String = when (this) {
    AssignmentList.TODAY -> w.t("Today", "Сегодня", "Astăzi")
    AssignmentList.SCHEDULED -> w.t("Scheduled", "Запланировано", "Programate")
    AssignmentList.IMPORTANT -> w.t("Important", "Важное", "Importante")
    AssignmentList.OVERDUE -> w.t("Overdue", "Просрочено", "Restante")
    AssignmentList.COMPLETED -> w.t("Completed", "Выполнено", "Finalizate")
    AssignmentList.ALL -> w.t("All assignments", "Все задания", "Toate temele")
}

internal fun AssignmentBucket.label(w: Words): String = when (this) {
    AssignmentBucket.OVERDUE -> w.t("Overdue", "Просрочено", "Restante")
    AssignmentBucket.TODAY -> AssignmentList.TODAY.label(w)
    AssignmentBucket.TOMORROW -> w.t("Tomorrow", "Завтра", "Mâine")
    AssignmentBucket.WEEK -> w.t("Next 7 days", "Ближайшая неделя", "Următoarele 7 zile")
    AssignmentBucket.LATER -> w.t("Later", "Позже", "Mai târziu")
    AssignmentBucket.UNDATED -> w.t("No due date", "Без срока", "Fără termen")
}
