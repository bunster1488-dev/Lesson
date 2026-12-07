package app.lesson.update

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateSettingsUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun savesIndependentAutomationControlsAndCanTurnChecksOff() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val previous = UpdateAutomation.load(context)
        try {
            UpdateAutomation.save(context, UpdateSettings(automatic = false))
            compose.setContent {
                LessonTheme(Preferences(theme = "amoled", reducedMotion = true)) {
                    CompositionLocalProvider(LocalWords provides Words("en")) {
                        LessonUpdates(onClose = {})
                    }
                }
            }
            compose.onNodeWithText("Minutes between checks").assertDoesNotExist()
            compose.onNodeWithText("Check in the background").performScrollTo().performClick()
            compose.onNodeWithText("Minutes between checks").performScrollTo().performTextReplacement("45")
            compose.onNodeWithText("Save interval").performScrollTo().performClick()
            assertEquals(45, UpdateAutomation.load(context).checkMinutes)

            compose.onNodeWithText("Notify about updates").performScrollTo().performClick()
            compose.onNodeWithText("Install automatically").performScrollTo().performClick()
            val enabled = UpdateAutomation.load(context)
            assertTrue(enabled.automatic)
            assertFalse(enabled.notifications)
            assertTrue(enabled.autoInstall)

            compose.onNodeWithText("Check in the background").performScrollTo().performClick()
            val disabled = UpdateAutomation.load(context)
            assertFalse(disabled.automatic)
            assertEquals(45, disabled.checkMinutes)
            assertTrue(disabled.autoInstall)
            assertFalse(disabled.notifications)
        } finally {
            UpdateAutomation.save(context, previous)
        }
    }
}
