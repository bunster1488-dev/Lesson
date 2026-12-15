package app.lesson.ai

import android.Manifest
import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.BookEntity
import app.lesson.data.LessonDatabase
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SmartTodayComposerInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cameraGalleryAndTemporaryDocumentReachTheDraftWhileTyping() {
        exerciseComposerAttachments(cameraGranted = true)
    }

    @Test fun cameraDenialDoesNotCaptureAndGalleryStillReachesTheDraft() {
        exerciseComposerAttachments(cameraGranted = false)
    }

    private fun exerciseComposerAttachments(cameraGranted: Boolean) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixturesDir = File(context.filesDir, "chat-images").apply { mkdirs() }
        val originalPhotos = fixturesDir.listFiles().orEmpty().map { it.name }.toSet()
        val attachmentsDir = File(context.filesDir, "chat-attachments")
        val originalCopies = attachmentsDir.listFiles().orEmpty().map { it.name }.toSet()
        val photo = File.createTempFile("study-gallery-", ".jpg", fixturesDir)
        val document = File.createTempFile("study-composer-", ".txt", fixturesDir)
        val documentText = "Research notes for this temporary fixture: ${document.name}"
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", photo)
        val fileUri = FileProvider.getUriForFile(context, "${context.packageName}.files", document)
        val actions = mutableListOf<String>()
        val cameraTargets = mutableListOf<Uri>()
        var galleryJpeg: ByteArray? = null
        var cameraJpeg: ByteArray? = null
        var postedCameraGrant = false
        fun ownPhotoCopies(expected: ByteArray?): List<File> {
            if (expected == null) return emptyList()
            return fixturesDir.listFiles().orEmpty().filter {
                it.name !in originalPhotos && it.name.startsWith("photo-") &&
                    it.length() == expected.size.toLong() && it.readBytes().contentEquals(expected)
            }
        }
        fun ownDocumentCopies(): List<File> = attachmentsDir.listFiles().orEmpty().filter {
            it.name !in originalCopies && it.length() == documentText.length.toLong() &&
                it.readText() == documentText
        }
        try {
            fun jpegFixture(background: Int, accent: Int): ByteArray {
                val bitmap = Bitmap.createBitmap(32, 40, Bitmap.Config.ARGB_8888)
                return try {
                    bitmap.eraseColor(background)
                    bitmap.setPixel(0, 0, accent)
                    java.io.ByteArrayOutputStream().use { output ->
                        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output))
                        output.toByteArray()
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            val galleryBytes = jpegFixture(Color.BLUE, Color.MAGENTA).also { galleryJpeg = it }
            val cameraBytes = jpegFixture(Color.GREEN, Color.YELLOW).also { cameraJpeg = it }
            assertTrue("Capture and gallery must be independent fixtures", !cameraBytes.contentEquals(galleryBytes))
            photo.writeBytes(galleryBytes)
            document.writeText(documentText)
            val registry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    val isPermission = contract is ActivityResultContracts.RequestPermission
                    val result = when (contract) {
                        is ActivityResultContracts.RequestPermission -> {
                            assertEquals(Manifest.permission.CAMERA, input)
                            actions += if (cameraGranted) "camera-permission:granted" else "camera-permission:denied"
                            Intent(ActivityResultContracts.RequestMultiplePermissions.ACTION_REQUEST_PERMISSIONS)
                                .putExtra(ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSIONS,
                                    arrayOf(Manifest.permission.CAMERA))
                                .putExtra(ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSION_GRANT_RESULTS,
                                    intArrayOf(if (cameraGranted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED))
                        }
                        is ActivityResultContracts.TakePicture -> {
                            actions += "camera"
                            assertTrue("Capture must follow the posted CAMERA grant", postedCameraGrant)
                            val target = requireNotNull(input as? Uri)
                            cameraTargets += target
                            context.contentResolver.openOutputStream(target).use { requireNotNull(it).write(cameraBytes) }
                            Intent()
                        }
                        is ActivityResultContracts.PickVisualMedia -> {
                            actions += "gallery"
                            Intent().setData(uri)
                        }
                        is ActivityResultContracts.OpenMultipleDocuments -> {
                            actions += "file"
                            Intent().setData(fileUri)
                        }
                        else -> error("Unexpected activity result contract: $contract")
                    }
                    Handler(Looper.getMainLooper()).post {
                        if (isPermission) postedCameraGrant = cameraGranted
                        dispatchResult(requestCode, Activity.RESULT_OK, result)
                    }
                }
            }
            val owner = object : ActivityResultRegistryOwner {
                override val activityResultRegistry: ActivityResultRegistry = registry
            }
            compose.setContent {
                val originalContext = LocalContext.current
                // Always enter the real request path. Do not grant/revoke a device permission
                // or rely on app data left by another test.
                val beforeCameraGrant = remember(originalContext) {
                    object : ContextWrapper(originalContext) {
                        override fun checkPermission(permission: String, pid: Int, uid: Int): Int =
                            if (permission == Manifest.permission.CAMERA) PackageManager.PERMISSION_DENIED
                            else super.checkPermission(permission, pid, uid)
                    }
                }
                CompositionLocalProvider(
                    LocalContext provides beforeCameraGrant,
                    LocalWords provides Words("en"),
                    LocalActivityResultRegistryOwner provides owner,
                ) {
                    LessonTheme(Preferences(reducedMotion = true)) {
                        LessonChatScreen(
                            onManageProvider = {},
                            smartToday = SmartTodayTutorContext(95L, 0, null, "Math", "Triangles", 10),
                        )
                    }
                }
            }

            compose.onNodeWithTag("lesson-chat-input").performClick().performTextInput("Read my worksheet")
            compose.onNodeWithContentDescription("Textbook").assertIsDisplayed()
            fun attach(action: String) {
                compose.onNodeWithContentDescription("Add an attachment").performClick()
                compose.onNodeWithText(action).assertIsDisplayed().performClick()
            }
            attach("Take a photo")
            if (cameraGranted) {
                compose.waitUntil(5_000) { compose.onAllNodesWithText("Photo").fetchSemanticsNodes().size == 1 }
                val captured = compose.runOnIdle { cameraTargets.single() }
                val savedPhoto = context.contentResolver.openInputStream(captured).use { requireNotNull(it).readBytes() }
                assertArrayEquals(cameraBytes, savedPhoto)
            } else {
                val denial = "Camera access was denied. You can choose an existing photo."
                compose.waitUntil(5_000) { compose.onAllNodesWithText(denial).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText(denial).assertIsDisplayed()
                compose.onNodeWithText("Photo").assertDoesNotExist()
                compose.runOnIdle {
                    assertEquals(listOf("camera-permission:denied"), actions.toList())
                    assertTrue(cameraTargets.isEmpty())
                }
                assertTrue(fixturesDir.listFiles().orEmpty().none {
                    it.name !in originalPhotos && it.name.startsWith("photo-")
                })
            }

            attach("Choose a photo")
            val expectedPhotos = if (cameraGranted) 2 else 1
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Photo").fetchSemanticsNodes().size == expectedPhotos }
            assertEquals(1, ownPhotoCopies(galleryBytes).size)
            assertEquals(if (cameraGranted) 1 else 0, ownPhotoCopies(cameraBytes).size)
            attach("Attach a file")
            // A narrow display may keep the last chip offscreen. Its private copy still must exist.
            compose.waitUntil(5_000) { ownDocumentCopies().isNotEmpty() }
            assertEquals(document.readText(), ownDocumentCopies().single().readText())
            val cameraActions = if (cameraGranted) listOf("camera-permission:granted", "camera")
                else listOf("camera-permission:denied")
            compose.runOnIdle { assertEquals(cameraActions + listOf("gallery", "file"), actions.toList()) }
            compose.onNodeWithText("Read my worksheet").assertIsDisplayed()
        } finally {
            (ownPhotoCopies(cameraJpeg) + ownPhotoCopies(galleryJpeg)).forEach(File::delete)
            ownDocumentCopies().forEach(File::delete)
            cameraTargets.forEach { target -> context.contentResolver.delete(target, null, null) }
            photo.delete()
            document.delete()
        }
    }

    @Test fun rendersTheRequestedPicturesFromLaterPdfPages() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(context.filesDir, "chat-images").apply { mkdirs() }
        val file = File.createTempFile("study-pages-", ".pdf", folder)
        val db = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).build()
        try {
            val colors = listOf(Color.GRAY, Color.MAGENTA, Color.RED, Color.BLACK, Color.GREEN, Color.BLUE)
            val pdf = PdfDocument()
            try {
                colors.forEachIndexed { index, color ->
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(160, 120, index + 1).create())
                    page.canvas.drawColor(color)
                    pdf.finishPage(page)
                }
                file.outputStream().use(pdf::writeTo)
            } finally {
                pdf.close()
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val bookId = db.dao().upsertBook(BookEntity(title = "Picture atlas.pdf", uri = uri.toString(), mimeType = "application/pdf"))
            val indices = listOf(2, 4, 5)
            val sources = indices.map { AiSourceRef(AiSourceKind.TEXTBOOK, bookId.toString(), "Picture atlas", AiPage(it)) }
            val images = renderBookPageImages(context, db, sources, AtomicBoolean(false), limit = 3)
            assertEquals(indices.map { bookId to it }, images.keys.toList())
            indices.forEach { index ->
                val image = images.getValue(bookId to index)
                assertEquals(index + 1, image.pageNumber)
                val bitmap = requireNotNull(BitmapFactory.decodeByteArray(image.jpegBytes, 0, image.jpegBytes.size))
                try {
                    val sample = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
                    val expected = colors[index]
                    assertTrue(kotlin.math.abs(Color.red(sample) - Color.red(expected)) <= 4)
                    assertTrue(kotlin.math.abs(Color.green(sample) - Color.green(expected)) <= 4)
                    assertTrue(kotlin.math.abs(Color.blue(sample) - Color.blue(expected)) <= 4)
                } finally {
                    bitmap.recycle()
                }
            }
        } finally {
            db.close()
            file.delete()
        }
    }

    @Test fun searchesAnUnindexedLibraryPdfWithoutSelectingIt() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(context.filesDir, "chat-images").apply { mkdirs() }
        val file = File.createTempFile("study-library-index-", ".pdf", folder)
        val db = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).build()
        try {
            val pdf = PdfDocument()
            try {
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(480, 320, 1).create())
                val text = android.graphics.Paint().apply { textSize = 22f }
                page.canvas.drawText("Vector orthogonality is a property of perpendicular directions.", 20f, 70f, text)
                pdf.finishPage(page)
                file.outputStream().use(pdf::writeTo)
            } finally {
                pdf.close()
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val book = db.dao().upsertBook(BookEntity(title = "New lesson.pdf", uri = uri.toString()))
            val sources = AiLibraryContext(context, db).searchStudyLibrary("Explain vector orthogonality", "", null)
            assertTrue(sources.any { it.bookId == book && it.text.contains("orthogonality", ignoreCase = true) })
            assertEquals(app.lesson.data.BookTextIndexStatus.READY, db.dao().bookTextIndex(book)?.status)
        } finally {
            db.close()
            file.delete()
        }
    }

    @Test fun mathWorkbookShowsTheOriginalPageAndAsksForAnUnspecifiedExercise() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.filesDir, "chat-images/lesson-real-math-fixture.pdf")
        org.junit.Assume.assumeTrue("Supply the local workbook for this regression", file.isFile)
        val dao = LessonDatabase.get(context).dao()
        val tutor = SmartTodayTutorContext(System.currentTimeMillis(), 0, null, "Математика", "Математика", 10)
        val store = LessonChatStore(context)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val book = BookEntity(title = "VII_Matematica (a. 2023, limba rusa).pdf", uri = uri.toString())
        val bookId = runBlocking { dao.upsertBook(book) }
        var openedPage: Pair<Long, Int>? = null
        try {
            compose.setContent {
                CompositionLocalProvider(LocalWords provides Words("ru")) {
                    LessonTheme(Preferences(reducedMotion = true)) {
                        LessonChatScreen(onManageProvider = {}, smartToday = tutor,
                            onOpenTextbook = { id, page -> openedPage = id to page })
                    }
                }
            }
            fun send(question: String): ChatTurn {
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText("Что поискать в учебнике?").fetchSemanticsNodes().isNotEmpty() ||
                        runBlocking { store.chats.first().any { it.id == tutor.chatId && it.turns.isNotEmpty() } }
                }
                compose.onNodeWithTag("lesson-chat-input").performTextInput(question)
                compose.onNodeWithContentDescription("Отправить").performClick()
                val answer = { runBlocking {
                    store.chats.first().firstOrNull { it.id == tutor.chatId }?.turns
                        ?.singleOrNull { it.question == question && it.answer.isNotBlank() }
                } }
                compose.waitUntil(25_000) { answer() != null }
                return requireNotNull(answer())
            }
            val clarification = send("Помоги мне решить домашку по математике из учебника")
            assertTrue(clarification.answer.startsWith("Какое упражнение"))
            assertTrue(clarification.context.sources.isEmpty())
            val page = send("Помоги решить упражнение 14 на странице PDF 47")
            assertTrue(page.answer.contains("формулы в оригинале"))
            assertEquals(listOf(46), page.context.sources.mapNotNull { it.page?.pdfIndex })
            compose.onNodeWithText("Открыть страницу PDF 47", substring = true).performClick()
            compose.runOnIdle { assertEquals(bookId to 47, openedPage) }
        } finally {
            runBlocking { dao.deleteBook(book.copy(id = bookId)) }
        }
    }

    @Test fun usesLibraryPdfAtTheStartAndForSmartTodayFollowUps() = checksAutomaticTextbookSearch(inSession = true)

    @Test fun usesLibraryPdfForOrdinaryStudyQuestionsAndFollowUps() = checksAutomaticTextbookSearch(inSession = false)

    private fun checksAutomaticTextbookSearch(inSession: Boolean) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = LessonDatabase.get(context).dao()
        val tutor = SmartTodayTutorContext(System.currentTimeMillis(), 0, null, "Physics", "Read about refraction", 10)
        val store = LessonChatStore(context)
        val folder = File(context.filesDir, "chat-images").apply { mkdirs() }
        val file = File.createTempFile("study-library-local-", ".pdf", folder)
        val phrase = "Refraction changes the direction of a light ray."
        val title = "Lesson optics fixture"
        val pdf = PdfDocument()
        try {
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(480, 320, 1).create())
            page.canvas.drawText(phrase, 20f, 70f, android.graphics.Paint().apply { textSize = 22f })
            pdf.finishPage(page)
            file.outputStream().use(pdf::writeTo)
        } finally {
            pdf.close()
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val book = BookEntity(title = "$title.pdf", uri = uri.toString())
        val bookId = runBlocking { dao.upsertBook(book) }
        try {
            compose.setContent {
                CompositionLocalProvider(LocalWords provides Words("en")) {
                    LessonTheme(Preferences(reducedMotion = true)) {
                        LessonChatScreen(
                            onManageProvider = {}, initialChatId = tutor.chatId,
                            smartToday = tutor.takeIf { inSession },
                        )
                    }
                }
            }
            fun checkedAnswer(find: (ChatTurn) -> Boolean) {
                val answer = { runBlocking {
                    store.chats.first().firstOrNull { it.id == tutor.chatId }?.turns
                        ?.singleOrNull { find(it) && it.answer.isNotBlank() }
                } }
                compose.waitUntil(10_000) { answer() != null }
                val turn = requireNotNull(answer())
                assertTrue(turn.answer.contains(phrase))
                val source = turn.context.sources.single()
                assertEquals(bookId.toString(), source.objectId)
                assertEquals(0, source.page?.pdfIndex)
            }
            if (inSession) checkedAnswer { it.tutorOpening }
            val questions = if (inSession) {
                listOf("Help me with my homework", "I need to get ready for the test", "Where should I start?")
            } else listOf("How does refraction work?", "Explain that in simpler words", "Why?")
            for (question in questions) {
                compose.onNodeWithTag("lesson-chat-input").performTextInput(question)
                compose.onNodeWithContentDescription("Send").performClick()
                checkedAnswer { it.question == question }
            }
        } finally {
            runBlocking { dao.deleteBook(book.copy(id = bookId)) }
            file.delete()
        }
    }

    @Test fun sentPhotoShowsTheRecipientAndDoesNotGrantStudyContextAccess() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tutor = SmartTodayTutorContext(System.currentTimeMillis(), 0, null, "Private subject", "Private assignment", 10)
        val store = LessonChatStore(context)
        val provider = "Photo consent test"
        val folder = File(context.filesDir, "chat-images").apply { mkdirs() }
        val file = File.createTempFile("photo-consent-", ".jpg", folder)
        try {
            // This fixture uses a closed loopback port and carries no real provider credentials.
            RemoteAiConfigStore.saveNamed(context, provider, "https://127.0.0.1:1/v1", "vision-fixture", "fixture-only")
            runBlocking {
                store.setContext(tutor.chatId, AiStudyContext(topic = "Private notes",
                    textbook = ChatTextbook(901, sendFullPdf = true)))
            }
            val bitmap = Bitmap.createBitmap(32, 40, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.BLUE)
                file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            } finally {
                bitmap.recycle()
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val owner = object : ActivityResultRegistryOwner {
                override val activityResultRegistry = object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(
                        requestCode: Int, contract: ActivityResultContract<I, O>, input: I,
                        options: ActivityOptionsCompat?,
                    ) {
                        check(contract is ActivityResultContracts.PickVisualMedia)
                        Handler(Looper.getMainLooper()).post {
                            dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(uri))
                        }
                    }
                }
            }
            var broadAccessChanged = false
            compose.setContent {
                CompositionLocalProvider(LocalWords provides Words("en"), LocalActivityResultRegistryOwner provides owner) {
                    LessonTheme(Preferences(reducedMotion = true)) {
                        LessonChatScreen(
                            onManageProvider = {}, smartToday = tutor,
                            smartTodayActions = SmartTodayTutorActions(chatModelId = "named:$provider",
                                webResearch = true, onCloudAccess = { broadAccessChanged = true }),
                        )
                    }
                }
            }
            compose.onNodeWithContentDescription("Add an attachment").performClick()
            compose.onNodeWithText("Choose a photo").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("Send shares this photo and message with", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("lesson-chat-input").performTextInput("Read this photo")
            compose.onNodeWithContentDescription("Send").performClick()
            val savedTurn = { runBlocking {
                store.chats.first().firstOrNull { it.id == tutor.chatId }?.turns
                    ?.singleOrNull { it.question == "Read this photo" }
            } }
            compose.waitUntil(5_000) { savedTurn() != null }
            val saved = requireNotNull(savedTurn())
            assertTrue(saved.attachments.isDirectPhotoMessage())
            assertEquals(AiStudyContext(language = "en"), saved.context)
            compose.runOnIdle { assertTrue(!broadAccessChanged) }
            compose.onNodeWithText("Allow", substring = false).assertDoesNotExist()
        } finally {
            RemoteAiConfigStore.deleteNamed(context, provider)
            file.delete()
        }
    }

}
