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

    @Test fun scannedBookFallsBackToOcrOnTheRequestedPage() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).build()
        val folder = File(context.filesDir, "chat-images").apply { mkdirs() }
        val file = File.createTempFile("test-scan-", ".pdf", folder)
        val bitmap = android.graphics.Bitmap.createBitmap(800, 500, android.graphics.Bitmap.Config.ARGB_8888)
        val scannedPage = android.graphics.Canvas(bitmap)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 72f }
        try {
            val pdf = PdfDocument()
            try {
                listOf("Example", "Triangles").forEachIndexed { index, line ->
                    scannedPage.drawColor(Color.WHITE)
                    scannedPage.drawText(line, 70f, 150f, ink)
                    scannedPage.drawText("Area 12", 70f, 280f, ink)
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(800, 500, index + 1).create())
                    page.canvas.drawBitmap(bitmap, 0f, 0f, null)
                    pdf.finishPage(page)
                }
                file.outputStream().use(pdf::writeTo)
            } finally {
                pdf.close()
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val bookId = db.dao().upsertBook(BookEntity(title = "Geometry", uri = uri.toString()))
            val results = AiLibraryContext(context, db).searchWholeBook(bookId, "Read page 2", "", selectedPage = 0)
            assertEquals(listOf(2), results.map { it.pageNumber })
            assertTrue(results.single().ocr)
            assertTrue(results.single().text.contains("Triangles", ignoreCase = true))

            val photo = File.createTempFile("test-gallery-", ".jpg", folder)
            try {
                photo.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                val pickerUri = FileProvider.getUriForFile(context, "${context.packageName}.files", photo)
                val copied = copyStudyPhoto(context, pickerUri)
                try {
                    context.contentResolver.openInputStream(copied).use {
                        assertArrayEquals(photo.readBytes(), requireNotNull(it).readBytes())
                    }
                } finally { context.contentResolver.delete(copied, null, null) }
            } finally { photo.delete() }
        } finally {
            bitmap.recycle()
            file.delete()
            db.close()
        }
    }

    @Test fun explicitWholeBookSearchReachesALaterScannedPage() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).build()
        val folder = File(context.filesDir, "chat-images").apply { mkdirs() }
        val file = File.createTempFile("test-late-scan-", ".pdf", folder)
        val images = mutableListOf<android.graphics.Bitmap>()
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 58f }
        try {
            val pdf = PdfDocument()
            try {
                for (number in 1..10) {
                    val bitmap = android.graphics.Bitmap.createBitmap(640, 340, android.graphics.Bitmap.Config.ARGB_8888)
                    images += bitmap
                    val canvas = android.graphics.Canvas(bitmap)
                    canvas.drawColor(Color.WHITE)
                    val mainLine = if (number == 10) "Exercise 29" else "Exercise 2"
                    canvas.drawText(mainLine, 48f, 105f, ink)
                    if (number == 10) canvas.drawText("Area 14", 48f, 225f, ink)
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(640, 340, number).create())
                    page.canvas.drawBitmap(bitmap, 0f, 0f, null)
                    pdf.finishPage(page)
                }
                file.outputStream().use(pdf::writeTo)
            } finally { pdf.close() }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val book = db.dao().upsertBook(BookEntity(title = "Raster textbook", uri = uri.toString()))
            val updates = mutableListOf<Pair<Int, Int>>()
            val results = AiLibraryContext(context, db).searchWholeBook(
                book, "Find exercise 29", "", selectedPage = 0, fullScan = true,
                onProgress = { processed, total -> updates += processed to total },
            )
            assertEquals("Read ${updates.lastOrNull()} before resolving", listOf(10), results.map { it.pageNumber })
            assertTrue(results.single().ocr)
            assertEquals(0 to 10, updates.first())
            assertEquals(10 to 10, updates.last())
        } finally {
            images.forEach(android.graphics.Bitmap::recycle)
            file.delete()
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
            val firstPage = AiSourceRef(AiSourceKind.TEXTBOOK, id.toString(), book.title, AiPage(0))
            val selection = AiStudyContext(sources = listOf(firstPage)).withAutomaticStudyTextbook(listOf(book), null)
            assertEquals(listOf(firstPage), selection.sources)
            assertEquals(ChatTextbook(id, fullScan = false), selection.textbook)
            assertEquals(selection, AiContextCodec.decode(AiContextCodec.encode(selection)))
            val noSearch = AiStudyContext(sources = listOf(firstPage), searchLibrary = false)
            assertEquals(noSearch, noSearch.withAutomaticStudyTextbook(listOf(book), null))
            assertEquals(noSearch, AiContextCodec.decode(AiContextCodec.encode(noSearch)))
            val result = AiLibraryContext(context, db).searchWholeBook(
                requireNotNull(selection.textbook).id, "Explain orthogonal projection", "",
            )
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

    @Test fun wholeTextbookSearchKeepsExplicitPageAndSectionTargetsInRequestOrder() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).build()
        try {
            val dao = db.dao()
            val id = dao.upsertBook(BookEntity(title = "Geometry", uri = "content://lesson/test/multiple-pages"))
            val book = requireNotNull(dao.book(id))
            val pages = mapOf(
                1 to "Attached cover",
                2 to "Assignment excerpt",
                4 to "PDF ordinal distractor",
                5 to "Angle diagrams\n4",
                7 to "Triangle examples\n21",
                8 to "§ 9.3 Area\nA triangle has half the area of its matching parallelogram.",
            )
            dao.insertBookTextIndex(BookTextIndexEntity(id, book.uri, book.mimeType, BookTextIndexStatus.READY, pages.size))
            dao.insertBookTextPages(pages.map { (number, text) -> BookTextPageEntity(id, number, text, text.lowercase()) })

            val library = AiLibraryContext(context, db)
            val assignment = "Read page 2"
            val explicit = library.searchWholeBook(
                id, "Start on PDF page 7. Then compare page 4 and section 9.3.", assignment, selectedPage = 0,
            )
            assertEquals(listOf(7, 5, 8), explicit.map { it.pageNumber })
            assertEquals(listOf(null, "4", null), explicit.map { it.ref()?.page?.printedLabel })
            assertEquals("9.3", explicit.last().ref()?.section)
            assertTrue(explicit.first().text.startsWith("Triangle examples"))
            for (question in listOf("Compare pages 4 and 7", "Сравни страницы 4 и 7", "Compară paginile 4 și 7")) {
                assertEquals(listOf(5, 7), library.searchWholeBook(id, question, assignment).map { it.pageNumber })
            }
            assertTrue(library.searchWholeBook(id, "Use page 999", assignment, selectedPage = 0).isEmpty())
        } finally {
            db.close()
        }
    }

    @Test fun automaticStudySearchFindsARelevantPageInAnotherBook() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).build()
        try {
            val dao = db.dao()
            val subject = dao.upsertSubject(SubjectEntity(name = "Physics"))
            val math = dao.upsertSubject(SubjectEntity(name = "Mathematics"))
            suspend fun add(subjectId: Long, title: String, page: Int, text: String): Long {
                val id = dao.upsertBook(BookEntity(title = title, uri = "content://test/$subjectId", subjectId = subjectId))
                val book = requireNotNull(dao.book(id))
                dao.insertBookTextIndex(BookTextIndexEntity(id, book.uri, book.mimeType, BookTextIndexStatus.READY, 1))
                dao.insertBookTextPages(listOf(BookTextPageEntity(id, page, text, text.lowercase())))
                return id
            }
            add(subject, "Physics", 5, "Pressure and density")
            val relevant = add(math, "Mathematics", 177, "Orthogonal projection of a vector")
            val matches = AiLibraryContext(context, db).searchStudyLibrary("Orthogonal projection", "", subject)
            assertEquals(listOf(relevant), matches.map { it.bookId })
            assertEquals(listOf(177), matches.map { it.pageNumber })
            assertTrue(LessonWebSearch.explicitlyRequested("Найди это в интернете"))
            assertFalse(LessonWebSearch.explicitlyRequested("Открой страницу учебника"))
        } finally {
            db.close()
        }
    }

}
