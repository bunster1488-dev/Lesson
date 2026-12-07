package app.lesson.ai

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.data.BookEntity
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class SmartTodayBookControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun selectsTheWholeBookWithoutEnteringAPage() {
        val chosen = AtomicReference<ChatTextbook?>()
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    SmartTodayTextbookDialog(
                        books = listOf(BookEntity(6, "Mathematics", "content://lesson-test/book.pdf")),
                        selectedSources = emptyList(),
                        textbook = null,
                        supportsWholePdf = true,
                        onSelectTextbook = chosen::set,
                        onClose = {},
                        onOpen = null,
                        onSelect = {},
                        onRemove = {},
                    )
                }
            }
        }
        compose.onNodeWithText("Search the whole textbook").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(ChatTextbook(6), chosen.get()) }
        compose.onNodeWithText("Send the full PDF via OpenRouter").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(ChatTextbook(6, sendFullPdf = true), chosen.get()) }
    }

    @Test fun grantsCloudAccessWithOneAction() {
        val access = AtomicReference<Pair<Boolean, Boolean>?>()
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    ChatCloudConsent(
                        provider = "Provider fixture", allowed = false, includeHistory = false, canShareHistory = true,
                        inSession = true, fullPdf = true, onClose = {}, onSave = { grant, history -> access.set(grant to history) },
                    )
                }
            }
        }
        compose.onNodeWithText("Allow").performClick()
        compose.runOnIdle { assertEquals(true to false, access.get()) }
    }
}
