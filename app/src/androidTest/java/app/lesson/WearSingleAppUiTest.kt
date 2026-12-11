package app.lesson

import android.content.ComponentName
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.WearConnectActivity
import app.lesson.ui.WearScheduleSettings
import app.lesson.ui.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WearSingleAppUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun savedCompanionSelectionStillOpensConnectionControlsInLesson() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = app.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)
        val oldTransport = prefs.getString("transport", null)
        prefs.edit().putString("transport", "app.lesson.wearxms").commit()
        try {
            compose.setContent {
                CompositionLocalProvider(LocalWords provides Words("en")) {
                    LessonTheme(Preferences()) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            WearScheduleSettings(showChat = false)
                        }
                    }
                }
            }
            compose.onNodeWithText("Direct connection").assertExists()
            compose.onNodeWithText("Test connection (PING)").assertHasClickAction()
            compose.onNodeWithText("Use installed Lesson Wear XMS").assertDoesNotExist()
            val activity = app.packageManager.getActivityInfo(ComponentName(app, WearConnectActivity::class.java), 0)
            assertEquals("app.lesson", activity.packageName)
            assertFalse(activity.exported)
        } finally {
            prefs.edit().putString("transport", oldTransport).commit()
        }
    }
}
