package app.lesson.ui

import android.content.Context
import android.graphics.pdf.PdfDocument
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.BookEntity
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DocumentReaderRecoveryTest {
    @get:Rule val compose = createComposeRule()

    @Test fun retryRestoresRequestedPageAndHomeworkCanOpenAiAtItsOwnPage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "diary-captures").apply { mkdirs() }
        val file = File.createTempFile("reader-recovery-", ".pdf", directory)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val book = BookEntity(id = System.nanoTime() and Long.MAX_VALUE, title = "Reading", uri = uri.toString())
        val homework = BookStudyPosition(page = 1, topic = "Chapter 1", section = "1")
        val asked = AtomicReference<BookStudyPosition>()
        val studyPack = AtomicReference<Int?>(null)
        try {
            // The document provider is temporarily unable to serve the requested file.
            check(file.delete())
            compose.setContent {
                CompositionLocalProvider(LocalWords provides Words("en")) {
                    LessonTheme(Preferences(reducedMotion = true)) {
                        DocumentReader(
                            book, onBack = {}, initialPage = 1, homeworkPosition = homework,
                            onAskAtPosition = asked::set, onStudyPack = studyPack::set,
                        )
                    }
                }
            }
            compose.waitUntil(15_000) { compose.onAllNodesWithText("Try again").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Previous page").assertIsNotEnabled()
            compose.onNodeWithContentDescription("Next page").assertIsNotEnabled()
            compose.onNodeWithContentDescription("Page 2 / 0").assertDoesNotExist()
            compose.onNodeWithContentDescription("Study Pack").assertIsNotEnabled()
            compose.onNodeWithText("Ask AI").assertDoesNotExist()
            assertNull(lastReadPage(context, book))

            writePdf(file, 2)
            compose.onNodeWithText("Try again").performScrollTo().performClick()
            waitForPage(2)
            assertEquals(1, lastReadPage(context, book))
            compose.onNodeWithContentDescription("Study Pack").assertIsEnabled().performClick()
            assertEquals(2, studyPack.get())
            compose.onNodeWithText("From homework · Chapter 1").performClick()
            waitForPage(1)
            assertEquals(0, lastReadPage(context, book))
            assertNull(asked.get())
            compose.onNodeWithText("Ask AI").performClick()
            assertEquals(homework, asked.get())
        } finally {
            file.delete()
            context.getSharedPreferences("book-study-position", Context.MODE_PRIVATE)
                .edit().remove("${book.id}-last-read").apply()
        }
    }

    @Test fun restoredPageIsNotSubstitutedWhenAccessReturnsWithAShorterPdf() = recoverShorterFile(openFirst = false)

    @Test fun firstPageIsOpenedOnlyWhenExplicitlyChosen() = recoverShorterFile(openFirst = true)

    private fun recoverShorterFile(openFirst: Boolean) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("reader-short-", ".pdf", File(context.cacheDir, "diary-captures").apply { mkdirs() })
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val book = BookEntity(id = System.nanoTime() and Long.MAX_VALUE, title = "Reading", uri = uri.toString())
        val asked = AtomicReference<BookStudyPosition>()
        val studyPack = AtomicReference<Int?>(null)
        val restore = StateRestorationTester(compose)
        var initialPage = 1
        try {
            check(file.delete())
            restore.setContent {
                CompositionLocalProvider(LocalWords provides Words("en")) {
                    LessonTheme(Preferences(reducedMotion = true)) {
                        DocumentReader(
                            book, onBack = {}, initialPage = initialPage,
                            homeworkPosition = BookStudyPosition(1, "Other page"),
                            onAskAtPosition = asked::set, onStudyPack = studyPack::set,
                        )
                    }
                }
            }
            compose.waitUntil(15_000) { compose.onAllNodesWithText("Try again").fetchSemanticsNodes().isNotEmpty() }
            initialPage = 0 // A restored selection must win over the route's fresh default.
            restore.emulateSavedInstanceStateRestore()
            compose.waitUntil(15_000) { compose.onAllNodesWithText("Try again").fetchSemanticsNodes().isNotEmpty() }
            writePdf(file, 1)
            compose.onNodeWithText("Try again").performScrollTo().performClick()
            compose.waitUntil(15_000) {
                compose.onAllNodesWithText("Open first page").fetchSemanticsNodes().isNotEmpty() ||
                    compose.onAllNodesWithContentDescription("Page 1").fetchSemanticsNodes().isNotEmpty()
            }
            assertNull("A shorter file must not overwrite the last page", lastReadPage(context, book))
            compose.onNodeWithText("Page 2 is unavailable", substring = true).assertExists()
            compose.onNodeWithContentDescription("Page 1 / 1").assertDoesNotExist()
            compose.onNodeWithContentDescription("Study Pack").assertIsNotEnabled()
            compose.onNodeWithText("Study marker").assertDoesNotExist()
            compose.onNodeWithText("Ask AI").assertDoesNotExist()
            assertNull(asked.get())
            assertNull(studyPack.get())

            if (!openFirst) writePdf(file, 2)
            compose.onNodeWithText(if (openFirst) "Open first page" else "Try again").performScrollTo().performClick()
            val expected = if (openFirst) 1 else 2
            waitForPage(expected, expected)
            assertEquals(expected - 1, lastReadPage(context, book))
            assertNull(asked.get())
            compose.onNodeWithText("Study marker").performClick()
            compose.onNodeWithText("Save and open AI").performScrollTo().performClick()
            assertEquals(expected, asked.get().page)
        } finally {
            file.delete()
            context.getSharedPreferences("book-study-position", Context.MODE_PRIVATE).edit()
                .remove("${book.id}-last-read").remove("${book.id}-topic").remove("${book.id}-page").apply()
        }
    }

    private fun writePdf(file: File, pageCount: Int) {
        val document = PdfDocument()
        try {
            repeat(pageCount) { index ->
                val page = document.startPage(PdfDocument.PageInfo.Builder(400, 600, index + 1).create())
                page.canvas.drawColor(if (index == 0) android.graphics.Color.BLUE else android.graphics.Color.RED)
                document.finishPage(page)
            }
            file.outputStream().use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }

    private fun waitForPage(page: Int, count: Int = 2) {
        compose.waitUntil(15_000) {
            compose.onAllNodesWithContentDescription("Page $page").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Page $page / $count").assertIsDisplayed()
    }
}
