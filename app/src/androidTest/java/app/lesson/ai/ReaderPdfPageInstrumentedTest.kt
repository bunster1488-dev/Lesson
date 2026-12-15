package app.lesson.ai

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.BookEntity
import app.lesson.data.BookTextIndexStatus
import app.lesson.data.BookTextPage
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonRepository
import app.lesson.data.SubjectEntity
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderPdfPageInstrumentedTest {
    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun restoredSecondPageSuppliesItsOwnTextAndFrameWithoutReindexing() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(app, LessonDatabase::class.java).build()
        val file = File.createTempFile("reader-ai-", ".pdf", File(app.filesDir, "chat-images").apply { mkdirs() })
        try {
            val pdf = PdfDocument()
            try {
                val paint = Paint().apply { textSize = 16f }
                repeat(2) { index ->
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(800, 560, index + 1).create())
                    page.canvas.drawColor(Color.WHITE)
                    paint.color = Color.BLACK
                    repeat(5) { line ->
                        page.canvas.drawText("Reading ".repeat(7) + line, 24f, 40f + line * 32f, paint)
                    }
                    page.canvas.drawText(if (index == 0) "WRONGPAGE" else "ONLYBLUEPAGE", 24f, 220f, paint)
                    paint.color = if (index == 0) Color.RED else Color.BLUE
                    page.canvas.drawRect(100f, 300f, 700f, 520f, paint)
                    pdf.finishPage(page)
                }
                file.outputStream().use(pdf::writeTo)
            } finally {
                pdf.close()
            }
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
            val repository = LessonRepository(db)
            val dao = db.dao()
            val subject = dao.upsertSubject(SubjectEntity(name = "Biologie"))
            val id = dao.upsertBook(BookEntity(title = "Manual.pdf", uri = uri.toString(), subjectId = subject))
            assertTrue(repository.replaceBookTextIndex(requireNotNull(dao.book(id)), BookTextIndexStatus.READY,
                listOf(BookTextPage(2, "OLDINDEX"))))
            val backup = repository.exportJson()
            assertFalse(backup.contains("OLDINDEX"))
            repository.importJson(backup)
            assertNull(dao.bookTextIndex(id))

            val page = requireNotNull(ReaderPdfPage.from(requireNotNull(dao.book(id)), 2))
            val context = page.context("Lecție")
            page.requireCurrent(db)
            val library = AiLibraryContext(app, db)
            val sources = library.resolve("Explică", context, emptyList())
            page.requireEvidence(sources)
            val excerpt = sources.single()
            assertFalse(excerpt.ocr)
            assertEquals("textbook:$id:1", excerpt.sourceId)
            assertTrue(excerpt.text.indexOf("ONLYBLUEPAGE") > 240)
            assertFalse(excerpt.text.contains("WRONGPAGE"))
            assertFalse(excerpt.text.contains("OLDINDEX"))

            val images = renderBookPageImages(app, db, context.sources, AtomicBoolean(false))
            assertEquals(setOf(id to 1), images.keys)
            val frame = images.values.single()
            assertEquals(2, frame.pageNumber)
            val image = BitmapFactory.decodeByteArray(frame.jpegBytes, 0, frame.jpegBytes.size)
            try {
                val pixel = image.getPixel(image.width / 2, image.height * 3 / 4)
                assertTrue(Color.blue(pixel) > 200 && Color.red(pixel) < 50)
            } finally {
                image.recycle()
            }
            assertNull(dao.bookTextIndex(id))
            assertTrue(file.delete())
            val missing = library.resolve("Explică", context, emptyList())
            assertTrue(missing.isEmpty())
            assertEquals("CONTEXT_SOURCE_UNAVAILABLE",
                runCatching { page.requireEvidence(missing) }.exceptionOrNull()?.message)
        } finally {
            db.close()
            file.delete()
        }
    }
}
