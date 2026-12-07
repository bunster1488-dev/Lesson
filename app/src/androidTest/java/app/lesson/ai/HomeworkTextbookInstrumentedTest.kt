package app.lesson.ai

import android.graphics.Color
import android.graphics.Paint
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import androidx.room.Room
import app.lesson.ui.Words
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.BookEntity
import app.lesson.data.BookTextIndexEntity
import app.lesson.data.BookTextIndexStatus
import app.lesson.data.BookTextPageEntity
import app.lesson.data.HomeworkEntity
import app.lesson.data.LessonDatabase
import app.lesson.data.SubjectEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeworkTextbookInstrumentedTest {
    @Test fun resolvesExactSectionInSubjectAndSkipsContents() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).build()
        try {
            val dao = db.dao()
            val subject = dao.upsertSubject(SubjectEntity(name = "Биология"))
            val id = dao.upsertBook(BookEntity(title = "Биология", uri = "content://lesson/test", subjectId = subject))
            val book = requireNotNull(dao.book(id))
            dao.insertBookTextIndex(BookTextIndexEntity(id, book.uri, book.mimeType, BookTextIndexStatus.READY, 3))
            val contents = "§ 3 Дыхание ........ 12"
            val chapter = "§ 3 Дыхание\nТекст для чтения."
            val next = "§ 4 Пищеварение\nТекст следующего раздела."
            dao.insertBookTextPages(listOf(contents, chapter, next).mapIndexed { index, text ->
                BookTextPageEntity(id, index + 1, text, text.lowercase())
            })
            val library = AiLibraryContext(context, db)
            val task = HomeworkEntity(subjectId = subject, text = "Прочитать § 3", dueEpochDay = 1)
            val marker = library.homeworkPosition(book, task, listOf("3"))
            assertEquals(2, marker?.first?.page?.filePage)
            assertEquals("§ 3 · Дыхание", marker?.second)
            assertEquals(3, library.homeworkPosition(book, task.copy(text = "§ 4"), listOf("4"))?.first?.page?.filePage)
            assertNull(library.homeworkPosition(book.copy(subjectId = null), task, listOf("3")))
            assertNull(library.homeworkPosition(book, task.copy(text = "§ 9"), listOf("9")))
        } finally {
            db.close()
        }
    }

    @Test fun homeworkPageUsesTheIndexedPdfPositionAndRechecksTheCurrentAssignment() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).build()
        try {
            val dao = db.dao()
            val chemistry = dao.upsertSubject(SubjectEntity(name = "Химия"))
            val history = dao.upsertSubject(SubjectEntity(name = "История"))
            suspend fun addPdf(subject: Long, title: String): Long {
                val id = dao.upsertBook(BookEntity(title = title, uri = "content://lesson/test/$subject", subjectId = subject))
                val book = requireNotNull(dao.book(id))
                dao.insertBookTextIndex(BookTextIndexEntity(id, book.uri, book.mimeType, BookTextIndexStatus.READY, 2))
                dao.insertBookTextPages(listOf(
                    BookTextPageEntity(id, 2, "Упражнение 54", "упражнение 54"),
                    BookTextPageEntity(id, 57, "Молекулы и растворы\n54", "молекулы и растворы\n54"),
                ))
                return id
            }
            val bookId = addPdf(chemistry, "Химия")
            addPdf(history, "История")
            val assignment = HomeworkEntity(subjectId = chemistry, text = "Стр. 54", dueEpochDay = 1)
            val task = assignment.copy(id = dao.upsertHomework(assignment))
            val lookup = HomeworkPageLookup(context, db)
            val page = lookup.find(task).exact.single()
            assertEquals(bookId, page.book.id)
            assertEquals(56, page.source.page?.pdfIndex)
            assertEquals("54", page.source.page?.printedLabel)
            assertTrue(lookup.canOpen(task, page))
            assertFalse(lookup.canOpen(task, page.copy(quote = "Не было в учебнике")))
            dao.upsertHomework(task.copy(text = "Другое задание"))
            assertFalse(lookup.canOpen(task, page))
        } finally {
            db.close()
        }
    }
    @Test fun selectedScannedPageReachesVisionWithoutAnOcrExcerpt() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).build()
        try {
            val folder = File(context.filesDir, "chat-images").apply { mkdirs() }
            val file = File.createTempFile("test-book-", ".pdf", folder)
            try {
                val pdf = PdfDocument()
                try {
                    (1..2).forEach { number ->
                        val page = pdf.startPage(PdfDocument.PageInfo.Builder(200, 240, number).create())
                        val paint = Paint().apply { color = if (number == 1) Color.RED else Color.BLUE }
                        page.canvas.drawRect(10f, 10f, 190f, 230f, paint)
                        pdf.finishPage(page)
                    }
                    file.outputStream().use(pdf::writeTo)
                } finally {
                    pdf.close()
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                val id = db.dao().upsertBook(BookEntity(title = "Математика", uri = uri.toString()))
                val page = AiSourceRef(AiSourceKind.TEXTBOOK, id.toString(), "Математика", AiPage(1, "17"))
                val images = renderBookPageImages(context, db, listOf(page), AtomicBoolean(false))
                val rendered = images.getValue(id to 1)
                assertEquals(2, rendered.pageNumber)
                val image = BitmapFactory.decodeByteArray(rendered.jpegBytes, 0, rendered.jpegBytes.size)
                try {
                    val middle = image.getPixel(image.width / 2, image.height / 2)
                    assertTrue(Color.blue(middle) > 200 && Color.red(middle) < 50)
                } finally {
                    image.recycle()
                }
                val resolved = AiLibraryContext(context, db).resolve(
                    "Упражнение 12", AiStudyContext(sources = listOf(page)), emptyList(), illustratedPages = images.keys,
                ).single()
                assertEquals(page.id, resolved.sourceId)
                assertTrue(resolved.text.isBlank())
                assertEquals("Проверка (Математика, стр. 17)", readableBookCitations("Проверка [book:$id:1]", listOf(page), Words("ru")))
            } finally {
                file.delete()
            }
        } finally {
            db.close()
        }
    }

    @Test fun wholeTextbookSearchReachesLaterPagesAndRestoresTheSelection() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).build()
        try {
            val dao = db.dao()
            val id = dao.upsertBook(BookEntity(title = "Mathematics", uri = "content://lesson/test/whole-book"))
            val book = requireNotNull(dao.book(id))
            dao.insertBookTextIndex(BookTextIndexEntity(id, book.uri, book.mimeType, BookTextIndexStatus.READY, 310))
            dao.insertBookTextPages((1..310).map { page ->
                val text = if (page == 292) "Orthogonal projection of a vector" else "Preface and definitions"
                BookTextPageEntity(id, page, text, text.lowercase())
            })
            val result = AiLibraryContext(context, db).searchWholeBook(id, "Explain orthogonal projection", "")
            assertEquals(listOf(292), result.map { it.pageNumber })
            val settings = AiStudyContext(textbook = ChatTextbook(id, sendFullPdf = true))
            val encoded = AiContextCodec.encode(settings).toString()
            assertEquals(settings, AiContextCodec.decode(JSONObject(encoded)))
            assertTrue(supportsFullTextbook("https://openrouter.ai/api/v1"))
            assertFalse(supportsFullTextbook("https://example.invalid/openrouter.ai"))
        } finally {
            db.close()
        }
    }

}
