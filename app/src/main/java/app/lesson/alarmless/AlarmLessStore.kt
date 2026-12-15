package app.lesson.alarmless

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonTimetable
import app.lesson.data.ScheduleChangeResolver
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsRating
import app.lesson.lesscards.LessCardsSchedule
import app.lesson.ui.PreferencesStore
import java.security.MessageDigest
import java.text.Normalizer
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal enum class AlarmChangeStatus { SCHEDULED, SAVED, ACCESS_REQUIRED, CONFLICT, INVALID }
internal data class AlarmChange(val status: AlarmChangeStatus, val alarm: AlarmLessEntity? = null, val next: Long? = null)
internal enum class WearAlarmEditResult { OK, CONFLICT, INVALID, ACCESS_REQUIRED, SHARING_OFF }
private class RollbackWearEdit(val result: WearAlarmEditResult) : RuntimeException()

class AlarmLessStore internal constructor(
    private val context: Context,
    private val database: LessonDatabase = LessonDatabase.get(context),
) {
    private val dao = database.alarmLessDao()
    private val cards = database.lessCardsDao()
    private val lesson = database.dao()
    private val system = AlarmLessSystem(context)
    private val lock = Mutex()

    internal val alarms = dao.observeAlarms()
    internal val openOccurrences = dao.observeOpenOccurrences()
    internal val history = dao.observeHistory()
    internal val decks = cards.observeDecks()
    internal val subjects = lesson.observeSubjects()
    internal val deckSubjects = dao.observeDeckSubjects()

    suspend fun alarm(id: String): AlarmLessEntity? = dao.alarm(id)
    internal fun canDeliverStandardAlarm(): Boolean =
        system.access() == AlarmAccess.READY && !system.channelDisabled(AlarmMode.NORMAL.name)
    suspend fun allAlarms(): List<AlarmLessEntity> = dao.alarms()
    suspend fun activeAlarms(): List<AlarmOccurrenceEntity> = dao.activeAlarms()

    internal suspend fun wearEditOccurrence(alarm: AlarmLessEntity): AlarmOccurrenceEntity? = lock.withLock {
        if (alarm.revision == Long.MAX_VALUE || dao.alarm(alarm.id) != alarm) return@withLock null
        editableOccurrence(alarm, ZoneId.systemDefault())
    }

    private suspend fun editableOccurrence(alarm: AlarmLessEntity, zone: ZoneId): AlarmOccurrenceEntity? {
        if (!alarm.enabled || alarm.mode != AlarmMode.NORMAL.name || alarm.daysMask != 0 ||
            alarm.revision <= 0 || !validAlarmStructure(alarm)) return null
        val day = LocalDate.ofEpochDay(alarm.dateEpochDay ?: return null)
        val local = day.atTime(alarm.minuteOfDay / 60, alarm.minuteOfDay % 60)
        val offset = zone.rules.getValidOffsets(local).singleOrNull() ?: return null
        return dao.openOccurrences(alarm.id).singleOrNull()?.takeIf {
            it.state == AlarmOccurrenceEntity.PENDING && !it.snoozed && it.firedAt == null &&
                it.alarmRevision == alarm.revision && it.scheduledAt == local.toInstant(offset).toEpochMilli() &&
                it.scheduledAt > System.currentTimeMillis() && isAlarmId(it.id)
        }
    }

    /** Time-only CAS. The replacement occurrence doubles as a durable receipt for a lost ACK. */
    internal suspend fun rescheduleFromWear(
        alarmId: String, baseRevision: Long, editOccurrenceId: String, requestId: String, target: LocalDateTime,
        sharingAllowed: () -> Boolean,
    ): WearAlarmEditResult = lock.withLock {
        if (!sharingAllowed()) return@withLock WearAlarmEditResult.SHARING_OFF
        if (baseRevision !in 1L until Long.MAX_VALUE) return@withLock WearAlarmEditResult.CONFLICT
        val receipt = UUID.nameUUIDFromBytes(
            "wear:ALARM_UPDATE:1:$requestId:$alarmId:$baseRevision:$editOccurrenceId:$target".toByteArray(Charsets.UTF_8),
        ).toString()
        // A disconnect may lose the ACK, but must not interrupt the OS/Room handover.
        withContext(NonCancellable) {
            var provisional: AlarmOccurrenceEntity? = null
            var obsolete: AlarmOccurrenceEntity? = null
            val result = try {
                database.withTransaction {
                    val zone = ZoneId.systemDefault()
                    val alarm = dao.alarm(alarmId) ?: return@withTransaction WearAlarmEditResult.CONFLICT
                    val pending = editableOccurrence(alarm, zone) ?: return@withTransaction WearAlarmEditResult.CONFLICT
                    if (alarm.revision == baseRevision + 1 && pending.id == receipt) {
                        return@withTransaction if (canDeliverStandardAlarm()) WearAlarmEditResult.OK
                            else WearAlarmEditResult.ACCESS_REQUIRED
                    }
                    if (alarm.revision != baseRevision || pending.id != editOccurrenceId) {
                        return@withTransaction WearAlarmEditResult.CONFLICT
                    }
                    val offset = zone.rules.getValidOffsets(target).singleOrNull()
                        ?: return@withTransaction WearAlarmEditResult.INVALID
                    val at = target.toInstant(offset).toEpochMilli()
                    if (target.year !in 2000..2200 || target.second != 0 || target.nano != 0 ||
                        at <= System.currentTimeMillis() || at == pending.scheduledAt) {
                        return@withTransaction WearAlarmEditResult.INVALID
                    }
                    if (!canDeliverStandardAlarm()) return@withTransaction WearAlarmEditResult.ACCESS_REQUIRED
                    val updated = alarm.copy(
                        revision = baseRevision + 1, dateEpochDay = target.toLocalDate().toEpochDay(),
                        minuteOfDay = target.hour * 60 + target.minute,
                    )
                    val replacement = AlarmOccurrenceEntity(
                        id = receipt, alarmId = alarm.id, alarmRevision = updated.revision,
                        scheduledAt = at, localEpochDay = updated.dateEpochDay,
                    )
                    dao.saveAlarm(updated)
                    dao.saveOccurrence(replacement)
                    // fire() takes the same lock. The old OS alarm remains armed until commit;
                    // either receiver can only see a committed row with its own occurrence ID.
                    if (!sharingAllowed()) throw RollbackWearEdit(WearAlarmEditResult.SHARING_OFF)
                    val cutoff = System.currentTimeMillis() + 1_000L
                    if (zone != ZoneId.systemDefault() || pending.scheduledAt <= cutoff) {
                        throw RollbackWearEdit(WearAlarmEditResult.CONFLICT)
                    }
                    if (at <= cutoff) throw RollbackWearEdit(WearAlarmEditResult.INVALID)
                    provisional = replacement
                    if (!system.schedule(updated, replacement)) throw RollbackWearEdit(WearAlarmEditResult.ACCESS_REQUIRED)
                    dao.removePending(pending.id)
                    obsolete = pending
                    WearAlarmEditResult.OK
                }
            } catch (failure: Throwable) {
                provisional?.let { runCatching { system.cancel(it) } }
                if (failure is RollbackWearEdit) return@withContext failure.result
                throw failure
            }
            obsolete?.let { runCatching { system.cancel(it) } }
            result
        }
    }

    internal suspend fun backupSnapshot(): AlarmLessBackup.Snapshot = lock.withLock {
        database.withTransaction { AlarmLessBackup.Snapshot(dao.alarms(), dao.deckSubjects()) }
    }

    internal suspend fun restoreBackup(snapshot: AlarmLessBackup.Snapshot) {
        lock.withLock {
            val now = Instant.now()
            val zone = ZoneId.systemDefault()
            val old = dao.alarms()
            val replaced = database.withTransaction {
                val subjectIds = lesson.allSubjects().mapTo(hashSetOf()) { it.id }
                val deckIds = cards.allDecks().mapTo(hashSetOf()) { it.id }
                require(snapshot.links.all { it.deckId in deckIds && it.subjectId in subjectIds })
                require(snapshot.alarms.all { (it.deckId == null || it.deckId in deckIds) && (it.subjectId == null || it.subjectId in subjectIds) })
                val events = old.flatMap { dao.openOccurrences(it.id) }
                val oldRevisions = old.associate { it.id to it.revision }
                dao.clearOccurrences()
                dao.clearDeckSubjects()
                dao.clearAlarms()
                snapshot.links.forEach { dao.saveDeckSubject(it) }
                snapshot.alarms.forEach { alarm ->
                    val restored = alarm.copy(revision = (oldRevisions[alarm.id] ?: 0) + 1)
                    dao.saveAlarm(restored.copy(enabled = restored.enabled && AlarmTime.next(restored, now, zone) != null))
                }
                events
            }
            cancelOpen(replaced)
        }
        reconcile()
    }

    internal suspend fun linkDeckSubject(deckId: Long, subjectId: Long?) {
        database.withTransaction {
            if (subjectId == null) dao.removeDeckSubject(deckId)
            else if (cards.hasDeck(deckId) && lesson.allSubjects().any { it.id == subjectId }) {
                dao.saveDeckSubject(AlarmDeckSubjectEntity(deckId, subjectId))
            }
        }
    }

    internal suspend fun save(value: AlarmLessEntity, expectedRevision: Long? = null): AlarmChange = lock.withLock {
        val old = dao.alarm(value.id)
        if (expectedRevision != old?.revision) return@withLock AlarmChange(AlarmChangeStatus.CONFLICT)
        val nextAlarm = value.copy(title = value.title.trim(), reminder = value.reminder.trim(), revision = (old?.revision ?: 0) + 1)
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        if (nextAlarm.enabled && !isValid(nextAlarm)) return@withLock AlarmChange(AlarmChangeStatus.INVALID)
        val planned = AlarmTime.next(nextAlarm, now, zone)
        if (nextAlarm.enabled && planned == null) return@withLock AlarmChange(AlarmChangeStatus.INVALID)
        val obsolete = database.withTransaction {
            val open = dao.openOccurrences(nextAlarm.id)
            dao.saveAlarm(nextAlarm)
            removeOpen(open, now.toEpochMilli())
            open
        }
        cancelOpen(obsolete)
        if (!nextAlarm.enabled) return@withLock AlarmChange(AlarmChangeStatus.SAVED, nextAlarm)
        arm(nextAlarm, checkNotNull(planned), zone)
    }

    internal suspend fun setEnabled(id: String, expectedRevision: Long, enabled: Boolean): AlarmChange {
        val existing = dao.alarm(id) ?: return AlarmChange(AlarmChangeStatus.CONFLICT)
        return save(existing.copy(enabled = enabled), expectedRevision)
    }

    internal suspend fun delete(id: String, expectedRevision: Long): Boolean = lock.withLock {
        val old = dao.alarm(id) ?: return@withLock false
        if (old.revision != expectedRevision) return@withLock false
        val open = database.withTransaction {
            val events = dao.openOccurrences(id)
            dao.deleteAlarm(id)
            removeOpen(events, System.currentTimeMillis())
            events
        }
        cancelOpen(open)
        true
    }

    internal suspend fun reconcile(clockChanged: Boolean = false) = lock.withLock {
        runCatching { system.refreshLanguage() }
        system.ensureChannels()
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        for (alarm in dao.alarms()) {
            val pending = dao.regularOccurrence(alarm.id)
            if (pending != null && !clockChanged && alarm.enabled && pending.alarmRevision == alarm.revision &&
                pending.scheduledAt in (now.toEpochMilli() - RECENT_DELIVERY_MS)..now.toEpochMilli()
            ) {
                system.schedule(alarm, pending)
            } else {
                val next = nextRegular(alarm, now, zone)
                when {
                    pending != null && pending.alarmRevision == alarm.revision && next?.toEpochMilli() == pending.scheduledAt ->
                        system.schedule(alarm, pending)
                    next != null -> {
                        pending?.let { discardPending(it) }
                        arm(alarm, next, zone)
                    }
                    else -> {
                        pending?.let { discardPending(it) }
                        if (alarm.enabled && alarm.daysMask == 0) dao.saveAlarm(alarm.copy(enabled = false))
                    }
                }
            }
            dao.openOccurrences(alarm.id).forEach { occurrence ->
                when {
                    occurrence.snoozed && occurrence.state == AlarmOccurrenceEntity.PENDING -> {
                        if (occurrence.alarmRevision == alarm.revision && occurrence.scheduledAt >= now.toEpochMilli() - RECENT_DELIVERY_MS) {
                            system.schedule(alarm, occurrence)
                        } else {
                            dao.saveOccurrence(occurrence.copy(state = AlarmOccurrenceEntity.MISSED, endedAt = now.toEpochMilli()))
                            system.cancel(occurrence)
                        }
                    }
                    occurrence.state == AlarmOccurrenceEntity.ACTIVE && now.toEpochMilli() - (occurrence.firedAt ?: 0) > ACTIVE_LIFETIME_MS -> {
                        finish(occurrence, AlarmOccurrenceEntity.MISSED)
                    }
                }
            }
        }
        dao.pruneHistory(now.minus(Duration.ofDays(90)).toEpochMilli())
    }

    internal suspend fun fire(alarmId: String, occurrenceId: String) = lock.withLock {
        val alarm = dao.alarm(alarmId) ?: return@withLock
        val pending = dao.occurrence(occurrenceId) ?: return@withLock
        val now = Instant.now()
        if (pending.alarmId != alarmId || pending.alarmRevision != alarm.revision || pending.state != AlarmOccurrenceEntity.PENDING ||
            (!alarm.enabled && !pending.snoozed) || pending.scheduledAt > now.toEpochMilli() + 1_000
        ) return@withLock
        val occurrence = pending.copy(
            state = AlarmOccurrenceEntity.ACTIVE,
            firedAt = now.toEpochMilli(),
            requiredCount = if (pending.snoozed) pending.requiredCount else if (alarm.mode == AlarmMode.CARDS.name) UNPREPARED_CARDS else 0,
            reminderText = pending.reminderText.ifBlank { alarm.reminder },
        )
        database.withTransaction {
            dao.saveOccurrence(occurrence)
            if (alarm.daysMask == 0 && !pending.snoozed) dao.saveAlarm(alarm.copy(enabled = false))
        }
        runCatching { system.refreshLanguage() }
        system.ensureChannels()
        if (system.access() != AlarmAccess.READY || system.channelDisabled(alarm.mode)) {
            finish(occurrence, AlarmOccurrenceEntity.MISSED)
        } else if (alarm.mode == AlarmMode.REMINDER.name) {
            val reminder = if (occurrence.reminderText.isBlank()) {
                val card = runCatching { selectCards(alarm, 1).firstOrNull() }.getOrNull()
                occurrence.copy(reminderText = card?.let { "${it.front}\n${it.back}" }.orEmpty().take(4_000))
            } else occurrence
            if (reminder != occurrence) dao.saveOccurrence(reminder)
            if (!system.show(alarm, reminder)) finish(reminder, AlarmOccurrenceEntity.MISSED)
        } else if (system.show(alarm, occurrence, initiateFullScreen = true)) {
            AlarmPlaybackService.start(context, alarm.id, occurrence.id)
            if (occurrence.requiredCount == UNPREPARED_CARDS) runCatching { prepareCards(alarm, occurrence) }
        } else {
            finish(occurrence, AlarmOccurrenceEntity.MISSED)
        }
        if (!pending.snoozed && alarm.daysMask != 0) {
            val zone = ZoneId.systemDefault()
            nextRegular(alarm, maxOf(now, Instant.ofEpochMilli(pending.scheduledAt)), zone)?.let { arm(alarm, it, zone) }
        }
    }

    internal suspend fun ringing(occurrenceId: String): AlarmRinging? = lock.withLock {
        val active = dao.occurrence(occurrenceId)?.takeIf { it.state == AlarmOccurrenceEntity.ACTIVE } ?: return@withLock null
        val alarm = dao.alarm(active.alarmId)?.takeIf { it.revision == active.alarmRevision } ?: return@withLock null
        val prepared = if (active.requiredCount == UNPREPARED_CARDS) runCatching { prepareCards(alarm, active) }.getOrDefault(active) else active
        val reviewCards = runCatching {
            dao.reviews(active.id).mapNotNull { review ->
                val card = cards.cardForContext(review.cardId) ?: return@mapNotNull null
                if (card.fingerprint() != review.cardFingerprint || (!review.completed && card.reviewCount != review.expectedReviews)) return@mapNotNull null
                AlarmRingingCard(card, review.expectedReviews, review.completed)
            }
        }.getOrDefault(emptyList())
        AlarmRinging(alarm, prepared, reviewCards, prepared.requiredCount.coerceAtLeast(0))
    }

    internal suspend fun playbackOccurrence(occurrenceId: String): Pair<AlarmLessEntity, AlarmOccurrenceEntity>? {
        val active = dao.occurrence(occurrenceId)?.takeIf { it.state == AlarmOccurrenceEntity.ACTIVE } ?: return null
        val alarm = dao.alarm(active.alarmId)?.takeIf { it.revision == active.alarmRevision } ?: return null
        return alarm to active
    }

    internal suspend fun dismissFromRingingScreen(occurrenceId: String): Boolean {
        val occurrence = dao.occurrence(occurrenceId) ?: return false
        return dismiss(occurrence.alarmId, occurrenceId)
    }

    suspend fun dismiss(alarmId: String, occurrenceId: String): Boolean = lock.withLock {
        val occurrence = active(alarmId, occurrenceId) ?: return@withLock false
        finish(occurrence, AlarmOccurrenceEntity.DISMISSED)
        true
    }

    suspend fun snooze(alarmId: String, occurrenceId: String): Boolean = lock.withLock {
        val occurrence = active(alarmId, occurrenceId) ?: return@withLock false
        val alarm = dao.alarm(alarmId)?.takeIf { it.revision == occurrence.alarmRevision } ?: return@withLock false
        val snoozed = AlarmOccurrenceEntity(
            alarmId = alarm.id, alarmRevision = alarm.revision,
            scheduledAt = System.currentTimeMillis() + alarm.snoozeMinutes * 60_000L,
            snoozed = true, requiredCount = occurrence.requiredCount, reminderText = occurrence.reminderText,
        )
        val previousReviews = dao.reviews(occurrence.id)
        database.withTransaction {
            dao.saveOccurrence(snoozed)
            dao.insertReviews(previousReviews.map { it.copy(occurrenceId = snoozed.id) })
            dao.saveOccurrence(occurrence.copy(state = AlarmOccurrenceEntity.SNOOZED, endedAt = System.currentTimeMillis()))
        }
        if (!system.schedule(alarm, snoozed)) {
            database.withTransaction {
                dao.removePending(snoozed.id)
                dao.saveOccurrence(occurrence)
            }
            return@withLock false
        }
        stopDelivery(occurrence.id)
        true
    }

    internal suspend fun submitReview(
        alarmId: String, occurrenceId: String, cardId: Long, expectedReviews: Long, rating: LessCardsRating, answer: String? = null,
    ): AlarmReviewOutcome = lock.withLock {
        var finished = false
        val outcome = database.withTransaction {
            val occurrence = dao.occurrence(occurrenceId)?.takeIf { it.alarmId == alarmId }
                ?: return@withTransaction AlarmReviewOutcome.UNAVAILABLE
            val reviews = dao.reviews(occurrenceId)
            val review = reviews.firstOrNull { it.cardId == cardId } ?: return@withTransaction AlarmReviewOutcome.UNAVAILABLE
            if (review.lastAppliedExpectedReviews != null && expectedReviews <= review.lastAppliedExpectedReviews) {
                return@withTransaction AlarmReviewOutcome.ALREADY_APPLIED
            }
            val alarm = dao.alarm(alarmId)?.takeIf { it.revision == occurrence.alarmRevision }
            if (occurrence.state != AlarmOccurrenceEntity.ACTIVE || alarm?.mode != AlarmMode.CARDS.name || review.completed ||
                review.expectedReviews != expectedReviews || expectedReviews == Long.MAX_VALUE
            ) return@withTransaction AlarmReviewOutcome.UNAVAILABLE
            val card = cards.cardForContext(cardId)
            val today = LocalDate.now().toEpochDay()
            if (card == null || card.fingerprint() != review.cardFingerprint || card.reviewCount != expectedReviews || card.lastReviewEpochDay > today ||
                (rating == LessCardsRating.AGAIN && card.lapseCount == Long.MAX_VALUE) ||
                (alarm.requireCorrect && rating != LessCardsRating.AGAIN && !matchesAlarmAnswer(answer.orEmpty(), card.back))
            ) return@withTransaction AlarmReviewOutcome.UNAVAILABLE
            val state = LessCardsSchedule.review(card, today, rating)
            val nextDay = state.nextDay(today, rating)
            val changed = if (card.dueEpochDay <= today) {
                cards.recordReview(card.id, today, nextDay, state.interval, state.stability, state.difficulty, state.lapseCount, expectedReviews)
            } else if (alarm.cardSelection != AlarmCardSelection.DUE.name) {
                dao.recordEarlyReview(card.id, today, nextDay, state.interval, state.stability, state.difficulty, state.lapseCount, expectedReviews)
            } else 0
            if (changed != 1) return@withTransaction AlarmReviewOutcome.UNAVAILABLE
            val passed = !alarm.requireCorrect || rating != LessCardsRating.AGAIN
            dao.saveReview(review.copy(
                expectedReviews = expectedReviews + 1, completed = passed,
                lastAppliedExpectedReviews = expectedReviews, rating = rating.name,
            ))
            if (passed && reviews.count { it.completed } + 1 >= occurrence.requiredCount) {
                dao.saveOccurrence(occurrence.copy(state = AlarmOccurrenceEntity.COMPLETED, endedAt = System.currentTimeMillis()))
                finished = true
                AlarmReviewOutcome.COMPLETED
            } else AlarmReviewOutcome.ACCEPTED
        }
        if (finished) stopDelivery(occurrenceId)
        outcome
    }

    suspend fun plannerFacts(): JSONObject {
        val now = Instant.now().atZone(ZoneId.systemDefault())
        val schoolSubjects = lesson.allSubjects()
        val subjectNames = schoolSubjects.associate { it.id to it.name }
        val associations = dao.deckSubjects().associate { it.deckId to it.subjectId }
        val deckList = cards.allDecks().take(30)
        val dueCounts = dao.dueCounts(now.toLocalDate().toEpochDay()).associate { it.deckId to it.dueCount }
        val regular = lesson.allLessons()
        val closures = lesson.allLessonDayClosures().mapTo(hashSetOf()) { it.epochDay }
        val override = lesson.allTemporaryBellOverrides().associateBy { it.epochDay }
        val changes = lesson.allScheduleChanges()
        val className = PreferencesStore(context).flow.first().schoolClass
        val timetable = (0L..6L).flatMap { index ->
            val date = now.toLocalDate().plusDays(index)
            val day = LessonTimetable.lessonsOn(regular, date, date.toEpochDay() in closures, override[date.toEpochDay()])
            val effective = ScheduleChangeResolver.effective(day, schoolSubjects, date, className, changes)
            effective.lessons.filter { date != now.toLocalDate() || it.startMinute + it.durationMinutes > now.hour * 60 + now.minute }
                .map { entry ->
                    JSONObject().put("date", date.toString()).put("startMinute", entry.startMinute)
                        .put("endMinute", entry.startMinute + entry.durationMinutes)
                        .put("subject", effective.replacementSubjectsByLessonId[entry.id]?.name ?: subjectNames[entry.subjectId])
                }
        }
        return JSONObject().put("date", now.toLocalDate().toString()).put("time", now.toLocalTime().withSecond(0).withNano(0).toString())
            .put("zone", now.zone.id).put("alarms", JSONArray(dao.alarms().take(30).map(AlarmToolCodec::encodeAlarm)))
            .put("active", JSONArray(dao.activeAlarms().take(10).map {
                JSONObject().put("alarmId", it.alarmId).put("occurrenceId", it.id)
            })).put("subjects", JSONArray(schoolSubjects.take(30).map { JSONObject().put("id", it.id).put("name", it.name) }))
            .put("decks", JSONArray(deckList.map {
                JSONObject().put("id", it.id).put("name", it.name).put("dueCount", dueCounts[it.id] ?: 0)
                    .put("subjectId", associations[it.id] ?: JSONObject.NULL)
            })).put("upcomingLessons", JSONArray(timetable.take(30)))
    }

    private suspend fun isValid(value: AlarmLessEntity): Boolean = validAlarmStructure(value) &&
        (value.mode == AlarmMode.NORMAL.name || validStudyReferences(value))

    private suspend fun validStudyReferences(value: AlarmLessEntity): Boolean =
        (value.deckId == null || cards.hasDeck(value.deckId)) &&
        (value.subjectId == null || lesson.allSubjects().any { it.id == value.subjectId }) &&
        (value.deckId == null || value.subjectId == null || dao.deckSubjects().any { it.deckId == value.deckId && it.subjectId == value.subjectId })

    private suspend fun active(alarmId: String, id: String): AlarmOccurrenceEntity? = dao.occurrence(id)
        ?.takeIf { it.alarmId == alarmId && it.state == AlarmOccurrenceEntity.ACTIVE }

    private suspend fun prepareCards(alarm: AlarmLessEntity, occurrence: AlarmOccurrenceEntity): AlarmOccurrenceEntity = database.withTransaction {
        val selected = selectCards(alarm, alarm.cardCount)
        dao.insertReviews(selected.mapIndexed { index, card ->
            AlarmReviewEntity(occurrence.id, card.id, card.reviewCount, index, card.fingerprint())
        })
        occurrence.copy(requiredCount = selected.size).also { dao.saveOccurrence(it) }
    }

    private suspend fun selectCards(alarm: AlarmLessEntity, count: Int) = dao.selectCards(
        alarm.deckId, alarm.subjectId, alarm.cardSelection, LocalDate.now().toEpochDay(), count,
    )

    private suspend fun finish(occurrence: AlarmOccurrenceEntity, state: String) {
        dao.saveOccurrence(occurrence.copy(state = state, endedAt = System.currentTimeMillis()))
        stopDelivery(occurrence.id)
    }

    private fun stopDelivery(id: String) {
        AlarmPlaybackService.stop(id)
        system.hide(id)
    }

    private suspend fun removeOpen(open: List<AlarmOccurrenceEntity>, now: Long) {
        open.forEach { occurrence ->
            if (occurrence.state == AlarmOccurrenceEntity.PENDING) dao.removePending(occurrence.id)
            else dao.saveOccurrence(occurrence.copy(state = AlarmOccurrenceEntity.DISMISSED, endedAt = now))
        }
    }

    private fun cancelOpen(open: List<AlarmOccurrenceEntity>) {
        open.forEach { occurrence ->
            if (occurrence.state == AlarmOccurrenceEntity.PENDING) system.cancel(occurrence)
            else stopDelivery(occurrence.id)
        }
    }

    private suspend fun discardPending(pending: AlarmOccurrenceEntity) {
        dao.removePending(pending.id)
        system.cancel(pending)
    }

    private suspend fun nextRegular(alarm: AlarmLessEntity, now: Instant, zone: ZoneId): Instant? =
        AlarmTime.next(alarm, now, zone, dao.lastRegularDay(alarm.id, alarm.revision))

    private suspend fun arm(alarm: AlarmLessEntity, at: Instant, zone: ZoneId): AlarmChange {
        val occurrence = AlarmOccurrenceEntity(
            alarmId = alarm.id, alarmRevision = alarm.revision, scheduledAt = at.toEpochMilli(),
            localEpochDay = at.atZone(zone).toLocalDate().toEpochDay(),
        )
        dao.saveOccurrence(occurrence)
        val scheduled = system.schedule(alarm, occurrence)
        return AlarmChange(if (scheduled) AlarmChangeStatus.SCHEDULED else AlarmChangeStatus.ACCESS_REQUIRED, alarm, occurrence.scheduledAt)
    }

    companion object {
        private const val UNPREPARED_CARDS = -1
        private const val RECENT_DELIVERY_MS = 60_000L
        private const val ACTIVE_LIFETIME_MS = 12 * 60 * 60_000L
        @Volatile private var instance: AlarmLessStore? = null
        fun get(context: Context): AlarmLessStore = instance ?: synchronized(this) {
            instance ?: AlarmLessStore(context.applicationContext).also { instance = it }
        }
    }
}

internal fun validAlarmStructure(alarm: AlarmLessEntity): Boolean {
    val date = alarm.dateEpochDay
    return isAlarmId(alarm.id) && alarm.title.length <= 120 && alarm.reminder.length <= 4_000 &&
        alarm.minuteOfDay in 0 until 24 * 60 && alarm.daysMask in 0..AlarmTime.DAILY &&
        ((alarm.daysMask != 0 && date == null) || (alarm.daysMask == 0 && date != null && date in AlarmTime.dateRange)) &&
        AlarmMode.entries.any { it.name == alarm.mode } && AlarmCardSelection.entries.any { it.name == alarm.cardSelection } &&
        AlarmSound.entries.any { it.name == alarm.sound } && alarm.cardCount in 1..20 &&
        alarm.volumePercent in 0..100 && alarm.snoozeMinutes in 1..60 &&
        (alarm.deckId == null || alarm.deckId > 0) && (alarm.subjectId == null || alarm.subjectId > 0) &&
        (if (alarm.sound == AlarmSound.CUSTOM.name) alarm.soundUri?.let { it.length in 1..2_000 && Uri.parse(it).scheme in setOf("content", "android.resource") } == true else alarm.soundUri == null) &&
        (!alarm.enabled || alarm.mode != AlarmMode.REMINDER.name || alarm.reminder.isNotBlank() || alarm.deckId != null || alarm.subjectId != null)
}

internal fun isAlarmId(value: String): Boolean = runCatching { java.util.UUID.fromString(value).toString() == value }.getOrDefault(false)

internal fun matchesAlarmAnswer(answer: String, expected: String): Boolean {
    fun normalize(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(Regex("[\\s\\p{Z}]+"), " ").trim()
    val normalized = normalize(answer)
    return normalized.isNotEmpty() && normalized == normalize(expected)
}

private fun LessCardsCardEntity.fingerprint(): String {
    val text = "$deckId:${front.length}:$front$back"
    return java.util.Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)))
}
