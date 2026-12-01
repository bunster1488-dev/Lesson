package app.lesson.lesscards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LessCardsScheduleTest {
    private val today = 20_000L
    private fun card() = LessCardsCardEntity(
        id = 1, deckId = 1, front = "Question", back = "Answer", dueEpochDay = today
    )

    @Test fun firstReviewUsesFsrs6InitialStabilityAndDifficultyPerRating() {
        val states = LessCardsRating.entries.map { LessCardsSchedule.review(card(), today, it) }
        assertEquals(listOf(0.212, 1.2931, 2.3065, 8.2956), states.map { it.stability })
        listOf(6.4133, 5.1121707056, 2.1181039705, 1.0).forEachIndexed { index, expected ->
            assertEquals(expected, states[index].difficulty, 1e-6)
        }
        assertEquals(listOf(1, 1, 2, 8), states.map { it.interval })
        assertEquals(0L, states.first().nextDay(today, LessCardsRating.AGAIN) - today)
        assertEquals(8L, states.last().nextDay(today, LessCardsRating.EASY) - today)
    }

    @Test fun forgettingCurveHasNinetyPercentRecallAtStability() {
        listOf(0.2, 1.0, 8.5, 100.0).forEach { stability ->
            assertEquals(0.9, LessCardsSchedule.retrievability(stability, stability), 1e-10)
        }
        assertTrue(LessCardsSchedule.retrievability(2.0, 8.0) < 0.9)
    }

    @Test fun delayedGoodReviewRaisesStabilityAndSameDayAgainCountsLapse() {
        val first = LessCardsSchedule.review(card(), today, LessCardsRating.GOOD)
        val learned = card().copy(
            dueEpochDay = today + first.interval, intervalDays = first.interval,
            reviewCount = 1, stability = first.stability, difficulty = first.difficulty,
            lastReviewEpochDay = today
        )
        val delayed = LessCardsSchedule.review(learned, today + first.interval + 2, LessCardsRating.GOOD)
        assertTrue(delayed.stability > learned.stability)
        val lapse = LessCardsSchedule.review(learned, today + first.interval + 2, LessCardsRating.AGAIN)
        assertEquals(1L, lapse.lapseCount)
        assertEquals(1, lapse.interval)
        assertTrue(lapse.stability < delayed.stability)
    }

    @Test fun stabilityAndIntervalsStayWithinSupportedBounds() {
        var reviewed = card()
        repeat(100) { index ->
            val rating = if (index % 5 == 0) LessCardsRating.AGAIN else LessCardsRating.EASY
            val state = LessCardsSchedule.review(reviewed, today + index * 4L, rating)
            assertTrue(state.stability in 0.001..100_000.0)
            assertTrue(state.interval in 1..LessCardsSchedule.MAX_INTERVAL_DAYS)
            reviewed = reviewed.copy(
                dueEpochDay = state.nextDay(today + index * 4L, rating), intervalDays = state.interval,
                reviewCount = reviewed.reviewCount + 1, stability = state.stability,
                difficulty = state.difficulty, lastReviewEpochDay = today + index * 4L,
                lapseCount = state.lapseCount
            )
        }
    }
}
