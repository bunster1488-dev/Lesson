@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.lesson.lessupdate

import app.lesson.ui.LessonDialog
import app.lesson.ui.LessonTextField
import app.lesson.ui.LessonFilterChip
import android.app.NotificationManager
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lesson.lesscards.LessCardsDao
import app.lesson.lesscards.LessCardsDeckEntity
import app.lesson.system.WearBridgeProvider
import app.lesson.ui.LocalLessonPageActive
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonIconButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LessonSwitch
import app.lesson.ui.LocalWords
import app.lesson.ui.LessonHeader
import app.lesson.ui.LessonFeature
import app.lesson.ui.LessonFeaturePanel
import app.lesson.ui.Words
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle

internal fun ReminderKind.label(w: Words) = when (this) {
    ReminderKind.CUSTOM -> w.t("Study reminder", "Учебное напоминание", "Memento de studiu")
    ReminderKind.HOMEWORK -> w.t("Homework", "Домашняя работа", "Teme")
    ReminderKind.EXAM -> w.t("Exam preparation", "Подготовка к контрольной", "Pregătire pentru test")
    ReminderKind.STUDY_PACK -> "Study Pack"
    ReminderKind.FLASHCARDS -> "LessCards"
    ReminderKind.WORDS -> w.t("Vocabulary", "Повторение слов", "Vocabular")
    ReminderKind.DEFINITIONS -> w.t("Definitions", "Определения", "Definiții")
}

@Composable
internal fun LessUpdateScreen(dao: LessCardsDao, initialId: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    val w = LocalWords.current
    val store = remember(context) { LessUpdateStore.get(context) }
    val scope = rememberCoroutineScope()
    val reminders by store.reminders.collectAsStateWithLifecycle()
    val live by store.rotation.collectAsStateWithLifecycle()
    val decks by remember(dao) { dao.observeDecks() }.collectAsStateWithLifecycle(emptyList())
    var loaded by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<StudyReminder?>(null) }
    var openInitial by remember(initialId) { mutableStateOf(initialId != null) }
    var delete by remember { mutableStateOf<StudyReminder?>(null) }
    var liveSetup by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val notificationManager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    var notificationsEnabled by remember(context) {
        mutableStateOf(notificationManager.areNotificationsEnabled())
    }
    var wearSharingEnabled by remember(context) {
        mutableStateOf(WearBridgeProvider.scheduledEnabled(context))
    }
    fun reviewChannelBlocked() = notificationManager.getNotificationChannel(LessUpdateStore.CARDS_CHANNEL)
        ?.importance == NotificationManager.IMPORTANCE_NONE
    var rotationBlocked by remember(context) {
        mutableStateOf(reviewChannelBlocked())
    }
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsEnabled = notificationManager.areNotificationsEnabled()
                wearSharingEnabled = WearBridgeProvider.scheduledEnabled(context)
                rotationBlocked = reviewChannelBlocked()
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { store.refresh() }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        error = true
                    }
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val status = if (notificationsEnabled) null else
        w.t("Notifications are disabled in Android settings.", "Уведомления отключены в настройках Android.", "Notificările sunt dezactivate în Android.")

    fun update(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = false
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = true
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(store) {
        try {
            withContext(Dispatchers.IO) { store.initialize() }
            loaded = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = true
        }
    }
    LaunchedEffect(loaded, reminders, openInitial) {
        if (loaded && openInitial) {
            editing = reminders.firstOrNull { it.id == initialId }
            openInitial = false
        }
    }

    val reviewCard: @Composable () -> Unit = {
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(w.t("LessCards review", "Повторение LessCards", "Recapitulare LessCards"),
                    style = MaterialTheme.typography.titleMedium)
                if (rotationBlocked) {
                    Text(w.t("The review notification channel is disabled.", "Канал уведомлений повторения отключён.",
                        "Canalul de notificări pentru recapitulare este dezactivat."))
                    LessonTextButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .putExtra(Settings.EXTRA_CHANNEL_ID, LessUpdateStore.CARDS_CHANNEL))
                    }) { Text(w.settings) }
                }
                if (live == null) {
                    LessonTextButton(enabled = !busy && loaded && notificationsEnabled && !rotationBlocked, onClick = { liveSetup = true }) {
                        Text(w.t("Start notification review", "Начать повторение в уведомлении", "Pornește recapitularea în notificare"))
                    }
                } else {
                    val session = live!!
                    Text(decks.firstOrNull { it.id == session.deckId }?.name.orEmpty())
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val paused = session.pausedAt != 0L
                        LessonTextButton(enabled = !busy, onClick = {
                            update { withContext(Dispatchers.IO) {
                                store.control(if (paused) LessUpdateStore.RESUME else LessUpdateStore.PAUSE, session.started)
                            } }
                        }) { Text(if (paused) w.t("Resume", "Продолжить", "Continuă") else w.t("Pause", "Пауза", "Pauză")) }
                        LessonTextButton(enabled = !busy, onClick = {
                            update { withContext(Dispatchers.IO) { store.control(LessUpdateStore.NEXT, session.started) } }
                        }) { Text(w.t("Next", "Дальше", "Următoarea")) }
                        LessonTextButton(enabled = !busy, onClick = {
                            update { withContext(Dispatchers.IO) { store.control(LessUpdateStore.STOP, session.started) } }
                        }) { Text(w.t("End", "Завершить", "Încheie")) }
                    }
                }
            }
        }
    }

    BackHandler(enabled = LocalLessonPageActive.current, onBack = onBack)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
        LessonHeader(w.t("Reminders", "Напоминания", "Mementouri")) {
            LessonIconButton(onClick = onBack) {
                androidx.compose.material3.Icon(Icons.AutoMirrored.Outlined.ArrowBack, w.t("Back", "Назад", "Înapoi"))
            }
        }
        LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val now = ZonedDateTime.now()
            val nextOccurrences = reminders.associate { it.id to it.nextDelivery(now) }
            if (error) item { Text(w.t("The change could not be saved. Check the date, duplicates, or permissions.",
                "Не удалось сохранить. Проверьте дату, дубликаты и разрешения.",
                "Modificarea nu a fost salvată. Verifică data, duplicatele și permisiunile."),
                color = MaterialTheme.colorScheme.error) }
            if (status != null) item {
                Text(status, color = MaterialTheme.colorScheme.onBackground)
                LessonTextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text(w.settings) }
            }
            item {
                LessonFeaturePanel(LessonFeature.Reminder) {
                    val nearest = reminders.asSequence()
                        .mapNotNull { reminder -> nextOccurrences[reminder.id]?.let { reminder to it } }
                        .minByOrNull { it.second }
                    if (nearest != null) {
                        val (reminder, due) = nearest
                        val time = due.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(w.locale))
                        Text(w.t("Next · $time", "Следующее · $time", "Următorul · $time"),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(reminder.title, style = MaterialTheme.typography.titleMedium)
                    } else if (loaded && reminders.isEmpty()) {
                        Text(w.t("No reminders yet", "Пока нет напоминаний", "Nu ai încă mementouri"),
                            style = MaterialTheme.typography.titleMedium)
                    }
                    LessonButton(enabled = !busy && loaded, onClick = {
                        val next = ZonedDateTime.now().plusHours(1).withSecond(0).withNano(0)
                        editing = StudyReminder(title = w.t("Study reminder", "Учебное напоминание", "Memento de studiu"),
                            date = next.toLocalDate(), time = next.toLocalTime())
                    }) {
                        androidx.compose.material3.Icon(Icons.Outlined.Add, null)
                        Text(w.t("New reminder", "Новое напоминание", "Memento nou"), Modifier.padding(start = 8.dp))
                    }
                }
            }
            if (live != null) item(key = "review") { reviewCard() }
            val groups = listOf(
                w.t("Study", "Учебные", "De studiu") to reminders.filter { it.isScheduled && it.kind != ReminderKind.CUSTOM },
                w.t("Scheduled", "Запланированные", "Programate") to reminders.filter {
                    it.isScheduled && it.kind == ReminderKind.CUSTOM && it.days == 0
                },
                w.t("Repeating", "Повторяющиеся", "Recurente") to reminders.filter {
                    it.enabled && it.kind == ReminderKind.CUSTOM && it.days != 0
                },
                w.t("Disabled", "Отключённые", "Dezactivate") to reminders.filterNot { it.isScheduled },
            )
            for ((label, values) in groups) {
                if (values.isEmpty()) continue
                item {
                    Text(label, Modifier.semantics { heading() }, color = MaterialTheme.colorScheme.onBackground,
                        style = MaterialTheme.typography.titleMedium)
                }
                items(values.sortedWith(compareBy({ nextOccurrences[it.id] == null }, { nextOccurrences[it.id] }, { it.title })), key = { it.id }) { reminder ->
                    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(reminder.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                val labelToggle = when {
                                    reminder.enabled -> w.t("Disable", "Отключить", "Dezactivează")
                                    reminder.isScheduled -> w.t("Cancel snooze", "Отменить отсрочку", "Anulează amânarea")
                                    else -> w.t("Enable", "Включить", "Activează")
                                }
                                LessonSwitch(reminder.isScheduled, enabled = !busy, modifier = Modifier.semantics {
                                    contentDescription = "$labelToggle ${reminder.title}"
                                },
                                    onCheckedChange = { state -> update {
                                        withContext(Dispatchers.IO) {
                                            if (!state && !reminder.enabled) store.cancelSnooze(reminder)
                                            else store.save(reminder.copy(enabled = state), reminder)
                                        }
                                    } })
                            }
                            Text(reminder.kind.label(w), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                            if (!reminder.shareWithWear || !wearSharingEnabled) Text(when {
                                !reminder.shareWithWear -> w.t("Wear sharing off for this reminder",
                                    "Передача этого напоминания в Wear отключена", "Partajarea acestui memento cu Wear este dezactivată")
                                !wearSharingEnabled -> w.t("Wear sharing off in settings",
                                    "Передача в Wear отключена в настройках", "Partajarea cu Wear este dezactivată în setări")
                                else -> w.t("Wear sharing enabled", "Передача в Wear включена", "Partajarea cu Wear este activată")
                            }, style = MaterialTheme.typography.bodySmall)
                            if (reminder.details.isNotBlank()) Text(reminder.details)
                            if (reminder.missed) Text(w.t("Last notification was blocked by Android settings.",
                                "Последнее уведомление заблокировано настройками Android.",
                                "Ultima notificare a fost blocată de setările Android."), color = MaterialTheme.colorScheme.error)
                            nextOccurrences[reminder.id]?.let {
                                val due = it.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(w.locale))
                                Text(w.t("Next · $due", "Следующее · $due", "Următorul · $due"))
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LessonTextButton(onClick = { editing = reminder }) { Text(w.t("Edit", "Изменить", "Editează")) }
                                LessonTextButton(onClick = { delete = reminder }) { Text(w.t("Delete", "Удалить", "Șterge")) }
                            }
                        }
                    }
                }
            }
            if (live == null) item(key = "review") { reviewCard() }
        }
    }
    editing?.let { current ->
        val matching = reminders.firstOrNull { it.id == current.id }
        ReminderEditor(current, decks, busy, onDismiss = { editing = null }, onSave = { edited ->
            update {
                withContext(Dispatchers.IO) { store.save(edited, matching) }
                editing = null
            }
        })
    }
    delete?.let { current ->
        LessonDialog(onDismissRequest = { if (!busy) delete = null },
            title = { Text(w.t("Delete reminder?", "Удалить напоминание?", "Ștergi mementoul?")) },
            text = { Text(current.title) },
            confirmButton = { LessonTextButton(enabled = !busy, onClick = {
                update { withContext(Dispatchers.IO) { store.delete(current.id, current) }; delete = null }
            }) { Text(w.t("Delete", "Удалить", "Șterge")) } },
            dismissButton = { LessonTextButton(onClick = { delete = null }) { Text(w.cancel) } })
    }
    if (liveSetup) RotationEditor(decks, busy, { liveSetup = false }) { deckId, interval, duration, frontFirst ->
        update {
            withContext(Dispatchers.IO) { store.start(deckId, interval, duration, frontFirst) }
            liveSetup = false
        }
    }
}

@Composable
internal fun ReminderEditor(initial: StudyReminder, decks: List<LessCardsDeckEntity>, busy: Boolean,
                            onDismiss: () -> Unit, onSave: (StudyReminder) -> Unit) {
    val w = LocalWords.current
    var title by remember(initial) { mutableStateOf(initial.title) }
    var details by remember(initial) { mutableStateOf(initial.details) }
    var date by remember(initial) { mutableStateOf(initial.date.toString()) }
    var time by remember(initial) { mutableStateOf(initial.time.toString()) }
    var days by remember(initial) { mutableIntStateOf(initial.days) }
    var kind by remember(initial) { mutableStateOf(initial.kind) }
    var deck by remember(initial) { mutableLongStateOf(initial.deckId ?: 0L) }
    var shareWithWear by remember(initial) { mutableStateOf(initial.shareWithWear) }
    val parsed = remember(title, details, date, time, days, kind, deck, shareWithWear, initial) {
        runCatching { initial.copy(title = title.trim(), details = details.trim(), date = LocalDate.parse(date),
            time = LocalTime.parse(time), days = days, kind = kind, deckId = deck.takeIf { it > 0 }, shareWithWear = shareWithWear) }.getOrNull()
    }
    LessonDialog(
        scrollBody = false,onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(w.t("Reminder", "Напоминание", "Memento")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LessonTextField(title, { title = it.take(120) }, label = { Text(w.t("Title", "Название", "Titlu")) }, singleLine = true)
                LessonTextField(details, { details = it.take(600) }, label = { Text(w.t("Details", "Описание", "Detalii")) })
                LessonTextField(date, { date = it.take(10) }, label = { Text(w.t("Date (YYYY-MM-DD)", "Дата (ГГГГ-ММ-ДД)", "Data (AAAA-LL-ZZ)")) }, singleLine = true)
                LessonTextField(time, { time = it.take(5) }, label = { Text(w.t("Time (HH:mm)", "Время (ЧЧ:ММ)", "Ora (HH:mm)")) }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LessonFilterChip(days == 0, { days = 0 }, label = { Text(w.t("Once", "Один раз", "O dată")) })
                    LessonFilterChip(days == 127, { days = 127 }, label = { Text(w.t("Daily", "Ежедневно", "Zilnic")) })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DayOfWeek.entries.forEach { day ->
                        val bit = 1 shl (day.value - 1)
                        LessonFilterChip((days and bit) != 0, { days = days xor bit },
                            label = { Text(day.getDisplayName(TextStyle.SHORT, w.locale)) })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReminderKind.entries.forEach { value ->
                        LessonFilterChip(kind == value, { kind = value }, label = { Text(value.label(w)) })
                    }
                }
                LessonFilterChip(shareWithWear, { shareWithWear = !shareWithWear }, label = {
                    Text(w.t("Share with Lesson Wear", "Показывать в Lesson Wear", "Afișează în Lesson Wear"))
                })
                if (decks.isNotEmpty()) {
                    Text(w.t("Linked deck", "Связанная колода", "Set asociat"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LessonFilterChip(deck == 0L, { deck = 0L }, label = { Text(w.t("None", "Без колоды", "Niciunul")) })
                        decks.forEach { value -> LessonFilterChip(deck == value.id, { deck = value.id }, label = { Text(value.name) }) }
                    }
                }
            }
        },
        confirmButton = {
            LessonTextButton(enabled = !busy && parsed != null && (!parsed.enabled || parsed.next(ZonedDateTime.now()) != null),
                onClick = { parsed?.let(onSave) }) { Text(w.t("Save", "Сохранить", "Salvează")) }
        },
        dismissButton = { LessonTextButton(enabled = !busy, onClick = onDismiss) { Text(w.cancel) } })
}

@Composable
internal fun RotationEditor(decks: List<LessCardsDeckEntity>, busy: Boolean, onDismiss: () -> Unit,
                           initialDeck: Long = 0L, initialInterval: Int = 5, initialDuration: Int = 30,
                           initialQuestionFirst: Boolean = true,
                           onStart: (Long, Int, Int, Boolean) -> Unit) {
    val w = LocalWords.current
    var deck by remember { mutableLongStateOf(initialDeck) }
    var interval by remember { mutableStateOf(initialInterval.toString()) }
    var duration by remember { mutableStateOf(initialDuration.toString()) }
    var questionFirst by remember { mutableStateOf(initialQuestionFirst) }
    val minutes = interval.toIntOrNull()?.takeIf { it in 1..30 }
    val total = duration.toIntOrNull()?.takeIf { minutes != null && it in minutes..180 }
    LessonDialog(
        scrollBody = false,onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(w.t("LessCards review", "Повторение LessCards", "Recapitulare LessCards")) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (decks.isEmpty()) Text(w.t("Create a LessCards deck first.", "Сначала создайте колоду LessCards.", "Creează întâi un set LessCards."))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                decks.forEach { value -> LessonFilterChip(deck == value.id, { deck = value.id }, label = { Text(value.name) }) }
            }
            LessonTextField(interval, { interval = it.take(2) }, label = { Text(w.t("Interval, minutes", "Интервал, минуты", "Interval, minute")) }, singleLine = true)
            LessonTextField(duration, { duration = it.take(3) }, label = { Text(w.t("Duration, minutes", "Длительность, минуты", "Durată, minute")) }, singleLine = true)
            LessonFilterChip(questionFirst, { questionFirst = !questionFirst },
                label = { Text(w.t("Question first", "Сначала вопрос", "Întâi întrebarea")) })
            Text(w.t("Android may delay notification updates in the background.",
                "В фоне Android может задерживать обновление уведомлений.",
                "Android poate întârzia actualizarea notificării în fundal."))
        } },
        confirmButton = { LessonTextButton(enabled = !busy && deck > 0 && minutes != null && total != null,
            onClick = { if (minutes != null && total != null) onStart(deck, minutes, total, questionFirst) }) {
            Text(w.t("Start", "Начать", "Pornește"))
        } },
        dismissButton = { LessonTextButton(enabled = !busy, onClick = onDismiss) { Text(w.cancel) } })
}
