package app.lesson.lesscards

import androidx.room.Room
import app.lesson.data.LessonDatabase
import app.lesson.system.WearBridgeProvider
import app.lesson.system.WearDeviceSync
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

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

    @Test fun wearReviewSkipsFutureCardsAndMovesThePreviousCardBehindOtherDueCards() = runBlocking {
        val deck = dao.upsertDeck(LessCardsDeckEntity(name = "Review"))
        suspend fun add(front: String, day: Long) = dao.upsertCard(LessCardsCardEntity(
            deckId = deck, front = front, back = "Answer", dueEpochDay = day,
        ))
        val first = add("Overdue", today - 1)
        val second = add("Today", today)
        add("Tomorrow", today + 1)

        assertEquals(first, dao.nextWearReview(today, 0)?.id)
        assertEquals(second, dao.nextWearReview(today, first)?.id)
        dao.deleteCard(second)
        assertEquals(first, dao.nextWearReview(today, first)?.id)
        dao.deleteCard(first)
        assertEquals(null, dao.nextWearReview(today, 0))
    }

    @Test fun wearCardRequestRequiresSharingAndARepeatedRatingCannotAdvanceTheSameReviewTwice() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val appDao = LessonDatabase.get(context).lessCardsDao()
        val deck = appDao.upsertDeck(LessCardsDeckEntity(name = "QA Review"))
        val card = appDao.upsertCard(LessCardsCardEntity(
            deckId = deck, front = "Rain", back = "Ploaie", dueEpochDay = LocalDate.now().toEpochDay(),
        ))
        suspend fun send(type: String, fields: JSONObject = JSONObject()): JSONObject {
            val body = fields.put("schemaVersion", 1).put("messageType", type)
                .put("requestId", "1796576550000-0123456789abcdef")
            val request = requireNotNull(WearDeviceSync.decode(body.toString().toByteArray()))
            return JSONObject(WearDeviceSync.reply(context, request))
        }
        try {
            WearBridgeProvider.setEnabled(context, false)
            assertEquals("SHARING_OFF", send("CARDS_NEXT").getString("status"))
            WearBridgeProvider.setEnabled(context, true)
            val due = send("CARDS_NEXT")
            assertEquals("CARDS_ITEM", due.getString("messageType"))
            assertEquals(card.toString(), due.getJSONObject("card").getString("id"))
            assertEquals("Ploaie", due.getJSONObject("card").getString("back"))

            val rating = JSONObject().put("cardId", card.toString())
                .put("expectedReviews", "0").put("rating", "GOOD")
            assertEquals("OK", send("CARDS_REVIEW", rating).getString("status"))
            assertEquals("CONFLICT", send("CARDS_REVIEW", rating).getString("status"))
            assertEquals(1L, appDao.cardForContext(card)?.reviewCount)
        } finally {
            WearBridgeProvider.setEnabled(context, false)
            appDao.deleteDeck(deck)
        }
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

    @Test fun creatingACardFromTheWatchDoesNotDuplicateItOnRetry() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val cards = LessonDatabase.get(app).lessCardsDao()
        val body = JSONObject().put("schemaVersion", 1).put("messageType", "CARD_CREATE")
            .put("requestId", "1796576550000-0123456789abcdef")
            .put("deck", "Wear biology").put("front", "What is an exoskeleton?").put("back", "An external skeleton")
        val request = requireNotNull(WearDeviceSync.decode(body.toString().toByteArray()))
        WearBridgeProvider.setEnabled(app, false)
        assertEquals("SHARING_OFF", JSONObject(WearDeviceSync.reply(app, request)).getString("status"))
        try {
            WearBridgeProvider.setEnabled(app, true)
            repeat(2) { assertEquals("OK", JSONObject(WearDeviceSync.reply(app, request)).getString("status")) }
            val deck = cards.allDecks().single { it.name == "Wear biology" }
            val saved = cards.allCards().single { it.deckId == deck.id }
            assertEquals("What is an exoskeleton?", saved.front)
            assertEquals(LocalDate.now().toEpochDay(), saved.dueEpochDay)
        } finally {
            WearBridgeProvider.setEnabled(app, false)
            cards.allDecks().filter { it.name == "Wear biology" }.forEach { cards.deleteDeck(it.id) }
        }
    }
}
