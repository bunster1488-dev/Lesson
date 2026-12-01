package app.lesson.ai

import org.junit.Assert.*
import org.junit.Test

class TripleUpSwipeCounterTest {
    @Test fun opensOnlyAfterThreeSeparateValidUpSwipesWithinThreeSeconds() {
        val counter = TripleUpSwipeCounter()
        assertFalse(counter.record(true, 100))
        assertEquals(1, counter.count)
        assertFalse(counter.record(true, 500))
        assertEquals(2, counter.count)
        assertTrue(counter.record(true, 900))
        assertEquals(0, counter.count)
    }

    @Test fun aWrongGestureResetsTheSequence() {
        val counter = TripleUpSwipeCounter()
        counter.record(true, 100)
        assertFalse(counter.record(false, 300))
        assertEquals(0, counter.count)
        assertFalse(counter.record(true, 500))
    }

    @Test fun sequenceExpiresAfterItsTimeWindow() {
        val counter = TripleUpSwipeCounter(sequenceTimeoutMs = 1_800)
        counter.record(true, 100)
        counter.record(true, 500)
        assertFalse(counter.record(true, 2_400))
        assertEquals(1, counter.count)
        assertFalse(counter.record(true, 2_600))
    }

    @Test fun thirdSwipeAfterThreeSecondsStartsANewSequence() {
        val counter = TripleUpSwipeCounter()
        assertFalse(counter.record(true, 100))
        assertFalse(counter.record(true, 1_000))
        assertFalse(counter.record(true, 4_101))
        assertEquals(1, counter.count)
    }
}
