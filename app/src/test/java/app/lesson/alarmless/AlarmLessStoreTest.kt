package app.lesson.alarmless

import android.app.AlarmManager
import android.content.Context
import androidx.room.Room
import app.lesson.data.LessonDatabase
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDeckEntity
import app.lesson.lesscards.LessCardsRating
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class AlarmLessStoreTest {
    private lateinit var db: LessonDatabase
    private lateinit var store: AlarmLessStore
    private lateinit var context: Context

    @Before fun setUp() {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).allowMainThreadQueries().build()
        store = AlarmLessStore(context, db)
    }

    @After fun close() { db.close() }

    @Test fun enabledClockAlarmArmsAndroidAndDisableCancelsIt() = runBlocking {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val alarm = AlarmLessEntity(title = "Morning")
        val saved = store.save(alarm)
        assertEquals(AlarmChangeStatus.SCHEDULED, saved.status)
        assertEquals(saved.next, alarmManager.nextAlarmClock?.triggerTime)
        assertEquals(AlarmChangeStatus.CONFLICT, store.setEnabled(alarm.id, 2, false).status)
        assertEquals(AlarmChangeStatus.SAVED, store.setEnabled(alarm.id, 1, false).status)
        assertNull(alarmManager.nextAlarmClock)
        assertFalse(checkNotNull(store.alarm(alarm.id)).enabled)
    }

    @Test fun recordedReviewUsesRealCardAndRejectsRepeatedOrMismatchedDelivery() = runBlocking {
        val cards = db.lessCardsDao()
        val alarmDao = db.alarmLessDao()
        val deck = cards.upsertDeck(LessCardsDeckEntity(name = "Vocabulary"))
        val card = cards.upsertCard(LessCardsCardEntity(deckId = deck, front = "Bonjour", back = "Hello", dueEpochDay = LocalDate.now().toEpochDay()))
        val alarm = AlarmLessEntity(revision = 1, mode = "CARDS", deckId = deck, cardCount = 1, requireCorrect = true)
        val occurrence = AlarmOccurrenceEntity(alarmId = alarm.id, alarmRevision = 1, scheduledAt = System.currentTimeMillis() - 1_000)
        alarmDao.saveAlarm(alarm)
        alarmDao.saveOccurrence(occurrence)
        store.fire(alarm.id, occurrence.id)
        val review = checkNotNull(store.ringing(occurrence.id)).cards.single()
        assertEquals(card, review.card.id)
        assertEquals(0L, cards.cardForContext(card)?.reviewCount)
        assertEquals(AlarmReviewOutcome.UNAVAILABLE, store.submitReview(AlarmLessEntity().id, occurrence.id, card, 0, LessCardsRating.GOOD, "hello"))
        assertEquals(AlarmReviewOutcome.UNAVAILABLE, store.submitReview(alarm.id, occurrence.id, card, 0, LessCardsRating.GOOD, "wrong"))
        assertEquals(AlarmReviewOutcome.ACCEPTED, store.submitReview(alarm.id, occurrence.id, card, 0, LessCardsRating.AGAIN, "wrong"))
        assertEquals(AlarmReviewOutcome.ALREADY_APPLIED, store.submitReview(alarm.id, occurrence.id, card, 0, LessCardsRating.AGAIN, "wrong"))
        assertEquals(AlarmReviewOutcome.COMPLETED, store.submitReview(alarm.id, occurrence.id, card, 1, LessCardsRating.GOOD, "HELLO"))
        assertEquals(AlarmReviewOutcome.ALREADY_APPLIED, store.submitReview(alarm.id, occurrence.id, card, 1, LessCardsRating.GOOD, "HELLO"))
        assertEquals(2L, cards.cardForContext(card)?.reviewCount)
        assertEquals(AlarmOccurrenceEntity.COMPLETED, alarmDao.occurrence(occurrence.id)?.state)
        assertNotNull(alarmDao.regularOccurrence(alarm.id))
    }

    @Test fun passiveCardReminderShowsStudyMaterialWithoutUpdatingFsrs() = runBlocking {
        val cards = db.lessCardsDao()
        val alarms = db.alarmLessDao()
        val deck = cards.upsertDeck(LessCardsDeckEntity(name = "Equations"))
        val card = cards.upsertCard(LessCardsCardEntity(deckId = deck, front = "Circle area", back = "πr²", dueEpochDay = LocalDate.now().toEpochDay()))
        val alarm = AlarmLessEntity(revision = 1, mode = "REMINDER", deckId = deck, fullScreen = true)
        val occurrence = AlarmOccurrenceEntity(alarmId = alarm.id, alarmRevision = 1, scheduledAt = System.currentTimeMillis() - 1_000)
        alarms.saveAlarm(alarm)
        alarms.saveOccurrence(occurrence)
        store.fire(alarm.id, occurrence.id)
        assertFalse(alarm.usesFullScreen())
        assertEquals("Circle area\nπr²", store.ringing(occurrence.id)?.occurrence?.reminderText)
        assertEquals(0L, cards.cardForContext(card)?.reviewCount)
        assertEquals(AlarmReviewOutcome.UNAVAILABLE, store.submitReview(alarm.id, occurrence.id, card, 0, LessCardsRating.GOOD, "πr²"))
    }
}
