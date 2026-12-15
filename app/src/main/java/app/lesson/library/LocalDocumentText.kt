package app.lesson.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi
import app.lesson.diary.DiaryOcr
import app.lesson.data.LessonRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer

/** [pageIndex] is the zero-based PDF page number. Plain text uses page zero. */
data class DocumentTextPage(val pageIndex: Int, val text: String)

data class DocumentTextMatch(val pageIndex: Int, val snippet: String)

sealed interface DocumentTextExtraction {
    data class Success(val pages: List<DocumentTextPage>, val truncated: Boolean) : DocumentTextExtraction
    data object NoText : DocumentTextExtraction
    data object Unsupported : DocumentTextExtraction
    data object TooLarge : DocumentTextExtraction
    data object Unreadable : DocumentTextExtraction
}

object LocalDocumentText {
    const val MAX_PDF_BYTES = 32 * 1024 * 1024
    const val MAX_TXT_BYTES = 2 * 1024 * 1024
    const val MAX_PDF_PAGES = 200
    const val MAX_TEXT_CHARACTERS = 250_000
    const val MAX_QUERY_CHARACTERS = 200
    const val MAX_MATCHES = 50

    internal fun repairPdfText(text: String): String = repairPdfCyrillic(text)

    internal fun openPdfRenderer(context: Context, uri: Uri): PdfRenderer {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("Unavailable PDF")
        try {
            return PdfRenderer(descriptor)
        } catch (failure: Throwable) {
            descriptor.close()
            throw failure
        }
    }

    internal suspend fun ocrStudyImage(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openInput(context, uri).use { BitmapFactory.decodeStream(it, null, info) }
            if (info.outWidth <= 0 || info.outHeight <= 0) return@withContext null
            val options = BitmapFactory.Options()
            while (maxOf(info.outWidth, info.outHeight) / options.inSampleSize.coerceAtLeast(1) > 2300) {
                options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
            }
            val bitmap = openInput(context, uri).use { BitmapFactory.decodeStream(it, null, options) } ?: return@withContext null
            try {
                val recognized = DiaryOcr.recognize(context, bitmap, diaryTable = false)
                DiaryOcr.merge(recognized.cyrillic, recognized.latin).take(12_000).takeIf(String::isNotBlank)
            } finally { bitmap.recycle() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    internal data class PdfPageText(val text: String, val ocr: Boolean)

    /** An explicit source is never a hint to scan the first or a neighbouring page. */
    internal suspend fun readPdfPage(
        context: Context, uri: Uri, pdfIndex: Int, allowOcr: Boolean, preferEmbedded: Boolean = true,
    ): PdfPageText? {
        if (pdfIndex < 0 || (!allowOcr && Build.VERSION.SDK_INT < 35)) return null
        return withPdfRenderer(context, uri) { pdf ->
            if (pdfIndex >= pdf.pageCount) return@withPdfRenderer null
            pdf.openPage(pdfIndex).use { page ->
                val text = if (preferEmbedded && Build.VERSION.SDK_INT >= 35) embeddedPageText(page) else null
                when {
                    text != null -> PdfPageText(text, ocr = false)
                    allowOcr -> recognizePage(context, page).takeIf(String::isNotBlank)?.let { PdfPageText(it, ocr = true) }
                    else -> null
                }
            }
        }
    }

    @RequiresApi(35)
    private suspend fun embeddedPageText(page: PdfRenderer.Page): String? = try {
        val text = buildString {
            for (content in page.textContents) {
                currentCoroutineContext().ensureActive()
                if (length >= 11_999) break
                if (isNotEmpty()) append('\n')
                val chunk = content.text
                val end = utf16Boundary(chunk, minOf(chunk.length, 12_000 - length))
                append(chunk, 0, end)
                if (end < chunk.length) break
            }
        }
        repairPdfText(text).takeIf(String::isNotBlank)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null // A PDF can render even when its text layer fails.
    } catch (_: LinkageError) {
        null
    }

    private suspend fun <T> withPdfRenderer(
        context: Context, uri: Uri, read: suspend (PdfRenderer) -> T,
    ): T? = withContext(Dispatchers.IO) {
        var copy: File? = null
        try {
            val renderer = try {
                openPdfRenderer(context, uri)
            } catch (_: IllegalArgumentException) {
                val file = File.createTempFile("lesson-ocr-page-", ".pdf", context.cacheDir)
                copy = file
                openInput(context, uri).use { input ->
                    file.outputStream().use { input.copyBounded(it, MAX_PDF_BYTES) }
                }
                val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                try {
                    PdfRenderer(descriptor)
                } catch (failure: Exception) {
                    descriptor.close()
                    throw failure
                }
            }
            renderer.use { read(it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        } finally {
            copy?.delete()
        }
    }

    private suspend fun recognizePage(context: Context, page: PdfRenderer.Page): String {
        currentCoroutineContext().ensureActive()
        val scale = minOf(1440f / page.width, 1900f / page.height)
        val bitmap = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1),
            (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        return try {
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            val result = DiaryOcr.recognize(context, bitmap, diaryTable = false)
            DiaryOcr.merge(result.cyrillic, result.latin).take(12_000)
        } finally { bitmap.recycle() }
    }

    internal suspend fun ocrPdfPage(context: Context, uri: Uri, pdfIndex: Int): String? =
        readPdfPage(context, uri, pdfIndex, allowOcr = true, preferEmbedded = false)?.text

    /** Read likely pages first and keep the amount of OCR work bounded for a chat turn. */
    internal suspend fun ocrPdfPages(
        context: Context, uri: Uri, preferredPages: List<Int>, maxPages: Int = 8,
        stopWhen: (DocumentTextPage) -> Boolean = { false },
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): List<DocumentTextPage> = withPdfRenderer(context, uri) { pdf ->
        val limit = minOf(pdf.pageCount, maxPages.coerceIn(1, LessonRepository.MAX_INDEXED_PAGES))
        val indexes = (preferredPages.asSequence() + (0 until pdf.pageCount).asSequence())
            .filter { it in 0 until pdf.pageCount }.distinct().take(limit)
        val pages = mutableListOf<DocumentTextPage>()
        onProgress(0, limit)
        for ((position, index) in indexes.withIndex()) {
            currentCoroutineContext().ensureActive()
            val recognized = pdf.openPage(index).use { page -> recognizePage(context, page) }
            onProgress(position + 1, limit)
            if (recognized.isNotBlank()) {
                val page = DocumentTextPage(index, recognized)
                pages += page
                if (stopWhen(page)) break
            }
        }
        pages
    }.orEmpty()

    suspend fun extract(
        context: Context,
        uri: Uri,
        mimeType: String,
        title: String,
        wholeBook: Boolean = false,
    ): DocumentTextExtraction = withContext(Dispatchers.IO) {
        try {
            when {
                mimeType.equals("application/pdf", true) || title.endsWith(".pdf", true) -> {
                    if (Build.VERSION.SDK_INT >= 35) extractPdf(context, uri, wholeBook) else DocumentTextExtraction.Unsupported
                }
                mimeType.equals("text/plain", true) || title.endsWith(".txt", true) -> extractText(context, uri)
                else -> DocumentTextExtraction.Unsupported
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: DocumentSizeException) {
            DocumentTextExtraction.TooLarge
        } catch (_: Exception) {
            DocumentTextExtraction.Unreadable
        }
    }

    /** Returns the first literal, case-insensitive occurrence on each matching page. */
    fun search(pages: List<DocumentTextPage>, query: String): List<DocumentTextMatch> {
        val needle = query.trim()
        if (needle.isEmpty() || needle.length > MAX_QUERY_CHARACTERS) return emptyList()
        return pages.asSequence().mapNotNull { page ->
            val hit = page.text.indexOf(needle, ignoreCase = true)
            if (hit < 0) return@mapNotNull null
            val start = (hit - 40).coerceAtLeast(0)
            val end = (hit + needle.length + 70).coerceAtMost(page.text.length)
            val safeStart = if (page.text[start].isLowSurrogate() && start > 0) start - 1 else start
            val safeEnd = utf16Boundary(page.text, end)
            val snippet = buildString {
                if (safeStart > 0) append('…')
                append(page.text, safeStart, safeEnd)
                if (safeEnd < page.text.length) append('…')
            }
            DocumentTextMatch(page.pageIndex, snippet)
        }.take(MAX_MATCHES).toList()
    }

    @RequiresApi(35)
    private suspend fun extractPdf(context: Context, uri: Uri, wholeBook: Boolean): DocumentTextExtraction {
        var temporaryCopy: File? = null
        try {
            val direct = if (wholeBook) runCatching { openPdfRenderer(context, uri) }.getOrNull() else null
            val renderer = direct ?: run {
                // A provider can supply a pipe. PdfRenderer needs a seekable descriptor.
                val file = File.createTempFile("lesson-index-", ".pdf", context.cacheDir)
                temporaryCopy = file
                openInput(context, uri).use { input ->
                    file.outputStream().use { output -> input.copyBounded(output, MAX_PDF_BYTES) }
                }
                val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                try {
                    PdfRenderer(descriptor)
                } catch (failure: Exception) {
                    runCatching { descriptor.close() }
                    throw failure
                }
            }
            renderer.use { document ->
                val pages = mutableListOf<DocumentTextPage>()
                var remaining = if (wholeBook) LessonRepository.MAX_BOOK_INDEX_CHARACTERS else MAX_TEXT_CHARACTERS
                val maxPages = if (wholeBook) LessonRepository.MAX_INDEXED_PAGES else MAX_PDF_PAGES
                var truncated = document.pageCount > maxPages
                val pageCount = minOf(document.pageCount, maxPages)
                for (index in 0 until pageCount) {
                    currentCoroutineContext().ensureActive()
                    if (remaining == 0) {
                        truncated = true
                        break
                    }
                    val pageText = BoundedText(remaining)
                    document.openPage(index).use { page ->
                        for (content in page.textContents) {
                            currentCoroutineContext().ensureActive()
                            pageText.add(content.text)
                            if (pageText.truncated) break
                        }
                    }
                    val text = repairPdfText(pageText.toString())
                    if (text.isNotEmpty()) pages.add(DocumentTextPage(index, text))
                    remaining -= text.length
                    if (pageText.truncated) {
                        truncated = true
                        break
                    }
                }
                return result(pages, truncated)
            }
        } finally {
            temporaryCopy?.delete()
        }
    }

    private suspend fun extractText(context: Context, uri: Uri): DocumentTextExtraction {
        val bytes = ByteArrayOutputStream().use { output ->
            openInput(context, uri).use { it.copyBounded(output, MAX_TXT_BYTES) }
            output.toByteArray()
        }
        val (charset, skip) = when {
            bytes.startsWithBytes(0xef, 0xbb, 0xbf) -> Charsets.UTF_8 to 3
            bytes.startsWithBytes(0xfe, 0xff) -> Charsets.UTF_16BE to 2
            bytes.startsWithBytes(0xff, 0xfe) -> Charsets.UTF_16LE to 2
            else -> Charsets.UTF_8 to 0
        }
        val decoded = charset.newDecoder().decode(ByteBuffer.wrap(bytes, skip, bytes.size - skip)).toString()
        if ('\u0000' in decoded) return DocumentTextExtraction.Unreadable
        val bounded = BoundedText(MAX_TEXT_CHARACTERS).apply { add(decoded) }
        val text = bounded.toString()
        val pages = if (text.isEmpty()) emptyList() else listOf(DocumentTextPage(0, text))
        return result(pages, bounded.truncated)
    }

    private fun result(pages: List<DocumentTextPage>, truncated: Boolean): DocumentTextExtraction =
        if (pages.isEmpty() && !truncated) DocumentTextExtraction.NoText
        else DocumentTextExtraction.Success(pages, truncated)

    private fun openInput(context: Context, uri: Uri): InputStream =
        context.contentResolver.openInputStream(uri) ?: throw IOException("Document is unavailable")

    private suspend fun InputStream.copyBounded(output: OutputStream, maxBytes: Int) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = read(buffer)
            if (read < 0) return
            total += read
            if (total > maxBytes) throw DocumentSizeException()
            output.write(buffer, 0, read)
        }
    }

    private fun ByteArray.startsWithBytes(vararg signature: Int): Boolean =
        size >= signature.size && signature.indices.all { (this[it].toInt() and 0xff) == signature[it] }

    private fun utf16Boundary(text: String, end: Int): Int =
        if (end > 0 && end < text.length && text[end].isLowSurrogate() && text[end - 1].isHighSurrogate()) end - 1
        else end

    private class BoundedText(private val limit: Int) {
        private val content = StringBuilder()
        var truncated = false
            private set

        fun add(chunk: String) {
            var needsSpace = content.isNotEmpty()
            var offset = 0
            while (offset < chunk.length) {
                val codePoint = chunk.codePointAt(offset)
                offset += Character.charCount(codePoint)
                if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
                    needsSpace = content.isNotEmpty()
                    continue
                }
                val nextLength = content.length + Character.charCount(codePoint) + if (needsSpace) 1 else 0
                if (nextLength > limit) {
                    truncated = true
                    return
                }
                if (needsSpace) content.append(' ')
                content.appendCodePoint(codePoint)
                needsSpace = false
            }
        }

        override fun toString(): String = content.toString()
    }

    private class DocumentSizeException : IOException()
}
