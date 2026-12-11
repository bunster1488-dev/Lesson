@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.lesson.alarmless

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import java.util.UUID
import kotlinx.coroutines.launch

@Composable
fun AlarmLessToolCard(
    call: AlarmToolCall,
    onResult: (String) -> Unit = {},
    onCancel: () -> Unit = {},
    persistedResult: String? = null,
    proposalKey: String? = null,
) {
    val w = AlarmWords(LocalWords.current)
    val context = LocalContext.current
    val store = remember(context) { AlarmLessStore.get(context) }
    val alarms by store.alarms.collectAsStateWithLifecycle(emptyList())
    val decks by store.decks.collectAsStateWithLifecycle(emptyList())
    val subjects by store.subjects.collectAsStateWithLifecycle(emptyList())
    val links by store.deckSubjects.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var localResult by rememberSaveable(proposalKey) { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmBusy by remember { mutableStateOf(false) }
    var editorOpen by remember { mutableStateOf(false) }
    var resolved by remember { mutableStateOf<AlarmToolTarget?>(null) }
    var checked by remember { mutableStateOf(false) }
    val createId = remember(proposalKey, call) {
        proposalKey?.let { UUID.nameUUIDFromBytes("AlarmLess:$it".toByteArray(Charsets.UTF_8)).toString() }
            ?: (call as? AlarmToolCall.ProposeAlarm)?.alarm?.id
    }
    LaunchedEffect(call, createId) {
        checked = false
        resolved = runCatching { resolve(store, call, createId) }.getOrNull()
        checked = true
    }
    val result = persistedResult ?: localResult
    val selected = resolved
    fun complete(text: String) {
        localResult = text
        onResult(text)
    }
    fun changeResult(change: AlarmChange): String? {
        if (change.status in setOf(AlarmChangeStatus.INVALID, AlarmChangeStatus.CONFLICT)) return w.change(change.status)
        val value = change.alarm ?: return w.unavailable
        val time = change.next?.let { shownDate(it, w) } ?: shownTime(value.minuteOfDay)
        complete("${w.change(change.status)} · ${value.title.ifBlank { w.alarm }} · $time")
        return null
    }
    val title = when (call) {
        AlarmToolCall.ListAlarms -> "AlarmLess"
        is AlarmToolCall.ProposeAlarm -> w.t("Proposed alarm", "Предложение будильника", "Alarmă propusă")
        is AlarmToolCall.UpdateAlarm, is AlarmToolCall.ConfigureAlarmLearningMode -> w.t("Change alarm", "Изменить будильник", "Modifică alarma")
        is AlarmToolCall.EnableAlarm -> w.t("Enable alarm", "Включить будильник", "Activează alarma")
        is AlarmToolCall.DisableAlarm -> w.t("Disable alarm", "Выключить будильник", "Dezactivează alarma")
        is AlarmToolCall.ProposeDeleteAlarm -> w.t("Delete alarm", "Удалить будильник", "Șterge alarma")
        is AlarmToolCall.SnoozeAlarm -> w.snooze
    }
    Card(Modifier.fillMaxWidth().testTag("alarmless-proposal"), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Alarm, null, tint = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleMedium)
            when {
                result != null -> Text(result)
                call == AlarmToolCall.ListAlarms -> {
                    if (alarms.isEmpty()) Text(w.t("No alarms yet", "Пока нет будильников", "Nu există încă alarme"))
                    alarms.take(20).forEach { alarm ->
                        val state = if (alarm.enabled) w.t("On", "Вкл.", "Activă") else w.t("Off", "Выкл.", "Inactivă")
                        Text("${shownTime(alarm.minuteOfDay)} · ${alarm.title.ifBlank { w.mode(alarm.mode) }} · ${w.dates(alarm)} · $state")
                    }
                }
                selected?.alreadySaved == true -> Text("${w.change(AlarmChangeStatus.SAVED)} · ${selected.alarm.title.ifBlank { w.alarm }} · ${shownTime(selected.alarm.minuteOfDay)}")
                selected != null -> {
                    val alarm = selected.alarm
                    Text(shownTime(alarm.minuteOfDay), style = MaterialTheme.typography.displaySmall)
                    Text(alarm.title.ifBlank { w.alarm }, style = MaterialTheme.typography.titleMedium)
                    Text("${w.dates(alarm)} · ${w.mode(alarm.mode)}")
                    if (alarm.mode == AlarmMode.CARDS.name) {
                        val deck = if (alarm.deckId == null) w.allDecks else decks.firstOrNull { it.id == alarm.deckId }?.name
                            ?: w.t("Deck unavailable", "Колода недоступна", "Pachet indisponibil")
                        Text("$deck · ${w.t("${alarm.cardCount} cards", "Карточек: ${alarm.cardCount}", "${alarm.cardCount} carduri")}")
                    }
                    if (call is AlarmToolCall.SnoozeAlarm) {
                        Text(w.t("${alarm.snoozeMinutes} min", "${alarm.snoozeMinutes} мин", "${alarm.snoozeMinutes} min"))
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        LessonButton(onClick = {
                            confirmBusy = true
                            scope.launch {
                                error = runCatching {
                                    when (call) {
                                        AlarmToolCall.ListAlarms -> null
                                        is AlarmToolCall.ProposeAlarm, is AlarmToolCall.UpdateAlarm, is AlarmToolCall.ConfigureAlarmLearningMode ->
                                            changeResult(store.save(alarm, selected.revision))
                                        is AlarmToolCall.EnableAlarm -> changeResult(store.setEnabled(call.alarmId, call.revision, true))
                                        is AlarmToolCall.DisableAlarm -> if (store.setEnabled(call.alarmId, call.revision, false).status == AlarmChangeStatus.SAVED) {
                                            complete(w.t("Alarm disabled", "Будильник выключен", "Alarmă dezactivată")); null
                                        } else w.unavailable
                                        is AlarmToolCall.ProposeDeleteAlarm -> if (store.delete(call.alarmId, call.revision)) {
                                            complete(w.t("Alarm deleted", "Будильник удалён", "Alarmă ștearsă")); null
                                        } else w.unavailable
                                        is AlarmToolCall.SnoozeAlarm -> if (store.snooze(call.alarmId, call.occurrenceId)) {
                                            complete(w.t("Alarm snoozed for ${alarm.snoozeMinutes} min", "Будильник отложен на ${alarm.snoozeMinutes} мин", "Alarmă amânată cu ${alarm.snoozeMinutes} min")); null
                                        } else w.unavailable
                                    }
                                }.getOrElse { w.unavailable }
                                confirmBusy = false
                            }
                        }, enabled = !confirmBusy, modifier = Modifier.testTag("alarmless-confirm")) { Text(w.confirm) }
                        if (selected.editable) LessonTextButton(onClick = { editorOpen = true }, enabled = !confirmBusy) { Text(w.edit) }
                        LessonTextButton(onClick = {
                            localResult = w.t("Alarm action cancelled", "Действие с будильником отменено", "Acțiune pentru alarmă anulată")
                            onCancel()
                        }, enabled = !confirmBusy, modifier = Modifier.testTag("alarmless-cancel")) { Text(w.cancel) }
                    }
                }
                checked -> Text(w.unavailable)
            }
        }
    }
    if (editorOpen && selected?.editable == true) {
        AlarmEditor(selected.alarm, decks, subjects, links, onDismiss = { editorOpen = false }, saveLabel = w.confirm) { value ->
            changeResult(store.save(value, selected.revision)).also { if (it == null) editorOpen = false }
        }
    }
}

private data class AlarmToolTarget(
    val alarm: AlarmLessEntity,
    val revision: Long? = null,
    val editable: Boolean = false,
    val alreadySaved: Boolean = false,
)

private suspend fun resolve(store: AlarmLessStore, call: AlarmToolCall, createId: String?): AlarmToolTarget? {
    suspend fun existing(id: String, revision: Long) = store.alarm(id)?.takeIf { it.revision == revision }
    return when (call) {
        AlarmToolCall.ListAlarms -> null
        is AlarmToolCall.ProposeAlarm -> {
            val id = createId ?: call.alarm.id
            val existing = store.alarm(id)
            if (existing != null) AlarmToolTarget(existing, alreadySaved = true)
            else AlarmToolTarget(call.alarm.copy(id = id), editable = true)
        }
        is AlarmToolCall.UpdateAlarm -> existing(call.alarmId, call.revision)?.let { AlarmToolTarget(call.patch.apply(it), it.revision, editable = true) }
        is AlarmToolCall.ConfigureAlarmLearningMode -> existing(call.alarmId, call.revision)?.let { AlarmToolTarget(call.patch.apply(it), it.revision, editable = true) }
        is AlarmToolCall.EnableAlarm -> existing(call.alarmId, call.revision)?.let { AlarmToolTarget(it, it.revision) }
        is AlarmToolCall.DisableAlarm -> existing(call.alarmId, call.revision)?.let { AlarmToolTarget(it, it.revision) }
        is AlarmToolCall.ProposeDeleteAlarm -> existing(call.alarmId, call.revision)?.let { AlarmToolTarget(it, it.revision) }
        is AlarmToolCall.SnoozeAlarm -> store.activeAlarms().firstOrNull { it.id == call.occurrenceId && it.alarmId == call.alarmId }
            ?.let { store.alarm(it.alarmId)?.let { alarm -> AlarmToolTarget(alarm) } }
    }
}
