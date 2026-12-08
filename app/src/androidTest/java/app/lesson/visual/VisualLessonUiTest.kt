package app.lesson.visual

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.ai.ChatTurn
import app.lesson.ai.LessonChatScreen
import app.lesson.ai.LessonChatStore
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VisualLessonUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun rotatesResizesSectionsAndReloadsACube() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val spec = VisualSpec.parse(JSONObject("""{"version":1,"kind":"CUBE","title":"Куб X"}"""))
        compose.setContent {
            LessonTheme(Preferences(theme = "amoled")) {
                CompositionLocalProvider(LocalWords provides Words("ru")) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { VisualLessonCard(spec) }
                }
            }
        }
        compose.onNodeWithTag("lesson_visual_canvas").assertIsDisplayed()
        compose.onNodeWithText("Повернуть").performScrollTo().performClick()
        compose.onNodeWithTag("visual_parameter_a").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(6f) }
        compose.onNodeWithText("Сечение").performScrollTo().performClick()
        compose.onNodeWithText("Сохранить").performScrollTo().performClick()
        val saved = runBlocking {
            withTimeout(5000) {
                VisualLibrary(instrumentation.targetContext).visuals.first { scenes ->
                    scenes.any { it.scene.title == "Куб X" && it.scene.value("a") == 6.0 && it.position.section }
                }.first { it.scene.title == "Куб X" && it.scene.value("a") == 6.0 && it.position.section }
            }
        }
        assertEquals(216.0, saved.scene.mesh(.5).volume, 1e-8)
        assertTrue(saved.position.yaw > .65f)
        assertTrue(saved.position.section)
        compose.onNodeWithContentDescription("На весь экран").performScrollTo().performClick()
        compose.onNodeWithText("Закрыть").assertIsDisplayed()
        compose.onNodeWithTag("lesson_visual_canvas").assertIsDisplayed()
        val screenshot = instrumentation.uiAutomation.takeScreenshot()
        assertNotNull(screenshot)
        File(instrumentation.targetContext.cacheDir, "lesson-visual-engine.png").outputStream().use {
            assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        screenshot.recycle()
        compose.onNodeWithText("Закрыть").performClick()
        compose.onNodeWithText("Сохранено").performScrollTo().assertIsDisplayed()
    }

    @Test fun opensAStoredSceneDirectlyFromChat() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LessonChatStore(context)
        val before = runBlocking { store.snapshot() }
        val chatId = UUID.randomUUID().toString()
        val scene = VisualSpec.parse(JSONObject("""{"version":1,"kind":"CUBE","title":"Verified cube"}"""))
        runBlocking {
            store.saveTurn(chatId, ChatTurn(UUID.randomUUID().toString(), "Draw a cube", "Interactive visualization", visual = scene))
        }
        try {
            compose.setContent {
                LessonTheme(Preferences(theme = "amoled")) {
                    CompositionLocalProvider(LocalWords provides Words("en")) {
                        Column {
                            Spacer(Modifier.height(110.dp))
                            LessonChatScreen(onManageProvider = {}, onStudyPack = {},
                                onSolveMath = { _, _ -> }, initialChatId = chatId)
                        }
                    }
                }
            }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithContentDescription("Full screen").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("lesson_visual_canvas").assertIsDisplayed()
            compose.onNodeWithContentDescription("Full screen").assertIsDisplayed().performClick()
            compose.onNodeWithText("Close").assertIsDisplayed().performClick()
            compose.onNode(hasSetTextAction()).performTextInput("Show its cross-section.")
            compose.onNodeWithContentDescription("Send").assertIsEnabled().performClick()
            val turn = runBlocking {
                withTimeout(10_000) {
                    store.chats.first { chats ->
                        chats.any { it.id == chatId && it.turns.lastOrNull()?.visual?.section == true }
                    }.first { it.id == chatId }.turns.last()
                }
            }
            assertEquals(VisualKind.CUBE, turn.visual?.kind)
            assertEquals(scene.parameters, turn.visual?.parameters)
        } finally {
            runBlocking { store.restore(before) }
        }
    }

    @Test fun resizesRectangleAndTogglesItsDiagonals() {
        val spec = VisualSpec.parse(JSONObject("""{"version":1,"kind":"RECTANGLE","parameters":{"a":3,"b":4},"unit":"cm","diagonals":true}"""))
        compose.setContent {
            LessonTheme(Preferences(theme = "amoled")) {
                CompositionLocalProvider(LocalWords provides Words("en")) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { VisualLessonCard(spec) }
                }
            }
        }
        compose.onNodeWithTag("lesson_visual_canvas").assertIsDisplayed()
        compose.onNodeWithText("Area = 12 cm²", substring = true).assertIsDisplayed()
        compose.onNodeWithText("AC = BD ≈ 5 cm", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Diagonals").performScrollTo().assertIsSelected().performClick().assertIsNotSelected()
        compose.onNodeWithTag("visual_parameter_b").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
        compose.onNodeWithText("Area = 15 cm²", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("AC = BD", substring = true).assertDoesNotExist()
    }

}
