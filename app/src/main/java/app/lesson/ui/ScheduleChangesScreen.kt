package app.lesson.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lesson.data.ScheduleChangeEntity
import app.lesson.data.ScheduleChangeParser
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleChangesScreen(
    changes: List<ScheduleChangeEntity>,
    schoolClass: String,
    onClassChange: (String) -> Unit,
    lessonsForSelectedDay: (LocalDate) -> Int,
    scannedText: String = "",
    onScan: () -> Unit,
    onSave: (ScheduleChangeEntity) -> Unit,
    onDelete: (Long) -> Unit,
    onBack: () -> Unit
) {
    val w = LocalWords.current
    var selectedClass by rememberSaveable { mutableStateOf(schoolClass) }
    var dateEpoch by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf("REPLACEMENT") }
    var lessonNumber by rememberSaveable { mutableStateOf("1") }
    var throughLesson by rememberSaveable { mutableStateOf("1") }
    var subject by rememberSaveable { mutableStateOf("") }
    var room by rememberSaveable { mutableStateOf("") }
    var teacher by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var kindMenu by remember { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableLongStateOf(0L) }
    var formError by remember { mutableStateOf(false) }
    val selectedDate = LocalDate.ofEpochDay(dateEpoch)
    val lessonCount = remember(selectedDate, lessonsForSelectedDay) { lessonsForSelectedDay(selectedDate).coerceIn(0, 30) }
    val suggestions = remember(scannedText, selectedClass, dateEpoch, lessonCount) {
        if (scannedText.isBlank()) emptyList() else runCatching {
            ScheduleChangeParser.parse(scannedText, selectedClass, selectedDate, lessonCount)
        }.getOrDefault(emptyList())
    }
    val visible = changes.filter { it.epochDay == dateEpoch && it.className.equals(selectedClass.trim(), true) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(w.t("Schedule changes", "Замены и отмены", "Modificări de orar"), style = MaterialTheme.typography.headlineSmall)
            LessonIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, w.t("Back", "Назад", "Înapoi")) }
        }
        Text(w.t("Set your class once. Changes affect only that class and date, including the live lesson countdown.", "Укажите свой класс. Замены влияют только на выбранный класс и дату, включая Live Update текущего урока.", "Setează clasa. Modificările afectează doar clasa și data alese, inclusiv Live Update."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(selectedClass, { selectedClass = it.take(30); onClassChange(it) }, Modifier.fillMaxWidth(), label = { Text(w.t("My class (e.g. 7A)", "Мой класс (например, 7А)", "Clasa mea (ex. 7A)")) }, singleLine = true)
        LessonOutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.fillMaxWidth()) { Text(w.t("Date: ", "Дата: ", "Data: ") + selectedDate) }
        LessonOutlinedButton(onClick = onScan, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Outlined.DocumentScanner, null); Spacer(Modifier.width(8.dp)); Text(w.t("Scan replacement notice", "Сканировать лист замен", "Scanează lista de înlocuiri")) }

        if (suggestions.isNotEmpty()) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.tertiaryContainer) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(w.t("OCR suggestions · review before saving", "Предложения OCR · проверьте перед сохранением", "Sugestii OCR · verifică înainte de salvare"), style = MaterialTheme.typography.titleSmall)
                    suggestions.forEachIndexed { index, suggestion ->
                        Text("${suggestion.className} · ${LocalDate.ofEpochDay(suggestion.epochDay)} · ${suggestion.lessonNumber}. ${changeTitle(suggestion.kind, w)}${suggestion.replacementSubject.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()}", style = MaterialTheme.typography.bodySmall)
                        LessonTextButton(onClick = {
                            selectedClass = suggestion.className
                            onClassChange(selectedClass)
                            dateEpoch = suggestion.epochDay
                            kind = suggestion.kind
                            lessonNumber = suggestion.lessonNumber.toString()
                            throughLesson = suggestion.throughLessonNumber.toString()
                            subject = suggestion.replacementSubject
                            room = suggestion.room
                            teacher = suggestion.teacher
                            note = suggestion.note
                            editingId = 0
                            formError = false
                        }) { Text(w.t("Review suggestion ${index + 1}", "Проверить предложение ${index + 1}", "Verifică sugestia ${index + 1}")) }
                    }
                }
            }
        } else if (scannedText.isNotBlank()) {
            Text(w.t("No complete rows were recognized. Use the text as a guide and enter the class, date and lesson manually.", "Не удалось извлечь готовые строки. Используйте распознанный текст как подсказку и введите класс, дату и урок вручную.", "Nu au fost recunoscute rânduri complete. Folosește textul ca ghid și introdu manual clasa, data și lecția."), color = MaterialTheme.colorScheme.error)
        }

        HorizontalDivider()
        Text(if (editingId == 0L) w.t("Add a change", "Добавить изменение", "Adaugă o modificare") else w.t("Edit change", "Изменить запись", "Editează modificarea"), style = MaterialTheme.typography.titleMedium)
        ExposedDropdownMenuBox(expanded = kindMenu, onExpandedChange = { kindMenu = !kindMenu }) {
            OutlinedTextField(value = changeTitle(kind, w), onValueChange = {}, readOnly = true, modifier = Modifier.menuAnchor().fillMaxWidth(), label = { Text(w.t("Change type", "Тип изменения", "Tipul modificării")) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = kindMenu) })
            ExposedDropdownMenu(expanded = kindMenu, onDismissRequest = { kindMenu = false }) {
                listOf("REPLACEMENT", "CANCELLED", "HOME", "ROOM_CHANGE").forEach { type ->
                    DropdownMenuItem(text = { Text(changeTitle(type, w)) }, onClick = { kind = type; kindMenu = false })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(lessonNumber, { lessonNumber = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f), label = { Text(w.t("From lesson #", "Урок №", "Lecția nr.")) }, singleLine = true)
            if (kind == "CANCELLED") OutlinedTextField(throughLesson, { throughLesson = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f), label = { Text(w.t("Through #", "По урок №", "Până la nr.")) }, singleLine = true)
        }
        if (kind == "HOME") LessonTextButton(onClick = { if (lessonCount > 0) lessonNumber = lessonCount.toString() }) { Text(w.t("Set to last scheduled lesson", "Выбрать последний урок по расписанию", "Alege ultima lecție din orar")) }
        if (kind == "REPLACEMENT") OutlinedTextField(subject, { subject = it.take(200) }, Modifier.fillMaxWidth(), label = { Text(w.t("Replacement subject", "Новый предмет", "Disciplina înlocuitoare")) }, singleLine = true)
        if (kind == "REPLACEMENT" || kind == "ROOM_CHANGE") {
            OutlinedTextField(room, { room = it.take(100) }, Modifier.fillMaxWidth(), label = { Text(w.t("Room (optional)", "Кабинет (необязательно)", "Sala (opțional)")) }, singleLine = true)
            OutlinedTextField(teacher, { teacher = it.take(200) }, Modifier.fillMaxWidth(), label = { Text(w.t("Teacher (optional)", "Учитель (необязательно)", "Profesor (opțional)")) }, singleLine = true)
        }
        OutlinedTextField(note, { note = it.take(1000) }, Modifier.fillMaxWidth(), label = { Text(w.t("Note / source text", "Примечание / текст объявления", "Notă / textul anunțului")) }, minLines = 2)
        if (formError) Text(w.t("Enter a class and a valid lesson number. A replacement also needs a subject.", "Укажите класс и правильный номер урока. Для замены нужен новый предмет.", "Introdu clasa și numărul lecției. O înlocuire necesită disciplina nouă."), color = MaterialTheme.colorScheme.error)
        LessonButton(onClick = {
            val start = lessonNumber.toIntOrNull()
            val end = if (kind == "CANCELLED") throughLesson.toIntOrNull() else start
            val valid = selectedClass.isNotBlank() && start != null && start in 1..30 && end != null && end in start..30 && (kind != "REPLACEMENT" || subject.isNotBlank())
            if (!valid) formError = true else {
                val existing = changes.firstOrNull { it.id == editingId }
                onSave(ScheduleChangeEntity(id = existing?.id ?: 0, epochDay = dateEpoch, className = selectedClass.trim().uppercase(), lessonNumber = start!!, throughLessonNumber = end!!, kind = kind, replacementSubject = subject.trim(), room = room.trim(), teacher = teacher.trim(), note = note.trim(), sourceText = existing?.sourceText?.ifBlank { note.trim() } ?: note.trim()))
                editingId = 0; lessonNumber = "1"; throughLesson = "1"; subject = ""; room = ""; teacher = ""; note = ""; kind = "REPLACEMENT"; formError = false
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(w.t("Save change", "Сохранить изменение", "Salvează modificarea")) }

        if (visible.isEmpty()) Text(w.t("No changes for this class and date.", "Для этого класса и даты замен нет.", "Nu există modificări pentru această clasă și dată."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        visible.forEach { change ->
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${change.lessonNumber}. ${changeTitle(change.kind, w)}${if (change.throughLessonNumber != change.lessonNumber) "–${change.throughLessonNumber}" else ""}", style = MaterialTheme.typography.titleSmall)
                    if (change.replacementSubject.isNotBlank()) Text(change.replacementSubject)
                    if (change.room.isNotBlank() || change.teacher.isNotBlank()) Text(listOf(change.room, change.teacher).filter(String::isNotBlank).joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (change.note.isNotBlank()) Text(change.note, style = MaterialTheme.typography.bodySmall)
                    Row { LessonTextButton(onClick = { editingId = change.id; kind = change.kind; lessonNumber = change.lessonNumber.toString(); throughLesson = change.throughLessonNumber.toString(); subject = change.replacementSubject; room = change.room; teacher = change.teacher; note = change.note }) { Text(w.t("Edit", "Изменить", "Editează")) }; LessonIconButton(onClick = { onDelete(change.id) }) { Icon(Icons.Outlined.Delete, w.t("Delete", "Удалить", "Șterge")) } }
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }

    if (showDatePicker) {
        val state = rememberDatePickerState(initialSelectedDateMillis = dateEpoch * 86_400_000L)
        DatePickerDialog(onDismissRequest = { showDatePicker = false }, confirmButton = { LessonTextButton(onClick = { state.selectedDateMillis?.let { dateEpoch = Math.floorDiv(it, 86_400_000L) }; showDatePicker = false }) { Text(w.save) } }, dismissButton = { LessonTextButton(onClick = { showDatePicker = false }) { Text(w.cancel) } }) { DatePicker(state) }
    }
}

private fun changeTitle(kind: String, w: Words) = when (kind) {
    "REPLACEMENT" -> w.t("Subject replacement", "Замена предмета", "Înlocuire disciplină")
    "CANCELLED" -> w.t("Lesson cancelled", "Урок отменён", "Lecție anulată")
    "HOME" -> w.t("Go home after this lesson", "После этого урока домой", "Acasă după această lecție")
    "ROOM_CHANGE" -> w.t("Room / teacher changed", "Смена кабинета / учителя", "Schimbare sală / profesor")
    else -> kind
}
