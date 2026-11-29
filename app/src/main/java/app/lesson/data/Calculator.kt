package app.lesson.data

import java.math.BigDecimal
import java.math.MathContext

internal object Calculator {
    const val MAX_INPUT_LENGTH = 256

    fun evaluate(input: String): String {
        require(input.length in 1..MAX_INPUT_LENGTH)
        return Parser(input).parse().stripTrailingZeros().toPlainString()
    }

    private class Parser(private val input: String) {
        private val precision = MathContext.DECIMAL128
        private var position = 0

        fun parse(): BigDecimal = sum().also {
            skipSpaces()
            require(position == input.length)
        }

        private fun sum(): BigDecimal {
            var value = product()
            while (true) {
                value = when {
                    take('+') -> value.add(product(), precision)
                    take('-', '−') -> value.subtract(product(), precision)
                    else -> return value
                }
            }
        }

        private fun product(): BigDecimal {
            var value = operand()
            while (true) {
                value = when {
                    take('*', '×') -> value.multiply(operand(), precision)
                    take('/', '÷') -> value.divide(operand(), precision)
                    else -> return value
                }
            }
        }

        private fun operand(): BigDecimal {
            if (take('+')) return operand()
            if (take('-', '−')) return operand().negate()
            val value = if (take('(')) sum().also { require(take(')')) } else number()
            return if (take('%')) value.movePointLeft(2) else value
        }

        private fun number(): BigDecimal {
            skipSpaces()
            val start = position
            while (input.getOrNull(position)?.let { it in '0'..'9' } == true) position++
            if (input.getOrNull(position) == '.' || input.getOrNull(position) == ',') {
                position++
                while (input.getOrNull(position)?.let { it in '0'..'9' } == true) position++
            }
            return input.substring(start, position).replace(',', '.').toBigDecimal()
        }

        private fun take(vararg symbols: Char): Boolean {
            skipSpaces()
            val next = input.getOrNull(position) ?: return false
            if (next !in symbols) return false
            position++
            return true
        }

        private fun skipSpaces() {
            while (input.getOrNull(position)?.isWhitespace() == true) position++
        }
    }
}
