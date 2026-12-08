package app.lesson.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import app.lesson.alarmless.AlarmDeckSubjectEntity
import app.lesson.alarmless.AlarmLessDao
import app.lesson.alarmless.AlarmLessEntity
import app.lesson.alarmless.AlarmOccurrenceEntity
import app.lesson.alarmless.AlarmReviewEntity
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDao
import app.lesson.lesscards.LessCardsDeckEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LessonDao {
    @Query("SELECT * FROM subjects ORDER BY name COLLATE NOCASE, id")
    fun observeSubjects(): Flow<List<SubjectEntity>>
    @Query("SELECT * FROM lessons ORDER BY dayOfWeek, startMinute, id")
    fun observeLessons(): Flow<List<LessonEntity>>
    @Query("SELECT epochDay FROM lesson_day_closures ORDER BY epochDay")
    fun observeClosedLessonDays(): Flow<List<Long>>
    @Query("SELECT * FROM temporary_bell_overrides ORDER BY epochDay")
    fun observeTemporaryBellOverrides(): Flow<List<TemporaryBellOverrideEntity>>
    @Query("SELECT * FROM schedule_changes ORDER BY epochDay, className COLLATE NOCASE, lessonNumber")
    fun observeScheduleChanges(): Flow<List<ScheduleChangeEntity>>
    @Query("SELECT * FROM homework ORDER BY completed, dueEpochDay, id")
    fun observeHomework(): Flow<List<HomeworkEntity>>
    @Query("SELECT * FROM grades ORDER BY dateEpochDay DESC, id DESC")
    fun observeGrades(): Flow<List<GradeEntity>>
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC, id DESC")
    fun observeNotes(): Flow<List<NoteEntity>>
    @Query("SELECT * FROM notes WHERE id = :id") suspend fun noteForStudy(id: Long): NoteEntity?
    @Query("SELECT * FROM books ORDER BY title COLLATE NOCASE, id")
    fun observeBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM subjects ORDER BY id") suspend fun allSubjects(): List<SubjectEntity>
    @Query("SELECT * FROM lessons ORDER BY id") suspend fun allLessons(): List<LessonEntity>
    @Query("SELECT * FROM lesson_day_closures ORDER BY epochDay")
    suspend fun allLessonDayClosures(): List<LessonDayClosureEntity>
    @Query("SELECT * FROM temporary_bell_overrides ORDER BY epochDay")
    suspend fun allTemporaryBellOverrides(): List<TemporaryBellOverrideEntity>
    @Query("SELECT * FROM schedule_changes ORDER BY epochDay, className COLLATE NOCASE, lessonNumber")
    suspend fun allScheduleChanges(): List<ScheduleChangeEntity>
    @Upsert suspend fun upsertScheduleChange(value: ScheduleChangeEntity): Long
    @Upsert suspend fun upsertScheduleChanges(values: List<ScheduleChangeEntity>)
    @Query("DELETE FROM schedule_changes WHERE id = :id") suspend fun deleteScheduleChange(id: Long)
    @Query("DELETE FROM schedule_changes") suspend fun clearScheduleChanges()
    @Upsert suspend fun upsertTemporaryBellOverrides(values: List<TemporaryBellOverrideEntity>)
    @Query("DELETE FROM temporary_bell_overrides WHERE epochDay = :epochDay")
    suspend fun deleteTemporaryBellOverride(epochDay: Long)
    @Query("DELETE FROM temporary_bell_overrides")
    suspend fun clearTemporaryBellOverrides()
    @Query("SELECT MAX(epochDay) FROM study_schedule_history")
    suspend fun latestStudyScheduleDay(): Long?
    @Query("SELECT * FROM study_schedule_history WHERE epochDay = :epochDay")
    suspend fun studyScheduleForDay(epochDay: Long): StudyScheduleHistoryEntity?
    @Query("SELECT * FROM study_schedule_history WHERE epochDay BETWEEN :first AND :last ORDER BY epochDay")
    suspend fun studySchedules(first: Long, last: Long): List<StudyScheduleHistoryEntity>
    @Upsert suspend fun saveStudySchedule(snapshot: StudyScheduleHistoryEntity)
    @Upsert suspend fun restoreStudySchedules(snapshots: List<StudyScheduleHistoryEntity>)
    @Query("DELETE FROM study_schedule_history")
    suspend fun clearStudyScheduleHistory()

    @Query("SELECT EXISTS(SELECT 1 FROM lesson_day_closures WHERE epochDay = :epochDay)")
    suspend fun isLessonDayClosed(epochDay: Long): Boolean

    @Query("SELECT * FROM homework ORDER BY id") suspend fun allHomework(): List<HomeworkEntity>
    @Query("SELECT * FROM homework WHERE id = :id") suspend fun homeworkForContext(id: Long): HomeworkEntity?
    @Query("SELECT * FROM homework WHERE instr(lower(text), lower(:topic)) > 0 AND (:subjectId IS NULL OR subjectId = :subjectId) ORDER BY completed, dueEpochDay, id LIMIT 2")
    suspend fun findAssignmentsForContext(topic: String, subjectId: Long?): List<HomeworkEntity>
    @Query("SELECT * FROM homework WHERE completed = 0 AND kind = 'EXAM' AND dueEpochDay BETWEEN :first AND :last AND (:subjectId IS NULL OR subjectId = :subjectId) ORDER BY dueEpochDay, id LIMIT 2")
    suspend fun upcomingExamsForContext(first: Long, last: Long, subjectId: Long?): List<HomeworkEntity>
    @Query("SELECT EXISTS(SELECT 1 FROM lessons WHERE id = :id)") suspend fun hasLesson(id: Long): Boolean
    @Query("SELECT * FROM lesson_ai_sessions ORDER BY updatedAt DESC LIMIT 8") suspend fun recentAiSessions(): List<LessonAiSessionEntity>
    @Upsert suspend fun upsertAiSession(session: LessonAiSessionEntity)
    @Query("DELETE FROM lesson_ai_sessions WHERE sessionKey = :key") suspend fun deleteAiSession(key: String)
    @Query("DELETE FROM lesson_ai_sessions WHERE sessionKey NOT IN (:keepKeys)") suspend fun trimAiSessions(keepKeys: List<String>)
    @Query("DELETE FROM lesson_ai_sessions") suspend fun clearAiSessions()
    @Query("SELECT * FROM grades ORDER BY id") suspend fun allGrades(): List<GradeEntity>
    @Query("SELECT * FROM notes ORDER BY id") suspend fun allNotes(): List<NoteEntity>
    @Query("SELECT * FROM books ORDER BY id") suspend fun allBooks(): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :bookId")
    suspend fun book(bookId: Long): BookEntity?

    @Query("""
        SELECT indexes.* FROM book_text_indexes AS indexes
        JOIN books ON books.id = indexes.bookId
            AND books.uri = indexes.sourceUri AND books.mimeType = indexes.sourceMimeType
        ORDER BY indexes.bookId
    """)
    fun observeBookTextIndexes(): Flow<List<BookTextIndexEntity>>

    @Query("""
        SELECT indexes.* FROM book_text_indexes AS indexes
        JOIN books ON books.id = indexes.bookId
            AND books.uri = indexes.sourceUri AND books.mimeType = indexes.sourceMimeType
        WHERE indexes.bookId = :bookId
    """)
    suspend fun bookTextIndex(bookId: Long): BookTextIndexEntity?

    @Query("""
        SELECT pages.pageNumber, pages.text FROM book_text_pages AS pages
        JOIN book_text_indexes AS indexes ON indexes.bookId = pages.bookId
        JOIN books ON books.id = indexes.bookId
            AND books.uri = indexes.sourceUri AND books.mimeType = indexes.sourceMimeType
        WHERE pages.bookId = :bookId AND pages.pageNumber = :pageNumber
    """)
    suspend fun bookTextPage(bookId: Long, pageNumber: Int): BookTextPage?

    @Query("""
        SELECT pages.pageNumber, pages.text FROM book_text_pages AS pages
        JOIN book_text_indexes AS indexes ON indexes.bookId = pages.bookId
        JOIN books ON books.id = indexes.bookId
            AND books.uri = indexes.sourceUri AND books.mimeType = indexes.sourceMimeType
        WHERE indexes.status = 'READY' AND pages.bookId = :bookId
        ORDER BY pages.pageNumber
    """)
    suspend fun allIndexedPagesForBook(bookId: Long): List<BookTextPage>

    @Query("""
        SELECT pages.pageNumber,
            CASE WHEN length(pages.text) <= 512 THEN pages.text
                 ELSE substr(pages.text, 1, 256) || char(10) || substr(pages.text, -256) END AS text
        FROM book_text_pages AS pages
        JOIN book_text_indexes AS indexes ON indexes.bookId = pages.bookId
        JOIN books ON books.id = indexes.bookId
            AND books.uri = indexes.sourceUri AND books.mimeType = indexes.sourceMimeType
        WHERE pages.bookId = :bookId AND indexes.status = 'READY'
            AND instr(pages.normalizedText, :number) > 0
        ORDER BY pages.pageNumber
    """)
    suspend fun printedPageCandidates(bookId: Long, number: String): List<BookTextPage>

    @Query("""
        SELECT pages.bookId AS bookId, books.title AS title, pages.pageNumber AS pageNumber,
            substr(pages.text, 1, :maxCharacters) AS text
        FROM book_text_pages AS pages
        JOIN book_text_indexes AS indexes ON indexes.bookId = pages.bookId
        JOIN books ON books.id = indexes.bookId
            AND books.uri = indexes.sourceUri AND books.mimeType = indexes.sourceMimeType
        WHERE indexes.status = 'READY' AND (:subjectId IS NULL OR books.subjectId = :subjectId)
        ORDER BY books.id, pages.pageNumber
        LIMIT :limit
    """)
    suspend fun indexedBookTextPages(limit: Int, maxCharacters: Int, subjectId: Long?): List<IndexedBookTextPage>

    @Query("""
        SELECT pages.bookId, books.title, pages.pageNumber, pages.text
        FROM book_text_pages AS pages
        JOIN book_text_indexes AS indexes ON indexes.bookId = pages.bookId
        JOIN books ON books.id = indexes.bookId
            AND books.uri = indexes.sourceUri AND books.mimeType = indexes.sourceMimeType
        WHERE (:bookId IS NULL OR pages.bookId = :bookId)
            AND (:subjectId IS NULL OR books.subjectId = :subjectId)
            AND instr(pages.normalizedText, :literal) > 0
        ORDER BY pages.bookId, pages.pageNumber
        LIMIT :limit
    """)
    suspend fun findBookText(literal: String, bookId: Long?, subjectId: Long?, limit: Int): List<BookTextMatch>

    @Query("DELETE FROM book_text_indexes WHERE bookId = :bookId")
    suspend fun clearBookTextIndex(bookId: Long)

    @Insert suspend fun insertBookTextIndex(value: BookTextIndexEntity)
    @Insert suspend fun insertBookTextPages(values: List<BookTextPageEntity>)

    @Upsert suspend fun upsertSubject(value: SubjectEntity): Long
    @Upsert suspend fun upsertLesson(value: LessonEntity): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun closeLessonDay(value: LessonDayClosureEntity)

    @Query("DELETE FROM lesson_day_closures WHERE epochDay = :epochDay")
    suspend fun reopenLessonDay(epochDay: Long)

    @Upsert suspend fun upsertHomework(value: HomeworkEntity): Long
    @Upsert suspend fun upsertGrade(value: GradeEntity): Long
    @Upsert suspend fun upsertNote(value: NoteEntity): Long
    @Upsert suspend fun upsertBook(value: BookEntity): Long

    @Query("UPDATE books SET subjectId = :subjectId WHERE id = :bookId")
    suspend fun setBookSubject(bookId: Long, subjectId: Long?): Int

    @Delete suspend fun deleteSubject(value: SubjectEntity)
    @Delete suspend fun deleteLesson(value: LessonEntity)
    @Delete suspend fun deleteHomework(value: HomeworkEntity)
    @Delete suspend fun deleteGrade(value: GradeEntity)
    @Delete suspend fun deleteNote(value: NoteEntity)
    @Delete suspend fun deleteBook(value: BookEntity)

    @Query("""
        SELECT COUNT(*) FROM homework
        WHERE completed = 0 AND dueEpochDay != $NO_HOMEWORK_DEADLINE AND dueEpochDay <= :epochDay
    """)
    suspend fun dueHomeworkCount(epochDay: Long): Int

    @Query("""
        SELECT COUNT(*) FROM homework
        WHERE completed = 0 AND kind = 'EXAM'
            AND dueEpochDay != $NO_HOMEWORK_DEADLINE AND dueEpochDay BETWEEN :today AND :throughDay
    """)
    suspend fun upcomingExamCount(today: Long, throughDay: Long): Int

    @Query("UPDATE homework SET completed = NOT completed WHERE id = :id")
    suspend fun toggleHomeworkCompleted(id:Long)

    @Query("UPDATE homework SET completed = :completed WHERE id = :id")
    suspend fun setHomeworkCompleted(id: Long, completed: Boolean)

    @Query("""
        UPDATE homework SET dueEpochDay = :day WHERE id = :id
            AND (:day = $NO_HOMEWORK_DEADLINE OR :day BETWEEN $MIN_HOMEWORK_DUE_DAY AND $MAX_HOMEWORK_DUE_DAY)
    """)
    suspend fun setHomeworkDueDay(id: Long, day: Long): Int

    @Query("UPDATE homework SET importance = :importance WHERE id = :id AND :importance BETWEEN 1 AND 3")
    suspend fun setHomeworkImportance(id: Long, importance: Int): Int

    @Query("DELETE FROM lesson_day_closures")
    suspend fun clearLessonDayClosures()

    @Query("DELETE FROM lessons") suspend fun clearLessons()
    @Query("UPDATE homework SET stepsJson = :next WHERE id = :id AND stepsJson = :previous")
    suspend fun updateHomeworkSteps(id: Long, previous: String, next: String): Int

    @Query("DELETE FROM homework") suspend fun clearHomework()
    @Query("DELETE FROM grades") suspend fun clearGrades()
    @Query("DELETE FROM subjects") suspend fun clearSubjects()
    @Query("DELETE FROM notes") suspend fun clearNotes()
    @Query("DELETE FROM books") suspend fun clearBooks()
}

@Database(entities = [SubjectEntity::class, LessonEntity::class, HomeworkEntity::class,
    GradeEntity::class, NoteEntity::class, BookEntity::class, LessonDayClosureEntity::class,
    LessCardsDeckEntity::class, LessCardsCardEntity::class, BookTextIndexEntity::class, BookTextPageEntity::class,
    LessonAiSessionEntity::class, TemporaryBellOverrideEntity::class, ScheduleChangeEntity::class,
    StudyScheduleHistoryEntity::class, AlarmLessEntity::class, AlarmOccurrenceEntity::class,
    AlarmReviewEntity::class, AlarmDeckSubjectEntity::class],
    version = 14, exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9), AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11), AutoMigration(from = 11, to = 12),
        AutoMigration(from = 12, to = 13), AutoMigration(from = 13, to = 14)
    ])
abstract class LessonDatabase : RoomDatabase() {
    abstract fun dao(): LessonDao
    abstract fun lessCardsDao(): LessCardsDao
    abstract fun alarmLessDao(): AlarmLessDao

    companion object {
        @Volatile private var instance: LessonDatabase? = null
        fun get(context: Context): LessonDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, LessonDatabase::class.java,
                "lesson.db").build().also { instance = it }
        }
    }
}
