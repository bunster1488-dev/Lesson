package app.lesson.lesscards

import androidx.room.Room
import app.lesson.data.LessonDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class LessCardsRoomTest {
    private lateinit var database: LessonDatabase
    private val dao get() = database.lessCardsDao()
    private val today = 20_000L

    @Before fun open() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LessonDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After fun close() {
        database.close()
    }

    @Test fun reviewCommitsOnceAndEditsPreserveItsSchedule() = runBlocking {
        val deckId = dao.upsertDeck(LessCardsDeckEntity(name = "Romanian"))
        val cardId = dao.upsertCard(LessCardsCardEntity(
            deckId = deckId, front = "Bună ziua", back = "Hello", dueEpochDay = today
        ))

        assertEquals(1, dao.recordReview(cardId, today, today, 1, 0.212, 10.0, 1, 0))
        assertEquals(0, dao.recordReview(cardId, today, today, 1, 0.212, 10.0, 1, 0))
        assertEquals(1, dao.recordReview(cardId, today, today + 2, 2, 2.3065, 6.0, 1, 1))
        assertEquals(0, dao.recordReview(cardId, today, today + 3, 3, 3.0, 5.0, 1, 2))
        assertEquals(1, dao.updateCardText(cardId, "Bună dimineața", "Good morning"))
        assertEquals(1, dao.renameDeck(deckId, "Romanian greetings"))

        val stored = dao.allCards().single()
        assertEquals("Bună dimineața", stored.front)
        assertEquals("Good morning", stored.back)
        assertEquals(today + 2, stored.dueEpochDay)
        assertEquals(2, stored.intervalDays)
        assertEquals(2, stored.reviewCount)
        assertEquals(2.3065, stored.stability, 0.0)
        assertEquals(6.0, stored.difficulty, 0.0)
        assertEquals(today, stored.lastReviewEpochDay)
        assertEquals(1, stored.lapseCount)
        assertEquals(LessCardsDeckEntity(deckId, "Romanian greetings"), dao.allDecks().single())
        dao.deleteDeck(deckId)
        assertTrue(dao.allCards().isEmpty())
    }
}
