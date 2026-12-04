package app.lesson.ai

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class DiaryVisionPayloadTest {
    @Test fun disablesReasoningForOpenRouterOnly() {
        val openRouter = JSONObject()
        configureOpenRouterOcr("https://openrouter.ai/api/v1/chat/completions", openRouter)
        assertFalse(openRouter.getJSONObject("reasoning").getBoolean("enabled"))

        val customProvider = JSONObject()
        configureOpenRouterOcr("https://openrouter.ai.example.com/api/v1/chat/completions", customProvider)
        assertFalse(customProvider.has("reasoning"))
    }
}
