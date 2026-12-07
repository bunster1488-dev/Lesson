package app.lesson.alarmless

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.LessonDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlarmLessMigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), LessonDatabase::class.java)

    @Test fun migrationPreservesCardsAndAddsIndependentAlarmTables() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        helper.createDatabase(DATABASE, 13).use { previous ->
            previous.execSQL("INSERT INTO subjects(id, name, color) VALUES (1, 'English', 0)")
            previous.execSQL("INSERT INTO lesscards_decks(id, name) VALUES (2, 'Verbs')")
            previous.execSQL("INSERT INTO lesscards_cards(id, deckId, front, back, dueEpochDay, intervalDays, reviewCount) VALUES (3, 2, 'begin', 'began', 20000, 0, 0)")
        }
        val db = Room.databaseBuilder(context, LessonDatabase::class.java, DATABASE).build()
        try {
            val alarms = db.alarmLessDao()
            assertTrue(alarms.alarms().isEmpty())
            assertEquals("begin", db.lessCardsDao().cardForContext(3)?.front)
            alarms.saveDeckSubject(AlarmDeckSubjectEntity(2, 1))
            assertEquals(listOf(3L), alarms.selectCards(null, 1, "DUE", 20000, 1).map { it.id })
            val alarm = AlarmLessEntity(revision = 1, title = "Morning" , deckId = 2, subjectId = 1)
            alarms.saveAlarm(alarm)
            val occurrence = AlarmOccurrenceEntity(alarmId = alarm.id, alarmRevision = 1, scheduledAt = 20_000)
            alarms.saveOccurrence(occurrence)
            alarms.insertReviews(listOf(AlarmReviewEntity(occurrence.id, 3, 0, 0, "test")))
            assertEquals(alarm, alarms.alarm(alarm.id))
            assertEquals(listOf(3L), alarms.reviews(occurrence.id).map { it.cardId })
            alarms.removePending(occurrence.id)
            assertTrue(alarms.reviews(occurrence.id).isEmpty())
            assertEquals("began", db.lessCardsDao().cardForContext(3)?.back)
        } finally {
            db.close()
            context.deleteDatabase(DATABASE)
        }
    }

    private companion object { const val DATABASE = "lesson-alarmless-migration-test.db" }
}
