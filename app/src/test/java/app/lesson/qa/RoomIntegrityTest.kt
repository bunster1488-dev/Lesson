package app.lesson.qa

import android.content.Context
import androidx.room.Room
import app.lesson.data.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** Tests real SQLite/Room boundaries, not a fake DAO or a second implementation of the parser. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class RoomIntegrityTest {
    private lateinit var db: LessonDatabase
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val dao get() = db.dao()
    private val repository get() = LessonRepository(db)

    @Before fun create() {
        db = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java)
            .allowMainThreadQueries().build()
    }
    @After fun close() {
        db.close()
        context.deleteDatabase("lesson-qa-reopen.db")
        context.deleteDatabase("lesson-qa-migration.db")
    }

    private suspend fun populate() {
        dao.upsertSubject(SubjectEntity(1, "Matematică"))
        dao.upsertLesson(LessonEntity(1, 1, 1, 480, 45, "204"))
        dao.upsertHomework(HomeworkEntity(1, 1, "Read pages 8–10", 20000, false))
        dao.upsertGrade(GradeEntity(1, 1, 4.0, 5.0, 2.0, 20000, "Quiz"))
        dao.upsertNote(NoteEntity(1, "Formula", "a² + b² = c²", 12345))
        dao.upsertBook(BookEntity(1, "My textbook", "content://qa/books/1", "application/pdf"))
    }

    @Test fun editingSubjectDoesNotDeleteItsSchoolwork() = runBlocking {
        populate()
        dao.upsertSubject(SubjectEntity(1, "Algebra", 0xFFABC5FF.toInt()))
        assertEquals("Algebra", dao.allSubjects().single().name)
        assertEquals(1, dao.allLessons().size)
        assertEquals(1, dao.allHomework().size)
        assertEquals(1, dao.allGrades().size)
    }

    @Test fun upcomingExamReminderCountIncludesOnlyIncompleteTestsWithinSevenDays() = runBlocking {
        dao.upsertSubject(SubjectEntity(1, "Science"))
        dao.upsertHomework(HomeworkEntity(1, 1, "Exam soon", 20004, kind = "EXAM"))
        dao.upsertHomework(HomeworkEntity(2, 1, "Exam completed", 20005, completed = true, kind = "EXAM"))
        dao.upsertHomework(HomeworkEntity(3, 1, "Exam later", 20007, kind = "EXAM"))
        dao.upsertHomework(HomeworkEntity(4, 1, "Ordinary homework", 20003))

        assertEquals(1, dao.upcomingExamCount(20000, 20006))
        assertEquals(0, dao.upcomingExamCount(20005, 20006))
    }

    @Test fun classScopedSubstitutionsRoundTripThroughRoomBackup() = runBlocking {
        val date = LocalDate.of(2026, 11, 30).toEpochDay()
        val change = ScheduleChangeEntity(epochDay = date, className = "7A", lessonNumber = 6, kind = "HOME", note = "Домой")
        dao.upsertScheduleChange(change)
        val exported = repository.exportJson()
        assertEquals(7, JSONObject(exported).getInt("version"))
        assertEquals(change.copy(id = 1), LessonRepository.parseBackup(exported).scheduleChanges.single())
    }

    @Test fun deletingSubjectCascadesOnlyItsOwnedRecords() = runBlocking {
        populate()
        dao.upsertSubject(SubjectEntity(2, "History"))
        dao.upsertHomework(HomeworkEntity(2, 2, "Read chapter 1", 20001))
        dao.deleteSubject(dao.allSubjects().first { it.id == 1L })
        assertTrue(dao.allLessons().isEmpty())
        assertTrue(dao.allGrades().isEmpty())
        assertEquals(listOf(2L), dao.allHomework().map { it.id })
        assertEquals(1, dao.allNotes().size)
        assertEquals(1, dao.allBooks().size)
    }

    @Test fun invalidForeignKeyCannotEnterDatabase() = runBlocking {
        try {
            dao.upsertHomework(HomeworkEntity(subjectId = 99, text = "Orphan", dueEpochDay = 20000))
            fail("Foreign key constraint was not enforced")
        } catch (_: Exception) { }
        assertTrue(dao.allHomework().isEmpty())
    }

    @Test fun weeklyLessonsWithoutTeachersStillExportInTheLegacyFormat() = runBlocking {
        populate()
        val exported = org.json.JSONObject(repository.exportJson())
        assertEquals(1, exported.getInt("version"))
        val lesson = exported.getJSONArray("lessons").getJSONObject(0)
        assertFalse(lesson.has("teacher"))
        assertFalse(lesson.has("recurrence"))

        dao.upsertLesson(LessonEntity(2, 1, 1, 600, teacher = "Teacher"))
        val mixed = repository.exportJson()
        assertEquals(2, org.json.JSONObject(mixed).getInt("version"))
        val decoded = LessonRepository.parseBackup(mixed).lessons
        assertEquals(dao.allLessons(), decoded)
    }

    @Test fun malformedBackupLeavesEveryLiveRecordUntouched() = runBlocking {
        populate()
        val before = LessonRepository.parseBackup(repository.exportJson())
        try {
            repository.importJson("{\"format\":\"lesson-backup\",\"version\":2}")
            fail("Incomplete backup was accepted")
        } catch (_: Exception) { }
        assertEquals(before, LessonRepository.parseBackup(repository.exportJson()))
    }

    @Test fun insertionFailureRollsBackReplacementIncludingDeletedRows() = runBlocking {
        populate()
        val olderBackup = repository.exportJson()
        dao.upsertSubject(SubjectEntity(1, "Keep latest subject"))
        dao.upsertHomework(dao.allHomework().single().copy(completed = true))
        dao.upsertNote(dao.allNotes().single().copy(title = "Keep latest note"))
        val latest = LessonRepository.parseBackup(repository.exportJson())
        // Force failure after subjects/lessons/tasks/grades were replaced inside the transaction.
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER qa_reject_note BEFORE INSERT ON notes BEGIN SELECT RAISE(ABORT, 'injected write failure'); END")
        try {
            repository.importJson(olderBackup)
            fail("Injected SQLite write failure did not fail restore")
        } catch (_: Exception) { }
        assertEquals(latest, LessonRepository.parseBackup(repository.exportJson()))
    }

    @Test fun backupRoundTripRestoresAllSixTablesAndCompletionState() = runBlocking {
        populate()
        val alternating = dao.allLessons().single().copy(recurrence = LessonRecurrence.WEEK_B, teacher = "Éva Popescu")
        dao.upsertLesson(alternating)
        dao.setHomeworkCompleted(1, true)
        val expected = LessonRepository.parseBackup(repository.exportJson())
        val backup = repository.exportJson()
        dao.deleteSubject(dao.allSubjects().single())
        dao.deleteNote(dao.allNotes().single())
        dao.deleteBook(dao.allBooks().single())
        repository.importJson(backup)
        assertEquals(expected, LessonRepository.parseBackup(repository.exportJson()))
        assertTrue(dao.allHomework().single().completed)
        assertEquals(alternating, dao.allLessons().single())
    }

    private val v1Backup = """
        {
          "format": "lesson-backup",
          "version": 1,
          "subjects": [{"id": 11, "name": "Physics", "color": -1}],
          "lessons": [{"id": 12, "subjectId": 11, "day": 2, "start": 480, "duration": 45, "room": "204"}],
          "homework": [{"id": 13, "subjectId": 11, "text": "Read", "due": 20000, "completed": true}],
          "grades": [{"id": 14, "subjectId": 11, "value": 4.0, "max": 5.0, "weight": 2.0, "date": 20000, "label": "Quiz"}],
          "notes": [{"id": 15, "title": "Formula", "text": "E = mc²", "updatedAt": 12345}],
          "books": [{"id": 16, "title": "Textbook", "uri": "content://qa/books/1", "mimeType": "application/pdf"}]
        }
    """.trimIndent()

    @Test fun v1BackupRestoresEveryTableAndDefaultsLessonsToWeekly() = runBlocking {
        repository.importJson(v1Backup)
        assertEquals(listOf(SubjectEntity(11, "Physics", -1)), dao.allSubjects())
        assertEquals(listOf(LessonEntity(12, 11, 2, 480, 45, "204", LessonRecurrence.WEEKLY, null)), dao.allLessons())
        assertEquals(listOf(HomeworkEntity(13, 11, "Read", 20000, true)), dao.allHomework())
        assertEquals(listOf(GradeEntity(14, 11, 4.0, 5.0, 2.0, 20000, "Quiz")), dao.allGrades())
        assertEquals(listOf(NoteEntity(15, "Formula", "E = mc²", 12345)), dao.allNotes())
        assertEquals(listOf(BookEntity(16, "Textbook", "content://qa/books/1")), dao.allBooks())
    }

    @Test fun roomV1MigratesEveryTableAndPreservesLessonIds() = runBlocking {
        migrateLegacyRoom(1)
        assertEquals(LessonRepository.parseBackup(v1Backup), LessonRepository.parseBackup(repository.exportJson()))
        val newId = dao.upsertLesson(LessonEntity(subjectId = 11, dayOfWeek = 3, startMinute = 480))
        assertTrue(newId > 12)
    }

    @Test fun roomV2AddsClosedDatesWithoutChangingTemplatesOrHomework() = runBlocking {
        migrateLegacyRoom(2)
        val lesson = LessonEntity(12, 11, 2, 480, 45, "204", LessonRecurrence.WEEK_A, "Popescu")
        val homework = HomeworkEntity(13, 11, "Read", 20000, true)
        val expected = LessonRepository.parseBackup(v1Backup).copy(lessons = listOf(lesson))
        assertEquals(expected, LessonRepository.parseBackup(repository.exportJson()))
        assertTrue(dao.allLessonDayClosures().isEmpty())
        val tuesday = LocalDate.of(2026, 1, 6)
        val epochDay = tuesday.toEpochDay()
        dao.closeLessonDay(LessonDayClosureEntity(epochDay))
        assertTrue(dao.isLessonDayClosed(epochDay))
        assertTrue(LessonTimetable.lessonsOn(dao.allLessons(), tuesday, dao.isLessonDayClosed(epochDay)).isEmpty())
        val nextWeekA = tuesday.plusWeeks(2)
        assertEquals(listOf(lesson), LessonTimetable.lessonsOn(
            dao.allLessons(), nextWeekA, dao.isLessonDayClosed(nextWeekA.toEpochDay())
        ))
        assertEquals(homework, dao.allHomework().single())
        dao.reopenLessonDay(epochDay)
        assertFalse(dao.isLessonDayClosed(epochDay))
        assertEquals(listOf(lesson), LessonTimetable.lessonsOn(dao.allLessons(), tuesday))
    }

    @Test fun roomV4AddsBookSubjectAndEmptyDerivedIndexWithoutChangingExistingRecords() = runBlocking {
        migrateLegacyRoom(4)
        assertEquals(BookEntity(16, "Textbook", "content://qa/books/1"), dao.allBooks().single())
        assertNull(dao.bookTextIndex(16))
        assertEquals(42L, db.lessCardsDao().allCards().single().id)
        assertEquals(1, dao.setBookSubject(16, 11))
        assertEquals(11L, dao.allBooks().single().subjectId)
    }

    private fun migrateLegacyRoom(version: Int) {
        val databaseName = "lesson-qa-migration.db"
        val relativeSchema = "schemas/app.lesson.data.LessonDatabase/$version.json"
        val schemaFile = listOf(File(relativeSchema), File("app", relativeSchema)).first { it.isFile }
        val schema = JSONObject(schemaFile.readText()).getJSONObject("database")
        context.deleteDatabase(databaseName)
        context.openOrCreateDatabase(databaseName, Context.MODE_PRIVATE, null).use { legacy ->
            val entities = schema.getJSONArray("entities")
            for (index in 0 until entities.length()) {
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                legacy.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                entity.optJSONArray("indices")?.let { indices ->
                    for (position in 0 until indices.length()) {
                        val indexSql = indices.getJSONObject(position).getString("createSql")
                        legacy.execSQL(indexSql.replace("\${TABLE_NAME}", table))
                    }
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (index in 0 until setup.length()) legacy.execSQL(setup.getString(index))
            legacy.execSQL("INSERT INTO subjects VALUES (11, 'Physics', -1)")
            legacy.execSQL("INSERT INTO lessons (id, subjectId, dayOfWeek, startMinute, durationMinutes, room) VALUES (12, 11, 2, 480, 45, '204')")
            if (version >= 2) legacy.execSQL("UPDATE lessons SET recurrence = 'WEEK_A', teacher = 'Popescu' WHERE id = 12")
            legacy.execSQL("INSERT INTO homework VALUES (13, 11, 'Read', 20000, 1)")
            legacy.execSQL("INSERT INTO grades VALUES (14, 11, 4.0, 5.0, 2.0, 20000, 'Quiz')")
            legacy.execSQL("INSERT INTO notes VALUES (15, 'Formula', 'E = mc²', 12345)")
            legacy.execSQL("INSERT INTO books VALUES (16, 'Textbook', 'content://qa/books/1', 'application/pdf')")
            if (version >= 4) {
                legacy.execSQL("INSERT INTO lesscards_decks VALUES (41, 'Deck')")
                legacy.execSQL("INSERT INTO lesscards_cards VALUES (42, 41, 'Question', 'Answer', 20000, 2, 1)")
            }
            legacy.version = version
        }
        db.close()
        db = Room.databaseBuilder(context, LessonDatabase::class.java, databaseName)
            .allowMainThreadQueries().build()
    }

    @Test fun completedAndDeletedHomeworkSurviveDatabaseReopen() = runBlocking {
        db.close()
        context.deleteDatabase("lesson-qa-reopen.db")
        fun open() = Room.databaseBuilder(context, LessonDatabase::class.java, "lesson-qa-reopen.db")
            .allowMainThreadQueries().build()
        db = open()
        populate()
        dao.setHomeworkCompleted(1, true)
        db.close()
        db = open()
        assertEquals("Matematică", dao.allSubjects().single().name)
        assertTrue(dao.allHomework().single().completed)
        dao.deleteHomework(dao.allHomework().single())
        db.close()
        db = open()
        assertTrue(dao.allHomework().isEmpty())
        assertEquals(1, dao.allLessons().size)
    }
}
