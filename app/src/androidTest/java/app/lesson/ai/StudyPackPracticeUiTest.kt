package app.lesson.ai

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class StudyPackPracticeUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun resumesSavedExamWithoutHintsAndRevealsAnswersAfterSubmit() {
        val store = StudyPackStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val id = UUID.randomUUID().toString()
        val original = StudyPack(
            id, "Algebra regression pack", AiStudyContext(subject = "Algebra", topic = "Linear equations"), "",
            blocks = listOf(
                AiBlock(AiBlockKind.QUIZ, AiBlockContent.Quiz("Solve x + 3 = 7.", listOf("4", "10"), 0, "Subtract three."), null, null),
                AiBlock(AiBlockKind.QUIZ, AiBlockContent.Quiz("Solve 3x = 18.", listOf("6", "15"), 0, "Divide both sides by three."), null, null),
            ),
            run = StudyPackRun(StudyPackMode.EXAM, listOf(0, 1)),
        )
        runBlocking { store.save(StudyPackRules.submit(original, listOf("0"))) }
        try {
            compose.setContent {
                CompositionLocalProvider(LocalWords provides Words("en")) {
                    LessonTheme(Preferences()) {
                        StudyPackScreen(StudyPackSeed(), onBack = {}, onManageProvider = {}, onOral = {})
                    }
                }
            }
            compose.waitUntil(10_000) { compose.onAllNodesWithText(original.title).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasText(original.title) and hasClickAction()).performClick()
            compose.onNodeWithText("Continue session").performClick()
            compose.onNodeWithText("Solve 3x = 18.").performScrollTo()
            compose.onNodeWithText("Reference answer").assertDoesNotExist()
            compose.onNodeWithText("Divide both sides by three.").assertDoesNotExist()
            compose.onNode(hasText("6") and hasClickAction()).performScrollTo().performClick()
            compose.onNodeWithText("Submit answer").performScrollTo().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Session complete").fetchSemanticsNodes().isNotEmpty() }
            val persisted = runBlocking { store.packs.first().first { it.id == id } }
            assertEquals(true, persisted.run?.finished)
            assertEquals(listOf(StudyPackVerdict.CORRECT, StudyPackVerdict.CORRECT), persisted.attempts.map { it.verdict })
        } finally {
            runBlocking { store.delete(id) }
        }
    }
}
