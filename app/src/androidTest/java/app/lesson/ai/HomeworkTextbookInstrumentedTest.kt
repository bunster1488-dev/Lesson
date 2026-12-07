package app.lesson.ai

import androidx.room.Room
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
}
