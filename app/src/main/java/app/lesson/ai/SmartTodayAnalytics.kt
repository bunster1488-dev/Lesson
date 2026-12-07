package app.lesson.ai

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LessonTextField
import app.lesson.ui.LocalWords
import app.lesson.ui.Words
import app.lesson.visual.VisualStudyTimeBar
import java.text.NumberFormat
import kotlin.math.absoluteValue

private const val SESSION_NOTE_LIMIT = 500

@Composable
internal fun SmartSessionFactsPanel(run: SmartRun) {
    val words = LocalWords.current
    val facts = remember(run) { run.facts() }
    val format = remember(words.language) { MeasureFormat.getInstance(words.locale, MeasureFormat.FormatWidth.SHORT) }
    val numbers = remember(words.language) { NumberFormat.getIntegerInstance(words.locale) }
    val plannedMillis = facts.plannedMinutes * 60_000L
    val incompleteTiming = (run.timing?.firstTrackedStepIndex ?: 0) > 0
    val deviation = if (!incompleteTiming && facts.activeMillis != null && facts.breakMillis != null) {
        facts.activeMillis + facts.breakMillis - plannedMillis
    } else null
    val unavailable = words.t("Unavailable", "Нет данных", "Indisponibil")

    SmartHeading(words.t("Session totals", "Итоги сессии", "Totalurile sesiunii"))
    SmartMetric(words.t("Planned subjects", "Предметов в плане", "Discipline planificate"), numbers.format(facts.subjectCount))
    if (facts.originalMinutes != facts.plannedMinutes) {
        SmartMetric(words.t("Original plan", "Исходный план", "Plan inițial"), format.studyDuration(facts.originalMinutes * 60_000L, words))
    }
    SmartMetric(words.t("Planned time", "Время по плану", "Timp planificat"), format.studyDuration(plannedMillis, words))
    SmartMetric(
        words.t("Recorded active time", "Учтённое активное время", "Timp activ înregistrat"),
        facts.activeMillis?.let { format.studyDuration(it, words) } ?: unavailable,
    )
    SmartMetric(
        words.t("Recorded breaks", "Учтённые перерывы", "Pauze înregistrate"),
        facts.breakMillis?.let { format.studyDuration(it, words) } ?: unavailable,
    )
    SmartMetric(words.t("Difference from plan", "Отклонение от плана", "Diferență față de plan"), deviation?.let { millis ->
        val sign = when {
            millis > 0L -> "+"
            millis < 0L -> "−"
            else -> ""
        }
        sign + format.studyDuration(millis.absoluteValue, words)
    } ?: unavailable)
    if (incompleteTiming) SmartDetail(words.t(
        "Time was recorded for only part of this session.",
        "Время записано только для части этой сессии.",
        "Timpul a fost înregistrat doar pentru o parte a sesiunii.",
    ))

    if (facts.subjects.isNotEmpty()) {
        HorizontalDivider()
        val subjects = remember(run.plan, facts.subjects, run.timing?.firstTrackedStepIndex) {
            if (!incompleteTiming) facts.subjects else {
                // Resumed older sessions have no timing for subjects studied wholly before tracking began.
                val groups = run.plan.steps.withIndex().filter { it.value.kind != SmartKind.BREAK }
                    .groupBy { it.value.subjectKey() ?: "unspecified" }.values
                facts.subjects.zip(groups) { subject, steps ->
                    if (steps.none { it.index >= (run.timing?.firstTrackedStepIndex ?: 0) }) {
                        subject.copy(activeMillis = null)
                    } else subject
                }
            }
        }
        SmartSubjectTimeChart(run.startedAt, subjects, format, unavailable)
    }
    HorizontalDivider()
    SmartHeading(words.t("Homework", "Домашние задания", "Teme"))
    SmartHomeworkOutcomes(facts, numbers)
    SmartMetric(words.t("New assignments in Planner", "Новые задания в плане", "Teme noi în Orar"), numbers.format(facts.writtenHomework))
    SmartMetric(words.t("Marked done in Planner", "Отмечены выполненными в плане", "Marcaje de finalizare în Orar"), numbers.format(facts.markedHomework))
    HorizontalDivider()
    SmartHeading(words.t("Practice", "Практика", "Exersare"))
    SmartMetric(words.t("Cards saved", "Сохранено карточек", "Fișe salvate"), numbers.format(facts.cardsSaved))
    SmartMetric(words.t("Quizzes taken", "Пройдено тестов", "Teste parcurse"), numbers.format(facts.quizzes))
    if (facts.topics.isNotEmpty()) {
        SmartHeading(words.t("Topics studied", "Изученные темы", "Subiecte studiate"))
        facts.topics.forEach { SmartDetail(it) }
    }
}

@Composable
private fun SmartSubjectTimeChart(
    sessionId: Long,
    subjects: List<SmartSubjectTime>,
    format: MeasureFormat,
    unavailable: String,
) {
    val words = LocalWords.current
    val palette = MaterialTheme.colorScheme
    var selectedIndex by rememberSaveable(sessionId) { mutableStateOf(0) }
    var pickerOpen by remember { mutableStateOf(false) }
    val subject = subjects.getOrElse(selectedIndex) { subjects.first() }
    val scaleSeconds = remember(subjects) {
        subjects.maxOf { maxOf(it.plannedMinutes * 60, it.activeMillis?.chartSeconds() ?: 0) }
    }
    val selectedName = subject.name.ifBlank { words.t("General study", "Общая подготовка", "Studiu general") }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("smart-today-subject-time")) {
        SmartHeading(words.t("Time by subject", "Время по предметам", "Timp pe discipline"))
        if (subjects.size == 1) {
            Text(selectedName, style = MaterialTheme.typography.bodyLarge)
        } else Box {
            LessonOutlinedButton(
                onClick = { pickerOpen = true },
                modifier = Modifier.fillMaxWidth().testTag("smart-today-subject-time-picker").semantics {
                    stateDescription = if (pickerOpen) words.t("Expanded", "Развёрнуто", "Extins")
                    else words.t("Collapsed", "Свёрнуто", "Restrâns")
                },
            ) {
                Text(selectedName, modifier = Modifier.weight(1f))
                Icon(Icons.Outlined.ExpandMore, contentDescription = null)
            }
            DropdownMenu(expanded = pickerOpen, onDismissRequest = { pickerOpen = false }) {
                subjects.forEachIndexed { index, option ->
                    DropdownMenuItem(
                        text = { Text(option.name.ifBlank { words.t("General study", "Общая подготовка", "Studiu general") }) },
                        onClick = {
                            selectedIndex = index
                            pickerOpen = false
                        },
                        modifier = Modifier.semantics { selected = index == selectedIndex },
                    )
                }
            }
        }
        Column(
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SmartMetric(
                words.t("Planned study", "Учёба по плану", "Studiu planificat"),
                format.studyDuration(subject.plannedMinutes * 60_000L, words),
            )
            VisualStudyTimeBar(subject.plannedMinutes * 60, scaleSeconds, palette.secondary)
            SmartMetric(
                words.t("Recorded active time", "Учтённое активное время", "Timp activ înregistrat"),
                subject.activeMillis?.let { format.studyDuration(it, words) } ?: unavailable,
            )
            subject.activeMillis?.let { VisualStudyTimeBar(it.chartSeconds(), scaleSeconds, palette.primary) }
            if (subject.originalMinutes != subject.plannedMinutes) {
                SmartMetric(
                    words.t("Original plan", "Исходный план", "Plan inițial"),
                    format.studyDuration(subject.originalMinutes * 60_000L, words),
                )
            }
        }
    }
}

@Composable
private fun SmartHomeworkOutcomes(facts: SmartSessionFacts, numbers: NumberFormat) {
    val words = LocalWords.current
    val outcomes = listOf(
        words.t("Completed", "Выполнено", "Finalizate") to facts.completedHomework,
        words.t("Partially completed", "Выполнено частично", "Finalizate parțial") to facts.partialHomework,
        words.t("Skipped", "Пропущено", "Omise") to facts.skippedHomework,
    )
    val total = outcomes.sumOf { it.second }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        outcomes.forEach { (label, count) ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SmartMetric(label, numbers.format(count))
                if (total > 0) VisualStudyTimeBar(count, total, MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun SmartMetric(label: String, value: String) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
    ) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        val typography = MaterialTheme.typography
        if (maxWidth < (240 * LocalDensity.current.fontScale).dp) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, color = color, style = typography.bodyMedium)
                Text(value, style = typography.titleSmall)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, modifier = Modifier.weight(1f), color = color, style = typography.bodyMedium)
                Text(value, style = typography.titleSmall)
            }
        }
    }
}

private fun Long.chartSeconds(): Int = (this / 1_000L + if (this % 1_000L == 0L) 0L else 1L)
    .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

private fun MeasureFormat.studyDuration(millis: Long, words: Words): String {
    if (millis in 1..999) return words.t("< 1 sec", "< 1 сек", "< 1 sec")
    val seconds = millis / 1_000L
    val measures = buildList {
        if (seconds >= 3_600L) add(Measure(seconds / 3_600L, MeasureUnit.HOUR))
        if (seconds / 60L % 60L > 0L) add(Measure(seconds / 60L % 60L, MeasureUnit.MINUTE))
        if (seconds % 60L > 0L || isEmpty()) add(Measure(seconds % 60L, MeasureUnit.SECOND))
    }
    return formatMeasures(*measures.toTypedArray())
}

@Composable
internal fun SmartMemorySettings(state: SmartTodayState, vm: SmartTodayViewModel) {
    val words = LocalWords.current
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    SmartPanel(Modifier.testTag("smart-today-memory")) {
        SmartHeading(words.t("Study memory", "Учебная память", "Memorie de studiu"))
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                value = state.useStudyMemory,
                role = Role.Switch,
                onValueChange = vm::setStudyMemory,
            ).testTag("smart-today-memory-toggle"),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                words.t("Use history for AI plans", "Учитывать историю в планах ИИ", "Folosește istoricul în planurile AI"),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
            )
            Switch(checked = state.useStudyMemory, onCheckedChange = null)
        }
        SmartDetail(words.t(
            "AI plans can use your recorded study times, topics, and confirmed mistakes.",
            "ИИ может учитывать время занятий, изученные темы и подтверждённые ошибки при составлении плана.",
            "Planurile AI pot folosi timpii de studiu, subiectele și greșelile confirmate din istoricul tău.",
        ))
        LessonTextButton(
            onClick = { confirmClear = true },
            enabled = state.history.isNotEmpty(),
            modifier = Modifier.testTag("smart-today-memory-clear"),
        ) { Text(words.t("Clear study history", "Очистить историю подготовки", "Șterge istoricul de studiu")) }
    }
    if (confirmClear) {
        SmartDeleteHistoryDialog(
            title = words.t("Clear study history?", "Очистить историю подготовки?", "Ștergi istoricul de studiu?"),
            message = words.t(
                "Past Smart Today sessions, their notes, and their recorded time in study analytics will be deleted.",
                "Прошлые сессии Smart Today, их заметки и учтённое время в статистике будут удалены.",
                "Sesiunile Smart Today anterioare, notițele și timpul lor din statistici vor fi șterse.",
            ),
            onDismiss = { confirmClear = false },
            onDelete = { vm.deleteStudyHistory() },
        )
    }
}

@Composable
internal fun SmartHistoryActions(run: SmartRun, vm: SmartTodayViewModel) {
    val words = LocalWords.current
    var editNote by rememberSaveable(run.startedAt) { mutableStateOf(false) }
    var confirmDelete by rememberSaveable(run.startedAt) { mutableStateOf(false) }
    if (run.learningNote.isNotBlank()) {
        SmartHeading(words.t("Session note", "Заметка о сессии", "Notiță de sesiune"))
        SmartDetail(run.learningNote)
    }
    LessonTextButton(
        onClick = { editNote = true },
        modifier = Modifier.testTag("smart-today-edit-note"),
    ) {
        Text(if (run.learningNote.isBlank()) words.t("Add session note", "Добавить заметку", "Adaugă o notiță")
        else words.t("Edit session note", "Изменить заметку", "Editează notița"))
    }
    LessonTextButton(
        onClick = { confirmDelete = true },
        modifier = Modifier.testTag("smart-today-delete-history-entry"),
    ) { Text(words.t("Delete session", "Удалить сессию", "Șterge sesiunea")) }

    if (editNote) {
        var value by rememberSaveable(run.startedAt, run.learningNote) { mutableStateOf(run.learningNote) }
        val noteLabel = words.t("Session note", "Заметка о сессии", "Notiță de sesiune")
        AlertDialog(
            onDismissRequest = { editNote = false },
            title = { Text(noteLabel) },
            text = {
                LessonTextField(
                    value, { value = it.take(SESSION_NOTE_LIMIT) },
                    modifier = Modifier.fillMaxWidth().testTag("smart-today-session-note"),
                    label = { Text(words.t("Note", "Заметка", "Notiță")) },
                    minLines = 2,
                    maxLines = 6,
                )
            },
            confirmButton = {
                LessonTextButton(onClick = {
                    vm.editStudyNote(run.startedAt, value)
                    editNote = false
                }) { Text(words.save) }
            },
            dismissButton = { LessonTextButton(onClick = { editNote = false }) { Text(words.cancel) } },
        )
    }
    if (confirmDelete) {
        SmartDeleteHistoryDialog(
            title = words.t("Delete this session?", "Удалить эту сессию?", "Ștergi această sesiune?"),
            message = words.t(
                "This removes the session, its note, and its recorded time from study analytics.",
                "Сессия, её заметка и учтённое время в статистике будут удалены.",
                "Sesiunea, notița și timpul ei din statistici vor fi șterse.",
            ),
            onDismiss = { confirmDelete = false },
            onDelete = { vm.deleteStudyHistory(run.startedAt) },
        )
    }
}

@Composable
private fun SmartDeleteHistoryDialog(title: String, message: String, onDismiss: () -> Unit, onDelete: () -> Unit) {
    val words = LocalWords.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            LessonTextButton(onClick = {
                onDismiss()
                onDelete()
            }) { Text(words.delete, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { LessonTextButton(onClick = onDismiss) { Text(words.cancel) } },
    )
}
