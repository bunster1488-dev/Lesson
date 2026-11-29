package app.lesson.lesscards

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "lesscards_decks")
data class LessCardsDeckEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String) {
    init {
        require(id >= 0 && name.isNotBlank() && name.length <= 200)
    }
}

@Entity(
    tableName = "lesscards_cards",
    foreignKeys = [ForeignKey(
        entity = LessCardsDeckEntity::class, parentColumns = ["id"], childColumns = ["deckId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(value = ["deckId", "dueEpochDay"])]
)
data class LessCardsCardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deckId: Long,
    val front: String,
    val back: String,
    val dueEpochDay: Long,
    val intervalDays: Int = 0,
    val reviewCount: Long = 0
) {
    init {
        require(id >= 0 && deckId > 0)
        require(front.isNotBlank() && back.isNotBlank() && front.length <= 4_000 && back.length <= 4_000)
        require(dueEpochDay in LessCardsSchedule.dateRange)
        require(intervalDays in 0..LessCardsSchedule.MAX_INTERVAL_DAYS && reviewCount >= 0)
    }
}

@Dao
interface LessCardsDao {
    @Query("SELECT * FROM lesscards_decks ORDER BY name COLLATE NOCASE, id")
    fun observeDecks(): Flow<List<LessCardsDeckEntity>>

    @Query("SELECT * FROM lesscards_cards ORDER BY dueEpochDay, id")
    fun observeCards(): Flow<List<LessCardsCardEntity>>

    @Query("SELECT * FROM lesscards_decks ORDER BY id")
    suspend fun allDecks(): List<LessCardsDeckEntity>

    @Query("SELECT * FROM lesscards_cards ORDER BY id")
    suspend fun allCards(): List<LessCardsCardEntity>

    @Upsert suspend fun upsertDeck(value: LessCardsDeckEntity): Long
    @Upsert suspend fun upsertCard(value: LessCardsCardEntity): Long

    @Query("UPDATE lesscards_decks SET name = :name WHERE id = :id")
    suspend fun renameDeck(id: Long, name: String): Int

    @Query("UPDATE lesscards_cards SET front = :front, back = :back WHERE id = :id")
    suspend fun updateCardText(id: Long, front: String, back: String): Int

    @Query("DELETE FROM lesscards_decks WHERE id = :id")
    suspend fun deleteDeck(id: Long)

    @Query("DELETE FROM lesscards_cards WHERE id = :id")
    suspend fun deleteCard(id: Long)

    @Query("DELETE FROM lesscards_cards")
    suspend fun clearCards()

    @Query("DELETE FROM lesscards_decks")
    suspend fun clearDecks()

    @Query("""
        UPDATE lesscards_cards
        SET dueEpochDay = :nextDay, intervalDays = :interval, reviewCount = reviewCount + 1
        WHERE id = :id AND dueEpochDay <= :reviewDay
            AND reviewCount = :expectedReviews AND reviewCount < 9223372036854775807
    """)
    suspend fun recordReview(
        id: Long, reviewDay: Long, nextDay: Long, interval: Int, expectedReviews: Long
    ): Int
}

internal enum class LessCardsRating { AGAIN, HARD, GOOD, EASY }

/**
 * Calendar-day spacing using the previous interval. Again resets the interval and is queued again
 * in the current session. Hard grows 1.2x (rounded up), Good doubles, and Easy triples the prior
 * interval. Initial successful intervals are 1, 2 and 4 days, respectively. The cap is ten years,
 * and all dates in a review session are relative to the local date on which it started.
 */
internal object LessCardsSchedule {
    const val MAX_INTERVAL_DAYS = 3_650
    val dateRange = -719_162L..2_932_896L

    fun interval(previous: Int, rating: LessCardsRating): Int = when (rating) {
        LessCardsRating.AGAIN -> 0
        LessCardsRating.HARD -> maxOf(1, (previous * 6 + 4) / 5)
        LessCardsRating.GOOD -> maxOf(2, previous * 2)
        LessCardsRating.EASY -> maxOf(4, previous * 3)
    }.coerceAtMost(MAX_INTERVAL_DAYS)

    fun nextDay(reviewDay: Long, interval: Int): Long =
        (reviewDay + interval).coerceAtMost(dateRange.last)
}
