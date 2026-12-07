package app.lesson.ai

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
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
        val chosen = mutableStateOf<ChatTextbook?>(null)
        val library = mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    SmartTodayTextbookDialog(
                        books = listOf(BookEntity(6, "Mathematics", "content://lesson-test/book.pdf")),
                        selectedSources = emptyList(),
                        textbook = chosen.value,
                        supportsWholePdf = true,
                        searchLibrary = library.value,
                        onSearchLibrary = { library.value = it },
                        onSelectTextbook = { chosen.value = it },
                        onClose = {},
                        onOpen = null,
                        onSelect = {},
                        onRemove = {},
                    )
                }
            }
        }
        val all = compose.onNodeWithText("Search all textbooks automatically")
        all.assertIsOn().performClick().assertIsOff()
        val whole = compose.onNodeWithText("Search the whole textbook")
        whole.performScrollTo().assertIsOff().performClick().assertIsOn()
        compose.runOnIdle { assertEquals(ChatTextbook(6), chosen.value) }
        compose.onNodeWithText("Send the full PDF via OpenRouter").performScrollTo().assertIsOff().performClick().assertIsOn()
        compose.runOnIdle { assertEquals(ChatTextbook(6, sendFullPdf = true), chosen.value) }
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
