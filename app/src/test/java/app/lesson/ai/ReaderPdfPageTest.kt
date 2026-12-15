package app.lesson.ai

import androidx.room.Room
import app.lesson.data.BookEntity
import app.lesson.data.BookTextIndexStatus
import app.lesson.data.BookTextPage
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonRepository
import app.lesson.data.SubjectEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class ReaderPdfPageTest {
    private val app = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(app, LessonDatabase::class.java).allowMainThreadQueries().build()
    private val repository = LessonRepository(db)
    private val book = BookEntity(12, "Manual.pdf", "content://lesson/missing/manual", subjectId = 7)

    @After fun close() = db.close()

    @Test fun markerAfter240ComesFromTheSelectedPageNotTheTopicOrAdjacentPage() = runBlocking {
        db.dao().upsertSubject(SubjectEntity(7, "Biologie"))
        db.dao().upsertBook(book)
        val text = "Introducere ".repeat(26) + "MARCA_UNICA"
        assertTrue(text.indexOf("MARCA_UNICA") > 240)
        assertTrue(repository.replaceBookTextIndex(book, BookTextIndexStatus.READY, listOf(
            BookTextPage(1, "ALTA_PAGINA"), BookTextPage(2, text),
        )))
        val selected = requireNotNull(ReaderPdfPage.from(book, 2))
        val context = selected.context("Lecție")
        assertEquals(1, context.sources.single().page?.pdfIndex)
        assertNull(context.sources.single().page?.printedLabel)
        assertFalse(context.searchLibrary)
        assertNull(context.textbook)
        assertEquals(context, AiContextCodec.decode(AiContextCodec.encode(context)))
        val question = AiContextEngine.userMessage("Explică", context, emptyList(), "")
        assertFalse(question.contains("MARCA_UNICA"))
        val sources = AiLibraryContext(app, db).resolve("Explică", context, emptyList())
        assertEquals("textbook:12:1", sources.single().sourceId)
        assertEquals(2, sources.single().pageNumber)
        val payload = NotesRetriever.sourceData(question, sources)
        assertTrue(payload.contains("MARCA_UNICA"))
        assertFalse(payload.contains("ALTA_PAGINA"))
        assertFalse(payload.contains(book.uri))
    }

    @Test fun restoredMissingPageDoesNotBorrowAnotherBookOrAStaleIndex() = runBlocking {
        db.dao().upsertSubject(SubjectEntity(7, "Biologie"))
        db.dao().upsertBook(book)
        val selected = requireNotNull(ReaderPdfPage.from(book, 2, "3.1"))
        assertEquals("textbook:12:1:section:3.1", selected.source.id)
        assertTrue(repository.replaceBookTextIndex(book, BookTextIndexStatus.READY,
            listOf(BookTextPage(2, "§ 3.1 Original"))))
        val backup = repository.exportJson()
        repository.importJson(backup)
        assertNull(db.dao().bookTextIndex(book.id))
        val other = book.copy(id = 13, uri = "content://lesson/other")
        db.dao().upsertBook(other)
        assertTrue(repository.replaceBookTextIndex(other, BookTextIndexStatus.READY,
            listOf(BookTextPage(2, "§ 3.1 Wrong book"))))
        val context = selected.context("§ 3.1")
        val sources = AiLibraryContext(app, db).resolve("Original", context, emptyList(),
            illustratedPages = setOf(other.id to 1, book.id to 0))
        assertTrue(sources.isEmpty())
        assertEquals("CONTEXT_SOURCE_UNAVAILABLE",
            runCatching { selected.requireEvidence(sources) }.exceptionOrNull()?.message)
        selected.requireCurrent(db)
        db.dao().upsertBook(other.copy(id = book.id))
        assertEquals("CONTEXT_SOURCE_UNAVAILABLE",
            runCatching { selected.requireCurrent(db) }.exceptionOrNull()?.message)
    }

    @Test fun explicitHomeworkSectionIsNotSubstitutedByTheStartOfThePage() = runBlocking {
        db.dao().upsertSubject(SubjectEntity(7, "Biologie"))
        db.dao().upsertBook(book)
        assertTrue(repository.replaceBookTextIndex(book, BookTextIndexStatus.READY,
            listOf(BookTextPage(1, "§ 2 Unrelated\n§ 3 Cells\nContent\n§ 4 Other"))))
        val selected = requireNotNull(ReaderPdfPage.from(book, 1, "3"))
        val sources = AiLibraryContext(app, db).resolve("Explain", selected.context("Cells"), emptyList())
        selected.requireEvidence(sources)
        assertEquals("§ 3 Cells\nContent", sources.single().text)
        assertEquals("textbook:12:0:section:3", sources.single().sourceId)
        assertNull(ReaderPdfPage.from(book, 0))
        assertNull(ReaderPdfPage.from(book, 100_002))
        assertNull(ReaderPdfPage.from(book, Int.MIN_VALUE))
    }
}
