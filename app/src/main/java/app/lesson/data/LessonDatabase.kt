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
import kotlinx.coroutines.flow.Flow

@Dao
interface LessonDao {
    @Query("SELECT * FROM subjects ORDER BY name COLLATE NOCASE, id")
    fun observeSubjects(): Flow<List<SubjectEntity>>
    @Query("SELECT * FROM lessons ORDER BY dayOfWeek, startMinute, id")
    fun observeLessons(): Flow<List<LessonEntity>>
    @Query("SELECT * FROM homework ORDER BY completed, dueEpochDay, id")
    fun observeHomework(): Flow<List<HomeworkEntity>>
    @Query("SELECT * FROM grades ORDER BY dateEpochDay DESC, id DESC")
    fun observeGrades(): Flow<List<GradeEntity>>
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC, id DESC")
    fun observeNotes(): Flow<List<NoteEntity>>
    @Query("SELECT * FROM books ORDER BY title COLLATE NOCASE, id")
    fun observeBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM subjects ORDER BY id") suspend fun allSubjects(): List<SubjectEntity>
    @Query("SELECT * FROM lessons ORDER BY id") suspend fun allLessons(): List<LessonEntity>
    @Query("SELECT * FROM homework ORDER BY id") suspend fun allHomework(): List<HomeworkEntity>
    @Query("SELECT * FROM grades ORDER BY id") suspend fun allGrades(): List<GradeEntity>
    @Query("SELECT * FROM notes ORDER BY id") suspend fun allNotes(): List<NoteEntity>
    @Query("SELECT * FROM books ORDER BY id") suspend fun allBooks(): List<BookEntity>

    @Upsert suspend fun upsertSubject(value: SubjectEntity): Long
    @Upsert suspend fun upsertLesson(value: LessonEntity): Long
    @Upsert suspend fun upsertHomework(value: HomeworkEntity): Long
    @Upsert suspend fun upsertGrade(value: GradeEntity): Long
    @Upsert suspend fun upsertNote(value: NoteEntity): Long
    @Upsert suspend fun upsertBook(value: BookEntity): Long

    @Delete suspend fun deleteSubject(value: SubjectEntity)
    @Delete suspend fun deleteLesson(value: LessonEntity)
    @Delete suspend fun deleteHomework(value: HomeworkEntity)
    @Delete suspend fun deleteGrade(value: GradeEntity)
    @Delete suspend fun deleteNote(value: NoteEntity)
    @Delete suspend fun deleteBook(value: BookEntity)

    @Query("SELECT COUNT(*) FROM homework WHERE completed = 0 AND dueEpochDay <= :epochDay")
    suspend fun dueHomeworkCount(epochDay:Long):Int

    @Query("UPDATE homework SET completed = NOT completed WHERE id = :id")
    suspend fun toggleHomeworkCompleted(id:Long)

    @Query("UPDATE homework SET completed = :completed WHERE id = :id")
    suspend fun setHomeworkCompleted(id: Long, completed: Boolean)

    @Query("DELETE FROM lessons") suspend fun clearLessons()
    @Query("DELETE FROM homework") suspend fun clearHomework()
    @Query("DELETE FROM grades") suspend fun clearGrades()
    @Query("DELETE FROM subjects") suspend fun clearSubjects()
    @Query("DELETE FROM notes") suspend fun clearNotes()
    @Query("DELETE FROM books") suspend fun clearBooks()
}

@Database(entities = [SubjectEntity::class, LessonEntity::class, HomeworkEntity::class,
    GradeEntity::class, NoteEntity::class, BookEntity::class], version = 2, exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)])
abstract class LessonDatabase : RoomDatabase() {
    abstract fun dao(): LessonDao

    companion object {
        @Volatile private var instance: LessonDatabase? = null
        fun get(context: Context): LessonDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, LessonDatabase::class.java,
                "lesson.db").build().also { instance = it }
        }
    }
}
