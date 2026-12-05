package app.lesson.math

import java.math.BigInteger

@ConsistentCopyVisibility
internal data class MathPolynomial private constructor(private val terms: Map<String, Rational>) {
    val isZero get() = terms.isEmpty()
    val degree get() = terms.keys.maxOfOrNull(String::length) ?: 0
    val constant get() = coefficient("").takeIf { degree == 0 }
    val isMonomial get() = terms.size <= 1
    val variables get() = terms.keys.flatMap(String::toList).toSet()

    fun coefficient(monomial: String) = terms[monomial] ?: Rational.ZERO

    operator fun unaryMinus() = scale(-Rational.ONE)

    operator fun plus(other: MathPolynomial): MathPolynomial {
        val sum = terms.toMutableMap()
        for ((key, value) in other.terms) sum.accumulate(key, value)
        return MathPolynomial(sum)
    }

    operator fun minus(other: MathPolynomial) = this + -other

    operator fun times(other: MathPolynomial): MathPolynomial {
        if (isZero || other.isZero) return ZERO
        if (degree + other.degree > MAX_DEGREE) fail(MathIssue.COMPLEXITY_LIMIT)
        val product = mutableMapOf<String, Rational>()
        for ((left, multiplier) in terms) {
            for ((right, factor) in other.terms) {
                val key = (left + right).toList().sorted().joinToString("")
                product.accumulate(key, multiplier * factor)
            }
        }
        return MathPolynomial(product)
    }

    fun scale(factor: Rational) = if (factor.isZero) ZERO else MathPolynomial(terms.mapValues { it.value * factor })

    fun power(exponent: Int): MathPolynomial {
        var result = ONE
        repeat(exponent) { result *= this }
        return result
    }

    fun evaluate(values: Map<Char, Exact>): Exact {
        var result = Exact.number(Rational.ZERO)
        for ((monomial, coefficient) in terms) {
            var value = Exact.number(coefficient)
            for (variable in monomial) value *= values[variable] ?: fail(MathIssue.UNSUPPORTED_FORM)
            result += value
        }
        return result
    }

    fun monic(): MathPolynomial {
        if (isZero) return this
        val leadingTerm = monomials().first()
        return scale(Rational.ONE / coefficient(leadingTerm))
    }

    fun quotientAndRemainder(divisor: MathPolynomial): Pair<MathPolynomial, MathPolynomial> {
        val variable = (variables + divisor.variables).singleOrNull()
        require(variable != null)
        val divisorKey = variable.toString().repeat(divisor.degree)
        var quotient = ZERO
        var remainder = this
        while (!remainder.isZero && remainder.degree >= divisor.degree) {
            val key = variable.toString().repeat(remainder.degree)
            val factorKey = variable.toString().repeat(remainder.degree - divisor.degree)
            val term = MathPolynomial(mapOf(factorKey to (remainder.coefficient(key) / divisor.coefficient(divisorKey))))
            quotient += term
            remainder -= divisor * term
        }
        return quotient to remainder
    }

    private fun monomials() = terms.keys.sortedWith(compareByDescending<String> { it.length }.thenBy { it })

    override fun toString(): String {
        if (isZero) return "0"
        return buildString {
            for (monomial in monomials()) {
                val coefficient = coefficient(monomial)
                val negative = coefficient.sign < 0
                if (isNotEmpty()) append(if (negative) " − " else " + ") else if (negative) append('−')
                val magnitude = if (negative) -coefficient else coefficient
                if (monomial.isEmpty()) append(magnitude)
                else if (magnitude.denominator != BigInteger.ONE) append('(').append(magnitude).append(')')
                else if (!magnitude.isOne) append(magnitude)
                for ((variable, occurrences) in monomial.groupingBy { it }.eachCount()) {
                    append(variable)
                    if (occurrences > 1) append('^').append(occurrences)
                }
            }
        }
    }

    companion object {
        private const val MAX_DEGREE = 8
        val ZERO = MathPolynomial(emptyMap())
        val ONE = MathPolynomial(mapOf("" to Rational.ONE))

        fun number(value: Rational) = if (value.isZero) ZERO else MathPolynomial(mapOf("" to value))
        fun variable(name: Char) = MathPolynomial(mapOf(name.toString() to Rational.ONE))

        private fun MutableMap<String, Rational>.accumulate(key: String, value: Rational) {
            val next = getOrDefault(key, Rational.ZERO) + value
            if (next.isZero) remove(key) else put(key, next)
        }
    }
}

@ConsistentCopyVisibility
internal data class MathFraction private constructor(val numerator: MathPolynomial, val denominator: MathPolynomial) {
    val polynomial get() = numerator.takeIf { denominator == MathPolynomial.ONE }
    val constant get() = polynomial?.constant

    operator fun unaryMinus() = MathFraction(-numerator, denominator)

    operator fun plus(other: MathFraction) = if (denominator == other.denominator) {
        of(numerator + other.numerator, denominator)
    } else {
        of(numerator * other.denominator + other.numerator * denominator, denominator * other.denominator)
    }

    operator fun minus(other: MathFraction) = this + -other

    operator fun times(other: MathFraction) = of(numerator * other.numerator, denominator * other.denominator)

    operator fun div(other: MathFraction) = of(numerator * other.denominator, denominator * other.numerator)

    fun power(exponent: Int): MathFraction = if (exponent < 0) {
        of(denominator.power(-exponent), numerator.power(-exponent))
    } else {
        of(numerator.power(exponent), denominator.power(exponent))
    }

    override fun toString(): String = if (polynomial != null) {
        numerator.toString()
    } else {
        "${numerator.parenthesized()}/($denominator)"
    }

    private fun MathPolynomial.parenthesized() = if (isMonomial && !toString().contains('/')) toString() else "($this)"

    companion object {
        fun polynomial(value: MathPolynomial) = MathFraction(value, MathPolynomial.ONE)

        private fun of(numerator: MathPolynomial, denominator: MathPolynomial): MathFraction {
            if (denominator.isZero) fail(MathIssue.DIVISION_BY_ZERO)
            if (numerator.isZero) return polynomial(MathPolynomial.ZERO)
            denominator.constant?.let { return polynomial(numerator.scale(Rational.ONE / it)) }
            if (numerator == denominator) return polynomial(MathPolynomial.ONE)

            if ((numerator.variables + denominator.variables).size == 1) {
                val commonFactor = gcd(numerator, denominator)
                if (commonFactor.degree > 0) {
                    return of(
                        numerator.quotientAndRemainder(commonFactor).first,
                        denominator.quotientAndRemainder(commonFactor).first,
                    )
                }
            }
            return MathFraction(numerator, denominator)
        }

        private fun gcd(first: MathPolynomial, second: MathPolynomial): MathPolynomial {
            var left = first
            var right = second
            while (right.degree > 0) {
                val remainder = left.quotientAndRemainder(right).second
                left = right
                right = remainder
            }
            return if (right.isZero) left.monic() else MathPolynomial.ONE
        }
    }
}
