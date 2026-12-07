@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.lesson.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lesson.MainActivity
import app.lesson.alarmless.AlarmLessToolCard
import app.lesson.alarmless.AlarmToolCodec
import app.lesson.data.LessonDatabase
import app.lesson.lessupdate.LessUpdateStore
import app.lesson.lessupdate.ReminderEditor
import app.lesson.lessupdate.StudyReminder
import app.lesson.lessupdate.label
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

@Composable
internal fun LessonChatActionCard(chatId: String, turn: ChatTurn, store: LessonChatStore) {
    val raw = turn.scheduleProposal ?: return
    val proposal = remember(raw) { runCatching { JSONObject(raw) }.getOrNull() } ?: return
    if (proposal.optString("module") == LessonChatAppActions.MODULE) {
        LessonChatAppActionCard(chatId, turn, store, proposal)
        return
    }
    val context = LocalContext.current
    val w = LocalWords.current
    val actionId = remember(chatId, turn.id) { UUID.nameUUIDFromBytes("$chatId:${turn.id}".toByteArray()).toString() }
    val scope = rememberCoroutineScope()
    var status by remember(actionId, turn.scheduleOutcome) { mutableStateOf(turn.scheduleOutcome) }
    var busy by remember(actionId) { mutableStateOf(false) }
    var error by remember(actionId) { mutableStateOf(false) }

    suspend fun persist(value: String) {
        store.saveScheduleOutcome(chatId, turn.id, value)
        status = value
    }
    fun execute(action: suspend () -> String) {
        if (busy || status != null) return
        busy = true
        error = false
        scope.launch {
            try {
                persist(action())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = true
            } finally {
                busy = false
            }
        }
    }
    val cancelled = status == "cancelled"
    if (cancelled) {
        Card(Modifier.fillMaxWidth()) {
            Text(w.t("Proposal cancelled", "Предложение отменено", "Propunere anulată"),
                Modifier.padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite })
        }
        return
    }

    if (proposal.optString("module") == "ALARM") {
        val call = remember(proposal) { proposal.optJSONObject("tool")?.let(AlarmToolCodec::decode) } ?: return
        AlarmLessToolCard(call, onResult = { result -> execute { result } },
            onCancel = { execute { "cancelled" } }, persistedResult = status, proposalKey = actionId)
        if (error) Text(w.error, color = MaterialTheme.colorScheme.error)
        return
    }

    val updates = remember(context) { LessUpdateStore.get(context) }
    val dao = remember(context) { LessonDatabase.get(context).lessCardsDao() }
    val decks by remember(dao) { dao.observeDecks() }.collectAsStateWithLifecycle(emptyList())
    val reminders by updates.reminders.collectAsStateWithLifecycle()
    val operation = proposal.optString("op")
    val targetId = proposal.optString("id")
    val target = reminders.firstOrNull { it.id == targetId }
    val updateMatches = operation != "UPDATE" || LessonChatScheduling.matchesReminderUpdate(proposal, target)
    val rotation = proposal.optString("module") == "LIVE"
    var edited by remember(proposal) { mutableStateOf<StudyReminder?>(null) }
    var editing by remember(proposal) { mutableStateOf(false) }
    var editingRotation by remember(proposal) { mutableStateOf(false) }
    var override by remember(proposal) { mutableStateOf<RotationProposal?>(null) }
    var dataReady by remember(proposal) { mutableStateOf(false) }
    LaunchedEffect(updates) {
        try {
            withContext(Dispatchers.IO) { updates.initialize() }
            dataReady = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = true
        }
    }
    val reminder = edited ?: if (operation == "CREATE" || operation == "UPDATE") {
        remember(proposal, target) {
            runCatching {
                LessonChatScheduling.reminder(proposal, if (operation == "CREATE") actionId else targetId)
                    .let { candidate ->
                        if (target == null) candidate else candidate.copy(
                            enabled = target.enabled,
                            shareWithWear = if (proposal.has("wearDelivery")) candidate.shareWithWear else target.shareWithWear,
                        )
                    }
            }.getOrNull()
        }
    } else target
    val review = override ?: if (rotation) remember(proposal) {
        RotationProposal(proposal.getLong("deckId"), proposal.getInt("interval"), proposal.getInt("duration"),
            proposal.getBoolean("questionFirst"))
    } else null
    val reason = proposal.optString("reason")
    val title = when {
        review != null -> w.t("LessCards review", "Повторение LessCards", "Recapitulare LessCards")
        reminder != null -> reminder.title
        operation == "LIST" -> "LessUpdate"
        else -> w.t("Reminder unavailable", "Напоминание недоступно", "Memento indisponibil")
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (status != null) {
                val outcome = when {
                    status == "live" -> w.t("Review started", "Повторение началось", "Recapitularea a pornit")
                    status == "deleted" -> w.t("Reminder deleted", "Напоминание удалено", "Mementoul a fost șters")
                    operation == "DISABLE" -> w.t("Reminder disabled", "Напоминание отключено", "Mementoul a fost dezactivat")
                    operation == "ENABLE" -> w.t("Reminder enabled", "Напоминание включено", "Mementoul a fost activat")
                    else -> w.t("Reminder saved", "Напоминание сохранено", "Mementoul a fost salvat")
                }
                Text(outcome, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                status?.removePrefix("reminder:")?.takeIf { status?.startsWith("reminder:") == true }?.let { id ->
                    LessonTextButton(onClick = { openReminder(context, id) }) {
                        Text(w.t("Open in LessUpdate", "Открыть в LessUpdate", "Deschide în LessUpdate"))
                    }
                }
                return@Column
            }
            if (operation == "LIST") {
                reminders.sortedBy { it.time }.take(15).forEach { item ->
                    Text("${item.title} · ${item.time}")
                }
                if (dataReady && reminders.isEmpty()) Text(w.t("No reminders", "Напоминаний нет", "Fără mementouri"))
                return@Column
            }
            reminder?.let { item ->
                Text("${item.date} · ${item.time} · ${item.kind.label(w)}")
                if (item.days != 0) {
                    Text(java.time.DayOfWeek.entries.filter { item.days and (1 shl (it.value - 1)) != 0 }
                        .joinToString(" · ") { it.getDisplayName(java.time.format.TextStyle.SHORT, w.locale) })
                }
                Text(if (item.shareWithWear) w.t("Shared with Wear", "Доступно на браслете", "Partajat cu Wear")
                    else w.t("Phone only", "Только на телефоне", "Doar pe telefon"))
                if (item.details.isNotBlank()) Text(item.details)
                decks.firstOrNull { it.id == item.deckId }?.let { Text(it.name) }
            }
            if (review != null) {
                Text(decks.firstOrNull { it.id == review.deckId }?.name
                    ?: w.t("Deck unavailable", "Колода недоступна", "Set indisponibil"))
                Text(w.t("Every ${review.interval} min, for ${review.duration} min",
                    "Каждые ${review.interval} мин, всего ${review.duration} мин",
                    "La ${review.interval} min, timp de ${review.duration} min"))
            }
            if (reason.isNotBlank()) Text(reason)
            if (dataReady && !updateMatches) Text(w.t(
                "Ask again to get an up-to-date reminder proposal.",
                "Повтори запрос, чтобы получить актуальное предложение для напоминания.",
                "Repetă cererea pentru a primi o propunere actualizată pentru memento.",
            ), color = MaterialTheme.colorScheme.error)
            if (error) Text(w.t("Action failed. Check the time, permissions or selected record.",
                "Действие не выполнено. Проверьте время, разрешения или выбранную запись.",
                "Acțiunea a eșuat. Verifică ora, permisiunile sau elementul ales."), color = MaterialTheme.colorScheme.error)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val canConfirm = dataReady && !busy && updateMatches && when {
                    review != null -> decks.any { it.id == review.deckId }
                    operation == "CREATE" || operation == "UPDATE" -> reminder != null
                    else -> target != null
                }
                val label = when (operation) {
                    "DELETE" -> w.t("Delete", "Удалить", "Șterge")
                    "DISABLE" -> w.t("Disable", "Отключить", "Dezactivează")
                    "ENABLE" -> w.t("Enable", "Включить", "Activează")
                    else -> w.t("Confirm", "Подтвердить", "Confirmă")
                }
                LessonButton(enabled = canConfirm, onClick = {
                    execute { withContext(Dispatchers.IO) {
                        when {
                            review != null -> {
                                updates.start(review.deckId, review.interval, review.duration, review.questionFirst)
                                "live"
                            }
                            operation == "DELETE" -> {
                                updates.delete(targetId, requireNotNull(target))
                                "deleted"
                            }
                            operation == "ENABLE" || operation == "DISABLE" -> {
                                val item = requireNotNull(target)
                                updates.save(item.copy(enabled = operation == "ENABLE"), item)
                                "reminder:${item.id}"
                            }
                            operation == "UPDATE" -> {
                                val expected = requireNotNull(target)
                                check(LessonChatScheduling.matchesReminderUpdate(proposal, expected))
                                val item = requireNotNull(reminder)
                                updates.save(item, expected)
                                "reminder:${item.id}"
                            }
                            else -> {
                                val item = requireNotNull(reminder)
                                updates.save(item, target)
                                "reminder:${item.id}"
                            }
                        }
                    } }
                }) { Text(label) }
                if ((reminder != null && operation in setOf("CREATE", "UPDATE")) || review != null) {
                    LessonTextButton(enabled = !busy && dataReady && updateMatches, onClick = {
                        if (review != null) editingRotation = true else editing = true
                    }) { Text(w.t("Edit", "Изменить", "Editează")) }
                }
                LessonTextButton(enabled = !busy, onClick = { execute { "cancelled" } }) { Text(w.cancel) }
            }
        }
    }
    if (editing && reminder != null && updateMatches) {
        ReminderEditor(reminder, decks, busy, { editing = false }) { item -> edited = item; editing = false }
    }
    if (editingRotation && review != null) {
        app.lesson.lessupdate.RotationEditor(decks, busy, { editingRotation = false }, review.deckId, review.interval,
            review.duration, review.questionFirst) { id, interval, duration, first ->
            override = RotationProposal(id, interval, duration, first)
            editingRotation = false
        }
    }
}

private data class RotationProposal(val deckId: Long, val interval: Int, val duration: Int, val questionFirst: Boolean)

private fun openReminder(context: Context, id: String) {
    context.startActivity(Intent(context, MainActivity::class.java).setAction(LessUpdateStore.OPEN_REMINDER)
        .setData(Uri.fromParts("lesson-reminder", id, null)).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
}
