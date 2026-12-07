package app.lesson.lesscards

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.ColumnInfo
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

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
    val reviewCount: Long = 0,
    @ColumnInfo(defaultValue = "0.0") val stability: Double = 0.0,
    @ColumnInfo(defaultValue = "0.0") val difficulty: Double = 0.0,
    @ColumnInfo(defaultValue = "0") val lastReviewEpochDay: Long = 0,
    @ColumnInfo(defaultValue = "0") val lapseCount: Long = 0
) {
    init {
        require(id >= 0 && deckId > 0)
        require(front.isNotBlank() && back.isNotBlank() && front.length <= 4_000 && back.length <= 4_000)
        require(dueEpochDay in LessCardsSchedule.dateRange)
        require(intervalDays in 0..LessCardsSchedule.MAX_INTERVAL_DAYS && reviewCount >= 0)
        require(stability.isFinite() && stability >= 0.0 && difficulty.isFinite() && difficulty >= 0.0)
        require(lastReviewEpochDay in LessCardsSchedule.dateRange && lapseCount >= 0)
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

    @Query("SELECT * FROM lesscards_cards WHERE id = :id")
    suspend fun cardForContext(id: Long): LessCardsCardEntity?

    @Query("""
        SELECT * FROM lesscards_cards WHERE dueEpochDay <= :today
        ORDER BY CASE WHEN id = :previous THEN 1 ELSE 0 END, dueEpochDay, id LIMIT 1
    """)
    suspend fun nextWearReview(today: Long, previous: Long): LessCardsCardEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM lesscards_cards WHERE deckId = :deck AND front = :front AND back = :back)")
    suspend fun containsText(deck: Long, front: String, back: String): Boolean

    @Query("SELECT * FROM lesscards_cards WHERE instr(lower(front), lower(:topic)) > 0 OR instr(lower(back), lower(:topic)) > 0 ORDER BY lapseCount DESC, dueEpochDay, id LIMIT 2")
    suspend fun findCardsForContext(topic: String): List<LessCardsCardEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM lesscards_decks WHERE id = :id)")
    suspend fun hasDeck(id: Long): Boolean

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
        SET dueEpochDay = :nextDay, intervalDays = :interval, reviewCount = reviewCount + 1,
            stability = :stability, difficulty = :difficulty, lastReviewEpochDay = :reviewDay,
            lapseCount = :lapseCount
        WHERE id = :id AND dueEpochDay <= :reviewDay
            AND reviewCount = :expectedReviews AND reviewCount < 9223372036854775807
    """)
    suspend fun recordReview(
        id: Long, reviewDay: Long, nextDay: Long, interval: Int, stability: Double,
        difficulty: Double, lapseCount: Long, expectedReviews: Long
    ): Int
}

internal enum class LessCardsRating { AGAIN, HARD, GOOD, EASY }

/**
 * FSRS-6 scheduler using the published default parameters and a 90% desired retention target.
 * Reviews are tracked by local calendar day, and Again remains in the current review queue.
 */
internal object LessCardsSchedule {
    const val MAX_INTERVAL_DAYS = 3_650
    val dateRange = -719_162L..2_932_896L
    private val weights = doubleArrayOf(
        0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001,
        1.8722, 0.1666, 0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014,
        1.8729, 0.5425, 0.0912, 0.0658, 0.1542
    )
    private const val DESIRED_RETENTION = 0.9

    data class State(val stability: Double, val difficulty: Double, val lapseCount: Long, val interval: Int) {
        fun nextDay(reviewDay: Long, rating: LessCardsRating): Long =
            (reviewDay + if (rating == LessCardsRating.AGAIN) 0 else interval).coerceAtMost(dateRange.last)
    }

    fun review(card: LessCardsCardEntity, reviewDay: Long, rating: LessCardsRating): State {
        val grade = when (rating) {
            LessCardsRating.AGAIN -> 1
            LessCardsRating.HARD -> 2
            LessCardsRating.GOOD -> 3
            LessCardsRating.EASY -> 4
        }
        val firstReview = card.reviewCount == 0L
        val previousStability = if (card.stability > 0.0) card.stability else maxOf(card.intervalDays, 1).toDouble()
        val previousDifficulty = if (card.difficulty in 1.0..10.0) card.difficulty else initialDifficulty(3)
        val previousReviewDay = if (card.stability > 0.0) card.lastReviewEpochDay
            else (card.dueEpochDay - card.intervalDays).coerceIn(dateRange)
        val elapsedDays = if (firstReview) 0.0 else (reviewDay - previousReviewDay).coerceAtLeast(0).toDouble()
        val factor = 0.9.pow(-1.0 / weights[20]) - 1.0
        val retrievability = if (firstReview) 1.0 else
            (1.0 + factor * elapsedDays / previousStability).pow(-weights[20]).coerceIn(0.0, 1.0)

        val stability: Double
        val difficulty = if (firstReview) initialDifficulty(grade) else updateDifficulty(previousDifficulty, grade)
        if (firstReview) {
            stability = weights[grade - 1]
        } else if (reviewDay == previousReviewDay) {
            val multiplier = exp(weights[17] * (grade - 3 + weights[18])) * previousStability.pow(-weights[19])
            stability = previousStability * if (grade == 1) multiplier else maxOf(1.0, multiplier)
        } else if (grade == 1) {
            val longTerm = weights[11] * previousDifficulty.pow(-weights[12]) *
                ((previousStability + 1.0).pow(weights[13]) - 1.0) * exp(weights[14] * (1.0 - retrievability))
            val shortTermCap = previousStability / exp(weights[17] * weights[18])
            stability = minOf(longTerm, shortTermCap)
        } else {
            val gradeMultiplier = when (grade) { 2 -> weights[15]; 4 -> weights[16]; else -> 1.0 }
            val increase = exp(weights[8]) * (11.0 - previousDifficulty) * previousStability.pow(-weights[9]) *
                (exp(weights[10] * (1.0 - retrievability)) - 1.0) * gradeMultiplier
            stability = previousStability * (increase + 1.0)
        }
        val safeStability = stability.coerceIn(0.001, 100_000.0)
        val interval = (safeStability / factor * (DESIRED_RETENTION.pow(-1.0 / weights[20]) - 1.0))
            .roundToInt().coerceIn(1, MAX_INTERVAL_DAYS)
        return State(
            stability = safeStability,
            difficulty = difficulty.coerceIn(1.0, 10.0),
            lapseCount = card.lapseCount + if (grade == 1) 1 else 0,
            interval = interval
        )
    }

    fun retrievability(stability: Double, elapsedDays: Double): Double {
        val factor = 0.9.pow(-1.0 / weights[20]) - 1.0
        return (1.0 + factor * elapsedDays.coerceAtLeast(0.0) / stability.coerceAtLeast(0.001))
            .pow(-weights[20]).coerceIn(0.0, 1.0)
    }

    private fun initialDifficulty(grade: Int): Double =
        (weights[4] - exp(weights[5] * (grade - 1)) + 1.0).coerceIn(1.0, 10.0)

    private fun updateDifficulty(difficulty: Double, grade: Int): Double {
        val initialEasy = initialDifficulty(4)
        val delta = -weights[6] * (grade - 3) * (10.0 - difficulty) / 9.0
        val updated = weights[7] * initialEasy + (1.0 - weights[7]) * (difficulty + delta)
        return updated.coerceIn(1.0, 10.0)
    }
}
