package app.lesson.ui

import app.lesson.ai.RemoteAiConfigStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FluidButtonMotionTest {
    @Test fun followsDirectionAndDistanceInsideOriginalBounds() {
        assertEquals(12f, boundedButtonOffset(52f, 40f, 80f, 20f), 0f)
        assertEquals(-12f, boundedButtonOffset(28f, 40f, 80f, 20f), 0f)
        assertEquals(40f, boundedButtonOffset(80f, 40f, 80f, 20f), 0f)
    }

    @Test fun outerResistanceIsContinuousSymmetricAndHasNoHardStop() {
        val near = boundedButtonOffset(81f, 40f, 80f, 20f)
        val far = boundedButtonOffset(140f, 40f, 80f, 20f)
        assertTrue(near > 40f && near < 41f)
        assertTrue(far > near && far < 60f)
        assertEquals(-far, boundedButtonOffset(-60f, 40f, 80f, 20f), .0001f)
    }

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
