package app.lesson.ui

import app.lesson.ai.RemoteAiConfigStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RemoteAiConfigStoreTest {
    @Test fun providerValidationRejectsUnencryptedAndCredentialBearingUrls() {
        for (url in listOf("http://example.test/v1", "https://user@example.test/v1", "https://example.test/v1?key=secret")) {
            assertThrows(IllegalArgumentException::class.java) {
                RemoteAiConfigStore.validate(url, "vision-model", "demo-key-123")
            }
        }
        val config = RemoteAiConfigStore.validate("https://example.test/v1/", " vision-model ", " demo-key-123 ")
        assertEquals("https://example.test/v1", config.endpoint)
        assertEquals("vision-model", config.model)
    }
}
