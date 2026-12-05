package app.lesson.math

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext

internal const val MAX_MATH_POWER = 16

@ConsistentCopyVisibility
internal data class Rational private constructor(val numerator: BigInteger, val denominator: BigInteger) {
    val sign get() = numerator.signum()
    val isZero get() = sign == 0
    val isOne get() = numerator == denominator

    operator fun plus(other: Rational) = of(
        numerator * other.denominator + other.numerator * denominator,
        denominator * other.denominator,
    )

    operator fun minus(other: Rational) = this + -other
    operator fun unaryMinus() = of(-numerator, denominator)
    operator fun times(other: Rational) = of(numerator * other.numerator, denominator * other.denominator)
    operator fun div(other: Rational) = of(numerator * other.denominator, denominator * other.numerator)

    fun power(exponent: Int): Rational {
        if (exponent == 0) return ONE
        if (exponent < 0) return (ONE / this).power(-exponent)
        return of(numerator.pow(exponent), denominator.pow(exponent))
    }

    fun root(degree: Int): Rational? {
        if (sign < 0 && degree % 2 == 0) fail(MathIssue.ROOT_DOMAIN)
        val top = integerRoot(numerator.abs(), degree) ?: return null
        val bottom = integerRoot(denominator, degree) ?: return null
        return of(if (sign < 0) -top else top, bottom)
    }

    fun integer(): Int? = if (denominator == BigInteger.ONE && numerator.bitLength() < 31) numerator.toInt() else null

    fun asDouble(): Double = BigDecimal(numerator).divide(BigDecimal(denominator), MathContext.DECIMAL64).toDouble()

    override fun toString() = if (denominator == BigInteger.ONE) {
        numerator.toString().replace('-', '−')
    } else {
        "${numerator.toString().replace('-', '−')}/$denominator"
    }

    companion object {
        val ZERO = Rational(BigInteger.ZERO, BigInteger.ONE)
        val ONE = Rational(BigInteger.ONE, BigInteger.ONE)
        val TWO = of(2)
        val FOUR = of(4)
        val HUNDRED = of(100)

        fun parse(input: String): Rational {
            val decimal = input.toBigDecimalOrNull() ?: fail(MathIssue.INVALID_SYNTAX)
            return of(decimal.unscaledValue(), BigInteger.TEN.pow(decimal.scale()))
        }

        fun of(number: Long) = of(BigInteger.valueOf(number), BigInteger.ONE)

        fun of(numerator: BigInteger, denominator: BigInteger): Rational {
            if (denominator.signum() == 0) fail(MathIssue.DIVISION_BY_ZERO)
            if (numerator.signum() == 0) return ZERO
            val factor = numerator.gcd(denominator) * BigInteger.valueOf(denominator.signum().toLong())
            val top = numerator / factor
            val bottom = denominator / factor
            if (top.bitLength() > 1024 || bottom.bitLength() > 1024) fail(MathIssue.COMPLEXITY_LIMIT)
            return Rational(top, bottom)
        }
    }
}

private fun integerRoot(number: BigInteger, degree: Int): BigInteger? {
    if (number <= BigInteger.ONE) return number
    var low = BigInteger.ONE
    var high = BigInteger.ONE.shiftLeft((number.bitLength() + degree - 1) / degree)
    while (low <= high) {
        val middle = (low + high).shiftRight(1)
        val comparison = middle.pow(degree).compareTo(number)
        when {
            comparison == 0 -> return middle
            comparison < 0 -> low = middle + BigInteger.ONE
            else -> high = middle - BigInteger.ONE
        }
    }
    return null
}

/** An exact value in a single real quadratic field, with the rational numbers as a special case. */
@ConsistentCopyVisibility
internal data class Exact private constructor(
    val rational: Rational,
    val radicalCoefficient: Rational,
    val radicand: BigInteger,
) {
    val rationalValue get() = rational.takeIf { radicalCoefficient.isZero }
    val isZero get() = rational.isZero && radicalCoefficient.isZero

    operator fun unaryMinus() = of(-rational, -radicalCoefficient, radicand)

    operator fun plus(other: Exact): Exact {
        val sharedRadicand = commonRadicand(other)
        return of(rational + other.rational, radicalCoefficient + other.radicalCoefficient, sharedRadicand)
    }

    operator fun minus(other: Exact) = this + -other

    operator fun times(other: Exact): Exact {
        if (rational.isZero && !radicalCoefficient.isZero && other.rational.isZero &&
            !other.radicalCoefficient.isZero && radicand != other.radicand
        ) {
            val root = squareRoot(Rational.of(radicand * other.radicand, BigInteger.ONE))
            return root * number(radicalCoefficient * other.radicalCoefficient)
        }
        val sharedRadicand = commonRadicand(other)
        return of(
            rational * other.rational + radicalCoefficient * other.radicalCoefficient *
                Rational.of(sharedRadicand, BigInteger.ONE),
            rational * other.radicalCoefficient + radicalCoefficient * other.rational,
            sharedRadicand,
        )
    }

    operator fun div(other: Exact): Exact {
        if (other.isZero) fail(MathIssue.DIVISION_BY_ZERO)
        val conjugate = of(other.rational, -other.radicalCoefficient, other.radicand)
        val denominator = (other * conjugate).rational
        return (this * conjugate) * number(Rational.ONE / denominator)
    }

    fun power(exponent: Int): Exact {
        if (exponent == 0 && isZero) fail(MathIssue.ZERO_POWER)
        rationalValue?.let { return number(it.power(exponent)) }
        if (exponent < 0) return (number(Rational.ONE) / this).power(-exponent)
        var result = number(Rational.ONE)
        repeat(exponent) { result *= this }
        return result
    }

    fun root(degree: Int): Exact {
        val value = rationalValue ?: fail(MathIssue.UNSUPPORTED_ROOT)
        val rationalRoot = value.root(degree)
        if (rationalRoot != null) return number(rationalRoot)
        if (degree == 2) return squareRoot(value)
        fail(MathIssue.UNSUPPORTED_ROOT)
    }

    fun realSign(): Int {
        if (radicalCoefficient.isZero) return rational.sign
        if (rational.isZero || rational.sign == radicalCoefficient.sign) return radicalCoefficient.sign
        val rationalSquare = rational * rational
        val radicalSquare = radicalCoefficient * radicalCoefficient * Rational.of(radicand, BigInteger.ONE)
        return rational.sign * (rationalSquare - radicalSquare).sign
    }

    fun compareReal(other: Exact): Int {
        if (radicalCoefficient.isZero || other.radicalCoefficient.isZero || radicand == other.radicand) {
            return (this - other).realSign()
        }
        if (rational != other.rational) fail(MathIssue.UNSUPPORTED_RADICALS)
        val sign = radicalCoefficient.sign
        if (sign != other.radicalCoefficient.sign) return sign
        return sign * ((this - number(rational)).power(2).rational - (other - number(rational)).power(2).rational).sign
    }

    private fun commonRadicand(other: Exact) = when {
        radicalCoefficient.isZero -> other.radicand
        other.radicalCoefficient.isZero || radicand == other.radicand -> radicand
        else -> fail(MathIssue.UNSUPPORTED_RADICALS)
    }

    override fun toString(): String {
        if (radicalCoefficient.isZero) return rational.toString()
        val negative = radicalCoefficient.sign < 0
        val unsigned = if (negative) -radicalCoefficient else radicalCoefficient
        val multiplier = unsigned.numerator.toString().takeUnless { it == "1" }.orEmpty()
        val divisor = if (unsigned.denominator == BigInteger.ONE) "" else "/${unsigned.denominator}"
        val radical = "$multiplier√$radicand$divisor"
        return if (rational.isZero) {
            if (negative) "−$radical" else radical
        } else {
            "$rational ${if (negative) "−" else "+"} $radical"
        }
    }

    companion object {
        fun number(value: Rational) = Exact(value, Rational.ZERO, BigInteger.ONE)

        private fun of(rational: Rational, coefficient: Rational, radicand: BigInteger) =
            if (coefficient.isZero) number(rational) else Exact(rational, coefficient, radicand)

        fun squareRoot(value: Rational): Exact {
            value.root(2)?.let { return number(it) }
            // √(p/q) = √(pq)/q. Pull out small square factors and any remaining perfect square.
            var radicand = value.numerator * value.denominator
            var coefficient = BigInteger.ONE
            var candidate = 2L
            while (candidate <= 103) {
                val factor = BigInteger.valueOf(candidate)
                val square = factor * factor
                if (square > radicand) break
                while (radicand.remainder(square).signum() == 0) {
                    coefficient *= factor
                    radicand /= square
                }
                candidate++
            }
            integerRoot(radicand, 2)?.let { return number(Rational.of(coefficient * it, value.denominator)) }
            return of(Rational.ZERO, Rational.of(coefficient, value.denominator), radicand)
        }
    }
}
