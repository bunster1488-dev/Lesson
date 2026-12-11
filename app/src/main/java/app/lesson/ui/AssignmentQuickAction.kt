@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.lesson.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lesson.data.HomeworkEntity
import app.lesson.data.HomeworkSteps
import app.lesson.data.NO_HOMEWORK_DEADLINE
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal fun assignmentDeadlineLabel(day: Long, w: Words): String =
    if (day == NO_HOMEWORK_DEADLINE) AssignmentBucket.UNDATED.label(w)
    else LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("d MMM yyyy", w.locale))

internal fun priorityLabel(importance: Int, w: Words): String = when (importance) {
    3 -> w.t("Urgent", "Срочно", "Urgent")
    2 -> w.t("Important", "Важно", "Important")
    else -> w.t("Normal", "Обычный", "Normal")
}

@Composable
internal fun AssignmentQuickAction(
    task: HomeworkEntity,
    action: String,
    today: Long,
    stepText: String,
    onStepText: (String) -> Unit,
    onClose: () -> Unit,
    onDeadline: (Long) -> Unit,
    onImportance: (Int) -> Unit,
    onStep: (String) -> Unit,
) {
    val w = LocalWords.current
    var pickDate by remember(task.id, action) { mutableStateOf(false) }
    fun applyDate(day: Long) {
        onDeadline(day)
        onClose()
    }
    if (pickDate) {
        val initialDay = task.dueEpochDay.takeUnless { it == NO_HOMEWORK_DEADLINE } ?: today
        val picker = rememberDatePickerState(initialSelectedDateMillis = initialDay * 86_400_000L, yearRange = 1..9999)
        DatePickerDialog(onDismissRequest = { pickDate = false },
            confirmButton = {
                LessonTextButton(enabled = picker.selectedDateMillis != null, onClick = {
                    picker.selectedDateMillis?.let { applyDate(Math.floorDiv(it, 86_400_000L)) }
                }) { Text(w.save) }
            },
            dismissButton = { LessonTextButton(onClick = { pickDate = false }) { Text(w.cancel) } }) {
            DatePicker(picker)
        }
        return
    }
    when (action) {
        "date", "priority" -> {
            val isDate = action == "date"
            LessonDialog(
                scrollBody = false,
                onDismissRequest = onClose,
                title = { Text(if (isDate) w.t("Change due date", "Перенести срок", "Schimbă termenul")
                    else w.t("Change priority", "Изменить приоритет", "Schimbă prioritatea")) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (isDate) {
                            listOf(today to AssignmentList.TODAY.label(w),
                                today + 1 to AssignmentBucket.TOMORROW.label(w),
                                today + 7 to w.t("In one week", "Через неделю", "Peste o săptămână"),
                                NO_HOMEWORK_DEADLINE to AssignmentBucket.UNDATED.label(w)).forEach { (day, label) ->
                                LessonTextButton(onClick = { applyDate(day) }) { Text(label) }
                            }
                            LessonTextButton(onClick = { pickDate = true }) { Text(w.t("Choose date", "Выбрать дату", "Alege data")) }
                        } else {
                            (1..3).forEach { priority ->
                                LessonTextButton(onClick = { onImportance(priority); onClose() }, enabled = priority != task.importance) {
                                    Text(priorityLabel(priority, w))
                                }
                            }
                        }
                    }
                },
                confirmButton = { LessonTextButton(onClick = onClose) { Text(w.cancel) } },
            )
        }
        "step" -> {
            val steps = remember(task.stepsJson) { HomeworkSteps.decode(task.stepsJson) }
            LessonDialog(
                onDismissRequest = onClose,
                title = { Text(w.t("Add subtask", "Добавить подзадачу", "Adaugă o subsarcină")) },
                text = {
                    if (steps.size >= HomeworkSteps.limit) Text(w.t("Subtask limit reached.", "Достигнут лимит подзадач.", "Ai atins limita de subsarcini."))
                    else LessonTextField(stepText, { if (it.length <= HomeworkSteps.textLimit) onStepText(it) },
                        Modifier.fillMaxWidth(), label = { Text(w.t("Subtask", "Подзадача", "Subsarcină")) })
                },
                confirmButton = {
                    LessonTextButton(onClick = { onStep(stepText.trim()); onClose() },
                        enabled = stepText.isNotBlank() && steps.size < HomeworkSteps.limit && steps.none { it.text == stepText.trim() }) {
                        Text(w.add)
                    }
                },
                dismissButton = { LessonTextButton(onClick = onClose) { Text(w.cancel) } },
            )
        }
    }
}
