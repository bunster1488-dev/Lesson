package app.lesson.lesscards

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class LessCardsScheduleTest {
    @Test fun initialAndRepeatedReviewsGrowIntervalsByRating() {
        assertEquals(listOf(0, 1, 2, 4), LessCardsRating.entries.map { LessCardsSchedule.interval(0, it) })
        assertEquals(listOf(0, 12, 20, 30), LessCardsRating.entries.map { LessCardsSchedule.interval(10, it) })
        assertEquals(2, LessCardsSchedule.interval(1, LessCardsRating.HARD))
        assertEquals(3_650, LessCardsSchedule.interval(3_000, LessCardsRating.EASY))
    }

    @Test fun epochDaySchedulingCrossesCalendarYearsAndRetainsAgainForToday() {
        val lastDay = LocalDate.of(2026, 12, 31)
        val reviewDay = lastDay.toEpochDay()
        assertEquals(reviewDay, LessCardsSchedule.nextDay(reviewDay, LessCardsSchedule.interval(10, LessCardsRating.AGAIN)))
        assertEquals(
            LocalDate.of(2027, 1, 2).toEpochDay(),
            LessCardsSchedule.nextDay(reviewDay, LessCardsSchedule.interval(0, LessCardsRating.GOOD))
        )
        assertEquals(LessCardsSchedule.dateRange.last, LessCardsSchedule.nextDay(LessCardsSchedule.dateRange.last, 1))
    }
}
