package app.lesson

import android.Manifest
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.ai.RemoteAiConfigStore
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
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

    @Test fun openingSavedProfileShowsMetadataEvenWhenItsKeyIsUnreadable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("remote_ai_provider", 0)
        val keys = listOf("endpoint", "model", "secret", "named-providers")
        val original = keys.associateWith { prefs.getString(it, null) }
        try {
            val activeEndpoint = "https://example.org/v1"
            val savedEndpoint = "https://example.net/v1"
            val named = "QA profile"
            val entries = JSONArray().put(JSONObject().put("name", named)
                .put("endpoint", savedEndpoint).put("model", "qa-model").put("secret", "invalid-ciphertext"))
            prefs.edit().putString("endpoint", activeEndpoint).putString("model", "qa-active")
                .putString("secret", "invalid-ciphertext").putString("named-providers", entries.toString()).commit()
            openProviderSettings()
            compose.onNodeWithText("Choose a saved provider · 2").performScrollTo().performTouchInput { click() }
            compose.onNodeWithText("$named · qa-model").performTouchInput { click() }
            compose.onNodeWithText(savedEndpoint).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("qa-model").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("The saved API key cannot be read. Enter it again or use your encrypted backup.")
                .performScrollTo().assertIsDisplayed()
            assertEquals(activeEndpoint, RemoteAiConfigStore.storedIdentity(context)?.endpoint)
            assertEquals(entries.toString(), prefs.getString("named-providers", null))
        } finally {
            prefs.edit().also { editor -> original.forEach { (key, old) -> editor.putString(key, old) } }.commit()
        }
    }

    private fun openAiEngine() {
        // A new device can be on the first-run tour; never rely on another test dismissing it.
        val tour = compose.onAllNodesWithText("Skip tour")
        val menu = compose.onAllNodesWithContentDescription("Lesson menu")
        compose.waitUntil(10_000) {
            tour.fetchSemanticsNodes().isNotEmpty() || menu.fetchSemanticsNodes().isNotEmpty()
        }
        if (tour.fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText("Skip tour").assertIsDisplayed().performClick()
        }
        compose.waitUntil(10_000) {
            tour.fetchSemanticsNodes().isEmpty() && menu.fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithContentDescription("Lesson menu").assertIsDisplayed().performClick()
        compose.onNodeWithTag("lesson_drawer_items").performScrollToNode(hasText("AI Engine"))
        compose.onNodeWithText("AI Engine").assertIsDisplayed().performClick()
    }

    private fun openProviderSettings() {
        openAiEngine()
        compose.onNodeWithText("Set up or manage another provider").performScrollTo().performClick()
    }

    @Test fun providerPresetsAndFieldsStayAvailableInsideCompactDisclosure() {
        openAiEngine()

        compose.onNodeWithText("Choose how Lesson AI runs").assertIsDisplayed()
        compose.onNodeWithText("Connect free AI automatically").assertIsDisplayed()
        compose.onNodeWithText("Set up or manage another provider").assertIsDisplayed()
        compose.onAllNodesWithText("OpenRouter").assertCountEquals(0)

        compose.onNodeWithText("Set up or manage another provider").performClick()
        compose.onNodeWithText("OpenRouter").assertIsDisplayed()
        compose.onNodeWithText("Groq").assertIsDisplayed()
        compose.onNodeWithText("HTTPS endpoint").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Model ID").performScrollTo().assertIsDisplayed()
    }
}
