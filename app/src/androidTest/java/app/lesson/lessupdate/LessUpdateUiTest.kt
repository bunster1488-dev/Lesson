package app.lesson.lessupdate

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.LessonDatabase
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessUpdateUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun createsAndDeletesARealScheduledReminder() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LessUpdateStore.get(context)
        val title = "Review algebra ${System.currentTimeMillis()}"
        try {
            compose.setContent {
                CompositionLocalProvider(LocalWords provides Words("en")) {
                    LessonTheme(Preferences()) {
                        LessUpdateScreen(LessonDatabase.get(context).lessCardsDao(), null, onBack = {})
                    }
                }
            }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("New reminder").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("New reminder").performClick()
            compose.onNodeWithText("Title").performTextReplacement(title)
            compose.onNodeWithText("Save").performClick()
            compose.waitUntil(10_000) { store.reminders.value.any { it.title == title } }
            // The summary repeats the title. Address the editable row and its own delete action.
            val row = hasAnySibling(hasContentDescription("Disable $title"))
            compose.onNode(hasText(title) and row).performScrollTo().assertIsDisplayed()
            compose.onNode(hasText("Delete") and row).performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithText("Delete reminder?").assertIsDisplayed()
            compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).assertIsDisplayed().performClick()
            compose.waitUntil(10_000) { store.reminders.value.none { it.title == title } }
        } finally {
            runBlocking {
                store.reminders.value.firstOrNull { it.title == title }?.let { store.delete(it.id) }
            }
        }
    }
}
