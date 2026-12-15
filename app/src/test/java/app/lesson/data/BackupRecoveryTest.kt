package app.lesson.data

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

/** Real Room transactions plus real recovery files; no fake persistence implementation. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class BackupRecoveryTest {
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var database: LessonDatabase
    private lateinit var recovery: File
    private lateinit var repository: LessonRepository
    private val dao get() = database.dao()
    private val snapshot get() = File(recovery, "lesson-before-restore.json")

    @Before fun create() {
        val context: Context = RuntimeEnvironment.getApplication()
        database = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java)
            .allowMainThreadQueries().build()
        recovery = temporary.newFolder("recovery")
        repository = LessonRepository(database, recovery)
    }
    @After fun close() { database.close() }

    private suspend fun populate() {
        dao.upsertSubject(SubjectEntity(1, "Matematică"))
        dao.upsertLesson(LessonEntity(1, 1, 1, 480, 45, "204"))
        dao.upsertHomework(HomeworkEntity(1, 1, "Read pages 8–10", 20000, false))
        dao.upsertGrade(GradeEntity(1, 1, 4.0, 5.0, 2.0, 20000, "Quiz"))
        dao.upsertNote(NoteEntity(1, "Formula", "a² + b² = c²", 12345))
        dao.upsertBook(BookEntity(1, "My textbook", "content://qa/books/1", "application/pdf"))
    }
    private suspend fun state() = LessonRepository.parseBackup(repository.exportJson())
    private suspend fun latestChanges() {
        dao.upsertSubject(SubjectEntity(1, "Latest subject"))
        dao.setHomeworkCompleted(1, true)
        dao.upsertNote(NoteEntity(1, "Latest note", "Keep this exact text", 23456))
        dao.upsertBook(BookEntity(2, "Another document", "content://qa/books/2", "text/plain"))
    }
    private suspend fun mustFail(block: suspend () -> Unit) {
        try { block(); fail("Operation unexpectedly succeeded") }
        catch (_: Exception) { }
    }

    @Test fun replacingThenUndoingRestoresEveryCurrentTable() = runBlocking {
        populate()
        val older = repository.exportJson()
        val olderState = state()
        latestChanges()
        val latest = state()
        repository.importJson(older)
        assertEquals(olderState, state())
        assertTrue(repository.hasRecoverySnapshot())
        assertEquals(latest, LessonRepository.parseBackup(snapshot.readText()))
        repository.restorePrevious()
        assertEquals(latest, state())
        // Undo itself keeps a recovery snapshot, so an accidental undo remains reversible.
        repository.restorePrevious()
        assertEquals(olderState, state())
    }

    @Test fun homeworkChecklistSurvivesRestoreAndOldBackupStillLoads() = runBlocking {
        populate()
        val steps = listOf(HomeworkStep("Read paragraph 2", true), HomeworkStep("Write a summary"))
        val assignment = dao.allHomework().single()
        assertEquals(1, dao.updateHomeworkSteps(assignment.id, "[]", HomeworkSteps.encode(steps)))
        assertEquals(0, dao.updateHomeworkSteps(assignment.id, "[]", "[]"))
        val current = repository.exportJson()
        repository.importJson(current)
        assertEquals(steps, HomeworkSteps.decode(dao.allHomework().single().stepsJson))
        val old = JSONObject(current).apply { getJSONArray("homework").getJSONObject(0).remove("steps") }
        repository.importJson(old.toString())
        assertTrue(HomeworkSteps.decode(dao.allHomework().single().stepsJson).isEmpty())
    }

    @Test fun undatedHomeworkSurvivesBackupAndRecoveryAlongsideLegacyDatedHomework() = runBlocking<Unit> {
        populate()
        val legacyBackup = repository.exportJson()
        val dated = dao.allHomework().single()
        assertTrue(dated.hasDeadline)

        assertEquals(1, dao.setHomeworkDueDay(dated.id, NO_HOMEWORK_DEADLINE))
        assertEquals(1, dao.setHomeworkImportance(dated.id, 3))
        assertEquals(0, dao.setHomeworkDueDay(dated.id, NO_HOMEWORK_DEADLINE - 1))
        assertEquals(0, dao.setHomeworkImportance(dated.id, 4))
        val undated = dated.copy(dueEpochDay = NO_HOMEWORK_DEADLINE, importance = 3)
        assertEquals(undated, dao.allHomework().single())
        assertFalse(undated.hasDeadline)
        assertEquals(0, dao.dueHomeworkCount(NO_HOMEWORK_DEADLINE))
        val backup = repository.exportJson()
        assertEquals(undated, LessonRepository.parseBackup(backup).homework.single())

        repository.importJson(legacyBackup)
        assertEquals(dated, dao.allHomework().single())
        repository.restorePrevious()
        assertEquals(undated, dao.allHomework().single())

        val invalidGrade = JSONObject(backup).apply {
            getJSONArray("grades").getJSONObject(0).put("date", NO_HOMEWORK_DEADLINE)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LessonRepository.parseBackup(invalidGrade.toString())
        }
    }

    @Test fun temporaryBellOverridesSurviveBackupRestore() = runBlocking {
        populate()
        val values = listOf(TemporaryBellOverrideEntity(20_787, 30, 5), TemporaryBellOverrideEntity(20_788, 30, 5))
        dao.upsertTemporaryBellOverrides(values)
        val snapshot = repository.exportJson()
        dao.clearTemporaryBellOverrides()
        repository.importJson(snapshot)
        assertEquals(values, dao.allTemporaryBellOverrides())
    }

    @Test fun notePhotoReferenceSurvivesBackupRestore() = runBlocking {
        val note = NoteEntity(6, "Lab sketch", "Check labels", 55, "content://qa/note-photo/6")
        dao.upsertNote(note)
        val backup = repository.exportJson()
        dao.deleteNote(note)
        repository.importJson(backup)
        assertEquals(note, dao.allNotes().single())
    }

    @Test fun closedDaysUseV3AndSurviveImportAndRecoveryWhileOlderBackupsStayCompatible() = runBlocking {
        populate()
        val v1 = repository.exportJson()
        assertEquals(1, JSONObject(v1).getInt("version"))
        val lesson = dao.allLessons().single().copy(recurrence = LessonRecurrence.WEEK_A, teacher = "Popescu")
        dao.upsertLesson(lesson)
        val v2 = repository.exportJson()
        assertEquals(2, JSONObject(v2).getInt("version"))

        val closures = listOf(LessonDayClosureEntity(20_000), LessonDayClosureEntity(20_007))
        closures.forEach { dao.closeLessonDay(it) }
        dao.closeLessonDay(closures.first())
        val v3 = repository.exportJson()
        assertEquals(3, JSONObject(v3).getInt("version"))
        assertEquals(closures, LessonRepository.parseBackup(v3).lessonDayClosures)

        repository.importJson(v2)
        assertTrue(dao.allLessonDayClosures().isEmpty())
        assertEquals(lesson, dao.allLessons().single())
        repository.restorePrevious()
        assertEquals(closures, dao.allLessonDayClosures())
        assertEquals(lesson, dao.allLessons().single())
        assertEquals(1L, dao.allHomework().single().id)

        repository.importJson(v1)
        assertTrue(dao.allLessonDayClosures().isEmpty())
        assertEquals(LessonRecurrence.WEEKLY, dao.allLessons().single().recurrence)
        repository.importJson(v3)
        assertEquals(closures, dao.allLessonDayClosures())
        assertEquals(lesson, dao.allLessons().single())
    }

    @Test fun cardsAndReviewScheduleSurviveBackupAndUndo() = runBlocking {
        val legacy = repository.exportJson()
        val cards = database.lessCardsDao()
        val deck = app.lesson.lesscards.LessCardsDeckEntity(7, "Romanian")
        val card = app.lesson.lesscards.LessCardsCardEntity(
            id = 9, deckId = 7, front = "bune", back = "good", dueEpochDay = 20_002,
            intervalDays = 4, reviewCount = 2, stability = 4.5, difficulty = 5.2,
            lastReviewEpochDay = 19_998, lapseCount = 1
        )
        cards.upsertDeck(deck)
        cards.upsertCard(card)
        val backup = repository.exportJson()
        assertEquals(8, JSONObject(backup).getInt("version"))
        repository.importJson(legacy)
        assertTrue(cards.allDecks().isEmpty())
        repository.restorePrevious()
        assertEquals(listOf(deck), cards.allDecks())
        assertEquals(listOf(card), cards.allCards())
    }

    @Test fun snapshotDirectoryFailureDoesNotReplaceAnyLiveData() = runBlocking {
        populate()
        val older = repository.exportJson()
        latestChanges()
        val latest = state()
        val blocked = temporary.newFile("blocked-directory")
        val blockedRepository = LessonRepository(database, blocked)
        mustFail { blockedRepository.importJson(older) }
        assertEquals(latest, state())
    }

    @Test fun snapshotWriteFailureDoesNotReplaceAnyLiveData() = runBlocking {
        populate()
        val older = repository.exportJson()
        latestChanges()
        val latest = state()
        // Block both legacy base/.bak and modern .new AtomicFile implementations.
        assertTrue(snapshot.mkdir())
        File(snapshot, "keep").writeText("occupied")
        val blockedBackup = File(snapshot.path + ".bak")
        assertTrue(blockedBackup.mkdir())
        File(blockedBackup, "keep").writeText("occupied")
        mustFail { repository.importJson(older) }
        assertEquals(latest, state())
    }

    @Test fun malformedPreviousSnapshotPreservesLiveData() = runBlocking {
        populate()
        val latest = state()
        snapshot.writeText("{\"format\":\"lesson-backup\",\"version\":2}")
        val corrupted = snapshot.readText()
        mustFail { repository.restorePrevious() }
        assertEquals(latest, state())
        assertEquals(corrupted, snapshot.readText())
    }

    @Test fun missingPreviousSnapshotPreservesLiveData() = runBlocking {
        populate()
        val latest = state()
        assertFalse(repository.hasRecoverySnapshot())
        mustFail { repository.restorePrevious() }
        assertEquals(latest, state())
    }

    @Test fun oversizedPreviousSnapshotIsBoundedAndPreservesLiveData() = runBlocking {
        populate()
        val latest = state()
        snapshot.outputStream().use { stream ->
            val block = ByteArray(8192) { 'x'.code.toByte() }
            repeat(LessonRepository.MAX_BACKUP_BYTES / block.size + 1) { stream.write(block) }
        }
        mustFail { repository.restorePrevious() }
        assertEquals(latest, state())
    }

    @Test fun legacyInterruptedAtomicWriteRecoversBackupBeforeUndo() = runBlocking {
        populate()
        val old = repository.exportJson()
        val oldState = state()
        latestChanges()
        val latest = state()
        repository.importJson(old)
        assertEquals(oldState, state())
        val oldBackup = File(snapshot.path + ".bak")
        assertTrue(snapshot.renameTo(oldBackup))
        snapshot.writeText("partial write")
        assertTrue(repository.hasRecoverySnapshot())
        repository.restorePrevious()
        assertEquals(latest, state())
    }

    @Test fun databaseInsertionFailureRollsBackWithSnapshotAvailable() = runBlocking {
        populate()
        val old = repository.exportJson()
        latestChanges()
        val latest = state()
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER qa_reject_recovery_note BEFORE INSERT ON notes BEGIN SELECT RAISE(ABORT, 'injected write failure'); END"
        )
        mustFail { repository.importJson(old) }
        assertEquals(latest, state())
        assertTrue(repository.hasRecoverySnapshot())
        assertEquals(latest, LessonRepository.parseBackup(snapshot.readText()))
    }

    @Test fun failedUndoKeepsOriginalGenerationForRetryAndRedo() = runBlocking {
        populate()
        val older = repository.exportJson()
        val olderState = state()
        latestChanges()
        val latest = state()
        repository.importJson(older)
        val original = snapshot.readBytes()
        val sql = database.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER reject_undo BEFORE INSERT ON notes BEGIN SELECT RAISE(ABORT, 'undo failed'); END")
        try {
            mustFail { repository.restorePrevious() }
            assertEquals(olderState, state())
            assertArrayEquals(original, snapshot.readBytes())
            assertFalse(File(snapshot.path + ".staging").exists())
            assertFalse(File(snapshot.path + ".pending").exists())
        } finally {
            sql.execSQL("DROP TRIGGER reject_undo")
        }
        val reopened = LessonRepository(database, recovery)
        reopened.restorePrevious()
        assertEquals(latest, state())
        reopened.restorePrevious()
        assertEquals(olderState, state())
    }

    @Test fun interruptedBeforeCommitRetainsTheExistingUndoTarget() = runBlocking {
        populate()
        val older = repository.exportJson()
        latestChanges()
        val latest = state()
        repository.importJson(older)
        // SQL rolled back: the pending pre-operation snapshot still matches the live records.
        val pending = File(snapshot.path + ".pending")
        pending.writeText(JSONObject(older).put("createdAt", 1).toString())
        LessonRepository(database, recovery).restorePrevious()
        assertEquals(latest, state())
        assertFalse(pending.exists())
    }

    @Test fun interruptedAfterCommitUsesTheVerifiedPendingGeneration() = runBlocking {
        populate()
        val older = repository.exportJson()
        val olderState = state()
        latestChanges()
        val latest = state()
        repository.importJson(older)
        // SQL committed, but publication has not yet replaced the old recovery file.
        val pending = File(snapshot.path + ".pending")
        assertTrue(snapshot.renameTo(pending))
        snapshot.writeText(older)
        LessonRepository(database, recovery).restorePrevious()
        assertEquals(latest, state())
        assertEquals(olderState, LessonRepository.parseBackup(snapshot.readText()))
        assertFalse(pending.exists())
    }

    @Test fun interruptedSecondImportRecognizesTheCommittedThirdState() = runBlocking {
        populate()
        val before = repository.exportJson()
        val beforeState = state()
        latestChanges()
        repository.importJson(before)
        dao.upsertNote(NoteEntity(1, "Another import", "New text", 34567))
        val imported = state()
        val pending = File(snapshot.path + ".pending")
        val target = File(snapshot.path + ".target")
        pending.writeText(before)
        val canonical = JSONObject(repository.exportJson()).put("createdAt", 0L).toString()
        target.writeBytes(MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray()))
        LessonRepository(database, recovery).restorePrevious()
        assertEquals(beforeState, state())
        assertEquals(imported, LessonRepository.parseBackup(snapshot.readText()))
        assertFalse(pending.exists())
        assertFalse(target.exists())
    }

    @Test fun editsAfterInterruptedUndoDoNotSilentlyOverwriteEitherGeneration() = runBlocking {
        populate()
        val before = repository.exportJson()
        latestChanges()
        repository.importJson(before)
        val original = snapshot.readBytes()
        val pending = File(snapshot.path + ".pending")
        pending.writeText(before)
        dao.upsertNote(NoteEntity(1, "After interruption", "Do not discard", 34567))
        val edited = state()
        mustFail { LessonRepository(database, recovery).restorePrevious() }
        assertEquals(edited, state())
        assertArrayEquals(original, snapshot.readBytes())
        assertEquals(before, pending.readText())
    }
}
