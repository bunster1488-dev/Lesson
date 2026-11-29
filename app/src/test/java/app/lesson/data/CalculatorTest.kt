package app.lesson.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CalculatorTest {
    @Test fun precedenceAndSignedParentheses() {
        assertEquals("14", Calculator.evaluate("2 + 3 × 4"))
        assertEquals("-20", Calculator.evaluate("−(2 + 3) × 4"))
        assertEquals("5", Calculator.evaluate("2--3"))
    }

    @Test fun decimalAndPercentage() {
        assertEquals("0.3", Calculator.evaluate("0,1 + .2"))
        assertEquals("24", Calculator.evaluate("120 × (10 + 10)%"))
        assertEquals("0.3333333333333333333333333333333333", Calculator.evaluate("1÷3"))
    }

    @Test fun malformedAndDivisionByZero() {
        assertThrows(ArithmeticException::class.java) { Calculator.evaluate("3/(4-4)") }
        listOf("", "2 +", "(2+3", "1 2", "1.2.3", "2^3", "2".repeat(257)).forEach { input ->
            assertThrows(IllegalArgumentException::class.java) { Calculator.evaluate(input) }
        }
    }
}
