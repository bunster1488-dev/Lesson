package app.lesson.ai

import android.app.Application
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.BookEntity
import app.lesson.data.LessonDatabase
import app.lesson.diary.RemoteDiaryOcr
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OpenRouterStudyLiveTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private val folder = File(app.filesDir, "chat-images")
    private val endpoint = "https://openrouter.ai/api/v1"
    private val router = "openrouter/free"
    private val textModel = "liquid/lfm-3-1.7b:free"

    private fun token(): String {
        val input = app.cacheDir.resolve("openrouter-qa-token")
        assumeTrue("An ephemeral OpenRouter test credential must be supplied to the emulator", input.isFile)
        return input.readText().trim()
    }

    @Test fun studyFindsAnotherPageWhileKeepingTheSelectedPage() = runBlocking {
        val key = token()
        val database = LessonDatabase.get(app)
        val uri = uri("qa-worksheet.pdf")
        val id = database.dao().upsertBook(BookEntity(title = "QA Geometry", uri = uri))
        val book = requireNotNull(database.dao().book(id))
        try {
            val first = AiSourceRef(AiSourceKind.TEXTBOOK, id.toString(), book.title, AiPage(0))
            val context = AiStudyContext(sources = listOf(first)).withAutomaticStudyTextbook(listOf(book), null)
            val state = reply(key, textModel, "Find exercise 61 in the textbook and reply with only its perimeter in meters.", context)
            assertTrue("Page 2 is missing from the sources", state.sources.any { it.bookId == id && it.pageNumber == 2 })
            verifyNumber("44", state)
        } finally {
            database.dao().deleteBook(book)
        }
    }

    @Test fun studyReadsAnAttachedPhotoWithAVisionModel() = runBlocking {
        val key = token()
        val state = reply(key, router, "Read the exercise number from the attached image. Reply with the number only.",
            attachments = listOf(AiChatAttachment(uri("qa-exercise-photo.jpg"), "Exercise photo", "image/jpeg")))
        verifyNumber("37", state)
    }

    @Test fun studyReadsAnAttachedPhotoAfterTheTextOnlyRouteRejectsTheImage() = runBlocking {
        val key = token()
        val state = reply(key, textModel, "Read the exercise number from the attached image. Reply with the number only.",
            attachments = listOf(AiChatAttachment(uri("qa-exercise-photo.jpg"), "Exercise photo", "image/jpeg")))
        verifyNumber("37", state)
    }

    @Test fun studyCanReadAScannedPdfWhenTheFreeParserHasNoText() = runBlocking {
        val key = token()
        val database = LessonDatabase.get(app)
        val id = database.dao().upsertBook(BookEntity(title = "QA Scanned Geometry", uri = uri("qa-whole-scan.pdf")))
        val book = requireNotNull(database.dao().book(id))
        try {
            val context = AiStudyContext(textbook = ChatTextbook(id, sendFullPdf = true))
            val state = reply(key, router, "Find exercise 29 in the scanned book. Reply with the number of faces written in the exercise.", context)
            assertTrue("The scanned exercise page is missing", state.sources.any { it.bookId == id && it.pageNumber == 2 && it.ocr })
            verifyNumber("14", state)
        } finally {
            database.dao().deleteBook(book)
        }
    }

    @Test fun cloudDiaryKeepsCalendarDayAndLessonNumberOnTheFilledRow() = runBlocking {
        val key = token()
        val bitmap = requireNotNull(BitmapFactory.decodeFile(File(folder, "qa-diary.jpg").absolutePath))
        try {
            val draft = RemoteDiaryOcr.recognize(RemoteAiConfig(endpoint, router, key), bitmap, diaryTable = true) {}
            val rows = requireNotNull(draft.diaryRows)
            val chemistry = rows.single { it.subject.equals("Химия", ignoreCase = true) }
            assertEquals(1, chemistry.weekday)
            assertEquals(1, chemistry.number)
            assertTrue(chemistry.date.endsWith("-12-07"))
            assertTrue(chemistry.homework.contains("56"))
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun fullPdfIsReadWithTheFreeFileParser() {
        val config = RemoteAiConfig(endpoint, router, token())
        val bytes = File(folder, "qa-worksheet.pdf").readBytes()
        val answer = RemoteAiProvider(
            config, AtomicBoolean(false), textbookPdf = RemoteTextbookPdf("qa-worksheet.pdf", bytes),
            singleRequest = true, rawPrompt = true,
        ).use { provider ->
            provider.generate("Find exercise 61 in the attached PDF. Reply with only its perimeter number in meters.",
                emptyList(), {}, {})
        }
        assertTrue("The model did not read the expected value from the attached PDF", Regex("\\b44\\b").containsMatchIn(answer))
    }

    private fun uri(name: String): String = FileProvider.getUriForFile(
        app, "${app.packageName}.files", File(folder, name),
    ).toString()

    private fun verifyNumber(expected: String, state: AiState) {
        assertTrue("Expected a completed response containing the value from the fixture",
            Regex("\\b$expected\\b").containsMatchIn(state.answer))
    }

    private suspend fun reply(
        key: String, model: String, prompt: String, context: AiStudyContext = AiStudyContext(),
        attachments: List<AiChatAttachment> = emptyList(),
    ): AiState {
        val profile = "Lesson OpenRouter QA"
        RemoteAiConfigStore.saveNamed(app, profile, endpoint, model, key)
        val vm = withContext(Dispatchers.Main) { AiViewModel(app) }
        try {
            withContext(Dispatchers.Main) {
                vm.generate(prompt, gpu = false, allowRemote = true, chatRemoteProfile = profile, requireRemote = true,
                    includeVisualBookPages = true, context = context, attachments = attachments,
                    mode = AiMode.SMART_TODAY_SESSION_TUTOR,
                    smartToday = SmartTodayTutorInput(SmartTodayTutorContext(1, 0, null, "Mathematics", "", 10), false))
            }
            val result = withTimeout(125_000) {
                vm.state.first { !it.busy && it.phase in setOf(AiSessionPhase.COMPLETED, AiSessionPhase.FAILED) }
            }
            assertTrue("Study failed with ${result.problem} / ${result.errorDetail}", result.phase == AiSessionPhase.COMPLETED)
            return result
        } finally {
            vm.cancel()
            RemoteAiConfigStore.deleteNamed(app, profile)
        }
    }
}
