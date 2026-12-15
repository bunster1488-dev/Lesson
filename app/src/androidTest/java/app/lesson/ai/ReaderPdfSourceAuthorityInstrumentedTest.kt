package app.lesson.ai

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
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
import app.lesson.library.LocalDocumentText
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic test documents only. No network, OCR, user PDF, or persistent Room database. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 35)
class ReaderPdfSourceAuthorityInstrumentedTest {
    @Test
    fun unchangedSecondPageUsesExactTextAndBlueFrame() = runBlocking {
        withIndexedPdf { f ->
            val (sources, images) = f.prepare()
            val source = sources.single()
            assertEquals("textbook:${f.book.id}:1", source.sourceId)
            assertEquals(PAGE, source.pageNumber)
            assertTrue(source.text.contains(ORIGINAL))
            assertFalse(source.text.contains(ADJACENT))
            assertEquals(setOf(f.book.id to PAGE - 1), images.keys)
            assertEquals(PAGE, images.values.single().pageNumber)
            assertFrameColor(images.values.single(), Color.BLUE)
        }
    }

    @Test
    fun sameUriEqualPageCountReplacementFailsClosed() = runBlocking {
        withIndexedPdf { f ->
            writePdf(f.file, listOf(ADJACENT to Color.RED, REPLACEMENT to Color.GREEN))
            assertEquals(f.uri, FileProvider.getUriForFile(f.app, "${f.app.packageName}.files", f.file))
            LocalDocumentText.openPdfRenderer(f.app, f.uri).use { assertEquals(PAGE, it.pageCount) }
            val now = requireNotNull(LocalDocumentText.readPdfPage(f.app, f.uri, PAGE - 1, allowOcr = false))
            assertTrue(now.text.contains(REPLACEMENT))
            assertFalse(now.text.contains(ORIGINAL))
            assertFrameColor(f.render().values.single(), Color.GREEN)
            f.assertUnavailableWithStaleIndex()
        }
    }

    @Test
    fun sameUriShortenedDocumentFailsClosed() = runBlocking {
        withIndexedPdf { f ->
            writePdf(f.file, listOf(ADJACENT to Color.RED))
            assertEquals(f.uri, FileProvider.getUriForFile(f.app, "${f.app.packageName}.files", f.file))
            LocalDocumentText.openPdfRenderer(f.app, f.uri).use { assertEquals(1, it.pageCount) }
            assertTrue(f.render().isEmpty())
            f.assertUnavailableWithStaleIndex()
        }
    }

    @Test
    fun missingBackingFileCannotReuseIndexedText() = runBlocking {
        withIndexedPdf { f ->
            assertTrue(f.file.delete())
            assertEquals(f.uri, FileProvider.getUriForFile(f.app, "${f.app.packageName}.files", f.file))
            assertTrue(f.render().isEmpty())
            f.assertUnavailableWithStaleIndex()
        }
    }

    private suspend fun withIndexedPdf(test: suspend (Fixture) -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(app, LessonDatabase::class.java).build()
        val file = File.createTempFile("reader-authority-", ".pdf", File(app.filesDir, "chat-images").apply { mkdirs() })
        try {
            writePdf(file, listOf(ADJACENT to Color.RED, ORIGINAL to Color.BLUE))
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
            val id = db.dao().upsertBook(BookEntity(title = "Authority fixture.pdf", uri = uri.toString()))
            val book = requireNotNull(db.dao().book(id))
            val original = requireNotNull(LocalDocumentText.readPdfPage(app, uri, PAGE - 1, allowOcr = false))
            assertTrue("Original is native selectable text", original.text.contains(ORIGINAL) && !original.ocr)
            assertTrue(LessonRepository(db).replaceBookTextIndex(
                book, BookTextIndexStatus.READY, listOf(BookTextPage(PAGE, original.text)),
            ))
            val page = requireNotNull(ReaderPdfPage.from(book, PAGE))
            test(Fixture(app, db, file, uri, book, page))
        } finally {
            db.close()
            file.delete()
        }
    }

    private class Fixture(
        val app: Context,
        val db: LessonDatabase,
        val file: File,
        val uri: Uri,
        val book: BookEntity,
        val page: ReaderPdfPage,
    ) {
        val context = page.context("Geometry")
        suspend fun render(): Map<Pair<Long, Int>, RemoteBookPageImage> =
            renderBookPageImages(app, db, context.sources, AtomicBoolean(false))

        // Existing AiViewModel selected-page inputs, in their production order; no provider involved.
        suspend fun prepare(): Pair<List<StudySnippet>, Map<Pair<Long, Int>, RemoteBookPageImage>> {
            page.requireCurrent(db)
            val images = render()
            val sources = AiLibraryContext(app, db).resolve("Explain this page", context, emptyList(),
                illustratedPages = images.keys)
            page.requireCurrent(db)
            page.requireEvidence(sources, images.keys)
            return sources to images
        }

        suspend fun assertUnavailableWithStaleIndex() {
            assertTrue(requireNotNull(db.dao().bookTextPage(book.id, PAGE)).text.contains(ORIGINAL))
            val result = runCatching { prepare() }
            val accepted = result.getOrNull()
            assertEquals(
                "Selected page was incorrectly accepted: cached original=" +
                    accepted?.first?.any { it.text.contains(ORIGINAL) } + ", images=" + accepted?.second?.keys,
                "CONTEXT_SOURCE_UNAVAILABLE",
                result.exceptionOrNull()?.message,
            )
        }
    }

    private fun writePdf(file: File, pages: List<Pair<String, Int>>) {
        val pdf = PdfDocument()
        try {
            val paint = Paint().apply { textSize = 16f }
            pages.forEachIndexed { index, (marker, frameColor) ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(800, 560, index + 1).create())
                page.canvas.drawColor(Color.WHITE)
                paint.color = Color.BLACK
                page.canvas.drawText(marker, 24f, 40f, paint)
                repeat(5) { line ->
                    page.canvas.drawText("Reading ".repeat(7) + line, 24f, 72f + line * 28f, paint)
                }
                paint.color = frameColor
                page.canvas.drawRect(100f, 300f, 700f, 520f, paint)
                pdf.finishPage(page)
            }
            file.outputStream().use(pdf::writeTo)
        } finally {
            pdf.close()
        }
    }

    private fun assertFrameColor(frame: RemoteBookPageImage, expected: Int) {
        val bitmap = requireNotNull(BitmapFactory.decodeByteArray(frame.jpegBytes, 0, frame.jpegBytes.size))
        try {
            val pixel = bitmap.getPixel(bitmap.width / 2, 3 * bitmap.height / 4)
            assertTrue("Expected #${Integer.toHexString(expected)}, got #${Integer.toHexString(pixel)}",
                kotlin.math.abs(Color.red(pixel) - Color.red(expected)) < 25 &&
                    kotlin.math.abs(Color.green(pixel) - Color.green(expected)) < 25 &&
                    kotlin.math.abs(Color.blue(pixel) - Color.blue(expected)) < 25)
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        const val PAGE = 2
        const val ADJACENT = "ADJACENTPAGE"
        const val ORIGINAL = "ORIGINALBLUEPAGE"
        const val REPLACEMENT = "REPLACEMENTGREENPAGE"
    }
}
