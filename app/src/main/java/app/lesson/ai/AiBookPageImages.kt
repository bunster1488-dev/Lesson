package app.lesson.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.lesson.data.LessonDatabase
import app.lesson.library.LocalDocumentText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

internal suspend fun renderBookPageImages(
    context: Context,
    database: LessonDatabase,
    sources: List<AiSourceRef>,
    cancelled: AtomicBoolean,
    limit: Int = 2,
): Map<Pair<Long, Int>, RemoteBookPageImage> = withContext(Dispatchers.IO) {
    val pages = sources.mapNotNull { ref ->
        val id = ref.objectId.toLongOrNull() ?: return@mapNotNull null
        val page = ref.page ?: return@mapNotNull null
        id to page.pdfIndex
    }.distinct().take(limit.coerceIn(1, NotesRetriever.MAX_SOURCES))
    val coroutine = currentCoroutineContext()
    fun checkActive() {
        coroutine.ensureActive()
        if (cancelled.get()) throw CancellationException()
    }
    buildMap {
        for ((bookId, indices) in pages.groupBy({ it.first }, { it.second })) {
            checkActive()
            val book = database.dao().book(bookId)?.takeIf { it.isHomeworkPdf() } ?: continue
            val uri = Uri.parse(book.uri)
            var temporary: File? = null
            try {
                val renderer = try {
                    LocalDocumentText.openPdfRenderer(context, uri)
                } catch (_: IllegalArgumentException) {
                    // Some content providers return a pipe. PdfRenderer requires a seekable descriptor.
                    val copy = File.createTempFile("lesson-ai-page-", ".pdf", context.cacheDir)
                    temporary = copy
                    val input = context.contentResolver.openInputStream(uri) ?: continue
                    input.use {
                        copy.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var total = 0L
                            while (true) {
                                checkActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                require(total <= LocalDocumentText.MAX_PDF_BYTES) { "PDF stream exceeds the page rendering limit" }
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                    val descriptor = ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY)
                    try {
                        PdfRenderer(descriptor)
                    } catch (failure: Exception) {
                        descriptor.close()
                        throw failure
                    }
                }
                renderer.use { pdf ->
                    indices.filter { it < pdf.pageCount }.forEach { index ->
                        checkActive()
                        pdf.openPage(index).use { page ->
                            val scale = minOf(1440f / page.width, 1920f / page.height, 2f)
                            val bitmap = Bitmap.createBitmap(
                                (page.width * scale).toInt().coerceAtLeast(1),
                                (page.height * scale).toInt().coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888,
                            )
                            try {
                                bitmap.eraseColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val bytes = ByteArrayOutputStream().use { stream ->
                                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 84, stream)) return@use null
                                    if (stream.size() > 900_000) {
                                        stream.reset()
                                        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 68, stream)) return@use null
                                    }
                                    stream.toByteArray().takeIf { it.size <= 900_000 }
                                }
                                if (bytes != null) put(bookId to index, RemoteBookPageImage(book.title, index + 1, bytes))
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Text can still be resolved from the index or the local OCR pipeline.
            } finally {
                temporary?.delete()
            }
        }
    }
}
