package app.lesson

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.NoteEntity
import app.lesson.ui.NotePdfExport
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class NotePdfExportTest {
    @Test
    fun longMultilingualNoteReopensAsReadablePdf() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val title = "Урок — Lecție"
        val finalLine = "Последняя строка — Știință și învățare"
        val note = NoteEntity(title = title, text = buildString {
            repeat(120) { appendLine("${it + 1}. Русский конспект — Notițe în limba română") }
            append(finalLine)
        })
        val pdf = File.createTempFile("multilingual-note-", ".pdf", context.cacheDir)
        try {
            NotePdfExport.render(context, note, pdf)
            assertTrue(NotePdfExport.fileName(note).contains(title))
            val descriptor = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)
            PdfRenderer(descriptor).use { renderer ->
                assertTrue("The note should span several pages", renderer.pageCount >= 3)
                repeat(renderer.pageCount) { pageIndex ->
                    renderer.openPage(pageIndex).use { page ->
                        val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                        try {
                            bitmap.eraseColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val pixels = IntArray(bitmap.width * bitmap.height)
                            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                            assertTrue("Page ${pageIndex + 1} should contain visible text", pixels.any {
                                Color.alpha(it) > 128 && Color.red(it) < 128
                            })
                        } finally {
                            bitmap.recycle()
                        }
                        if (Build.VERSION.SDK_INT >= 35) {
                            val text = page.textContents.joinToString(" ") { it.text }
                            if (pageIndex == 0) {
                                assertTrue(text.contains("Урок"))
                                assertTrue(text.contains("Lecție"))
                            }
                            if (pageIndex == renderer.pageCount - 1) {
                                assertTrue(text.contains("Последняя"))
                                assertTrue(text.contains("Știință"))
                                assertTrue(text.contains("învățare"))
                            }
                        }
                    }
                }
            }
        } finally {
            pdf.delete()
        }
    }
}
