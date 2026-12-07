package app.lesson.ai

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LessonChatHistoryUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun opensComposerAndRenamesAChatWithoutReplacingItsTopic() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LessonChatStore(context)
        val previous = runBlocking { store.snapshot() }
        val chatId = UUID.randomUUID().toString()
        try {
            runBlocking {
                store.restore(JSONArray())
                store.saveTurn(chatId, ChatTurn("first", "Why do leaves turn yellow?", "A pigment changes."))
                store.setContext(chatId, AiStudyContext(topic = "Leaf pigments"))
            }
            compose.setContent {
                LessonTheme(Preferences(theme = "amoled", reducedMotion = true)) {
                    CompositionLocalProvider(LocalWords provides Words("en")) {
                        LessonChatScreen(onManageProvider = {},
                            welcomeQuestion = { "Sam, how is your homework going?" })
                    }
                }
            }
            compose.onNodeWithText("Message").assertIsDisplayed()
            compose.onNodeWithText("Sam, how is your homework going?").assertIsDisplayed()
            assertEquals(listOf(chatId), runBlocking { store.chats.first().map { it.id } })
            compose.onNodeWithContentDescription("Chat history").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("Leaf pigments").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription("Rename chat").performClick()
            compose.onNodeWithText("Name").performTextReplacement("My botany notes")
            compose.onNodeWithText("Save").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("My botany notes").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("My botany notes").performClick()
            compose.onNodeWithText("A pigment changes.").assertIsDisplayed()
            val persisted = runBlocking { LessonChatStore.decode(store.snapshot()).single { it.id == chatId } }
            assertEquals("My botany notes", persisted.title)
            assertEquals("Leaf pigments", persisted.context.topic)
            assertEquals("first", runBlocking { store.chats.first().single { it.id == chatId }.turns.single().id })
        } finally {
            runBlocking { store.restore(previous) }
        }
    }
}
