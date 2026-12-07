package app.lesson.data

import app.lesson.ai.HomeworkPageLookup
import androidx.room.Room
import kotlinx.coroutines.flow.first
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class BookTextIndexTest {
    private lateinit var database: LessonDatabase
    private lateinit var repository: LessonRepository
    private val dao get() = database.dao()
    private val subject = SubjectEntity(1, "Română")
    private val book = BookEntity(2, "Textbook", "content://test/books/2", subjectId = 1)

    @Before fun open() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LessonDatabase::class.java)
            .allowMainThreadQueries().build()
        repository = LessonRepository(database)
    }

    @After fun close() {
        database.close()
    }

    @Test fun searchIsLiteralCaseInsensitiveUnicodeAndSubjectScoped() = runBlocking {
        dao.upsertSubject(subject)
        dao.upsertBook(book)
        val first = BookTextPage(3, "ȘCOALĂ: problema 100%_A")
        assertTrue(repository.replaceBookTextIndex(book, BookTextIndexStatus.READY, listOf(
            first, BookTextPage(8, "școală: alt text")
        ), truncated = true))
        assertEquals(
            listOf(
                IndexedBookTextPage(book.id, book.title, 3, first.text),
                IndexedBookTextPage(book.id, book.title, 8, "școală: alt text")
            ),
            dao.indexedBookTextPages(limit = 10, maxCharacters = 100, subjectId = subject.id)
        )
        assertEquals(2, dao.observeBookTextIndexes().first().single().pageCount)
        assertTrue(dao.bookTextIndex(book.id)!!.truncated)
        assertEquals(listOf(3), repository.searchBookText("s\u0326coala\u0306", limit = 1).map { it.pageNumber })
        assertEquals(listOf(3), repository.searchBookText("%_a", subjectId = subject.id).map { it.pageNumber })
        assertEquals(emptyList<BookTextMatch>(), repository.searchBookText("%_a", subjectId = 99))
        assertEquals(emptyList<BookTextMatch>(), repository.searchBookText("%_a", bookId = 99))
        assertEquals(emptyList<BookTextMatch>(), repository.searchBookText("x".repeat(257)))
        assertEquals(first, repository.bookTextPage(book.id, 3))

        dao.deleteSubject(subject)
        assertNull(dao.book(book.id)!!.subjectId)
        assertEquals(first, repository.bookTextPage(book.id, 3))
        dao.deleteBook(book)
        assertNull(dao.bookTextIndex(book.id))
        assertNull(repository.bookTextPage(book.id, 3))
        assertFalse(repository.replaceBookTextIndex(book, BookTextIndexStatus.READY, listOf(first)))
    }

    @Test fun explicitTextbookPageUsesThePrintedLabelBeyondTheFirstFiftyTextMatches() = runBlocking {
        val pdf = book.copy(mimeType = "application/pdf")
        dao.upsertSubject(subject)
        dao.upsertBook(pdf)
        val task = HomeworkEntity(42, subject.id, "Страница 55, упражнение 2", 0)
        dao.upsertHomework(task)
        val pages = (1..59).map { BookTextPage(it, "Exerciții\n55 în corpul textului\nRăspunsuri") } +
            BookTextPage(60, "Manual\n" + "Text ".repeat(120) + "\n55")
        assertTrue(repository.replaceBookTextIndex(pdf, BookTextIndexStatus.READY, pages))
        val lookup = HomeworkPageLookup(RuntimeEnvironment.getApplication(), database)
        val found = lookup.find(task)
        val page = found.exact.single()
        assertEquals(60, page.source.page?.filePage)
        assertEquals("55", page.source.page?.printedLabel)
        assertTrue(found.candidates.isEmpty())
        assertTrue(lookup.canOpen(task, page))
        dao.upsertHomework(task.copy(text = "Страница 56"))
        assertFalse(lookup.canOpen(task, page))
    }

    @Test fun failedReplacementRollsBackMetadataAndPagesAndChangedSourcesIgnoreOldText() = runBlocking {
        dao.upsertSubject(subject)
        dao.upsertBook(book)
        val oldPage = BookTextPage(1, "Existing extract")
        assertTrue(repository.replaceBookTextIndex(book, BookTextIndexStatus.READY, listOf(oldPage)))
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_page BEFORE INSERT ON book_text_pages WHEN NEW.pageNumber = 2 " +
                "BEGIN SELECT RAISE(ABORT, 'injected page failure'); END"
        )
        val result = runCatching {
            repository.replaceBookTextIndex(book, BookTextIndexStatus.READY, listOf(BookTextPage(2, "Replacement")))
        }
        assertTrue(result.isFailure)
        assertEquals(oldPage, repository.bookTextPage(book.id, 1))
        assertEquals(1, dao.bookTextIndex(book.id)?.pageCount)

        val changedSource = book.copy(uri = "content://test/other/2")
        dao.upsertBook(changedSource)
        assertNull(dao.bookTextIndex(book.id))
        assertNull(repository.bookTextPage(book.id, 1))
        assertTrue(dao.indexedBookTextPages(limit = 10, maxCharacters = 100, subjectId = subject.id).isEmpty())
        assertFalse(repository.replaceBookTextIndex(book, BookTextIndexStatus.READY, listOf(oldPage)))
        assertTrue(repository.replaceBookTextIndex(changedSource, BookTextIndexStatus.NO_TEXT))
        assertEquals(BookTextIndexStatus.NO_TEXT, dao.bookTextIndex(book.id)?.status)
    }

    @Test fun v5BacksUpLinkedBooksAndLeavesDerivedTextOut() = runBlocking {
        dao.upsertSubject(subject)
        dao.upsertBook(book.copy(subjectId = null))
        val previous = repository.exportJson()
        assertEquals(1, JSONObject(previous).getInt("version"))
        assertEquals(1, dao.setBookSubject(book.id, subject.id))
        assertTrue(repository.replaceBookTextIndex(book, BookTextIndexStatus.READY, listOf(BookTextPage(1, "private extract"))))
        val v5 = repository.exportJson()
        assertEquals(5, JSONObject(v5).getInt("version"))
        assertFalse(v5.contains("private extract"))
        assertTrue(runCatching { LessonRepository.parseBackup(v5.replace("\"subjectId\":1", "\"subjectId\":99")) }.isFailure)

        repository.importJson(previous)
        assertNull(dao.book(book.id)!!.subjectId)
        repository.importJson(v5)
        assertEquals(book, dao.book(book.id))
        assertNull(dao.bookTextIndex(book.id))
    }
}
