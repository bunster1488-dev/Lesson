package app.lesson.ai

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.lessupdate.LessUpdateStore
import app.lesson.ui.LessonCodeFont
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import app.lesson.visual.VisualKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LocalChatInferenceUiTest {
    @get:Rule val compose = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val store = LessonChatStore(context)
    private val chatId = UUID.randomUUID().toString()

    @Test fun rendersCubeThroughLocalModel() {
        requireInstalledModel()
        val previous = runBlocking { store.snapshot() }
        val prompt = "Draw a rotating cube."
        try {
            setChatContent()
            submit(prompt)
            val result = awaitTurn(prompt)
            val scene = result.visual
            val evidence = JSONObject().put("prompt", prompt).put("text", result.answer)
                .put("interruption", result.interruption).put("scene", scene?.json())
            Log.i("LessonLocalQa", evidence.toString())
            File(context.cacheDir, "local-chat-cube.json").writeText(evidence.toString())
            assertEquals(evidence.toString(), VisualKind.CUBE, scene?.kind)
            compose.waitUntil(15_000) {
                compose.onAllNodesWithTag("lesson_visual_canvas").fetchSemanticsNodes().size == 1
            }
            compose.onNodeWithContentDescription("Full screen").performScrollTo().performClick()
            compose.onNodeWithTag("lesson_visual_canvas").assertIsDisplayed()
            compose.onNodeWithText("Rotate").performScrollTo().performClick()
            screenshot("lesson-local-cube.png")
        } finally {
            runBlocking { store.restore(previous) }
        }
    }

    @Test fun rendersVisualCorpusThroughLocalModel() {
        requireInstalledModel()
        val previous = runBlocking { store.snapshot() }
        val prompts = listOf(
            "Draw a square with side length 4 cm." to { turn: ChatTurn -> turn.visual?.kind == VisualKind.SQUARE },
            "Draw a triangle." to { turn: ChatTurn -> turn.visual?.kind == VisualKind.TRIANGLE },
            "Draw a square with both diagonals." to { turn: ChatTurn ->
                turn.visual?.let { it.kind == VisualKind.SQUARE && it.diagonals } == true
            },
            "Draw a rotating cube." to { turn: ChatTurn -> turn.visual?.kind == VisualKind.CUBE },
            "Show a horizontal cross-section of a pyramid." to { turn: ChatTurn ->
                turn.visual?.let { it.kind == VisualKind.PYRAMID && it.section } == true
            },
            "Plot the graph y=x^2." to { turn: ChatTurn -> turn.visual?.let { it.kind == VisualKind.GRAPH && it.graph() != null } == true },
            "Create a practice quiz with one question about the area of a square." to { turn: ChatTurn -> turn.quiz?.questions?.size == 1 },
            "Create 2 English flashcards defining the words cloud and river." to { turn: ChatTurn -> turn.cards.size == 2 },
        )
        val failures = mutableListOf<String>()
        try {
            setChatContent()
            prompts.forEach { (prompt, passed) ->
                submit(prompt)
                val answer = awaitTurn(prompt)
                val evidence = JSONObject().put("prompt", prompt).put("text", answer.answer)
                    .put("interruption", answer.interruption).put("scene", answer.visual?.json())
                    .put("quizCount", answer.quiz?.questions?.size ?: 0).put("cardCount", answer.cards.size)
                Log.i("LessonLocalQa", evidence.toString())
                File(context.cacheDir, "local-chat-corpus.jsonl").appendText("$evidence\n")
                if (!passed(answer)) failures += "$prompt -> $evidence"
                if (answer.visual?.kind == VisualKind.CUBE) {
                    compose.onNodeWithTag("lesson_visual_canvas").assertExists()
                    screenshot("lesson-local-cube.png")
                }
            }
            assertTrue(failures.joinToString("\n"), failures.isEmpty())
        } finally {
            runBlocking { store.restore(previous) }
        }
    }

    @Test fun proposesReminderThroughLocalModelAndWaitsForConfirmation() {
        requireInstalledModel()
        val previous = runBlocking { store.snapshot() }
        val updates = LessUpdateStore.get(context)
        val originalIds = runBlocking {
            updates.initialize()
            updates.reminders.value.map { it.id }.toSet()
        }
        val tomorrow = LocalDate.now().plusDays(1)
        val prompt = "Remind me to review geometry on $tomorrow at 18:25."
        try {
            setChatContent()
            submit(prompt)
            val turn = awaitTurn(prompt)
            val proposal = turn.scheduleProposal
            assertNotNull("Model result: ${turn.answer}; interruption: ${turn.interruption}", proposal)
            assertEquals("", turn.answer)
            assertEquals("REMINDER", JSONObject(requireNotNull(proposal)).getString("module"))
            assertEquals(originalIds, updates.reminders.value.map { it.id }.toSet())
            compose.waitUntil(15_000) {
                compose.onAllNodesWithText("Confirm").fetchSemanticsNodes().size == 1
            }
            val confirm = compose.onNodeWithText("Confirm").performScrollTo()
            confirm.assertIsEnabled().assertIsDisplayed()
            screenshot("lesson-local-reminder-proposal.png")
            confirm.performClick()
            val saved = runBlocking {
                withTimeout(15_000) {
                    updates.reminders.first { list -> list.any { it.id !in originalIds } }.single { it.id !in originalIds }
                }
            }
            assertEquals(tomorrow, saved.date)
            assertEquals(LocalTime.of(18, 25), saved.time)
            compose.waitUntil(15_000) {
                compose.onAllNodesWithText("Open in LessUpdate").fetchSemanticsNodes().size == 1
            }
            compose.onNodeWithText("Open in LessUpdate").performScrollTo().assertIsDisplayed()

            val informational = "What is an alarm used for?"
            submit(informational)
            val answer = awaitTurn(informational)
            assertTrue("Model result: ${answer.interruption}", answer.answer.isNotBlank() && answer.interruption == null)
            assertEquals(null, answer.scheduleProposal)
            assertEquals(originalIds + saved.id, updates.reminders.value.map { it.id }.toSet())
        } finally {
            runBlocking {
                updates.reminders.value.filter { it.id !in originalIds }.forEach { updates.delete(it.id) }
                store.restore(previous)
            }
        }
    }

    @Test fun rendersRichMarkdownInOrdinaryChat() {
        val previous = runBlocking { store.snapshot() }
        val content = """
            ## Results

            **Important** and *careful*, with ~~draft~~ notes and `x = 2`.

            1. First
               - Nested
            2. Second

            | Formula | Result |
            | --- | --- |
            | Area | Four |

            > Check the result.

            The ratio is $\frac{1}{\sqrt{x^2+1}}$ in this formula.

            ```kotlin
            println(2)
            ```
        """.trimIndent()
        runBlocking { store.saveTurn(chatId, ChatTurn(UUID.randomUUID().toString(), "Show an example", content)) }
        try {
            setChatContent()
            compose.waitUntil(15_000) { compose.onAllNodesWithText("Results").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Results").performScrollTo().assertIsDisplayed()
            val emphasis = compose.onNodeWithText("Important and careful, with draft notes and x = 2.")
                .performScrollTo().assertIsDisplayed()
            val text = emphasis.fetchSemanticsNode().config[SemanticsProperties.Text].single()
            val styles = text.spanStyles.map { it.item }
            assertTrue(styles.any { it.fontWeight == FontWeight.Bold })
            assertTrue(styles.any { it.fontStyle == FontStyle.Italic })
            assertTrue(styles.any { it.textDecoration == TextDecoration.LineThrough })
            assertTrue(text.spanStyles.any {
                it.item.fontFamily == LessonCodeFont && text.text.substring(it.start, it.end) == "x = 2"
            })
            compose.onNodeWithText("Nested").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Formula", substring = false).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Check the result.").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("println(2)").performScrollTo().assertIsDisplayed()
            screenshot("lesson-chat-markdown.png")
        } finally {
            runBlocking { store.restore(previous) }
        }
    }

    private fun setChatContent() {
        compose.setContent {
            LessonTheme(Preferences(theme = "amoled")) {
                CompositionLocalProvider(LocalWords provides Words("en")) {
                    Column {
                        Spacer(Modifier.height(110.dp))
                        LessonChatScreen(onManageProvider = {}, initialChatId = chatId)
                    }
                }
            }
        }
    }

    private fun requireInstalledModel() {
        val model = File(context.noBackupFilesDir, "local-ai/model.task")
        assumeTrue("The cached Qwen task must be installed in the target application", model.length() == LocalModelCatalog.qwen05b.sizeBytes)
    }

    private fun submit(prompt: String) {
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Send").fetchSemanticsNodes().size == 1 }
        compose.onNode(hasSetTextAction()).performTextInput(prompt)
        compose.onNodeWithContentDescription("Send").assertIsEnabled().performClick()
    }

    private fun awaitTurn(prompt: String): ChatTurn = runBlocking {
        withTimeout(420_000) {
            fun find(chats: List<LessonChat>) = chats.firstOrNull { it.id == chatId }?.turns?.firstOrNull {
                it.question == prompt && (it.answer.isNotBlank() || it.scheduleProposal != null || it.interruption != null)
            }
            requireNotNull(find(store.chats.first { find(it) != null }))
        }
    }

    private fun screenshot(name: String) {
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        try {
            File(context.cacheDir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }
}
