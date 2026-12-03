package app.lesson.ui

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExtraClassRecurrenceTest {
    private val monday = LocalDate.of(2026, 5, 4).toEpochDay()
    private val mondayTime = ExtraClassTime(960, 1020, approximateEnd = true)
    private val fridayTime = ExtraClassTime(900, 970, approximateStart = true)

    @Test fun weeklySeriesKeepsEachDaysOwnTimes() {
        val item = entry(monday, ExtraClassRepeat.WEEKLY)
        assertEquals(mondayTime, item.timeOn(monday + 7))
        assertEquals(fridayTime, item.timeOn(monday + 4))
        assertNull(item.timeOn(monday + 3))
    }

    @Test fun fortnightlySeriesUsesTheAnchorWeekAndSkipsPastDates() {
        val item = entry(monday + 2, ExtraClassRepeat.FORTNIGHTLY)
        assertNull(item.timeOn(monday))
        assertEquals(fridayTime, item.timeOn(monday + 4))
        assertNull(item.timeOn(monday + 7))
        assertNull(item.timeOn(monday + 11))
        assertEquals(mondayTime, item.timeOn(monday + 14))
        assertEquals(fridayTime, item.timeOn(monday + 18))
    }

    @Test fun oldSeriesAndOneOffKeepTheirDates() {
        val legacy = entry(monday, ExtraClassRepeat.WEEKLY).copy(weeklyTimes = emptyMap())
        assertEquals(ExtraClassTime(960, 1020), legacy.timeOn(monday + 7))
        assertNull(legacy.timeOn(monday + 4))
        val once = legacy.copy(repeat = ExtraClassRepeat.ONCE, approximateEnd = true)
        assertEquals(mondayTime, once.timeOn(monday))
        assertNull(once.timeOn(monday + 7))
    }

    private fun entry(date: Long, repeat: ExtraClassRepeat) = ExtraClassEntry(
        id = 1, dateEpochDay = date, title = "Music", startMinute = 960, endMinute = 1020,
        repeat = repeat, weeklyTimes = mapOf(1 to mondayTime, 5 to fridayTime),
    )
}
