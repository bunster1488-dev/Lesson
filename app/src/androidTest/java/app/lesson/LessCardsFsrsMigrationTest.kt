package app.lesson

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.LessonDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessCardsFsrsMigrationTest {
    @get:Rule val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(), LessonDatabase::class.java
    )

    @Test fun migrationPreservesExistingCardsAndAddsFsrsStateDefaults() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        helper.createDatabase(DATABASE, 10).apply {
            execSQL("INSERT INTO lesscards_decks(id, name) VALUES (1, 'Romanian')")
            execSQL("INSERT INTO lesscards_cards(id, deckId, front, back, dueEpochDay, intervalDays, reviewCount) VALUES (5, 1, 'bună', 'hello', 20010, 10, 4)")
            close()
        }

        val upgraded = Room.databaseBuilder(context, LessonDatabase::class.java, DATABASE).build()
        try {
            val migrated = upgraded.lessCardsDao().allCards().single()
            assertEquals(5L, migrated.id)
            assertEquals("bună", migrated.front)
            assertEquals(20010L, migrated.dueEpochDay)
            assertEquals(10, migrated.intervalDays)
            assertEquals(4L, migrated.reviewCount)
            assertEquals(0.0, migrated.stability, 0.0)
            assertEquals(0.0, migrated.difficulty, 0.0)
            assertEquals(0L, migrated.lastReviewEpochDay)
            assertEquals(0L, migrated.lapseCount)
        } finally {
            upgraded.close()
            context.deleteDatabase(DATABASE)
        }
    }

    private companion object { const val DATABASE = "lesscards-fsrs-migration-test.db" }
}
