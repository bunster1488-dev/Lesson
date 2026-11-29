package app.lesson.ai

import org.junit.Assert.*
import org.junit.Test

class TripleDownSwipeCounterTest {
    @Test fun opensOnlyAfterThreeSeparateValidDownSwipes() {
        val counter = TripleDownSwipeCounter()
        assertFalse(counter.record(true, 100))
        assertEquals(1, counter.count)
        assertFalse(counter.record(true, 500))
        assertEquals(2, counter.count)
        assertTrue(counter.record(true, 900))
        assertEquals(0, counter.count)
    }

    @Test fun aWrongGestureResetsTheSequence() {
        val counter = TripleDownSwipeCounter()
        counter.record(true, 100)
        assertFalse(counter.record(false, 300))
        assertEquals(0, counter.count)
        assertFalse(counter.record(true, 500))
    }

    @Test fun sequenceExpiresAfterItsTimeWindow() {
        val counter = TripleDownSwipeCounter(sequenceTimeoutMs = 1_800)
        counter.record(true, 100)
        counter.record(true, 500)
        assertFalse(counter.record(true, 2_400))
        assertEquals(1, counter.count)
        assertFalse(counter.record(true, 2_600))
    }
}
