package app.lesson.data

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.runBlocking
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
}
