package app.lesson.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class MathCameraCropTest {
    @Test fun equalAspectUsesTheVisibleGuide() {
        val selected = mathCameraCrop(3f / 4, 3f / 4)
        assertEquals(.075f, selected.left, 0.0001f)
        assertEquals(.30f, selected.top, 0.0001f)
        assertEquals(.925f, selected.right, 0.0001f)
        assertEquals(.70f, selected.bottom, 0.0001f)
    }

    @Test fun differentAspectsKeepTheGuideWithinTheVisibleCenter() {
        val widerImage = mathCameraCrop(1f, 2f)
        val tallerImage = mathCameraCrop(2f, 1f)
        assertEquals(.5f, widerImage.center.x, .0001f)
        assertEquals(.5f, tallerImage.center.y, .0001f)
        assertEquals(.425f, widerImage.width, .0001f)
        assertEquals(.2f, tallerImage.height, .0001f)
    }
}
