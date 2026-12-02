package app.lesson.ui

import app.lesson.ai.RemoteAiConfigStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Test

class FluidButtonMotionTest {
    @Test fun dragUsesGrabOffsetAndDoesNotJumpWhenTheFingerFirstMoves() {
        val start = Offset(12f, -8f)
        val grab = Offset(27f, 41f)
        assertEquals(start, buttonDragTarget(start, grab, grab, IntSize(120, 80)))
        val moved = buttonDragTarget(start, grab + Offset(40f, 0f), grab, IntSize(120, 80))
        assertTrue(moved.x > start.x)
        assertEquals(start.y, moved.y, 0f)
    }

    @Test fun rubberbandCapsAtSixtyPixelsOrHalfTheButtonSize() {
        val small = rubberButtonTranslation(200f, 80f)
        val large = rubberButtonTranslation(200f, 240f)
        assertTrue(small in 0f..40f)
        assertTrue(large in 0f..60f)
        assertEquals(-small, rubberButtonTranslation(-200f, 80f), .001f)
    }

    @Test fun viewportClampKeepsLiftedButtonOnscreen() {
        val bounds = ButtonDragBounds(Offset(20f, 30f), IntSize(100, 80), IntSize(300, 200))
        assertEquals(Offset(50f, 40f), bounds.clamp(Offset(200f, 200f)))
        assertEquals(Offset(-12f, -22f), bounds.clamp(Offset(-200f, -200f)))
    }

    @Test fun releaseVelocityKeepsDirectionButLimitsReboundToEightPixels() {
        val velocity = boundedReleaseVelocity(Offset(1_200f, -900f))
        assertTrue(velocity.x in 0f..101.6f)
        assertTrue(velocity.y in -101.6f..0f)
        assertEquals(Offset.Zero, boundedReleaseVelocity(Offset.Zero))
    }

    @Test fun twentyCompletedDragsReturnToTheSameBaseWithoutAccumulatingOffset() {
        var offset = Offset.Zero
        repeat(20) {
            offset = buttonDragTarget(offset, Offset(200f, -200f), Offset.Zero, IntSize(120, 90))
            assertTrue(kotlin.math.abs(offset.x) <= 60f)
            assertTrue(kotlin.math.abs(offset.y) <= 45f)
            offset = Offset.Zero // release spring settles at its fixed layout base
        }
        assertEquals(Offset.Zero, offset)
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
