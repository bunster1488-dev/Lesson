@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.lesson.alarmless

import app.lesson.ui.LessonDialog
import app.lesson.ui.LessonDropdownMenu
import app.lesson.ui.LessonDropdownMenuItem
import app.lesson.ui.LessonTextField
import app.lesson.ui.LessonSwitch
import app.lesson.ui.LessonSlider
import app.lesson.ui.LessonFilterChip
import android.Manifest
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.ArrowDropDown
import app.lesson.ui.LessonButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import app.lesson.ui.LessonIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import app.lesson.ui.LessonOutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import app.lesson.ui.LessonTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lesson.data.SubjectEntity
import app.lesson.lesscards.LessCardsDeckEntity
import app.lesson.ui.LocalWords
import app.lesson.ui.LessonHeader
import app.lesson.ui.LessonFeature
import app.lesson.ui.LessonFeaturePanel
import app.lesson.ui.LessonCalendar
import app.lesson.ui.LessonTimeDialog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun AlarmLessScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { AlarmLessStore.get(context) }
    val system = remember(context) { AlarmLessSystem(context) }
    val locale = LocalWords.current
    val w = AlarmWords(locale)
    val alarms by store.alarms.collectAsStateWithLifecycle(emptyList())
    val events by store.openOccurrences.collectAsStateWithLifecycle(emptyList())
    val history by store.history.collectAsStateWithLifecycle(emptyList())
    val decks by store.decks.collectAsStateWithLifecycle(emptyList())
    val subjects by store.subjects.collectAsStateWithLifecycle(emptyList())
    val links by store.deckSubjects.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val owner = LocalLifecycleOwner.current
    var refresh by remember { mutableStateOf(0) }
    var draft by remember { mutableStateOf<AlarmLessEntity?>(null) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var showLinks by rememberSaveable { mutableStateOf(false) }
    var discard by remember { mutableStateOf<AlarmLessEntity?>(null) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(refresh, locale.language) { runCatching { store.reconcile() } }
    val access = remember(refresh) { system.access() }
    val blocked = remember(refresh, alarms) { alarms.firstOrNull { it.enabled && system.channelDisabled(it.mode) }?.mode }
    val requestNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refresh++
        if (!granted) runCatching { context.startActivity(system.settings(AlarmAccess.NOTIFICATIONS)) }
    }
    val byId = remember(alarms) { alarms.associateBy { it.id } }
    val pendingByAlarm = remember(events) {
        events.filter { it.state == AlarmOccurrenceEntity.PENDING }.sortedBy { it.scheduledAt }.distinctBy { it.alarmId }.associateBy { it.alarmId }
    }
    val upcoming = pendingByAlarm.values.minByOrNull { it.scheduledAt }
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            LessonHeader(w.t("Alarms", "Будильники", "Alarme")) {
                LessonIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, w.t("Back", "Назад", "Înapoi")) }
            }
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxWidth().testTag("alarmless-screen"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, top = 8.dp, end = 18.dp, bottom = 22.dp),
        ) {
            item(key = "new-alarm") {
                LessonFeaturePanel(LessonFeature.Alarm) {
                    if (upcoming != null && access == AlarmAccess.READY && blocked == null) {
                        Text(w.t("Next alarm", "Ближайший будильник", "Următoarea alarmă"),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(shownDate(upcoming.scheduledAt, w), style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface)
                    } else if (alarms.isEmpty()) {
                        Text(w.t("No alarms yet", "Пока нет будильников", "Nu există încă alarme"),
                            style = MaterialTheme.typography.titleMedium)
                    }
                    LessonButton(
                        modifier = Modifier.testTag("alarmless-add"),
                        onClick = { draft = AlarmLessEntity() },
                    ) {
                        Icon(Icons.Outlined.Add, null)
                        Text(w.t("New alarm", "Новый будильник", "Alarmă nouă"), Modifier.padding(start = 8.dp))
                    }
                }
            }
            if (access != AlarmAccess.READY || blocked != null) {
                item(key = "access") {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(when (access) {
                                AlarmAccess.EXACT -> w.t(
                                    "Allow alarms and reminders in Android so alarms can fire at the selected time.",
                                    "Разрешите будильники и напоминания в Android, чтобы они срабатывали в выбранное время.",
                                    "Permite alarmele și mementourile în Android ca să pornească la ora aleasă.",
                                )
                                else -> w.t(
                                    "Enable notifications to open, snooze or stop a ringing alarm.",
                                    "Разрешите уведомления, чтобы открывать, откладывать и останавливать будильник.",
                                    "Permite notificările ca să deschizi, să amâni sau să oprești o alarmă.",
                                )
                            })
                            LessonTextButton(onClick = {
                                if (access == AlarmAccess.NOTIFICATIONS && Build.VERSION.SDK_INT >= 33) {
                                    requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else runCatching { context.startActivity(system.settings(access, blocked)) }
                            }) { Text(w.t("Open Android settings", "Открыть настройки Android", "Deschide setările Android")) }
                        }
                    }
                }
            }
            val active = events.filter { it.state == AlarmOccurrenceEntity.ACTIVE && it.alarmId in byId }
            items(active, key = { "active:${it.id}" }) { event ->
                val alarm = byId.getValue(event.alarmId)
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(alarm.title.ifBlank { w.alarm }, style = MaterialTheme.typography.titleMedium)
                        Text(if (alarm.mode == AlarmMode.REMINDER.name) w.reminder else w.ringing)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LessonTextButton(onClick = { context.startActivity(AlarmRingingActivity.open(context, event.id)) }) {
                                Text(w.t("Open", "Открыть", "Deschide"))
                            }
                            LessonTextButton(onClick = { scope.launch { if (!store.snooze(alarm.id, event.id)) snack.showSnackbar(w.unavailable) } }) {
                                Text(w.snooze)
                            }
                            LessonTextButton(onClick = { AlarmPlaybackService.stop(event.id); scope.launch { store.dismiss(alarm.id, event.id) } }) {
                                Text(w.stop)
                            }
                        }
                    }
                }
            }
            items(alarms, key = { it.id }) { alarm ->
                val next = pendingByAlarm[alarm.id]
                AlarmListItem(alarm, next, w, access == AlarmAccess.READY && !system.channelDisabled(alarm.mode), onEdit = { draft = alarm }) { enabled ->
                    scope.launch {
                        val result = store.setEnabled(alarm.id, alarm.revision, enabled)
                        if (result.status !in setOf(AlarmChangeStatus.SCHEDULED, AlarmChangeStatus.SAVED)) {
                            if (result.status == AlarmChangeStatus.INVALID && enabled) draft = alarm.copy(enabled = true)
                            snack.showSnackbar(w.change(result.status))
                        }
                    }
                }
            }
            if (decks.isNotEmpty() && subjects.isNotEmpty()) {
                item(key = "subjects") {
                    LessonTextButton(onClick = { showLinks = true }) { Text(w.t("Link decks to subjects", "Связать колоды с предметами", "Asociază pachetele cu discipline")) }
                }
            }
            if (history.isNotEmpty()) {
                item(key = "history") {
                    LessonTextButton(onClick = { showHistory = !showHistory }) {
                        Text(if (showHistory) w.t("Hide history", "Скрыть историю", "Ascunde istoricul") else w.t("Alarm history", "История будильников", "Istoricul alarmelor"))
                    }
                }
                if (showHistory) items(history, key = { "history:${it.id}" }) { entry ->
                    val time = entry.firedAt?.let { shownDate(it, w) }.orEmpty()
                    val status = when (entry.state) {
                        AlarmOccurrenceEntity.COMPLETED -> w.t("Completed", "Завершён", "Finalizată")
                        AlarmOccurrenceEntity.SNOOZED -> w.snooze
                        AlarmOccurrenceEntity.MISSED -> w.t("Missed", "Пропущен", "Rată")
                        AlarmOccurrenceEntity.DISMISSED -> w.t("Stopped", "Остановлен", "Oprită")
                        else -> w.t("Fired", "Сработал", "Declanșată")
                    }
                    Text("${byId[entry.alarmId]?.title?.ifBlank { w.alarm } ?: w.alarm} · $time · $status", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
    draft?.let { original ->
        AlarmEditor(original, decks, subjects, links, onDismiss = { draft = null },
            onDelete = if (original.revision > 0) ({ draft = null; discard = original }) else null,
            onSave = { value ->
                val result = store.save(value, original.revision.takeIf { it > 0 })
                val saved = result.status in setOf(AlarmChangeStatus.SAVED, AlarmChangeStatus.SCHEDULED, AlarmChangeStatus.ACCESS_REQUIRED)
                if (saved) {
                    draft = null
                    scope.launch { snack.showSnackbar(w.change(result.status)) }
                    null
                } else w.change(result.status)
            },
        )
    }
    discard?.let { alarm ->
        LessonDialog(onDismissRequest = { discard = null }, title = { Text(w.t("Delete alarm?", "Удалить будильник?", "Ștergi alarma?")) },
            text = { Text(alarm.title.ifBlank { w.alarm }) },
            dismissButton = { LessonTextButton(onClick = { discard = null }) { Text(w.cancel) } },
            confirmButton = {
                LessonButton(onClick = {
                    discard = null
                    scope.launch { if (!store.delete(alarm.id, alarm.revision)) snack.showSnackbar(w.unavailable) }
                }) { Text(locale.delete) }
            },
        )
    }
    if (showLinks) ModalBottomSheet(onDismissRequest = { showLinks = false }) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(w.t("Deck subjects", "Предметы колод", "Disciplinele pachetelor"), style = MaterialTheme.typography.titleLarge)
            for (deck in decks) {
                ChoiceField(deck.name, listOf(null to w.t("No subject", "Без предмета", "Fără disciplină")) + subjects.map { it.id to it.name },
                    links.firstOrNull { it.deckId == deck.id }?.subjectId) { subjectId -> scope.launch { store.linkDeckSubject(deck.id, subjectId) } }
            }
            LessonTextButton(onClick = { showLinks = false }) { Text(w.t("Done", "Готово", "Gata")) }
        }
    }
}

@Composable
private fun AlarmListItem(
    alarm: AlarmLessEntity, next: AlarmOccurrenceEntity?, w: AlarmWords, ready: Boolean,
    onEdit: () -> Unit, onToggle: (Boolean) -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth().testTag("alarmless-alarm"),
        shape = MaterialTheme.shapes.large,
        color = if (alarm.enabled) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onEdit).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(shownTime(alarm.minuteOfDay), style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum"),
                    color = if (alarm.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(alarm.title.ifBlank { w.mode(alarm.mode) }, style = MaterialTheme.typography.titleMedium)
                Text(w.dates(alarm), style = MaterialTheme.typography.bodyMedium)
                if (next != null) {
                    val at = shownDate(next.scheduledAt, w)
                    val label = when {
                        !ready -> w.t("Waiting for Android access", "Ожидает разрешения Android", "Așteaptă accesul în Android")
                        next.snoozed -> w.t("Snoozed until $at", "Отложен до $at", "Amânată până la $at")
                        else -> w.t("Next $at", "Следующее $at", "Următoarea $at")
                    }
                    Text(label,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val title = alarm.title.ifBlank { w.alarm }
            LessonSwitch(alarm.enabled || next?.snoozed == true, onToggle, Modifier.semantics { contentDescription = title })
        }
    }
}

@Composable
internal fun AlarmEditor(
    original: AlarmLessEntity,
    decks: List<LessCardsDeckEntity>, subjects: List<SubjectEntity>, links: List<AlarmDeckSubjectEntity>,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    saveLabel: String? = null,
    onSave: suspend (AlarmLessEntity) -> String?,
) {
    val words = LocalWords.current
    val w = AlarmWords(words)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val system = remember(context) { AlarmLessSystem(context) }
    val owner = LocalLifecycleOwner.current
    var fullScreenAvailable by remember { mutableStateOf(system.canUseFullScreen()) }
    DisposableEffect(owner, system) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) fullScreenAvailable = system.canUseFullScreen()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    var draft by remember(original) { mutableStateOf(original) }
    var selectionMask by remember(original) { mutableStateOf(original.daysMask.takeIf { it in 1 until AlarmTime.DAILY } ?: AlarmTime.WEEKDAYS) }
    var repeat by remember(original) { mutableStateOf(if (original.daysMask == 0) 0 else if (original.daysMask == AlarmTime.DAILY) 1 else 2) }
    var countText by remember(original) { mutableStateOf(original.cardCount.toString()) }
    var snoozeText by remember(original) { mutableStateOf(original.snoozeMinutes.toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val ringtonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            draft = when (uri) {
                null -> draft.copy(sound = AlarmSound.SILENT.name, soundUri = null)
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) -> draft.copy(sound = AlarmSound.SYSTEM.name, soundUri = null)
                else -> draft.copy(sound = AlarmSound.CUSTOM.name, soundUri = uri.toString())
            }
        }
    }
    var pickTime by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    if (pickTime) LessonTimeDialog(draft.minuteOfDay, onDismiss = { pickTime = false }) { minute ->
        draft = draft.copy(minuteOfDay = minute)
        pickTime = false
    }
    if (pickDate) {
        val today = LocalDate.now()
        LessonCalendar(LocalDate.ofEpochDay(draft.dateEpochDay ?: nextLocalDay(draft.minuteOfDay).toEpochDay()),
            today, onDismiss = { pickDate = false }, dateEnabled = { it >= today }) { epoch ->
            draft = draft.copy(dateEpochDay = epoch)
            pickDate = false
        }
    }
    ModalBottomSheet(onDismissRequest = { if (!loading) onDismiss() }) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
            Text(if (original.revision > 0) w.t("Edit alarm", "Изменить будильник", "Editează alarma") else w.t("New alarm", "Новый будильник", "Alarmă nouă"),
                style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LessonOutlinedButton(onClick = { pickTime = true }, modifier = Modifier.fillMaxWidth().testTag("alarmless-time")) {
                    Text(shownTime(draft.minuteOfDay), style = MaterialTheme.typography.displaySmall)
                }
                LessonTextField(draft.title, { if (it.length <= 120) draft = draft.copy(title = it) }, Modifier.fillMaxWidth(),
                    label = { Text(w.t("Name", "Название", "Denumire")) }, singleLine = true)
                ChoiceField(w.repeat, listOf(0 to w.t("Once", "Один раз", "O singură dată"),
                    1 to w.t("Daily", "Ежедневно", "Zilnic"), 2 to w.t("Selected days", "Выбранные дни", "Zile selectate")), repeat) { choice ->
                    repeat = choice
                    draft = when (choice) {
                        0 -> draft.copy(daysMask = 0, dateEpochDay = draft.dateEpochDay ?: nextLocalDay(draft.minuteOfDay).toEpochDay())
                        1 -> draft.copy(daysMask = AlarmTime.DAILY, dateEpochDay = null)
                        else -> draft.copy(daysMask = selectionMask, dateEpochDay = null)
                    }
                }
                if (repeat == 0) {
                    LessonOutlinedButton(onClick = { pickDate = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(w.dates(draft))
                    }
                } else if (repeat == 2) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..7).forEach { iso ->
                            val bit = AlarmTime.dayBit(iso)
                            LessonFilterChip(selectionMask and bit != 0, onClick = {
                                val updated = selectionMask xor bit
                                if (updated != 0) {
                                    selectionMask = updated
                                    draft = draft.copy(daysMask = updated)
                                }
                            }, label = { Text(w.day(iso)) })
                        }
                    }
                }
                ChoiceField(w.t("Alarm mode", "Режим будильника", "Mod alarmă"), AlarmMode.entries.map { it.name to w.mode(it.name) }, draft.mode) {
                    draft = draft.copy(mode = it, fullScreen = draft.fullScreen ||
                        (it == AlarmMode.CARDS.name && original.mode != AlarmMode.CARDS.name))
                }
                if (draft.mode != AlarmMode.NORMAL.name) {
                    val filteredDecks = if (draft.subjectId == null) decks else decks.filter { deck -> links.any { it.deckId == deck.id && it.subjectId == draft.subjectId } }
                    ChoiceField(words.subject, listOf(null to w.allSubjects) + subjects.map { it.id to it.name }, draft.subjectId) { subjectId ->
                        val remainsLinked = subjectId == null || links.any { it.deckId == draft.deckId && it.subjectId == subjectId }
                        draft = draft.copy(subjectId = subjectId, deckId = draft.deckId.takeIf { remainsLinked })
                    }
                    ChoiceField(w.deck, listOf(null to w.allDecks) + filteredDecks.map { it.id to it.name }, draft.deckId) { draft = draft.copy(deckId = it) }
                    if (draft.subjectId != null && filteredDecks.isEmpty()) Text(w.t(
                        "Link a LessCards deck to this subject from AlarmLess.", "Свяжите колоду LessCards с этим предметом в AlarmLess.",
                        "Asociază un pachet LessCards cu această disciplină din AlarmLess.",
                    ), style = MaterialTheme.typography.bodySmall)
                    if (draft.mode == AlarmMode.CARDS.name) {
                        LessonTextField(countText, { if (it.length <= 2 && it.all(Char::isDigit)) countText = it }, Modifier.fillMaxWidth(),
                            label = { Text(w.t("Cards (1–20)", "Карточки (1–20)", "Carduri (1–20)")) },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        ChoiceField(w.t("Card selection", "Выбор карточек", "Alegerea cardurilor"), listOf(
                            AlarmCardSelection.DUE.name to w.t("Due for review", "К повторению", "De recapitulat"),
                            AlarmCardSelection.RANDOM.name to w.t("Random", "Случайные", "Aleatoriu"),
                            AlarmCardSelection.DIFFICULT.name to w.t("Hardest first", "Сначала сложные", "Cele dificile întâi"),
                        ), draft.cardSelection) { draft = draft.copy(cardSelection = it) }
                        ToggleField(w.t("Require a correct answer", "Требовать правильный ответ", "Cere un răspuns corect"), draft.requireCorrect) {
                            draft = draft.copy(requireCorrect = it)
                        }
                    } else {
                        LessonTextField(draft.reminder, { if (it.length <= 4_000) draft = draft.copy(reminder = it) }, Modifier.fillMaxWidth(),
                            label = { Text(w.t("Word, translation, definition or formula", "Слово, перевод, определение или формула", "Cuvânt, traducere, definiție sau formulă")) },
                            minLines = 2, maxLines = 5)
                    }
                }
                if (draft.mode != AlarmMode.REMINDER.name) {
                    ToggleField(w.t("Full-screen alarm", "Будильник на весь экран", "Alarmă pe tot ecranul"), draft.fullScreen) {
                        draft = draft.copy(fullScreen = it)
                    }
                    if (draft.fullScreen) {
                        Text(if (fullScreenAvailable) w.t(
                            "Android may open the alarm over the lock screen.",
                            "Android может открыть будильник поверх экрана блокировки.",
                            "Android poate deschide alarma peste ecranul de blocare.",
                        ) else w.t(
                            "Android shows a notification until full-screen alarm access is granted.",
                            "Android покажет уведомление, пока не разрешён полноэкранный режим.",
                            "Android afișează o notificare până când permiți alarmele pe tot ecranul.",
                        ), style = MaterialTheme.typography.bodySmall)
                        if (!fullScreenAvailable && Build.VERSION.SDK_INT >= 34) LessonTextButton(onClick = {
                            runCatching { context.startActivity(system.fullScreenSettings()) }.onFailure { error = w.unavailable }
                        }) { Text(w.t("Allow in Android settings", "Разрешить в настройках Android", "Permite din setările Android")) }
                    }
                    val soundLabel = when (draft.sound) {
                        AlarmSound.SILENT.name -> w.t("Silent", "Без звука", "Silențios")
                        AlarmSound.CUSTOM.name -> w.t("Selected ringtone", "Выбранный сигнал", "Ton selectat")
                        else -> w.t("System alarm", "Системный сигнал", "Tonul sistemului")
                    }
                    LessonOutlinedButton(onClick = {
                        val existing = when (draft.sound) {
                            AlarmSound.SILENT.name -> null
                            AlarmSound.CUSTOM.name -> draft.soundUri?.let(Uri::parse)
                            else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        }
                        runCatching {
                            ringtonePicker.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existing))
                        }.onFailure { error = w.unavailable }
                    }, modifier = Modifier.fillMaxWidth()) { Text(soundLabel) }
                    ToggleField(w.t("Vibration", "Вибрация", "Vibrații"), draft.vibrate) { draft = draft.copy(vibrate = it) }
                    Column {
                        Text(w.t("Playback volume ${draft.volumePercent}%", "Громкость сигнала ${draft.volumePercent}%", "Volum redare ${draft.volumePercent}%"))
                        val volumeLabel = w.t("Playback volume", "Громкость сигнала", "Volum redare")
                        LessonSlider(draft.volumePercent.toFloat(), { draft = draft.copy(volumePercent = it.roundToInt()) }, valueRange = 0f..100f,
                            enabled = draft.sound != AlarmSound.SILENT.name,
                            modifier = Modifier.semantics { contentDescription = volumeLabel })
                        Text(w.t("Uses Android's alarm volume limit.", "В пределах громкости будильника Android.", "În limita volumului pentru alarme din Android."),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                LessonTextField(snoozeText, { if (it.length <= 2 && it.all(Char::isDigit)) snoozeText = it }, Modifier.fillMaxWidth(),
                    label = { Text(w.t("Snooze minutes (1–60)", "Отложить на минут (1–60)", "Amânare în minute (1–60)")) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            HorizontalDivider()
            FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                if (onDelete != null) LessonTextButton(onClick = onDelete, enabled = !loading) { Text(words.delete) }
                LessonTextButton(onClick = onDismiss, enabled = !loading) { Text(w.cancel) }
                LessonButton(onClick = {
                    val count = if (draft.mode == AlarmMode.CARDS.name) countText.toIntOrNull() else draft.cardCount
                    val snooze = snoozeText.toIntOrNull()
                    if (count == null || snooze == null) {
                        error = w.change(AlarmChangeStatus.INVALID)
                    } else {
                        loading = true
                        scope.launch {
                            error = runCatching { onSave(draft.copy(cardCount = count, snoozeMinutes = snooze)) }.getOrElse { w.unavailable }
                            loading = false
                        }
                    }
                }, enabled = !loading, modifier = Modifier.testTag("alarmless-save")) { Text(saveLabel ?: w.save) }
            }
        }
    }
}

@Composable
private fun ToggleField(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        LessonSwitch(checked, onChange, Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun <T> ChoiceField(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Surface(Modifier.fillMaxWidth().clickable { expanded = true }, shape = MaterialTheme.shapes.small,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelMedium)
                    Text(options.firstOrNull { it.first == selected }?.second ?: "—")
                }
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
        }
        LessonDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) -> LessonDropdownMenuItem(text = { Text(text) }, onClick = { onSelect(value); expanded = false }) }
        }
    }
}

internal fun shownTime(minuteOfDay: Int): String = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60).format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT))

internal fun shownDate(at: Long, w: AlarmWords): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).let {
    "${w.date(it.toLocalDate())} · ${shownTime(it.hour * 60 + it.minute)}"
}

private fun nextLocalDay(minuteOfDay: Int): LocalDate {
    val now = LocalTime.now()
    return LocalDate.now().plusDays(if (minuteOfDay <= now.hour * 60 + now.minute) 1 else 0)
}
