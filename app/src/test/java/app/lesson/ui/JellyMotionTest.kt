package app.lesson.ui

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyMotionTest {
    @Test
    fun resistanceStartsSmoothlyAndApproachesBothLimits() {
        assertEquals(.2f, rubberBandDelta(.2f), .0001f)
        assertEquals(-.1f, rubberBandDelta(-.1f), .0001f)
        assertTrue(rubberBandDelta(.24f) < .24f)
        assertTrue(rubberBandDelta(-.145f) > -.145f)
        assertEquals(.25f, rubberBandDelta(100f), .0001f)
        assertEquals(-.15f, rubberBandDelta(-100f), .0001f)
    }

    @Test
    fun transformedFaceStaysWithinTheAvailableSpace() {
        val width = 160f
        val height = 48f
        for (allowance in listOf(0f, 6f, 64f)) {
            for (desiredX in listOf(.85f, 1f, 1.25f)) {
                for (desiredY in listOf(.85f, 1f, 1.25f)) {
                    for (sign in listOf(-1f, 0f, 1f)) {
                        val dx = sign * jellyTravel(width, .85f, allowance)
                        val dy = sign * jellyTravel(height, .85f, allowance)
                        val fit = jellyScaleFit(width, height, desiredX, desiredY, allowance, dx, dy)
                        val x = (desiredX * fit).coerceAtLeast(.85f)
                        val y = (desiredY * fit).coerceAtLeast(.85f)
                        assertTrue(abs(dx) + width * x / 2f <= width / 2f + allowance + .001f)
                        assertTrue(abs(dy) + height * y / 2f <= height / 2f + allowance + .001f)
                    }
                }
            }
        }
    }
}
