package app.lesson

import android.Manifest
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AiSettingsTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules = RuleChain.outerRule(
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    ).around(compose)

    @Test fun providerPresetsAndFieldsStayAvailableInsideCompactDisclosure() {
        compose.onNodeWithContentDescription("Lesson menu").performClick()
        compose.onNodeWithText("AI Engine").performClick()

        compose.onNodeWithText("Local", ignoreCase = false).assertIsDisplayed()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Choose how Lesson AI runs").assertIsDisplayed()
        compose.onNodeWithText("Connect free AI automatically").assertIsDisplayed()
        compose.onNodeWithText("Set up or manage another provider").assertIsDisplayed()
        compose.onAllNodesWithText("OpenRouter").assertCountEquals(0)

        compose.onNodeWithText("Set up or manage another provider").performClick()
        compose.onNodeWithText("OpenRouter").assertIsDisplayed()
        compose.onNodeWithText("Groq").assertIsDisplayed()
        compose.onNodeWithText("HTTPS endpoint").assertIsDisplayed()
        compose.onNodeWithText("Model ID").assertIsDisplayed()
    }
}
