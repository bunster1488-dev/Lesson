package app.lesson.diary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LessonTextField
import app.lesson.ui.LocalWords
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

private enum class DiaryDraftGroup { LESSON, HOMEWORK, GRADE }
private data class DraftItem(val original: DiaryRow, val row: DiaryRow, val group: DiaryDraftGroup)

@Composable
internal fun DiaryDraftDialog(
    draft: DiaryDraft,
    busy: Boolean,
    onClose: () -> Unit,
    onSave: (DiaryImportPlan, Map<String, String>) -> Unit,
) {
    val w = LocalWords.current
    val items = remember(draft) {
        mutableStateListOf<DraftItem>().apply {
            addAll(draft.lessons.map { DraftItem(it, it, DiaryDraftGroup.LESSON) })
            addAll(draft.homework.map { DraftItem(it, it, DiaryDraftGroup.HOMEWORK) })
            addAll(draft.grades.map { DraftItem(it, it, DiaryDraftGroup.GRADE) })
        }
    }
    var rememberWords by remember(draft) { mutableStateOf(false) }
    val editing = draft.copy(
        lessons = items.filter { it.group == DiaryDraftGroup.LESSON }.map(DraftItem::row),
        homework = items.filter { it.group == DiaryDraftGroup.HOMEWORK }.map(DraftItem::row),
        grades = items.filter { it.group == DiaryDraftGroup.GRADE }.map(DraftItem::row),
    )
    val plan = editing.toPlan()
    val changes = items.flatMap { item ->
        val pairs = listOf(item.original.subject to item.row.subject, item.original.homework to item.row.homework)
        pairs.flatMap { (before, after) -> DiaryHandwriting.substitutions(before, after).entries }
    }.groupBy({ it.key }, { it.value }).mapNotNull { (original, replacements) ->
        replacements.distinct().singleOrNull()?.let { original to it }
    }.toMap()
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(w.t("Diary draft", "Черновик дневника", "Ciorna agendei")) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (editing.size == 0) Text(w.t("No filled entries found.", "Заполненные записи не найдены.", "Nu s-au găsit înregistrări completate."))
                if (editing.lessons.isNotEmpty()) Text(w.t("Suggested timetable. Fill in missing days and times.",
                    "Предлагаемое расписание. Укажите недостающие дни и время.", "Orar sugerat. Completează zilele și orele lipsă."))
                if (draft.omitted > 0) Text(w.t("Unclear entries skipped: ${draft.omitted}.",
                    "Пропущено неразборчивых записей: ${draft.omitted}.", "Înregistrări neclare omise: ${draft.omitted}."),
                    style = MaterialTheme.typography.bodySmall)
                if (plan.size < editing.size) Text(w.t("Complete the missing fields or remove those entries.",
                    "Заполните недостающие поля или удалите эти записи.", "Completează câmpurile lipsă sau elimină acele înregistrări."),
                    color = MaterialTheme.colorScheme.error)
                items.forEachIndexed { index, item ->
                    key(item.original, item.group) {
                        var editingEntry by remember { mutableStateOf(false) }
                        if (editingEntry) DiaryDraftEntry(item, enabled = !busy,
                            onChange = { items[index] = item.copy(row = it) }, onRemove = { items.removeAt(index) },
                            onDone = { editingEntry = false })
                        else DiaryEntryCard(item.row, item.group, onEdit = { editingEntry = true }, enabled = !busy)
                    }
                }
                if (changes.isNotEmpty()) Row(
                    Modifier.fillMaxWidth().toggleable(rememberWords, enabled = !busy, role = Role.Checkbox) { rememberWords = it }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = rememberWords, enabled = !busy, onCheckedChange = null)
                    Text(w.t("Remember word corrections on this device", "Запомнить исправления слов на этом устройстве", "Memorează corecturile pe acest dispozitiv"))
                }
            }
        },
        confirmButton = {
            LessonTextButton(enabled = !busy && plan.size > 0 && plan.size == editing.size, onClick = {
                onSave(plan, if (rememberWords) changes else emptyMap())
            }) { Text(w.t("Add ${plan.size}", "Добавить ${plan.size}", "Adaugă ${plan.size}")) }
        },
        dismissButton = { LessonTextButton(enabled = !busy, onClick = onClose) { Text(w.cancel) } },
    )
}

@Composable
private fun DiaryDraftEntry(
    item: DraftItem, enabled: Boolean, onChange: (DiaryRow) -> Unit, onRemove: () -> Unit, onDone: () -> Unit,
) {
    val w = LocalWords.current
    val row = item.row
    val title = when (item.group) {
        DiaryDraftGroup.LESSON -> w.t("Lesson", "Урок", "Lecție")
        DiaryDraftGroup.HOMEWORK -> w.t("Homework", "Домашнее задание", "Temă")
        DiaryDraftGroup.GRADE -> w.t("Grade", "Оценка", "Notă")
    }
    val tag = when (item.group) {
        DiaryDraftGroup.LESSON -> "diary-proposal-lesson"
        DiaryDraftGroup.HOMEWORK -> "diary-proposal-homework"
        DiaryDraftGroup.GRADE -> "diary-proposal-grade"
    }
    Column(Modifier.fillMaxWidth().testTag(tag), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(listOfNotNull(title, row.number?.let { "#$it" }).joinToString(" "), style = MaterialTheme.typography.titleSmall)
            LessonTextButton(enabled = enabled, onClick = onDone) { Text(w.t("Done", "Готово", "Gata")) }
        }
        LessonTextField(row.subject, { onChange(row.copy(subject = it.take(200))) }, Modifier.fillMaxWidth(),
            enabled = enabled, isError = !DiaryLayout.filled(row.subject), label = { Text(w.t("Subject", "Предмет", "Disciplină")) }, singleLine = true)
        when (item.group) {
            DiaryDraftGroup.LESSON -> {
                var menu by remember { mutableStateOf(false) }
                Box {
                    LessonOutlinedButton(enabled = enabled, onClick = { menu = true }) {
                        Text(row.weekday?.let { DayOfWeek.of(it).getDisplayName(TextStyle.FULL, w.locale) }
                            ?: w.t("Day of week", "День недели", "Ziua săptămânii"))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DayOfWeek.entries.forEach { day ->
                            DropdownMenuItem(text = { Text(day.getDisplayName(TextStyle.FULL, w.locale)) }, onClick = {
                                onChange(row.copy(weekday = day.value))
                                menu = false
                            })
                        }
                    }
                }
                val start = diaryMinute(row.start)
                val end = diaryMinute(row.end)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LessonTextField(row.start, { onChange(row.copy(start = it.take(5))) }, Modifier.weight(1f),
                        enabled = enabled, singleLine = true, isError = start == null || start == 1440, label = { Text(w.t("Start HH:mm", "Начало ЧЧ:ММ", "Început HH:mm")) })
                    LessonTextField(row.end, { onChange(row.copy(end = it.take(5))) }, Modifier.weight(1f),
                        enabled = enabled, singleLine = true, isError = end == null || (start != null && end <= start), label = { Text(w.t("End HH:mm", "Конец ЧЧ:ММ", "Sfârșit HH:mm")) })
                }
                if (row.room.isNotBlank() || item.original.room.isNotBlank()) LessonTextField(row.room, {
                    onChange(row.copy(room = it.take(200)))
                }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true, label = { Text(w.t("Room", "Кабинет", "Sală")) })
            }
            DiaryDraftGroup.HOMEWORK, DiaryDraftGroup.GRADE -> {
                if (item.group == DiaryDraftGroup.HOMEWORK)
                    LessonTextField(row.homework, { onChange(row.copy(homework = it.take(20000))) }, Modifier.fillMaxWidth(),
                        enabled = enabled, isError = !DiaryLayout.filled(row.homework), label = { Text(w.t("Assignment", "Задание", "Sarcină")) })
                else LessonTextField(row.grade, { onChange(row.copy(grade = it.take(24))) }, Modifier.fillMaxWidth(),
                    enabled = enabled, singleLine = true, label = { Text(w.t("Grade or grade/max", "Оценка или оценка/макс.", "Notă sau notă/maxim")) })
                LessonTextField(row.date, { onChange(row.copy(date = it.take(10))) }, Modifier.fillMaxWidth(),
                    enabled = enabled, singleLine = true, isError = DiaryDraft.validDay(row.date) == null, label = { Text(w.t("Date YYYY-MM-DD", "Дата ГГГГ-ММ-ДД", "Data AAAA-LL-ZZ")) })
            }
        }
        LessonTextButton(enabled = enabled, onClick = onRemove) { Text(w.t("Remove", "Убрать", "Elimină")) }
    }
}

@Composable
private fun DiaryEntryCard(row: DiaryRow, group: DiaryDraftGroup, onEdit: (() -> Unit)? = null, enabled: Boolean = true) {
    val w = LocalWords.current
    val date = DiaryDraft.validDay(row.date)?.let {
        LocalDate.ofEpochDay(it).format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", w.locale))
    } ?: listOfNotNull(row.weekday?.let { DayOfWeek.of(it).getDisplayName(TextStyle.FULL, w.locale) },
        row.date.takeIf(String::isNotBlank)).joinToString(" · ")
    val main = when (group) {
        DiaryDraftGroup.LESSON -> listOf(row.start, row.end).filter(String::isNotBlank).joinToString("–")
        DiaryDraftGroup.HOMEWORK -> row.homework
        DiaryDraftGroup.GRADE -> w.t("Mark ${row.grade}", "Балл ${row.grade}", "Nota ${row.grade}")
    }
    val detail = listOfNotNull(date.takeIf(String::isNotBlank),
        row.number?.let { w.t("Lesson $it", "Урок $it", "Lecția $it") },
        row.room.takeIf { group == DiaryDraftGroup.LESSON && it.isNotBlank() }).joinToString(" · ")
    val tag = when (group) {
        DiaryDraftGroup.LESSON -> "diary-proposal-lesson"
        DiaryDraftGroup.HOMEWORK -> "diary-proposal-homework"
        DiaryDraftGroup.GRADE -> "diary-proposal-grade"
    }
    Surface(Modifier.fillMaxWidth().testTag(tag), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(row.subject.ifBlank { w.t("Subject missing", "Предмет не указан", "Disciplina lipsește") },
                style = MaterialTheme.typography.titleSmall,
                color = if (row.subject.isBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            if (main.isNotBlank()) Text(main, style = MaterialTheme.typography.bodyMedium)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (onEdit != null) LessonTextButton(enabled = enabled, onClick = onEdit) {
                Text(w.t("Edit", "Изменить", "Editează"))
            }
        }
    }
}

@Composable
internal fun DiaryReceiptDialog(result: DiaryImportPlan, onClose: () -> Unit) {
    val w = LocalWords.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(w.t("Added from the diary", "Добавлено из дневника", "Adăugate din agendă")) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (result.size == 0) Text(w.t("No new entries.", "Новых записей нет.", "Nu există înregistrări noi."))
                result.homework.forEach {
                    DiaryEntryCard(DiaryRow(null, null, it.subject, it.text, "", LocalDate.ofEpochDay(it.dueDay).toString()), DiaryDraftGroup.HOMEWORK)
                }
                result.grades.forEach {
                    DiaryEntryCard(DiaryRow(null, null, it.subject, "", "${gradeNumber(it.value)}/${gradeNumber(it.max)}",
                        LocalDate.ofEpochDay(it.day).toString()), DiaryDraftGroup.GRADE)
                }
                result.lessons.forEach {
                    DiaryEntryCard(DiaryRow(it.weekday, null, it.subject, "", "", "", diaryClock(it.startMinute),
                        diaryClock(it.startMinute + it.durationMinutes), it.room), DiaryDraftGroup.LESSON)
                }
            }
        },
        confirmButton = { LessonTextButton(onClick = onClose) { Text(w.t("Done", "Готово", "Gata")) } },
    )
}

private fun diaryClock(minute: Int) =
    (minute / 60).toString().padStart(2, '0') + ":" + (minute % 60).toString().padStart(2, '0')

private fun gradeNumber(value: Double) = value.toString().removeSuffix(".0")
