@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.lesson.ai

import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lesson.data.SubjectEntity
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonIconButton
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LessonTextField
import app.lesson.ui.LocalLessonReducedMotion
import app.lesson.ui.LocalWords
import app.lesson.ui.Words
import kotlinx.coroutines.delay
import java.io.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.UUID

private const val SMART_MANUAL_TASK_LENGTH = 2_000
private const val SMART_UNASSIGNED_SUBJECT = "subject:unassigned"
private const val SMART_TASK_PREVIEW_SIZE = 5

internal data class SmartPlanDraft(
    val order: List<String> = emptyList(),
    val subjectSelection: Map<String, Boolean> = emptyMap(),
    val taskSelection: Map<String, Boolean> = emptyMap(),
    val minutes: Map<String, Int> = emptyMap(),
    val taskOrder: Map<String, List<String>> = emptyMap(),
    val addedSubjects: List<SmartDraftSubject> = emptyList(),
    val manualTasks: List<SmartDraftHomework> = emptyList(),
    val breaks: List<String> = emptyList(),
) : Serializable

internal data class SmartDraftSubject(val key: String, val name: String, val subjectId: Long?) : Serializable

internal data class SmartDraftHomework(val id: String, val subjectKey: String, val text: String) : Serializable

internal data class SmartPlanTask(
    val step: SmartStep,
    val selected: Boolean,
    val note: String? = null,
    val subjectOnly: Boolean = false,
)

internal sealed interface SmartPlanEntry {
    val key: String
    val duration: Int

    data class Subject(
        override val key: String,
        val name: String,
        val subjectId: Long?,
        val selected: Boolean,
        val tasks: List<SmartPlanTask>,
        override val duration: Int,
    ) : SmartPlanEntry

    data class Break(override val key: String, override val duration: Int) : SmartPlanEntry
}

internal data class SmartPlanEditor(
    val entries: List<SmartPlanEntry>,
    val plan: SmartPlan?,
    val studyMinutes: Int,
    val breakMinutes: Int,
    val stepCount: Int,
) {
    val totalMinutes get() = studyMinutes + breakMinutes
    val subjects get() = entries.filterIsInstance<SmartPlanEntry.Subject>()
}

internal fun buildSmartPlanEditor(state: SmartTodayState, draft: SmartPlanDraft, unassignedName: String): SmartPlanEditor {
    val base = state.plan
    val proposed = base?.steps.orEmpty()
    val candidates = (state.catalog + state.candidates).distinctBy(SmartCandidate::id)
    val byId = candidates.associateBy(SmartCandidate::id)
    val subjectNames = state.subjects.associate { it.id to it.name }
    val prioritizedCandidates = (proposed.mapNotNull { byId[it.targetId] } + candidates).distinctBy(SmartCandidate::id)
    val proposalsByTarget = proposed.associateBy(SmartStep::targetId)
    val candidatesBySubject = prioritizedCandidates.groupBy { smartSubjectKey(it.subjectId) }
    val addedByKey = draft.addedSubjects.associateBy(SmartDraftSubject::key)
    val manualBySubject = draft.manualTasks.groupBy(SmartDraftHomework::subjectKey)
    val subjects = (candidatesBySubject.keys + addedByKey.keys).map { key ->
        val available = candidatesBySubject[key].orEmpty()
        val added = addedByKey[key]
        val subjectId = available.firstOrNull()?.subjectId ?: added?.subjectId?.takeIf(subjectNames::containsKey)
        val name = subjectId?.let(subjectNames::get) ?: available.firstOrNull()?.subjectName ?: added?.name ?: unassignedName
        val hasProposal = available.any { it.id in proposalsByTarget }
        val selected = draft.subjectSelection[key] ?: (hasProposal || added != null)
        val fallback = available.firstOrNull { it.kind == SmartKind.HOMEWORK } ?: available.firstOrNull()
        val tasks = available.map { candidate ->
            val proposedStep = proposalsByTarget[candidate.id]
            val step = (proposedStep ?: SmartStep(candidate.id, maxOf(5, candidate.minMinutes), "")).copy(
                title = candidate.title,
                subjectId = subjectId,
                subjectName = name,
                kind = candidate.kind,
            )
            SmartPlanTask(
                step,
                draft.taskSelection[candidate.id] ?: (proposedStep != null || (!hasProposal && candidate == fallback)),
                candidate.detail.takeIf(String::isNotBlank),
            )
        } + manualBySubject[key].orEmpty().map { homework ->
            SmartPlanTask(
                SmartStep(homework.id, 10, "", subjectId = subjectId, title = homework.text.take(180),
                    kind = SmartKind.MANUAL, detail = homework.text, subjectName = name),
                draft.taskSelection[homework.id] ?: true,
            )
        }
        val orderedTasks = if (tasks.isEmpty()) {
            listOf(SmartPlanTask(SmartStep("manual:study:$key", 15, "", subjectId = subjectId, title = name,
                kind = SmartKind.MANUAL, subjectName = name), selected = true, subjectOnly = true))
        } else tasks.inSavedOrder(draft.taskOrder[key].orEmpty()) { it.step.targetId }
        val selectedTasks = orderedTasks.filter { it.selected }
        val duration = if (selectedTasks.isEmpty()) 0 else {
            draft.minutes[key]?.coerceAtLeast(selectedTasks.size)
                ?: selectedTasks.sumOf { it.step.plannedMinutes }.coerceAtMost(SmartTodayRules.MAX_STEP_MINUTES)
        }
        SmartPlanEntry.Subject(key, name, subjectId, selected, orderedTasks, duration)
    }
    val breaks = draft.breaks.map { SmartPlanEntry.Break(it, draft.minutes[it] ?: 5) }
    val entries = (subjects + breaks).inSavedOrder(draft.order, SmartPlanEntry::key)
    val steps = entries.flatMap { entry ->
        when (entry) {
            is SmartPlanEntry.Break -> listOf(SmartStep(entry.key, entry.duration, "", kind = SmartKind.BREAK))
            is SmartPlanEntry.Subject -> if (entry.selected) entry.plannedSteps() else emptyList()
        }
    }
    val breakMinutes = breaks.sumOf(SmartPlanEntry.Break::duration)
    val total = steps.sumOf(SmartStep::minutes)
    val studyMinutes = total - breakMinutes
    val plan = if (studyMinutes > 0 && steps.size <= SmartTodayRules.MAX_STEPS && total <= SmartTodayRules.MAX_PLAN_MINUTES) {
        val suggestion = base?.takeIf { steps.any { it.targetId in proposalsByTarget } }
        SmartPlan(suggestion?.reason.orEmpty(), steps, suggestion?.isAi == true, total, suggestion?.fingerprint.orEmpty())
    } else null
    return SmartPlanEditor(entries, plan, studyMinutes, breakMinutes, steps.size)
}

private fun SmartPlanEntry.Subject.plannedSteps(): List<SmartStep> {
    val selectedTasks = tasks.filter { it.selected }
    val weights = selectedTasks.map { (it.step.plannedMinutes - 1).coerceAtLeast(0) }
    val weightTotal = weights.sum()
    val remaining = duration - selectedTasks.size
    var weightSoFar = 0
    var assigned = 0
    return selectedTasks.mapIndexed { index, task ->
        weightSoFar += weights[index]
        val target = if (weightTotal == 0) remaining * (index + 1) / selectedTasks.size
        else remaining * weightSoFar / weightTotal
        val minutes = 1 + target - assigned
        assigned = target
        task.step.copy(minutes = minutes, adjustedMinutes = null)
    }
}

private fun smartSubjectKey(id: Long?) = id?.let { "subject:$it" } ?: SMART_UNASSIGNED_SUBJECT

private fun <T> List<T>.inSavedOrder(order: List<String>, keyOf: (T) -> String): List<T> {
    if (order.isEmpty()) return this
    val byKey = associateBy(keyOf)
    val savedKeys = order.toSet()
    return order.mapNotNull(byKey::get) + filterNot { keyOf(it) in savedKeys }
}

private fun List<String>.move(from: Int, offset: Int): List<String> = toMutableList().apply {
    val item = removeAt(from)
    add(from + offset, item)
}

internal fun LazyListScope.smartTodayPlanRows(
    editor: SmartPlanEditor,
    state: SmartTodayState,
    draft: SmartPlanDraft,
    onDraft: (SmartPlanDraft) -> Unit,
) {
    val entryOrder = editor.entries.map(SmartPlanEntry::key)
    item(key = "smart-plan-actions") {
        val words = LocalWords.current
        var addingSubject by rememberSaveable { mutableStateOf(false) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LessonOutlinedButton(
                onClick = { addingSubject = true },
                modifier = Modifier.testTag("smart-today-add-subject"),
                enabled = state.ready && draft.addedSubjects.size < SmartTodayRules.MAX_STEPS,
            ) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                Text(words.smartAddSubject(), Modifier.padding(start = 6.dp))
            }
            LessonOutlinedButton(
                onClick = {
                    val id = "break:${UUID.randomUUID()}"
                    val included = editor.entries.filter { entry ->
                        entry is SmartPlanEntry.Break || entry is SmartPlanEntry.Subject && entry.selected && entry.duration > 0
                    }
                    val gap = included.zipWithNext().firstOrNull { (before, after) ->
                        before is SmartPlanEntry.Subject && after is SmartPlanEntry.Subject
                    }?.first ?: included.lastOrNull()
                    val insertion = gap?.let { entryOrder.indexOf(it.key) + 1 } ?: 0
                    val order = entryOrder.toMutableList().apply { add(insertion, id) }
                    onDraft(draft.copy(order = order, breaks = draft.breaks + id))
                },
                modifier = Modifier.testTag("smart-today-add-break"),
                enabled = state.ready && editor.studyMinutes > 0 && editor.stepCount < SmartTodayRules.MAX_STEPS &&
                    draft.breaks.size < SmartTodayRules.MAX_STEPS,
            ) {
                Icon(Icons.Outlined.Timer, null, Modifier.size(18.dp))
                Text(words.t("Add break", "Добавить перерыв", "Adaugă o pauză"), Modifier.padding(start = 6.dp))
            }
        }
        if (addingSubject) {
            val available = state.subjects.filterNot { subject -> editor.subjects.any { it.subjectId == subject.id } }
            SmartAddSubjectDialog(available, onDismiss = { addingSubject = false }) { selected, text ->
                val record = selected ?: state.subjects.firstOrNull { it.name.equals(text, ignoreCase = true) }
                val existing = editor.subjects.firstOrNull { group ->
                    if (record != null) group.subjectId == record.id else group.name.equals(text, ignoreCase = true)
                }
                val key = existing?.key ?: record?.let { smartSubjectKey(it.id) } ?: "subject:manual:${UUID.randomUUID()}"
                val added = if (existing != null) draft.addedSubjects
                else draft.addedSubjects + SmartDraftSubject(key, record?.name ?: text, record?.id)
                onDraft(draft.copy(addedSubjects = added, subjectSelection = draft.subjectSelection + (key to true)))
                addingSubject = false
            }
        }
    }
    itemsIndexed(editor.entries, key = { _, entry -> "smart-plan-entry-${entry.key}" }) { index, entry ->
        val rowMotion = if (LocalLessonReducedMotion.current) Modifier else Modifier.animateItem(
            fadeInSpec = tween(140), placementSpec = tween(260), fadeOutSpec = tween(120),
        )
        val onMove = { offset: Int -> onDraft(draft.copy(order = entryOrder.move(index, offset))) }
        when (entry) {
            is SmartPlanEntry.Subject -> SmartPlanSubjectRow(
                entry, draft, onDraft, index > 0, index < editor.entries.lastIndex, onMove, rowMotion,
            )
            is SmartPlanEntry.Break -> SmartPlanBreakRow(
                entry, draft, onDraft, index > 0, index < editor.entries.lastIndex, onMove, rowMotion,
            )
        }
    }
}

@Composable
private fun SmartPlanSubjectRow(
    subject: SmartPlanEntry.Subject,
    draft: SmartPlanDraft,
    onDraft: (SmartPlanDraft) -> Unit,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
    modifier: Modifier,
) {
    val words = LocalWords.current
    var editingMinutes by rememberSaveable { mutableStateOf(false) }
    var addingHomework by rememberSaveable { mutableStateOf(false) }
    var allTasksVisible by rememberSaveable { mutableStateOf(false) }
    val includedTasks = subject.tasks.count { it.selected }
    SmartPanel(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < (292 * LocalDensity.current.fontScale).dp
            val canEditMinutes = subject.selected && includedTasks > 0
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            .testTag("smart-today-subject-${subject.key}")
                            .toggleable(subject.selected, role = Role.Checkbox) { checked ->
                                onDraft(draft.copy(subjectSelection = draft.subjectSelection + (subject.key to checked)))
                            },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = subject.selected, onCheckedChange = null)
                        Text(
                            subject.name,
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (!compact && canEditMinutes) SmartPlanSubjectTime(subject, onClick = { editingMinutes = true })
                    if (canMoveUp || canMoveDown) SmartPlanMoveMenu(subject.name, canMoveUp, canMoveDown, onMove)
                }
                if (compact && canEditMinutes) SmartPlanSubjectTime(
                    subject,
                    onClick = { editingMinutes = true },
                    modifier = Modifier.align(Alignment.End),
                )
            }
        }
        if (subject.selected) {
            val actualTasks = subject.tasks.filterNot { it.subjectOnly }
            val taskOrder = actualTasks.map { it.step.targetId }
            val hiddenTasks = actualTasks.drop(SMART_TASK_PREVIEW_SIZE).count { !it.selected }
            val displayed = actualTasks.withIndex().filter { (index, task) ->
                allTasksVisible || index < SMART_TASK_PREVIEW_SIZE || task.selected
            }
            displayed.forEach { (index, task) ->
                val id = task.step.targetId
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("smart-today-task-$id")
                            .toggleable(task.selected, role = Role.Checkbox) { selected ->
                                onDraft(draft.copy(taskSelection = draft.taskSelection + (id to selected),
                                    subjectSelection = draft.subjectSelection + (subject.key to true)))
                            },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = task.selected, onCheckedChange = null)
                        Column(Modifier.padding(vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(task.step.title.orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 3,
                                overflow = TextOverflow.Ellipsis)
                            val note = listOfNotNull(task.step.kind?.let(words::smartActivity), task.note)
                                .joinToString(" · ")
                            Text(note, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val goal = task.step.goal
                            if (task.selected && goal.isNotBlank() &&
                                !goal.equals(task.step.title, ignoreCase = true) && !goal.equals(task.note, ignoreCase = true)
                            ) SmartDetail(goal, maxLines = 2)
                        }
                    }
                    if (taskOrder.size > 1) SmartPlanMoveMenu(task.step.title.orEmpty(), index > 0, index < taskOrder.lastIndex, { offset ->
                        onDraft(draft.copy(taskOrder = draft.taskOrder + (subject.key to taskOrder.move(index, offset))))
                    })
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LessonTextButton(
                    onClick = { addingHomework = true },
                    modifier = Modifier.testTag("smart-today-add-homework-${subject.key}"),
                    enabled = draft.manualTasks.size < SmartTodayRules.MAX_STEPS,
                ) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Text(words.smartAddHomework(), Modifier.padding(start = 6.dp))
                }
                if (hiddenTasks > 0) LessonTextButton(onClick = { allTasksVisible = !allTasksVisible }) {
                    Text(if (allTasksVisible) words.t("Fewer tasks", "Меньше заданий", "Mai puține sarcini")
                        else words.t("More tasks ($hiddenTasks)", "Другие задания ($hiddenTasks)", "Mai multe sarcini ($hiddenTasks)"))
                }
            }
        }
    }
    if (editingMinutes) SmartMinutesDialog(
        words.smartEditSubjectTime(subject.name), subject.duration.toString(), includedTasks..SmartTodayRules.MAX_STEP_MINUTES,
        onDismiss = { editingMinutes = false },
    ) { minutes ->
        onDraft(draft.copy(minutes = draft.minutes + (subject.key to minutes),
            subjectSelection = draft.subjectSelection + (subject.key to true)))
        editingMinutes = false
    }
    if (addingHomework) SmartAddHomeworkDialog(subject.name, onDismiss = { addingHomework = false }) { text ->
        val homework = SmartDraftHomework("manual:${UUID.randomUUID()}", subject.key, text)
        onDraft(draft.copy(manualTasks = draft.manualTasks + homework,
            subjectSelection = draft.subjectSelection + (subject.key to true)))
        addingHomework = false
    }
}

@Composable
private fun SmartPlanSubjectTime(subject: SmartPlanEntry.Subject, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val words = LocalWords.current
    val time = words.smartMinutes(subject.duration)
    LessonTextButton(
        onClick = onClick,
        modifier = modifier.testTag("smart-today-subject-minutes-${subject.key}").semantics {
            contentDescription = "${words.smartEditSubjectTime(subject.name)}, $time"
        },
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) { Text(time) }
}

@Composable
private fun SmartPlanBreakRow(
    entry: SmartPlanEntry.Break,
    draft: SmartPlanDraft,
    onDraft: (SmartPlanDraft) -> Unit,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
    modifier: Modifier,
) {
    val words = LocalWords.current
    val label = words.t("Break", "Перерыв", "Pauză")
    var editing by rememberSaveable { mutableStateOf(false) }
    SmartPanel(modifier.testTag("smart-today-plan-break")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Timer, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f)) { SmartHeading(label) }
            LessonTextButton(
                onClick = { editing = true },
                modifier = Modifier.testTag("smart-today-break-minutes-${entry.key}").semantics {
                    contentDescription = words.t("Edit break time", "Изменить время перерыва", "Editează durata pauzei")
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            ) { Text(words.smartMinutes(entry.duration)) }
            SmartPlanMoveMenu(label, canMoveUp, canMoveDown, onMove, onRemove = {
                onDraft(draft.copy(order = draft.order - entry.key, breaks = draft.breaks - entry.key,
                    minutes = draft.minutes - entry.key))
            })
        }
    }
    if (editing) SmartMinutesDialog(label, entry.duration.toString(), 1..60, { editing = false }) { minutes ->
        onDraft(draft.copy(minutes = draft.minutes + (entry.key to minutes)))
        editing = false
    }
}

@Composable
private fun SmartPlanMoveMenu(name: String, canMoveUp: Boolean, canMoveDown: Boolean, onMove: (Int) -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    val words = LocalWords.current
    var expanded by remember { mutableStateOf(false) }
    Box {
        LessonIconButton(onClick = { expanded = true }) {
            Icon(Icons.Outlined.MoreVert, words.t("Options for $name", "Действия: $name", "Opțiuni pentru $name"))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(words.t("Move up", "Переместить выше", "Mută mai sus")) },
                enabled = canMoveUp,
                onClick = { expanded = false; onMove(-1) },
            )
            DropdownMenuItem(
                text = { Text(words.t("Move down", "Переместить ниже", "Mută mai jos")) },
                enabled = canMoveDown,
                onClick = { expanded = false; onMove(1) },
            )
            if (onRemove != null) DropdownMenuItem(
                text = { Text(words.t("Remove break", "Убрать перерыв", "Elimină pauza")) },
                onClick = { expanded = false; onRemove() },
            )
        }
    }
}

@Composable
private fun SmartAddSubjectDialog(available: List<SubjectEntity>, onDismiss: () -> Unit,
    onAdd: (SubjectEntity?, String) -> Unit,
) {
    val words = LocalWords.current
    var subjectId by rememberSaveable { mutableStateOf<Long?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val selected = available.firstOrNull { it.id == subjectId }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(words.smartAddSubject()) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (available.isNotEmpty()) Box {
                    LessonOutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(selected?.name ?: words.t("Choose a subject", "Выбрать предмет", "Alege o disciplină"),
                            Modifier.weight(1f))
                        Icon(Icons.Outlined.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        available.forEach { subject ->
                            DropdownMenuItem(text = { Text(subject.name) }, onClick = {
                                subjectId = subject.id
                                text = ""
                                menu = false
                            })
                        }
                    }
                }
                LessonTextField(
                    text, { text = it.take(200); subjectId = null },
                    modifier = Modifier.fillMaxWidth().testTag("smart-today-new-subject-name"),
                    label = { Text(words.t("New subject name", "Название нового предмета", "Numele disciplinei noi")) },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            LessonTextButton(onClick = { onAdd(selected, text.trim()) }, enabled = selected != null || text.isNotBlank(),
                modifier = Modifier.testTag("smart-today-save-subject")) { Text(words.add) }
        },
        dismissButton = { LessonTextButton(onDismiss) { Text(words.cancel) } },
    )
}

@Composable
private fun SmartAddHomeworkDialog(subjectName: String, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    val words = LocalWords.current
    var text by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(words.smartAddHomework()) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SmartDetail(subjectName)
                LessonTextField(text, { text = it.take(SMART_MANUAL_TASK_LENGTH) },
                    modifier = Modifier.fillMaxWidth().testTag("smart-today-manual-homework"),
                    label = { Text(words.homework) }, minLines = 3, maxLines = 8)
            }
        },
        confirmButton = {
            LessonTextButton(onClick = { onAdd(text.trim()) }, enabled = text.isNotBlank(),
                modifier = Modifier.testTag("smart-today-save-homework")) {
                Text(words.t("Add to session", "Добавить в сессию", "Adaugă la sesiune"))
            }
        },
        dismissButton = { LessonTextButton(onDismiss) { Text(words.cancel) } },
    )
}

@Composable
internal fun SmartPlanSummary(editor: SmartPlanEditor, ready: Boolean, freeMinutes: Int?, onStart: (SmartPlan) -> Unit) {
    val words = LocalWords.current
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(60_000L - value % 60_000L)
            value = System.currentTimeMillis()
        }
    }
    val formatter = remember(words.language) {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.forLanguageTag(words.language))
    }
    val finish = remember(now, editor.totalMinutes, formatter) {
        Instant.ofEpochMilli(now).plusSeconds(editor.totalMinutes * 60L).atZone(ZoneId.systemDefault()).format(formatter)
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(Modifier.fillMaxWidth().testTag("smart-today-plan-total"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val total = words.smartMinutes(editor.totalMinutes)
                    Text(words.t("Total $total", "Всего $total", "Total $total"),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall)
                    if (editor.studyMinutes > 0) Text(
                        words.t("Ends around $finish", "Окончание около $finish", "Se termină în jurul orei $finish"),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("smart-today-plan-end"),
                    )
                }
                if (editor.breakMinutes > 0) {
                    val study = words.smartMinutes(editor.studyMinutes)
                    val breaks = words.smartMinutes(editor.breakMinutes)
                    SmartDetail(words.t("Study $study · Breaks $breaks", "Подготовка $study · Перерывы $breaks", "Studiu $study · Pauze $breaks"))
                }
                if (editor.stepCount > SmartTodayRules.MAX_STEPS || editor.totalMinutes > SmartTodayRules.MAX_PLAN_MINUTES) {
                    SmartDetail(words.t("Keep the plan within 40 steps and 10 hours.",
                        "План может содержать до 40 шагов и занимать до 10 часов.", "Planul poate avea cel mult 40 de pași și 10 ore."))
                } else if (freeMinutes != null && editor.totalMinutes > freeMinutes) {
                    SmartDetail(words.t("This plan exceeds your available time.", "План дольше доступного времени.",
                        "Planul depășește timpul disponibil."))
                }
                LessonButton(onClick = { editor.plan?.let(onStart) }, enabled = ready && editor.plan != null,
                    modifier = Modifier.fillMaxWidth().testTag("smart-today-start")) {
                    Text(words.t("Start preparing", "Начать подготовку", "Începe pregătirea"))
                }
            }
        }
    }
}

private fun Words.smartAddSubject() = t("Add subject", "Добавить предмет", "Adaugă o disciplină")

private fun Words.smartAddHomework() = t("Add homework", "Добавить домашнее задание", "Adaugă o temă")

private fun Words.smartEditSubjectTime(name: String) = t("Time for $name", "Время на предмет «$name»", "Timp pentru $name")
