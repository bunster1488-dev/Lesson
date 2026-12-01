package app.lesson.system

import org.junit.Assert.assertEquals
import org.junit.Test

class LessonLiveUpdateProgressTest {
    @Test fun mapsElapsedFractionToAndroidProgressScaleAndClamps() {
        assertEquals(0, liveUpdateProgressUnits(-0.1f))
        assertEquals(420, liveUpdateProgressUnits(0.42f))
        assertEquals(1_000, liveUpdateProgressUnits(1.1f))
    }
}
