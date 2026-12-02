package app.lesson.ui

import app.lesson.ai.RemoteAiConfigStore
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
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

    @Test fun hardLimitUsesHalfButtonSizeAndCapsLargeButtonsAt60Pixels() {
        val narrow = ButtonDragBounds(Offset(150f, 150f), IntSize(80, 48), IntSize(400, 400))
        val wide = narrow.copy(size = IntSize(180, 150))
        assertEquals(Offset(40f, -24f), narrow.clamp(Offset(1000f, -1000f)))
        assertEquals(Offset(-60f, 60f), wide.clamp(Offset(-1000f, 1000f)))
    }

    @Test fun clampsAgainstViewportAndKeepsRestEvenAtTheEdge() {
        val right = ButtonDragBounds(Offset(310f, 10f), IntSize(80, 48), IntSize(400, 400))
        assertEquals(Offset(2f, -2f), right.clamp(Offset(1000f, -1000f)))
        val left = right.copy(origin = Offset(5f, 10f))
        assertEquals(Offset.Zero, left.clamp(Offset(-500f, 0f)))
        assertEquals(Offset(12f, 0f), left.clamp(Offset(12f, 0f)))
    }

    @Test fun repeatedGrabsOnlyCarryVisualOffsetAndNeverExtendLayoutTravel() {
        val bounds = ButtonDragBounds(Offset(150f, 150f), IntSize(180, 80), IntSize(600, 400))
        var displayed = Offset.Zero
        repeat(20) {
            displayed = bounds.clamp(displayed + Offset(45f, 25f))
            assertTrue(displayed.x <= 60f && displayed.y <= 40f)
            displayed *= .65f
        }
        assertEquals(Offset.Zero, bounds.clamp(Offset.Zero))
        assertEquals(Offset(150f, 150f), bounds.origin)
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
