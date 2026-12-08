package app.lesson.ai

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessonCommonsChatUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun savedImageShowsTheSourceWithTheComposerFocused() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LessonChatStore(context)
        val backup = runBlocking { store.snapshot() }
        val chatId = UUID.randomUUID().toString()
        val image = ChatImageAttachment(1, "https://thumb.wikimedia.org/lesson-test.jpg", null,
            "https://commons.wikimedia.org/wiki/File:Lesson-test.jpg", "Study photo", 320, 240,
            "image/jpeg", "Fixture author", "CC BY 4.0")
        try {
            runBlocking {
                store.saveTurn(chatId, ChatTurn("image-result", "Find me a picture", "Image found", foundImages = listOf(image)))
            }
            compose.setContent {
                LessonTheme(Preferences(theme = "amoled", reducedMotion = true)) {
                    CompositionLocalProvider(LocalWords provides Words("en")) {
                        LessonChatScreen(onManageProvider = {}, initialChatId = chatId)
                    }
                }
            }
            compose.waitUntil(10_000) { compose.onAllNodesWithText(image.altText).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasSetTextAction()).performTextInput("Follow-up")
            compose.onNodeWithText(image.altText).performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Close").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Source").assertIsDisplayed().assertIsEnabled()
            compose.onNodeWithText("Wikimedia Commons · Fixture author · CC BY 4.0").assertIsDisplayed()
            compose.onNodeWithText("Close").performClick()
            compose.onNodeWithText(image.altText).assertIsDisplayed()
        } finally {
            runBlocking { store.restore(backup) }
        }
    }

    @Test fun realCommonsResultsReachChatHistoryAndOpenTheirViewer() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveCommons") == "1")
        val context = instrumentation.targetContext
        val store = LessonChatStore(context)
        val backup = runBlocking { store.snapshot() }
        val chatId = UUID.randomUUID().toString()
        try {
            compose.setContent {
                LessonTheme(Preferences(theme = "amoled", reducedMotion = true)) {
                    CompositionLocalProvider(LocalWords provides Words("en")) {
                        LessonChatScreen(onManageProvider = {}, initialChatId = chatId)
                    }
                }
            }
            val request = "Show me an image of European kingfisher"
            compose.onNode(hasSetTextAction()).performTextInput(request)
            compose.onNodeWithContentDescription("Send").assertIsEnabled().performClick()
            fun result(): ChatTurn? = runBlocking {
                LessonChatStore(context).chats.first().firstOrNull { it.id == chatId }?.turns?.lastOrNull { it.question == request }
            }
            compose.waitUntil(10_000) { result() != null }
            compose.waitUntil(45_000) { result()?.let { it.answer.isNotBlank() || it.interruption != null } == true }
            val turn = checkNotNull(result())
            assertTrue("Commons search ended with ${turn.interruption ?: turn.answer}", turn.foundImages.isNotEmpty())
            val image = turn.foundImages.first()
            assertTrue(image.sourcePageUrl.startsWith("https://commons.wikimedia.org/") && image.license.isNotBlank())
            compose.onNodeWithText(image.altText).assertIsDisplayed().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Close").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Source").assertIsDisplayed()
            compose.onNodeWithText("Close").assertIsDisplayed().performClick()
            compose.onNodeWithText(image.altText).assertIsDisplayed()
        } finally {
            runBlocking { store.restore(backup) }
        }
    }
}
