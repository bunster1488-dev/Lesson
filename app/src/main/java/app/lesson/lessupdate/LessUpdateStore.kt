package app.lesson.lessupdate

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import app.lesson.MainActivity
import app.lesson.R
import app.lesson.data.LessonDatabase
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.system.buildLiveUpdate
import app.lesson.ui.PreferencesStore
import app.lesson.ui.Words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.UUID

internal enum class ReminderKind { CUSTOM, HOMEWORK, EXAM, STUDY_PACK, FLASHCARDS, WORDS, DEFINITIONS }

internal data class StudyReminder(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val details: String = "",
    val date: LocalDate,
    val time: LocalTime,
    val days: Int = 0,
    val kind: ReminderKind = ReminderKind.CUSTOM,
    val enabled: Boolean = true,
    val deckId: Long? = null,
    val delivered: Long = 0L,
    val missed: Boolean = false,
    val scheduledFor: Long = 0L,
    val snoozedUntil: Long = 0L,
    val handledOccurrence: Long = 0L,
    val handledAction: String = "",
    val shareWithWear: Boolean = true,
) {
    init {
        require(UUID.fromString(id).toString() == id)
        require(title.isNotBlank() && title.length <= 120 && details.length <= 600)
        require(date.year in 2000..2200 && days in 0..127 && time.second == 0 && time.nano == 0)
        require(deckId == null || deckId > 0)
        require(scheduledFor >= 0 && snoozedUntil >= 0 && handledOccurrence in 0..delivered)
    }

    fun next(now: ZonedDateTime): ZonedDateTime? {
        if (!enabled) return null
        val start = maxOf(date, now.toLocalDate())
        val window = if (days == 0) 0L..0L else 0L..7L
        return window.asSequence().map(start::plusDays).filter { day ->
            (days == 0 && day == date) || (days and (1 shl (day.dayOfWeek.value - 1))) != 0
        }.map { it.atTime(time).atZone(now.zone) }.firstOrNull {
            it.isAfter(now) && it.toInstant().toEpochMilli() > delivered
        }
    }

    val isActionable: Boolean get() = delivered > 0 && !missed && handledOccurrence != delivered

    val isScheduled: Boolean get() = enabled || snoozedUntil > 0L

    fun nextDelivery(now: ZonedDateTime): ZonedDateTime? {
        val regular = next(now)
        val snoozed = snoozedUntil.takeIf { it > delivered && it > now.toInstant().toEpochMilli() }
            ?.let { Instant.ofEpochMilli(it).atZone(now.zone) } ?: return regular
        return if (regular == null || snoozed.isBefore(regular)) snoozed else regular
    }

    fun json() = JSONObject().put("id", id).put("title", title).put("details", details)
        .put("date", date.toString()).put("time", time.toString()).put("days", days).put("kind", kind.name)
        .put("enabled", enabled).put("deckId", deckId ?: 0L).put("delivered", delivered).put("missed", missed)
        .put("scheduledFor", scheduledFor).put("snoozedUntil", snoozedUntil)
        .put("handledOccurrence", handledOccurrence).put("handledAction", handledAction)
        .put("shareWithWear", shareWithWear)

    companion object {
        fun read(value: JSONObject) = StudyReminder(
            value.getString("id"), value.getString("title"), value.optString("details"),
            LocalDate.parse(value.getString("date")), LocalTime.parse(value.getString("time")),
            value.getInt("days"), ReminderKind.valueOf(value.getString("kind")), value.getBoolean("enabled"),
            value.optLong("deckId").takeIf { it > 0 }, value.optLong("delivered"), value.optBoolean("missed"),
            value.optLong("scheduledFor"), value.optLong("snoozedUntil"), value.optLong("handledOccurrence"),
            value.optString("handledAction"), value.optBoolean("shareWithWear", true),
        )
    }
}

internal data class LessUpdateLink(val sequence: Int, val reminderId: String? = null, val card: CardReviewTarget? = null)

internal data class CardReviewTarget(val deckId: Long, val cardId: Long)

internal data class CardRotation(
    val deckId: Long,
    val interval: Long,
    val started: Long,
    val ends: Long,
    val turnStarted: Long,
    val index: Int = 0,
    val questionFirst: Boolean = true,
    val pausedAt: Long = 0L,
) {
    fun json() = JSONObject().put("deckId", deckId).put("interval", interval)
        .put("started", started).put("ends", ends).put("turnStarted", turnStarted)
        .put("index", index).put("questionFirst", questionFirst).put("pausedAt", pausedAt)

    companion object {
        fun read(value: JSONObject) = CardRotation(
            value.getLong("deckId"), value.getLong("interval"), value.getLong("started"),
            value.getLong("ends"), value.getLong("turnStarted"), value.getInt("index"),
            value.getBoolean("questionFirst"), value.getLong("pausedAt"),
        )
    }
}

internal class LessUpdateStore private constructor(private val app: Context) {
    private val preferences by lazy { app.getSharedPreferences("lesson-lessupdate", Context.MODE_PRIVATE) }
    private val mutex = Mutex()
    private val rotationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var foregroundTick: Job? = null
    private val reminderData = MutableStateFlow<List<StudyReminder>>(emptyList())
    private val rotationData = MutableStateFlow<CardRotation?>(null)
    val reminders = reminderData.asStateFlow()
    val rotation = rotationData.asStateFlow()
    private val manager get() = app.getSystemService(NotificationManager::class.java)
    private val alarms get() = app.getSystemService(AlarmManager::class.java)
    private val cards get() = LessonDatabase.get(app).lessCardsDao()
    private var loaded = false

    private fun load() {
        if (loaded) return
        val list = JSONArray(preferences.getString("reminders", "[]"))
        reminderData.value = (0 until list.length()).map { StudyReminder.read(list.getJSONObject(it)) }
        rotationData.value = preferences.getString("rotation", null)?.let { CardRotation.read(JSONObject(it)) }
        loaded = true
    }

    private fun persistReminders(items: List<StudyReminder>) {
        check(preferences.edit().putString("reminders", JSONArray(items.map(StudyReminder::json)).toString()).commit())
        reminderData.value = items
    }

    suspend fun save(reminder: StudyReminder, expected: StudyReminder? = null): StudyReminder = mutex.withLock {
        load()
        val items = reminderData.value
        val previous = items.firstOrNull { it.id == reminder.id }
        if (expected != null) check(previous == expected)
        check(items.size < 128 || previous != null)
        check(reminder.deckId?.let { cards.hasDeck(it) } != false)
        check(items.none {
            it.id != reminder.id && it.enabled && reminder.enabled && it.title.equals(reminder.title, true) &&
                (it.date == reminder.date || (it.days != 0 && reminder.days != 0)) &&
                it.time == reminder.time && it.days == reminder.days && it.deckId == reminder.deckId
        })
        val sameSchedule = previous?.let { it.date == reminder.date && it.time == reminder.time && it.days == reminder.days } == true
        val oldDelivery = previous?.takeIf { sameSchedule }
        val keepPending = oldDelivery?.enabled == reminder.enabled
        val disabled = previous?.enabled == true && !reminder.enabled
        val updated = plan(reminder.copy(
            delivered = oldDelivery?.delivered ?: 0L,
            missed = oldDelivery?.missed == true,
            scheduledFor = oldDelivery?.scheduledFor?.takeIf { keepPending } ?: 0L,
            snoozedUntil = oldDelivery?.snoozedUntil?.takeIf { keepPending } ?: 0L,
            handledOccurrence = if (disabled) oldDelivery?.delivered ?: 0L else oldDelivery?.handledOccurrence ?: 0L,
            handledAction = oldDelivery?.handledAction.orEmpty().takeUnless { disabled }.orEmpty(),
        ), ZonedDateTime.now())
        check(!updated.enabled || updated.scheduledFor > 0)
        persistReminders(items.filterNot { it.id == reminder.id } + updated)
        if (!sameSchedule || !updated.enabled) manager.cancel(updated.id, REMINDER_NOTIFICATION)
        schedule(updated, previous)
        updated
    }

    suspend fun delete(id: String, expected: StudyReminder? = null) = mutex.withLock {
        load()
        val previous = reminderData.value.firstOrNull { it.id == id }
        if (expected != null) check(previous == expected)
        persistReminders(reminderData.value.filterNot { it.id == id })
        previous?.let { cancelReminder(it.id, it.scheduledFor) }
        cancelReminder(id, 0L)
        manager.cancel(id, REMINDER_NOTIFICATION)
    }

    suspend fun cancelSnooze(expected: StudyReminder) = mutex.withLock {
        load()
        check(expected.snoozedUntil > 0L && expected in reminderData.value)
        val updated = plan(expected.copy(snoozedUntil = 0L), ZonedDateTime.now())
        persistReminders(reminderData.value.map { if (it.id == updated.id) updated else it })
        schedule(updated, expected)
    }

    suspend fun initialize() = mutex.withLock { load() }

    suspend fun backup(): JSONArray = mutex.withLock {
        load()
        val deckIds = cards.allDecks().mapTo(hashSetOf()) { it.id }
        JSONArray(reminderData.value.map { item ->
            item.copy(deckId = item.deckId?.takeIf { it in deckIds }, scheduledFor = 0L).json()
        })
    }

    suspend fun restore(items: List<StudyReminder>) = mutex.withLock {
        load()
        val previous = reminderData.value
        val now = ZonedDateTime.now()
        val restored = items.map { plan(it.copy(scheduledFor = 0L), now) }
        persistReminders(restored)
        previous.forEach { item ->
            cancelReminder(item.id, item.scheduledFor)
            cancelReminder(item.id, 0L)
            manager.cancel(item.id, REMINDER_NOTIFICATION)
        }
        saveRotation(null)
        restored.forEach { schedule(it) }
    }

    suspend fun refresh(boot: Boolean = false, zoneChanged: Boolean = false) = mutex.withLock {
        load()
        val previous = reminderData.value
        val now = ZonedDateTime.now()
        val updated = previous.map { plan(it, now, keepDue = !zoneChanged) }
        if (updated != previous) persistReminders(updated)
        updated.zip(previous).forEach { (item, before) -> schedule(item, before) }
        if (boot) saveRotation(null) else refreshRotation()
    }

    private fun plan(reminder: StudyReminder, now: ZonedDateTime, keepDue: Boolean = true): StudyReminder {
        val pending = reminder.scheduledFor.takeIf { keepDue && it in 1..now.toInstant().toEpochMilli() &&
            reminder.matchesDelivery(it, now) }
        return reminder.copy(scheduledFor = pending ?: reminder.nextDelivery(now)?.toInstant()?.toEpochMilli() ?: 0L)
    }

    private fun StudyReminder.matchesDelivery(time: Long, now: ZonedDateTime) = time > delivered &&
        nextDelivery(Instant.ofEpochMilli(time - 1L).atZone(now.zone))?.toInstant()?.toEpochMilli() == time

    private fun reminderIntent(id: String, time: Long) = Intent(app, LessUpdateReceiver::class.java).setAction(REMINDER)
        .setData(Uri.fromParts("lesson-reminder", if (time == 0L) id else "$id/$time", null)).putExtra("time", time)

    private fun cancelReminder(id: String, time: Long) {
        PendingIntent.getBroadcast(app, 0, reminderIntent(id, time),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let { alarms.cancel(it); it.cancel() }
    }

    private fun schedule(reminder: StudyReminder, previous: StudyReminder? = null) {
        val time = reminder.scheduledFor
        if (previous != null && previous.scheduledFor != time) cancelReminder(reminder.id, previous.scheduledFor)
        if (time == 0L) return
        val pending = PendingIntent.getBroadcast(app, 0, reminderIntent(reminder.id, time),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending)
                return
            } catch (_: SecurityException) {
                // Access may be revoked between checking it and calling AlarmManager.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending)
    }

    suspend fun deliver(id: String, occurrence: Long) = mutex.withLock {
        load()
        val reminder = reminderData.value.firstOrNull { it.id == id } ?: return@withLock
        val now = ZonedDateTime.now()
        if (occurrence <= 0 || occurrence > now.toInstant().toEpochMilli() ||
            (reminder.scheduledFor != 0L && reminder.scheduledFor != occurrence) ||
            !reminder.matchesDelivery(occurrence, now)) return@withLock
        manager.createNotificationChannel(NotificationChannel(REMINDERS_CHANNEL, "LessUpdate", NotificationManager.IMPORTANCE_DEFAULT))
        val canPost = canPost(REMINDERS_CHANNEL)
        val updated = plan(reminder.copy(
            enabled = reminder.enabled && reminder.days != 0, delivered = occurrence, missed = !canPost,
            scheduledFor = 0L, snoozedUntil = reminder.snoozedUntil.takeIf { it > occurrence } ?: 0L,
        ), now)
        persistReminders(reminderData.value.map { if (it.id == id) updated else it })
        schedule(updated, reminder)
        if (!canPost) return@withLock
        val words = words()
        val open = PendingIntent.getActivity(app, 0,
            Intent(app, MainActivity::class.java).setAction(OPEN_REMINDER)
                .setData(Uri.fromParts("lesson-reminder", id, null)).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notice = Notification.Builder(app, REMINDERS_CHANNEL).setSmallIcon(R.drawable.ic_stat_lesson)
            .setContentTitle(reminder.title).setContentText(reminder.details.ifBlank { reminder.kind.label(words) })
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(open)
            .addAction(reminderAction(COMPLETE, words.t("Complete", "Завершить", "Finalizează"), id, occurrence))
            .addAction(reminderAction(SNOOZE, words.t("Snooze 5 min", "Отложить на 5 мин", "Amână 5 min"), id, occurrence))
            .build()
        try {
            manager.notify(id, REMINDER_NOTIFICATION, notice)
        } catch (exception: SecurityException) {
            persistReminders(reminderData.value.map { if (it.id == id) updated.copy(missed = true) else it })
        }
    }

    private fun reminderAction(action: String, label: String, id: String, occurrence: Long): Notification.Action {
        val pending = PendingIntent.getBroadcast(app, 0, reminderIntent(id, occurrence).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(null, label, pending).build()
    }

    suspend fun complete(id: String, occurrence: Long, fromWear: Boolean = false) = handleReminder(id, occurrence, COMPLETE, fromWear)

    suspend fun snooze(id: String, occurrence: Long, fromWear: Boolean = false) = handleReminder(id, occurrence, SNOOZE, fromWear)

    suspend fun disableRepeatFromWear(id: String, occurrence: Long) = handleReminder(id, occurrence, DISABLE_REPEAT, fromWear = true)

    private suspend fun handleReminder(id: String, occurrence: Long, action: String, fromWear: Boolean): Boolean = mutex.withLock {
        load()
        val reminder = reminderData.value.firstOrNull { it.id == id } ?: return@withLock false
        if (fromWear && !reminder.shareWithWear) return@withLock false
        if (occurrence > 0 && reminder.handledOccurrence == occurrence) return@withLock reminder.handledAction == action
        if (!reminder.isActionable || occurrence != reminder.delivered) return@withLock false
        if (action == DISABLE_REPEAT && (!reminder.enabled || reminder.days == 0)) return@withLock false
        val now = ZonedDateTime.now()
        val updated = plan(reminder.copy(
            enabled = reminder.enabled && action != DISABLE_REPEAT,
            handledOccurrence = occurrence, handledAction = action,
            snoozedUntil = if (action == SNOOZE) now.plusMinutes(5).toInstant().toEpochMilli() else 0L,
        ), now)
        persistReminders(reminderData.value.map { if (it.id == id) updated else it })
        schedule(updated, reminder)
        manager.cancel(id, REMINDER_NOTIFICATION)
        true
    }

    suspend fun start(deckId: Long, interval: Int, duration: Int, questionFirst: Boolean) = mutex.withLock {
        require(interval in 1..30 && duration in interval..180)
        load()
        check(rotationAllowed() && cardsFor(deckId).isNotEmpty())
        val now = SystemClock.elapsedRealtime()
        saveRotation(CardRotation(deckId, interval * 60_000L, now, now + duration * 60_000L, now, questionFirst = questionFirst))
        refreshRotation()
    }

    suspend fun control(action: String, sessionId: Long) = mutex.withLock {
        load()
        val current = rotationData.value ?: return@withLock
        if (current.started != sessionId) return@withLock
        val now = SystemClock.elapsedRealtime()
        val updated = when (action) {
            PAUSE -> if (current.pausedAt == 0L) current.copy(pausedAt = now) else current
            RESUME -> if (current.pausedAt != 0L) {
                val shift = (now - current.pausedAt).coerceAtLeast(0L)
                current.copy(pausedAt = 0L, turnStarted = current.turnStarted + shift, ends = current.ends + shift)
            } else current
            NEXT -> if (current.pausedAt == 0L) current.copy(index = current.index + 1, turnStarted = now)
                else current.copy(index = current.index + 1, turnStarted = current.pausedAt)
            STOP -> null
            TICK -> current
            else -> return@withLock
        }
        if (updated != current) saveRotation(updated)
        refreshRotation()
    }

    private fun tickIntent(sessionId: Long) = PendingIntent.getBroadcast(
        app, 0, Intent(app, LessUpdateReceiver::class.java).setAction(TICK)
            .setData(Uri.fromParts("lesson-rotation", sessionId.toString(), null))
            .putExtra("sessionId", sessionId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun saveRotation(session: CardRotation?) {
        val before = rotationData.value
        check(preferences.edit().putString("rotation", session?.json()?.toString()).commit())
        rotationData.value = session
        if (session == null || before?.started != session.started) {
            before?.let { alarms.cancel(tickIntent(it.started)) }
        }
        if (session == null) {
            foregroundTick?.cancel()
            foregroundTick = null
            manager.cancel(ROTATION_NOTIFICATION)
        }
    }

    private suspend fun cardsFor(deckId: Long) = cards.observeCards().first()
        .filter { it.deckId == deckId && it.dueEpochDay <= LocalDate.now().toEpochDay() }.take(128)

    private suspend fun words(): Words {
        val language = PreferencesStore(app).flow.first().language
        return Words(language.takeUnless { it == "system" } ?: java.util.Locale.getDefault().language)
    }

    private fun canPost(channelId: String): Boolean = manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(channelId)?.importance?.let { it > NotificationManager.IMPORTANCE_NONE } == true

    private fun rotationAllowed(): Boolean {
        manager.createNotificationChannel(NotificationChannel(CARDS_CHANNEL, "LessCards · LessUpdate", NotificationManager.IMPORTANCE_LOW))
        return canPost(CARDS_CHANNEL)
    }

    private suspend fun refreshRotation() {
        var session = rotationData.value ?: return
        val now = SystemClock.elapsedRealtime()
        if (now < session.started || (session.pausedAt == 0L && now >= session.ends) || !rotationAllowed()) {
            saveRotation(null)
            return
        }
        val deck = cardsFor(session.deckId)
        if (deck.isEmpty()) {
            saveRotation(null)
            return
        }
        val effectiveNow = session.pausedAt.takeIf { it != 0L } ?: now
        val transitions = ((effectiveNow - session.turnStarted) / session.interval).coerceAtLeast(0)
        if (transitions > 0) {
            session = session.copy(index = ((session.index + transitions) % deck.size).toInt(),
                turnStarted = session.turnStarted + transitions * session.interval)
            saveRotation(session)
        }
        val card = deck[session.index.mod(deck.size)]
        val showAnswer = !session.questionFirst || effectiveNow - session.turnStarted >= session.interval / 2
        val notice = cardNotice(session, card, showAnswer, words())
        if (!canPost(CARDS_CHANNEL)) {
            saveRotation(null)
            return
        }
        try {
            manager.notify(ROTATION_NOTIFICATION, notice)
        } catch (_: SecurityException) {
            saveRotation(null)
            return
        }
        val tick = tickIntent(session.started)
        foregroundTick?.cancel()
        foregroundTick = null
        if (session.pausedAt != 0L) alarms.cancel(tick)
        else {
            val next = session.turnStarted + if (showAnswer) session.interval else session.interval / 2
            val deadline = minOf(next, session.ends)
            alarms.set(AlarmManager.ELAPSED_REALTIME, deadline, tick)
            foregroundTick = rotationScope.launch(Dispatchers.IO) {
                delay((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
                control(TICK, session.started)
            }
        }
    }

    private fun cardNotice(session: CardRotation, card: LessCardsCardEntity, showAnswer: Boolean, words: Words): Notification {
        val open = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java).setAction(OPEN_CARD)
            .setData(Uri.parse("lesson-card:${card.deckId}/${card.id}")).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val paused = session.pausedAt != 0L
        val body = if (showAnswer) card.back.take(220) else words.t("Open to review", "Открыть для повторения", "Deschide pentru recapitulare")
        return Notification.Builder(app, CARDS_CHANNEL).setSmallIcon(R.drawable.ic_stat_lesson)
            .setContentTitle(card.front.take(120)).setContentText(body).setContentIntent(open)
            .setOngoing(!paused).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .apply {
                if (!paused) {
                    setTimeoutAfter((session.ends - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
                    if (Build.VERSION.SDK_INT >= 36) {
                        addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
                    }
                }
                fun action(name: String, label: String) {
                    val pending = PendingIntent.getBroadcast(app, 0, Intent(app, LessUpdateReceiver::class.java)
                        .setAction(name).putExtra("sessionId", session.started)
                        .setData(Uri.fromParts("lesson-rotation", session.started.toString(), null)),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    addAction(Notification.Action.Builder(null, label, pending).build())
                }
                if (paused) action(RESUME, words.t("Resume", "Продолжить", "Continuă"))
                else action(PAUSE, words.t("Pause", "Пауза", "Pauză"))
                action(NEXT, words.t("Next", "Дальше", "Următoarea"))
                action(STOP, words.t("End", "Завершить", "Încheie"))
            }.buildLiveUpdate(requested = !paused)
    }

    companion object {
        private const val REMINDERS_CHANNEL = "lesson_study_reminders"
        internal const val CARDS_CHANNEL = "lesson_card_review_rotation"
        private const val ROTATION_NOTIFICATION = 4530
        private const val REMINDER_NOTIFICATION = 4531
        internal const val REMINDER = "app.lesson.lessupdate.REMINDER"
        internal const val COMPLETE = "app.lesson.lessupdate.COMPLETE"
        internal const val SNOOZE = "app.lesson.lessupdate.SNOOZE"
        private const val DISABLE_REPEAT = "app.lesson.lessupdate.DISABLE_REPEAT"
        internal const val OPEN_REMINDER = "app.lesson.lessupdate.OPEN_REMINDER"
        internal const val OPEN_CARD = "app.lesson.lessupdate.OPEN_CARD"
        internal const val TICK = "app.lesson.lessupdate.TICK"
        internal const val NEXT = "app.lesson.lessupdate.NEXT"
        internal const val STOP = "app.lesson.lessupdate.STOP"
        internal const val PAUSE = "app.lesson.lessupdate.PAUSE"
        internal const val RESUME = "app.lesson.lessupdate.RESUME"
        @Volatile private var instance: LessUpdateStore? = null

        fun get(context: Context): LessUpdateStore = instance ?: synchronized(this) {
            instance ?: LessUpdateStore(context.applicationContext).also { instance = it }
        }
    }
}

class LessUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = LessUpdateStore.get(context)
        val pending = goAsync()
        scope.launch {
            try {
                when (intent.action) {
                    LessUpdateStore.REMINDER, LessUpdateStore.COMPLETE, LessUpdateStore.SNOOZE -> {
                        val time = intent.getLongExtra("time", 0L)
                        val data = intent.data?.takeIf { it.scheme == "lesson-reminder" }?.schemeSpecificPart
                        val id = data?.substringBefore('/')
                        if (id != null && (data == "$id/$time" || (data == id && intent.action == LessUpdateStore.REMINDER))) {
                            when (intent.action) {
                                LessUpdateStore.REMINDER -> store.deliver(id, time)
                                LessUpdateStore.COMPLETE -> store.complete(id, time)
                                LessUpdateStore.SNOOZE -> store.snooze(id, time)
                            }
                        }
                    }
                    LessUpdateStore.TICK, LessUpdateStore.NEXT, LessUpdateStore.STOP,
                    LessUpdateStore.PAUSE, LessUpdateStore.RESUME -> {
                        store.control(intent.action.orEmpty(), intent.getLongExtra("sessionId", -1L))
                    }
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED,
                    Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED,
                    AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                        store.refresh(boot = intent.action == Intent.ACTION_BOOT_COMPLETED,
                            zoneChanged = intent.action == Intent.ACTION_TIMEZONE_CHANGED)
                    }
                }
            } catch (error: Exception) {
                android.util.Log.w("LessUpdate", "Could not process scheduled update", error)
            } finally {
                pending.finish()
            }
        }
    }
    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
