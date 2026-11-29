package app.lesson.ui

import androidx.compose.runtime.compositionLocalOf
import app.lesson.data.LessonRecurrence
import java.util.Locale

class Words(val language: String) {
    fun t(en: String, ru: String, ro: String): String = when(language) { "ru" -> ru; "ro" -> ro; else -> en }
    val today get() = t("Today", "Сегодня", "Astăzi")
    val planner get() = t("Planner", "План", "Orar")
    val progress get() = t("Progress", "Успехи", "Progres")
    val library get() = t("Library", "Библиотека", "Bibliotecă")
    val settings get() = t("Settings", "Настройки", "Setări")
    val add get() = t("Add", "Добавить", "Adaugă")
    val save get() = t("Save", "Сохранить", "Salvează")
    val cancel get() = t("Cancel", "Отмена", "Anulează")
    val delete get() = t("Delete", "Удалить", "Șterge")
    val edit get() = t("Edit", "Изменить", "Editează")
    val subject get() = t("Subject", "Предмет", "Disciplină")
    val lesson get() = t("Lesson", "Урок", "Lecție")
    val teacherOptional get() = t("Teacher (optional)", "Преподаватель (необязательно)", "Profesor (opțional)")
    fun lessonRecurrence(value: LessonRecurrence): String = when (value) {
        LessonRecurrence.WEEKLY -> t("Every week", "Каждую неделю", "În fiecare săptămână")
        LessonRecurrence.WEEK_A -> t("Week A", "Неделя А", "Săptămâna A")
        LessonRecurrence.WEEK_B -> t("Week B", "Неделя Б", "Săptămâna B")
    }
    val noClasses get() = t("No classes", "Занятий нет", "Nu sunt cursuri")
    val closeLessonDay get() = t("Mark as no classes", "Отметить день без занятий", "Marchează ziua fără cursuri")
    val reopenLessonDay get() = t("Restore classes", "Вернуть занятия", "Restabilește cursurile")
    val lessonDayClosures get() = t("Days marked as no classes", "Дни без занятий", "Zile marcate fără cursuri")
    val homework get() = t("Assignment", "Задание", "Temă")
    val grade get() = t("Grade", "Оценка", "Notă")
    val note get() = t("Study note", "Конспект", "Notiță")
    val search get() = t("Search", "Поиск", "Caută")
    val undo get() = t("Undo", "Вернуть", "Anulează")
    val deleted get() = t("Deleted", "Удалено", "Șters")
    val error get() = t("Could not save. Your changes are still here.", "Не удалось сохранить. Изменения остались в форме.", "Salvarea a eșuat. Modificările sunt păstrate în formular.")
    val locale get() = Locale.forLanguageTag(language)
}
val LocalWords = compositionLocalOf { Words(Locale.getDefault().language) }
