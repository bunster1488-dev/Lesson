package app.lesson.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.library.DocumentTextExtraction
import app.lesson.library.LocalDocumentText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ScannedStudySourceTest {
    @Test fun ocrReadsTheRequestedRasterPageAndDoesNotUsePrintedNumberAsItsIndex() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = File.createTempFile("lesson-scanned-test-", ".pdf", app.cacheDir)
        try {
            val pdf = PdfDocument()
            val bitmaps = mutableListOf<Bitmap>()
            try {
                listOf("Physics cover", "Electric current", "Magnetic field").forEachIndexed { index, heading ->
                    val bitmap = Bitmap.createBitmap(600, 260, Bitmap.Config.ARGB_8888)
                    bitmaps += bitmap
                    bitmap.eraseColor(Color.WHITE)
                    Canvas(bitmap).drawText(heading, 32f, 110f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = 42f
                        color = Color.BLACK
                    })
                    Canvas(bitmap).drawText(if (index == 1) "12" else "1", 32f, 210f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = 32f
                        color = Color.BLACK
                    })
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(600, 260, index + 1).create())
                    page.canvas.drawBitmap(bitmap, 0f, 0f, null)
                    pdf.finishPage(page)
                }
                file.outputStream().use(pdf::writeTo)
            } finally {
                pdf.close()
                bitmaps.forEach(Bitmap::recycle)
            }
            val uri = Uri.fromFile(file)
            assertEquals(DocumentTextExtraction.NoText, LocalDocumentText.extract(app, uri, "application/pdf", "scan.pdf"))
            val page = AiPage(pdfIndex = 1, printedLabel = "12")
            val text = LocalDocumentText.ocrPdfPage(app, uri, page.pdfIndex).orEmpty()
            assertTrue(text, text.contains("current", ignoreCase = true))
            assertFalse(text, text.contains("Magnetic", ignoreCase = true))
            assertEquals(2, page.filePage)
            assertNull(LocalDocumentText.ocrPdfPage(app, uri, 12))
        } finally { file.delete() }
    }
}
