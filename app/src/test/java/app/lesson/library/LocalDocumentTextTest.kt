package app.lesson.library

import android.content.Context
import android.net.Uri
import org.robolectric.RuntimeEnvironment
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class LocalDocumentTextTest {
    @Test fun unicodeTextExtractsAndSearchesLiterally() = runBlocking {
        val source = "\uFEFFУрок\r\nȘtiință și [C++]"
        withFile("notes.txt", source.toByteArray(Charsets.UTF_16LE)) { context, uri ->
            val result = LocalDocumentText.extract(context, uri, "text/plain", "notes.txt") as DocumentTextExtraction.Success
            assertFalse(result.truncated)
            assertEquals(listOf(DocumentTextPage(0, "Урок Știință și [C++]")), result.pages)
            assertEquals(0, LocalDocumentText.search(result.pages, "[c++]").single().pageIndex)
            assertTrue(LocalDocumentText.search(result.pages, ".*").isEmpty())
        }
    }

    @Test fun emptyAndOversizedTextHaveExplicitResults() = runBlocking {
        withFile("blank.txt", "\r\n \t".toByteArray()) { context, uri ->
            assertEquals(DocumentTextExtraction.NoText, LocalDocumentText.extract(context, uri, "text/plain", "blank.txt"))
        }
        withFile("large.txt", ByteArray(LocalDocumentText.MAX_TXT_BYTES + 1)) { context, uri ->
            assertEquals(DocumentTextExtraction.TooLarge, LocalDocumentText.extract(context, uri, "text/plain", "large.txt"))
        }
    }

    @Test fun binaryTextAndUnsupportedPdfHaveDifferentResults() = runBlocking {
        withFile("binary.txt", byteArrayOf(0, 1, 2)) { context, uri ->
            assertEquals(DocumentTextExtraction.Unreadable, LocalDocumentText.extract(context, uri, "text/plain", "binary.txt"))
            assertEquals(DocumentTextExtraction.Unsupported, LocalDocumentText.extract(context, uri, "application/pdf", "test.pdf"))
        }
    }

    @Test fun searchKeepsOriginalPdfPageIndicesAndLimitsResults() {
        val pages = (0..60).map { DocumentTextPage(it * 2, "prefix ${"x".repeat(120)} ШКОЛА suffix") }
        val matches = LocalDocumentText.search(pages, " школа ")
        assertEquals(LocalDocumentText.MAX_MATCHES, matches.size)
        assertEquals(2, matches[1].pageIndex)
        assertTrue(matches[1].snippet.startsWith("…"))
        assertTrue(matches[1].snippet.endsWith("ШКОЛА suffix"))
    }

    private suspend fun withFile(name: String, bytes: ByteArray, action: suspend (Context, Uri) -> Unit) {
        val context = RuntimeEnvironment.getApplication()
        val directory = kotlin.io.path.createTempDirectory(context.cacheDir.toPath()).toFile()
        try {
            val file = File(directory, name).apply { writeBytes(bytes) }
            action(context, Uri.fromFile(file))
        } finally {
            directory.deleteRecursively()
        }
    }
}
