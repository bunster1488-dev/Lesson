package app.lesson.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoteAiConfigStoreTest {
    @Test fun apiKeyIsEncryptedAndRequiresHttps() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        RemoteAiConfigStore.clear(context)
        val prefs = context.getSharedPreferences("remote_ai_provider", 0)
        try {
            assertFalse(runCatching { RemoteAiConfigStore.save(context, "http://example.org/v1", "model", "dummy-secret-123") }.isSuccess)
            RemoteAiConfigStore.save(context, "https://example.org/v1", "model", "dummy-secret-123")
            val saved = prefs.getString("secret", null)
            assertNotNull(saved)
            assertFalse(saved!!.contains("dummy-secret-123"))
            assertEquals("dummy-secret-123", RemoteAiConfigStore.load(context)?.apiKey)
            assertEquals(RemoteAiPublicConfig("https://example.org/v1", "model"), RemoteAiConfigStore.loadPublic(context))
            assertFalse(RemoteAiConfigStore.loadPublic(context).toString().contains("dummy-secret-123"))
            assertTrue(runCatching { RemoteAiConfigStore.setEnabled(context, true) }.isSuccess)
            assertTrue(RemoteAiConfigStore.isEnabled(context))
            RemoteAiConfigStore.save(context, "https://api.llmfaucet.dev/v1", "auto", "free")
            assertEquals("free", RemoteAiConfigStore.load(context)?.apiKey)
        } finally {
            RemoteAiConfigStore.clear(context)
        }
    }
}
