package app.lesson.alarmless

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import app.lesson.data.SubjectEntity
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDeckEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow

internal enum class AlarmMode { NORMAL, CARDS, REMINDER }
internal enum class AlarmCardSelection { DUE, RANDOM, DIFFICULT }
internal enum class AlarmSound { SYSTEM, CUSTOM, SILENT }

@Entity(tableName = "alarmless_alarms")
data class AlarmLessEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val revision: Long = 0,
    val enabled: Boolean = true,
    val title: String = "",
    val minuteOfDay: Int = 7 * 60,
    val dateEpochDay: Long? = null,
    val daysMask: Int = AlarmTime.DAILY,
    val mode: String = AlarmMode.NORMAL.name,
    val deckId: Long? = null,
    val subjectId: Long? = null,
    val cardSelection: String = AlarmCardSelection.DUE.name,
    val cardCount: Int = 3,
    val requireCorrect: Boolean = false,
    val reminder: String = "",
    val sound: String = AlarmSound.SYSTEM.name,
    val soundUri: String? = null,
    val vibrate: Boolean = true,
    val volumePercent: Int = 100,
    val snoozeMinutes: Int = 5,
    val fullScreen: Boolean = false,
)

@Entity(tableName = "alarmless_occurrences", indices = [Index(value = ["alarmId", "state"]), Index(value = ["state", "scheduledAt"])])
data class AlarmOccurrenceEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val alarmId: String,
    val alarmRevision: Long,
    val scheduledAt: Long,
    val state: String = PENDING,
    val snoozed: Boolean = false,
    val localEpochDay: Long? = null,
    val firedAt: Long? = null,
    val endedAt: Long? = null,
    val requiredCount: Int = 0,
    val reminderText: String = "",
) {
    companion object {
        const val PENDING = "PENDING"
        const val ACTIVE = "ACTIVE"
        const val DISMISSED = "DISMISSED"
        const val SNOOZED = "SNOOZED"
        const val COMPLETED = "COMPLETED"
        const val MISSED = "MISSED"
    }
}

@Entity(
    tableName = "alarmless_reviews",
    primaryKeys = ["occurrenceId", "cardId"],
    foreignKeys = [ForeignKey(
        entity = AlarmOccurrenceEntity::class,
        parentColumns = ["id"], childColumns = ["occurrenceId"], onDelete = ForeignKey.CASCADE,
    )],
)
data class AlarmReviewEntity(
    val occurrenceId: String,
    val cardId: Long,
    val expectedReviews: Long,
    val position: Int,
    val cardFingerprint: String,
    val completed: Boolean = false,
    val lastAppliedExpectedReviews: Long? = null,
    val rating: String? = null,
)

@Entity(
    tableName = "alarmless_deck_subjects",
    foreignKeys = [
        ForeignKey(entity = LessCardsDeckEntity::class, parentColumns = ["id"], childColumns = ["deckId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = SubjectEntity::class, parentColumns = ["id"], childColumns = ["subjectId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("subjectId")],
)
data class AlarmDeckSubjectEntity(@PrimaryKey val deckId: Long, val subjectId: Long)

data class AlarmDeckDueCount(val deckId: Long, val dueCount: Int)

@Dao
interface AlarmLessDao {
    @Query("SELECT * FROM alarmless_alarms ORDER BY minuteOfDay, id")
    fun observeAlarms(): Flow<List<AlarmLessEntity>>

    @Query("SELECT * FROM alarmless_alarms ORDER BY minuteOfDay, id")
    suspend fun alarms(): List<AlarmLessEntity>

    @Query("SELECT * FROM alarmless_alarms WHERE id = :id")
    suspend fun alarm(id: String): AlarmLessEntity?

    @Upsert suspend fun saveAlarm(value: AlarmLessEntity)

    @Query("DELETE FROM alarmless_alarms")
    suspend fun clearAlarms()

    @Query("DELETE FROM alarmless_occurrences")
    suspend fun clearOccurrences()

    @Query("DELETE FROM alarmless_deck_subjects")
    suspend fun clearDeckSubjects()

    @Query("DELETE FROM alarmless_alarms WHERE id = :id")
    suspend fun deleteAlarm(id: String)

    @Query("SELECT * FROM alarmless_occurrences WHERE id = :id")
    suspend fun occurrence(id: String): AlarmOccurrenceEntity?

    @Query("SELECT * FROM alarmless_occurrences WHERE alarmId = :alarmId AND state IN ('PENDING','ACTIVE')")
    suspend fun openOccurrences(alarmId: String): List<AlarmOccurrenceEntity>

    @Query("SELECT * FROM alarmless_occurrences WHERE alarmId = :alarmId AND state = 'PENDING' AND snoozed = 0 LIMIT 1")
    suspend fun regularOccurrence(alarmId: String): AlarmOccurrenceEntity?

    @Query("SELECT MAX(localEpochDay) FROM alarmless_occurrences WHERE alarmId = :alarmId AND alarmRevision = :revision AND firedAt IS NOT NULL AND snoozed = 0")
    suspend fun lastRegularDay(alarmId: String, revision: Long): Long?

    @Query("SELECT * FROM alarmless_occurrences WHERE state = 'ACTIVE' ORDER BY firedAt, id")
    suspend fun activeAlarms(): List<AlarmOccurrenceEntity>

    @Query("SELECT * FROM alarmless_occurrences WHERE state IN ('PENDING','ACTIVE') ORDER BY scheduledAt, id")
    fun observeOpenOccurrences(): Flow<List<AlarmOccurrenceEntity>>

    @Query("SELECT * FROM alarmless_occurrences WHERE firedAt IS NOT NULL ORDER BY firedAt DESC, id LIMIT 30")
    fun observeHistory(): Flow<List<AlarmOccurrenceEntity>>

    @Upsert suspend fun saveOccurrence(value: AlarmOccurrenceEntity)

    @Query("DELETE FROM alarmless_occurrences WHERE id = :id AND state = 'PENDING'")
    suspend fun removePending(id: String)

    @Query("DELETE FROM alarmless_occurrences WHERE endedAt < :before")
    suspend fun pruneHistory(before: Long)

    @Query("SELECT * FROM alarmless_reviews WHERE occurrenceId = :occurrenceId ORDER BY position")
    suspend fun reviews(occurrenceId: String): List<AlarmReviewEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertReviews(values: List<AlarmReviewEntity>)

    @Upsert suspend fun saveReview(value: AlarmReviewEntity)

    @Query("SELECT deckId, COUNT(*) AS dueCount FROM lesscards_cards WHERE dueEpochDay <= :today GROUP BY deckId")
    suspend fun dueCounts(today: Long): List<AlarmDeckDueCount>

    @Query("SELECT * FROM alarmless_deck_subjects")
    fun observeDeckSubjects(): Flow<List<AlarmDeckSubjectEntity>>

    @Query("SELECT * FROM alarmless_deck_subjects")
    suspend fun deckSubjects(): List<AlarmDeckSubjectEntity>

    @Upsert suspend fun saveDeckSubject(value: AlarmDeckSubjectEntity)

    @Query("DELETE FROM alarmless_deck_subjects WHERE deckId = :deckId")
    suspend fun removeDeckSubject(deckId: Long)

    @Query("""
        SELECT cards.* FROM lesscards_cards AS cards
        LEFT JOIN alarmless_deck_subjects AS links ON links.deckId = cards.deckId
        WHERE (:deckId IS NULL OR cards.deckId = :deckId) AND (:subjectId IS NULL OR links.subjectId = :subjectId)
            AND (:selection != 'DUE' OR cards.dueEpochDay <= :today)
            AND cards.reviewCount < 9223372036854775807
        ORDER BY
            CASE WHEN :selection = 'RANDOM' THEN random() END,
            CASE WHEN :selection = 'DIFFICULT' THEN cards.difficulty END DESC,
            CASE WHEN :selection = 'DIFFICULT' THEN cards.lapseCount END DESC,
            cards.dueEpochDay, cards.id
        LIMIT :count
    """)
    suspend fun selectCards(deckId: Long?, subjectId: Long?, selection: String, today: Long, count: Int): List<LessCardsCardEntity>

    @Query("""
        UPDATE lesscards_cards SET dueEpochDay = :nextDay, intervalDays = :interval,
            reviewCount = reviewCount + 1, stability = :stability, difficulty = :difficulty,
            lastReviewEpochDay = :reviewDay, lapseCount = :lapseCount
        WHERE id = :id AND reviewCount = :expectedReviews AND reviewCount < 9223372036854775807
    """)
    suspend fun recordEarlyReview(
        id: Long, reviewDay: Long, nextDay: Long, interval: Int, stability: Double,
        difficulty: Double, lapseCount: Long, expectedReviews: Long,
    ): Int
}

internal object AlarmTime {
    const val DAILY = 0b1111111
    const val WEEKDAYS = 0b0011111
    val dateRange = LocalDate.of(2000, 1, 1).toEpochDay()..LocalDate.of(2200, 12, 31).toEpochDay()

    fun next(alarm: AlarmLessEntity, after: Instant, zone: ZoneId, lastDay: Long? = null): Instant? {
        if (!alarm.enabled) return null
        val today = after.atZone(zone).toLocalDate()
        val time = LocalTime.of(alarm.minuteOfDay / 60, alarm.minuteOfDay % 60)
        fun on(date: LocalDate) = date.atTime(time).atZone(zone).toInstant()
        if (alarm.daysMask == 0) {
            return alarm.dateEpochDay?.let(LocalDate::ofEpochDay)?.let(::on)?.takeIf { it > after }
        }
        val start = if (lastDay != null && lastDay >= today.toEpochDay()) LocalDate.ofEpochDay(lastDay).plusDays(1) else today
        return (0L..7L).asSequence().map(start::plusDays)
            .filter { alarm.daysMask and dayBit(it.dayOfWeek.value) != 0 }
            .map(::on).firstOrNull { it > after }
    }

    fun dayBit(isoWeekday: Int): Int = 1 shl (isoWeekday - 1)
}

internal enum class AlarmReviewOutcome { ACCEPTED, COMPLETED, ALREADY_APPLIED, UNAVAILABLE }

internal data class AlarmRingingCard(
    val card: LessCardsCardEntity,
    val expectedReviews: Long,
    val completed: Boolean,
)

internal data class AlarmRinging(
    val alarm: AlarmLessEntity,
    val occurrence: AlarmOccurrenceEntity,
    val cards: List<AlarmRingingCard>,
    val requiredCount: Int,
)
