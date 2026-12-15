package app.lesson.system

import app.lesson.ai.SmartClockReading
import app.lesson.ai.SmartIntervalKind
import app.lesson.ai.SmartOpenInterval
import app.lesson.ai.SmartPlan
import app.lesson.ai.SmartRun
import app.lesson.ai.SmartRunTiming
import app.lesson.ai.SmartStep
import app.lesson.ai.SmartTimeInterval
import app.lesson.ai.SmartTimingStatus
import app.lesson.ai.SmartTodayState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LessonLiveUpdateProgressTest {
    @Test fun legacyMigrationOnlyMatchesTheOldUntaggedSmartTodaySlot() {
        val smartChannel = LessonLiveUpdate.SMART_TODAY_CHANNEL
        assertNotEquals(SchoolReminders.NOTIFICATION, LessonLiveUpdate.SMART_TODAY_ID)
        assertTrue(isLegacySmartToday(4108, null, smartChannel))
        assertFalse(isLegacySmartToday(4108, null, SchoolReminders.CHANNEL))
        assertFalse(isLegacySmartToday(4108, "another", smartChannel))
        assertFalse(isLegacySmartToday(LessonLiveUpdate.SMART_TODAY_ID, null, smartChannel))
    }

    @Test fun mapsElapsedFractionToAndroidProgressScaleAndClamps() {
        assertEquals(0, liveUpdateProgressUnits(-0.1f))
        assertEquals(420, liveUpdateProgressUnits(0.42f))
        assertEquals(1_000, liveUpdateProgressUnits(1.1f))
    }

    @Test fun remainingTimeUsesTheCurrentStepAndItsAdjustedActiveTime() {
        val timing = SmartRunTiming(
            intervals = listOf(
                SmartTimeInterval(0, SmartIntervalKind.ACTIVE, 10_000L, 20_000L, 10_000L),
                SmartTimeInterval(0, SmartIntervalKind.BREAK, 20_000L, 50_000L, 30_000L),
            ),
            open = SmartOpenInterval(1, SmartIntervalKind.ACTIVE, SmartClockReading(50_000L, 900_000L, 1)),
        )
        val steps = listOf(SmartStep("a", 1, "First"), SmartStep("b", 1, "Second", adjustedMinutes = 2))
        val plan = SmartPlan("Study", steps, false, 2, "key")
        val run = SmartRun(plan, expiresAt = 160_000L, startedAt = 10_000L, position = 1, timing = timing)
        val active = requireNotNull(SmartTodayLiveSession.from(SmartTodayState(run = run)))
        assertEquals("Second", active.task)
        assertEquals(1, active.position)
        assertEquals(2, active.stepCount)
        assertEquals(120_000L, active.plannedMillis)
        assertEquals(0L, active.loggedActiveMillis)
        assertEquals(100_000L, active.remainingMillis(920_000L))

        val paused = run.copy(timing = timing.transition(1, SmartIntervalKind.BREAK, SmartClockReading(70_000L, 920_000L, 1)))
        val pausedSession = requireNotNull(SmartTodayLiveSession.from(SmartTodayState(run = paused)))
        assertEquals(SmartTimingStatus.PAUSED, pausedSession.status)
        assertEquals(20_000L, pausedSession.loggedActiveMillis)
        assertEquals(100_000L, pausedSession.remainingMillis(950_000L))
        assertNull(SmartTodayLiveSession.from(SmartTodayState(run = paused.copy(finished = true))))
    }
}
