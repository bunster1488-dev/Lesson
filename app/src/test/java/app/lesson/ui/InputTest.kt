package app.lesson.ui
import org.junit.Assert.*
import org.junit.Test
class InputTest {
    @Test fun validates24HourClock(){assertEquals(510,parseTime("08:30"));assertEquals(0,parseTime("0:00"));listOf("24:00","09:60","-1:00","8:3","abc").forEach{assertNull(parseTime(it))}}
}
