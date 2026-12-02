package app.lesson.ui

import app.lesson.ai.RemoteAiConfigStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FluidButtonMotionTest {
    @Test fun oppositePullsHaveTheSameStretchAndRespectRest() {
        assertEquals(0f, rubberButtonPull(0f, 30f), 0f)
        assertEquals(-rubberButtonPull(45f, 30f), rubberButtonPull(-45f, 30f), 0f)
        assertEquals(1f, buttonAxisScale(1f, 0f, 0f, 96f, 4f), 0f)
        assertEquals(
            buttonAxisScale(1f, rubberButtonPull(70f, 30f), 0f, 96f, 10f),
            buttonAxisScale(1f, rubberButtonPull(-70f, 30f), 0f, 96f, 10f),
            0f,
        )
    }

    @Test fun expandingOneAxisCompressesTheOther() {
        val pull = rubberButtonPull(70f, 30f)
        assertTrue(buttonAxisScale(.975f, pull, 0f, 96f, 10f) > 1.12f)
        assertTrue(buttonAxisScale(.975f, 0f, pull, 96f, 10f) < .87f)
    }

    @Test fun longPullsGainResistanceAndExpansionRespectsVisualMargin() {
        val near = rubberButtonPull(30f, 30f)
        val far = rubberButtonPull(180f, 30f)
        assertTrue(near > 0f && far > near && far < 1f)
        val side = 400f
        val growth = (buttonAxisScale(1f, 1f, 0f, side, 10f) - 1f) * side / 2f
        assertTrue(growth <= 10.001f)
        assertTrue(growth > 9.9f)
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
