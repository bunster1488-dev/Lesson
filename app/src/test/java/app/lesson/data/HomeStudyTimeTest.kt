package app.lesson.data

import app.lesson.ai.SMART_TODAY_HISTORY_LIMIT
import app.lesson.ai.SmartIntervalKind
import app.lesson.ai.SmartPlan
import app.lesson.ai.SmartRun
import app.lesson.ai.SmartRunTiming
import app.lesson.ai.SmartStep
import app.lesson.ai.SmartTimeInterval
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class HomeStudyTimeTest {
    private val date = LocalDate.of(2026, 12, 5)
    private val midnight = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    private val minute = 60_000L

    @Test fun activeIntervalsTakePrecedenceOverBreaksAndOverlapsAreNotDoubleCounted() {
        val first = session(0, 1, SmartRunTiming(intervals = listOf(
            interval(0, 10), interval(10, 20, SmartIntervalKind.BREAK),
        )))
        val second = session(5, 2, SmartRunTiming(intervals = listOf(interval(5, 18))))
        val summary = HomeStudyTime.summarize(listOf(first, second, first), date..date, ZoneOffset.UTC)
        assertEquals(18 * minute, summary.activeMillis)
        assertEquals(2 * minute, summary.breakMillis)
        assertEquals(40 * minute, summary.plannedMillis)
        assertEquals(mapOf(1L to 5 * minute, 2L to 8 * minute), summary.subjectMillis)
        assertEquals(2, summary.measuredSessions)
    }

    @Test fun missingAndUnreliableRunsDoNotTurnPlannedTimeIntoMeasuredTime() {
        val legacy = session(0, 1, null)
        val unreliable = session(20, 1, SmartRunTiming(intervals = listOf(interval(20, 33).copy(durationMillis = 5 * minute))))
        val summary = HomeStudyTime.summarize(listOf(legacy, unreliable), date..date, ZoneOffset.UTC)
        assertEquals(0L, summary.activeMillis)
        assertEquals(40 * minute, summary.plannedMillis)
        assertEquals(2, summary.sessionsWithUnknownTime)
        assertEquals(0, summary.measuredSessions)
    }

    @Test fun crossMidnightIsClippedAndManualChangesRemainSeparateFromMeasuredTime() {
        val crossing = session(-5, 1, SmartRunTiming(intervals = listOf(interval(-5, 10)), correctionsMillis = mapOf(0 to 3 * minute)))
        val corrected = session(30, 1, SmartRunTiming(intervals = listOf(interval(30, 40)), correctionsMillis = mapOf(0 to 14 * minute)))
        val summary = HomeStudyTime.summarize(listOf(crossing, corrected), date..date, ZoneOffset.UTC)
        assertEquals(20 * minute, summary.activeMillis)
        assertEquals(4 * minute, summary.manualAdjustmentMillis)
        assertEquals(20 * minute, summary.plannedMillis)
    }

    @Test fun aFullHistoryMarksEarlierDatesAsPotentiallyIncomplete() {
        val history = List(SMART_TODAY_HISTORY_LIMIT) { index -> session(index, 1, null) }
        val firstDay = date.minusDays(1)
        assertEquals(date, HomeStudyTime.summarize(history, firstDay..firstDay, ZoneOffset.UTC).possiblyIncompleteThrough)
        val nextDay = date.plusDays(1)
        assertNull(HomeStudyTime.summarize(history, nextDay..nextDay, ZoneOffset.UTC).possiblyIncompleteThrough)
        assertNull(HomeStudyTime.summarize(history.dropLast(1), date..date, ZoneOffset.UTC).possiblyIncompleteThrough)
    }

    private fun interval(start: Int, end: Int, kind: SmartIntervalKind = SmartIntervalKind.ACTIVE) =
        SmartTimeInterval(0, kind, midnight + start * minute, midnight + end * minute, (end - start) * minute)

    private fun session(start: Int, subject: Long, timing: SmartRunTiming?) =
        SmartRun(SmartPlan("", listOf(SmartStep("task-$start", 20, "", subjectId = subject)), false, 20, ""),
            expiresAt = midnight + (start + 20) * minute, finished = true, startedAt = midnight + start * minute,
            timing = timing)
}
