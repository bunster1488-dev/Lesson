package app.lesson

import android.content.ContentValues
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.BookEntity
import app.lesson.data.SubjectEntity
import app.lesson.library.DocumentTextExtraction
import app.lesson.library.LocalDocumentText
import app.lesson.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/** Native renderer/gesture regressions. Fixtures exist only in the instrumented test environment. */
@RunWith(AndroidJUnit4::class)
class DocumentAndDockTest {
    @get:Rule val compose = createComposeRule()
    private val resolver get() = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
    private val media = mutableListOf<Uri>()

    @After fun cleanOwnMedia() { media.forEach { runCatching { resolver.delete(it, null, null) } } }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun nativePdfRendersBothRealPagesAndCanGoBack() {
        val document = PdfDocument()
        try {
            repeat(2) { index ->
                val page = document.startPage(PdfDocument.PageInfo.Builder(400, 600, index + 1).create())
                page.canvas.drawColor(if (index == 0) android.graphics.Color.rgb(30, 80, 160)
                    else android.graphics.Color.rgb(135, 45, 90))
                val paint = Paint().apply { color = android.graphics.Color.WHITE; textSize = 24f }
                page.canvas.drawText("Lesson QA page ${index + 1}", 24f, 60f, paint)
                document.finishPage(page)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "lesson-qa-${System.nanoTime()}.pdf")
                put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }) ?: error("Could not create test-owned PDF")
            media += uri
            resolver.openOutputStream(uri, "w")!!.use { document.writeTo(it) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            val extracted = runBlocking {
                LocalDocumentText.extract(
                    InstrumentationRegistry.getInstrumentation().targetContext,
                    uri,
                    "application/pdf",
                    "lesson-qa.pdf"
                )
            }
            assertTrue("Generated PDF should expose a searchable text layer: $extracted", extracted is DocumentTextExtraction.Success)
            val pages = (extracted as DocumentTextExtraction.Success).pages
            assertEquals(listOf(0, 1), pages.map { it.pageIndex })
            assertEquals(listOf(1), LocalDocumentText.search(pages, "page 2").map { it.pageIndex })
            val closed = AtomicInteger(0)
            compose.setContent {
                CompositionLocalProvider(LocalWords provides Words("en")) {
                    LessonTheme(Preferences()) {
                        DocumentReader(BookEntity(id = 1, title = "Real two-page QA PDF", uri = uri.toString()),
                            onBack = { closed.incrementAndGet() })
                    }
                }
            }
            waitForRenderedPage(1)
            compose.onNodeWithContentDescription("Page 1 / 2").assertIsDisplayed()
            val first = compose.onNodeWithContentDescription("Page 1").captureToImage().toPixelMap()
            val firstCenter = first[first.width / 2, first.height / 2]
            assertTrue("First rendered PDF page must be blue", firstCenter.blue > firstCenter.red + .15f)
            compose.onNodeWithContentDescription("Previous page").assertIsNotEnabled()
            compose.onNodeWithContentDescription("Next page").assertIsEnabled().performClick()
            waitForRenderedPage(2)
            compose.onNodeWithContentDescription("Page 2 / 2").assertIsDisplayed()
            // This waits for actual page rendering, not merely the page-number state update.
            compose.waitUntil(15000) {
                val image = compose.onNodeWithContentDescription("Page 2").captureToImage().toPixelMap()
                val center = image[image.width / 2, image.height / 2]
                center.red > center.blue + .08f
            }
            compose.onNodeWithContentDescription("Next page").assertIsNotEnabled()
            compose.onNodeWithContentDescription("Library").performClick()
            assertEquals(1, closed.get())
        } finally { document.close() }
    }

    @Test
    fun importedTextBookOpensAndShowsItsIndexedContents() {
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "library-reader-${System.nanoTime()}.txt")
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: error("Could not create test-owned textbook")
        media += uri
        resolver.openOutputStream(uri, "w")!!.use {
            it.write("CHLOROPHYLL42 is the marker from the imported textbook.".toByteArray())
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    DocumentReader(
                        BookEntity(id = 2, title = "Imported textbook.txt", uri = uri.toString(), mimeType = "text/plain"),
                        onBack = {}
                    )
                }
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("CHLOROPHYLL42 is the marker from the imported textbook.")
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("CHLOROPHYLL42 is the marker from the imported textbook.").assertIsDisplayed()
    }

    @Test fun textbookImportSubjectPickerScrollsToLaterSubjects() {
        val subjects = (1L..24L).map { SubjectEntity(id = it, name = "Subject $it") }
        val chosenSubject = AtomicReference<Long?>(null)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    LibraryScreen(
                        notes = emptyList(), books = emptyList(), subjects = subjects,
                        query = "", onQuery = {}, indexes = emptyList(), indexingIds = emptySet(),
                        onAdd = {}, onImport = { chosenSubject.set(it) }, onEdit = {}, onDelete = {}, onOpen = { _, _ -> },
                        onIndex = {}, onAssign = { _, _ -> }, search = { _, _ -> emptyList() }, onAi = {}
                    )
                }
            }
        }
        compose.onNodeWithText("Import").performClick()
        compose.onNodeWithTag("library-subject-picker").assertExists()
        repeat(6) { compose.onNodeWithTag("library-subject-picker").performTouchInput { swipeUp() } }
        compose.onNodeWithText("Subject 24").assertIsDisplayed().performClick()
        assertEquals(24L, chosenSubject.get())
    }

    private fun waitForRenderedPage(page: Int) {
        compose.waitUntil(15000) {
            compose.onAllNodesWithContentDescription("Page $page").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("This PDF could not be opened. Check file access, encryption and available memory.")
            .assertDoesNotExist()
    }

    @Test fun dockHasSeparateLeftMenuAndDraggingCommitsExactlyOneDestination() {
        val selected = mutableIntStateOf(0)
        val changes = AtomicInteger(0)
        val menus = AtomicInteger(0)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        LessonDock(selected.intValue, { selected.intValue = it; changes.incrementAndGet() },
                            { menus.incrementAndGet() }, reducedMotion = false)
                    }
                }
            }
        }
        val menu = compose.onNodeWithContentDescription("Lesson menu").fetchSemanticsNode().boundsInRoot
        val today = compose.onNodeWithContentDescription("Today").fetchSemanticsNode().boundsInRoot
        val planner = compose.onNodeWithContentDescription("Planner").fetchSemanticsNode().boundsInRoot
        val progress = compose.onNodeWithContentDescription("Progress").fetchSemanticsNode().boundsInRoot
        assertTrue("Menu must be physically left of all three tabs", menu.right < today.left)
        assertTrue("Tab targets must not overlap", today.right <= planner.left && planner.right <= progress.left)
        compose.onNodeWithContentDescription("Today").assertIsSelected()
        compose.onRoot().performTouchInput { swipe(today.center, progress.center, durationMillis = 500) }
        compose.waitUntil(10000) { selected.intValue == 2 }
        compose.onNodeWithContentDescription("Progress").assertIsSelected()
        assertEquals("Drag must commit only once; child click must be cancelled", 1, changes.get())
        compose.onNodeWithContentDescription("Lesson menu").performClick()
        assertEquals(1, menus.get())
        assertEquals("Menu action must not silently switch a tab", 2, selected.intValue)
    }

    @Test fun reducedMotionKeepsNativeTabClicksAndDoesNotTurnSwipeIntoSelection() {
        val selected = mutableIntStateOf(0)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences(reducedMotion = true)) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        LessonDock(selected.intValue, { selected.intValue = it }, {}, reducedMotion = true)
                    }
                }
            }
        }
        val start = compose.onNodeWithContentDescription("Today").fetchSemanticsNode().boundsInRoot.center
        val end = compose.onNodeWithContentDescription("Progress").fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput { swipe(start, end, durationMillis = 500) }
        compose.runOnIdle { assertEquals(0, selected.intValue) }
        compose.onNodeWithContentDescription("Progress").performClick().assertIsSelected()
        compose.onNodeWithContentDescription("Planner").performClick().assertIsSelected()
    }

    @Test fun dockTrailingOutlineHasMatchingCornersWhileCollapsing() {
        val collapse = mutableFloatStateOf(0f)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences(theme = "amoled")) {
                    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.BottomCenter) {
                        LessonDock(2, {}, {}, reducedMotion = true, collapseProgress = collapse)
                    }
                }
            }
        }
        for (progress in listOf(0f, 0.55f, 1f)) {
            compose.runOnIdle { collapse.floatValue = progress }
            val bounds = compose.onNodeWithContentDescription("Progress").fetchSemanticsNode().boundsInRoot
            val inset = with(compose.density) { 4.dp.toPx() }
            val x = (bounds.right + inset - bounds.height / 7f).roundToInt()
            val top = bounds.top.roundToInt()
            val bottom = bounds.bottom.roundToInt() - 1
            val pixels = compose.onRoot().captureToImage().toPixelMap()
            val filled = (top..bottom).filter { y -> pixels[x, y].red > 0.025f }
            assertTrue("The dock should be visible at collapse $progress", filled.isNotEmpty())
            val topEmpty = filled.first() - top
            val bottomEmpty = bottom - filled.last()
            assertTrue("The trailing cap should curve inward at collapse $progress", topEmpty > bounds.height / 12f)
            assertTrue("Trailing corner insets must match at collapse $progress, got $topEmpty and $bottomEmpty",
                kotlin.math.abs(topEmpty - bottomEmpty) <= 1)
        }
    }

    @Test fun romanianDockAtTwoHundredPercentRetainsSeparateMinimumTargets() {
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalWords provides Words("ro"), LocalDensity provides Density(density, 2f)) {
                LessonTheme(Preferences()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        LessonDock(0, {}, {}, reducedMotion = true)
                    }
                }
            }
        }
        val names = listOf("Meniu Lesson", "Astăzi", "Orar", "Progres")
        val bounds = names.map { compose.onNodeWithContentDescription(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        val minimum = with(compose.density) { 48.dp.toPx() }
        bounds.forEach { assertTrue("Each control needs a 48dp target", it.width >= minimum && it.height >= minimum) }
        bounds.zipWithNext().forEach { (left, right) -> assertTrue("Controls must remain separate at 200% text", left.right <= right.left) }
    }
}
