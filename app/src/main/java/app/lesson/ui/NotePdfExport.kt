package app.lesson.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import app.lesson.R
import app.lesson.data.NoteEntity
import java.io.File
import java.io.IOException

internal object NotePdfExport {
    private const val MIME_TYPE = "application/pdf"
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 48
    private const val CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN
    private const val CONTENT_HEIGHT = PAGE_HEIGHT - 2 * MARGIN

    fun fileName(note: NoteEntity): String {
        val base = note.title.replace(Regex("[\\p{Cntrl}\\\\/:*?\"<>|]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '.')
            .let { it.substring(0, it.offsetByCodePoints(0, minOf(60, it.codePointCount(0, it.length)))) }
        return "${base.ifBlank { "note-${note.id}" }}.pdf"
    }

    fun render(context: Context, note: NoteEntity, destination: File) {
        val title = normalizeLineEndings(note.title)
        val content = SpannableStringBuilder(title)
        content.setSpan(RelativeSizeSpan(1.65f), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        content.setSpan(StyleSpan(Typeface.BOLD), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (note.text.isNotEmpty()) content.append("\n\n").append(normalizeLineEndings(note.text))

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 12f
            typeface = context.resources.getFont(R.font.lesson_fold_sans)
        }
        val layout = StaticLayout.Builder.obtain(content, 0, content.length, paint, CONTENT_WIDTH)
            .setLineSpacing(2f, 1f)
            .build()

        val document = PdfDocument()
        try {
            var firstLine = 0
            var pageNumber = 1
            while (firstLine < layout.lineCount) {
                val top = layout.getLineTop(firstLine)
                var nextLine = firstLine + 1
                while (nextLine < layout.lineCount && layout.getLineBottom(nextLine) - top <= CONTENT_HEIGHT) {
                    nextLine++
                }
                val bottom = layout.getLineBottom(nextLine - 1)
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                val page = document.startPage(pageInfo)
                try {
                    page.canvas.translate(MARGIN.toFloat(), MARGIN.toFloat())
                    page.canvas.clipRect(0, 0, CONTENT_WIDTH, bottom - top)
                    page.canvas.translate(0f, -top.toFloat())
                    layout.draw(page.canvas)
                } finally {
                    document.finishPage(page)
                }
                firstLine = nextLine
                pageNumber++
            }
            destination.outputStream().use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }

    fun save(context: Context, file: File, uri: Uri) {
        val output = context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("Could not open PDF destination")
        output.use { stream -> file.inputStream().use { it.copyTo(stream) } }
    }

    fun share(context: Context, uri: Uri, title: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    private fun normalizeLineEndings(text: String) = text.replace("\r\n", "\n").replace('\r', '\n')
}
