package app.lesson.math

internal enum class MathStatus { SOLVED, UNSUPPORTED, INVALID }

internal enum class MathIssue(val status: MathStatus, val message: String) {
    INVALID_SYNTAX(MathStatus.INVALID, "Check the numbers, operators, and parentheses."),
    DIVISION_BY_ZERO(MathStatus.INVALID, "Division by zero is undefined."),
    ROOT_DOMAIN(MathStatus.INVALID, "An even root of a negative number has no real value."),
    ZERO_POWER(MathStatus.INVALID, "Zero to the power of zero is undefined here."),
    COMPLEXITY_LIMIT(MathStatus.UNSUPPORTED, "This problem exceeds the local solver's size or degree limits."),
    UNSUPPORTED_FORM(MathStatus.UNSUPPORTED, "This problem uses a form the local solver does not support."),
    UNSUPPORTED_POWER(MathStatus.UNSUPPORTED, "Use integer powers from −16 to 16."),
    UNSUPPORTED_ROOT(MathStatus.UNSUPPORTED, "The local solver cannot express this root exactly."),
    UNSUPPORTED_RADICALS(MathStatus.UNSUPPORTED, "This combination of radicals is outside the local solver's exact arithmetic."),
    UNSUPPORTED_EQUATION(MathStatus.UNSUPPORTED, "Use a one-variable equation that reduces to degree two or less."),
    UNSUPPORTED_INEQUALITY(MathStatus.UNSUPPORTED, "Use a one-variable inequality that reduces to a linear comparison."),
    UNSUPPORTED_SYSTEM(MathStatus.UNSUPPORTED, "Use two linear equations in two variables with constant denominators."),
    VERIFICATION_FAILED(MathStatus.UNSUPPORTED, "The local solver could not verify the result."),
}

internal enum class MathRule(val explanation: String) {
    EXACT_ARITHMETIC("Calculate with exact numbers and reduce any fractions."),
    PERCENT("Replace the percent with division by 100."),
    POWER("Apply the integer exponent."),
    ROOT("Take the real root and keep its exact value."),
    DISTRIBUTE("Distribute the multiplication across the terms inside the parentheses."),
    COMBINE_TERMS("Add the coefficients of terms with the same variable powers."),
    SIMPLIFY_SIDES("Simplify each side of the equation separately."),
    FRACTION("Combine or cancel factors and keep the original denominator restrictions."),
    DOMAIN("The divisor or base must be nonzero."),
    MOVE_TERMS("Add or subtract the same terms on both sides."),
    CLEAR_DENOMINATORS("Multiply the equation by the denominators on the allowed domain."),
    ISOLATE_VARIABLE("Divide both sides by the coefficient of the variable."),
    REVERSE_INEQUALITY("Divide both sides by the negative coefficient and reverse the inequality."),
    DISCRIMINANT("Calculate b² − 4ac. Its sign determines the number of real roots."),
    QUADRATIC_FORMULA("Apply (−b ± √Δ) / (2a)."),
    COMPLETE_SQUARE("Divide by the leading coefficient and add the square of half the linear coefficient."),
    TAKE_SQUARE_ROOTS("Use both signs of the square root and isolate the variable."),
    ELIMINATE("Multiply and subtract equations to cancel one variable."),
    SUBSTITUTE("Substitute the known value into an equation to find the other variable."),
    CLASSIFY("Use the remaining constant comparison to determine the solution set."),
    VERIFY("Check the result against the original problem and its domain."),
}

internal data class MathStep(
    val before: String,
    val after: String,
    val rule: MathRule,
    val explanation: String = rule.explanation,
    val conditions: List<String> = emptyList(),
)

internal data class MathResult(
    val status: MathStatus,
    val answer: String = "",
    val steps: List<MathStep> = emptyList(),
    val conditions: List<String> = emptyList(),
    val verified: Boolean = false,
    val reason: String? = null,
    val alternateSteps: List<MathStep> = emptyList(),
    val issue: MathIssue? = null,
)

internal class MathGraph(val label: String, val evaluate: (Double) -> Double?)

internal class MathFailure(val issue: MathIssue) : RuntimeException(issue.message)

internal fun fail(issue: MathIssue): Nothing = throw MathFailure(issue)

internal object MathEngine {
    fun solve(input: String): MathResult {
        val work = MathWork()
        return try {
            work.solve(MathParser(input).parse())
        } catch (failure: MathFailure) {
            val issue = failure.issue
            MathResult(issue.status, steps = work.steps.toList(), conditions = work.conditions, reason = issue.message, issue = issue)
        }
    }

    fun graph(input: String): MathGraph? = try {
        MathWork().graph(MathParser(input).parse())
    } catch (_: MathFailure) {
        null
    }

    fun practice(input: String): String? {
        if (solve(input).status != MathStatus.SOLVED) return null
        val statements = MathParser(input).parse()
        val first = statements.first()
        for (adjustment in listOf(2, 3, 5)) {
            val right = first.right?.adjustFirstNumber(adjustment)
            val left = first.left.adjustFirstNumber(adjustment)
            val changed = when {
                right != null -> first.copy(right = right)
                left != null -> first.copy(left = left)
                else -> {
                    val added = MathNode.Number(adjustment.toString())
                    if (first.right == null) first.copy(left = MathNode.Binary(first.left, MathOperator.ADD, added))
                    else first.copy(right = MathNode.Binary(first.right, MathOperator.ADD, added))
                }
            }
            val candidate = (listOf(changed) + statements.drop(1)).joinToString("; ") { it.display() }
            if (solve(candidate).status == MathStatus.SOLVED) return candidate
        }
        return null
    }

    internal fun variablesIn(statements: List<MathStatement>) = sortedSetOf<Char>().also { variables ->
        statements.forEach { it.collectVariables(variables) }
    }
}

private class MathWork {
    val steps = mutableListOf<MathStep>()
    private val restrictions = linkedMapOf<MathPolynomial, String>()
    val conditions get() = restrictions.values.toList()

    fun solve(statements: List<MathStatement>): MathResult {
        val variables = MathEngine.variablesIn(statements)
        if (statements.size == 2) return solveSystem(statements, variables)
        val statement = statements.single()
        if (variables.size > 2) fail(MathIssue.UNSUPPORTED_FORM)
        return when {
            statement.relation == null -> solveExpression(statement, variables.isEmpty())
            variables.size > 1 -> fail(
                if (statement.relation == MathRelation.EQUAL) MathIssue.UNSUPPORTED_EQUATION else MathIssue.UNSUPPORTED_INEQUALITY,
            )
            variables.isEmpty() -> solveComparison(statement)
            statement.relation == MathRelation.EQUAL -> solveEquation(statement, variables.single())
            else -> solveInequality(statement, variables.single())
        }
    }

    fun graph(statements: List<MathStatement>): MathGraph? {
        val statement = statements.singleOrNull() ?: return null
        if (statement.relation?.let { it != MathRelation.EQUAL } == true) return null
        val rightVariable = statement.right as? MathNode.Variable
        val leftVariable = statement.left as? MathNode.Variable
        val independentSide = when {
            leftVariable?.name == 'y' -> statement.right
            rightVariable?.name == 'y' -> statement.left
            else -> null
        }
        val independentVariables = mutableSetOf<Char>()
        independentSide?.collectVariables(independentVariables)
        val explicit = independentSide != null && 'y' !in independentVariables
        val variables = if (explicit) independentVariables else MathEngine.variablesIn(statements)
        if (variables.size > 1 || (!explicit && variables.isEmpty())) return null
        val function = if (explicit) {
            reduce(requireNotNull(independentSide))
        } else {
            val left = reduce(statement.left)
            if (statement.right == null) left else left - reduce(statement.right)
        }
        val polynomial = function.polynomial ?: return null
        if (polynomial.degree > 2 || restrictions.isNotEmpty()) return null
        val variable = variables.singleOrNull() ?: 'x'
        val label = if (variable == 'x') "y = $polynomial" else "f($variable) = $polynomial"
        val quadratic = polynomial.coefficient("$variable$variable").asDouble()
        val linear = polynomial.coefficient(variable.toString()).asDouble()
        val constant = polynomial.coefficient("").asDouble()
        return MathGraph(label) { x -> ((quadratic * x + linear) * x + constant).takeIf(Double::isFinite) }
    }

    private fun solveExpression(statement: MathStatement, numeric: Boolean): MathResult {
        val answer = if (numeric) evaluate(statement.left, emptyMap(), true).toString() else reduce(statement.left).toString()
        if (steps.isEmpty()) addStep(statement.display(), answer, MathRule.EXACT_ARITHMETIC, force = true)
        addStep(statement.display(), answer, MathRule.VERIFY, force = true)
        return success(answer)
    }

    private fun solveComparison(statement: MathStatement): MathResult {
        val relation = requireNotNull(statement.relation)
        val left = evaluate(statement.left, emptyMap(), true)
        val right = evaluate(requireNotNull(statement.right), emptyMap(), true)
        val sign = left.compareReal(right)
        val trueComparison = relation.accepts(sign)
        val answer = if (trueComparison) "True" else "False"
        addStep("$left ${relation.symbol} $right", answer, MathRule.CLASSIFY, force = true)
        val actualSign = when {
            sign < 0 -> "<"
            sign > 0 -> ">"
            else -> "="
        }
        addStep(statement.display(), "$left $actualSign $right", MathRule.VERIFY, force = true)
        return success(answer)
    }

    private fun solveEquation(statement: MathStatement, variable: Char): MathResult {
        val polynomial = equationPolynomial(statement)
        if (polynomial.degree > 2) fail(MathIssue.UNSUPPORTED_EQUATION)
        val constant = polynomial.coefficient("")
        val linear = polynomial.coefficient(variable.toString())
        val quadratic = polynomial.coefficient("$variable$variable")
        if (polynomial.degree == 0) {
            val answer = if (constant.isZero) "$variable ∈ ℝ" else "∅"
            addStep("$polynomial = 0", answer, MathRule.CLASSIFY)
            addStep(statement.display(), "$polynomial = 0", MathRule.VERIFY, force = true)
            return success(answer)
        }
        val candidates: List<Exact>
        val alternate = mutableListOf<MathStep>()
        if (polynomial.degree == 1) {
            val root = Exact.number(-constant / linear)
            candidates = listOf(root)
            val isolatedTerm = MathPolynomial.variable(variable).scale(linear)
            addStep("$polynomial = 0", "$isolatedTerm = ${-constant}", MathRule.MOVE_TERMS)
            addStep("$isolatedTerm = ${-constant}", "$variable = $root", MathRule.ISOLATE_VARIABLE)
        } else {
            alternate += steps
            val delta = linear * linear - Rational.FOUR * quadratic * constant
            addStep("$polynomial = 0", "Δ = ($linear)^2 − 4 × ($quadratic) × ($constant) = $delta", MathRule.DISCRIMINANT)
            candidates = if (delta.sign < 0) emptyList() else {
                val root = Exact.squareRoot(delta)
                val divisor = Exact.number(Rational.TWO * quadratic)
                val negativeLinear = Exact.number(-linear)
                listOf((negativeLinear - root) / divisor, (negativeLinear + root) / divisor).distinct()
                    .sortedWith { first, second -> first.compareReal(second) }
            }
            addStep("Δ = $delta", displayRoots(variable, candidates), if (candidates.isEmpty()) MathRule.CLASSIFY else MathRule.QUADRATIC_FORMULA)
            val shift = linear / (Rational.TWO * quadratic)
            val binomial = MathPolynomial.variable(variable) + MathPolynomial.number(shift)
            val square = delta / (Rational.FOUR * quadratic * quadratic)
            alternate += MathStep("$polynomial = 0", "($binomial)^2 = $square", MathRule.COMPLETE_SQUARE, conditions = conditions)
            alternate += MathStep("($binomial)^2 = $square", displayRoots(variable, candidates),
                if (candidates.isEmpty()) MathRule.CLASSIFY else MathRule.TAKE_SQUARE_ROOTS, conditions = conditions)
        }
        val accepted = candidates.filter { verifyCandidate(statement, mapOf(variable to it)) }
        if (candidates.isEmpty()) addStep(statement.display(), "Δ < 0 ⇒ ∅", MathRule.VERIFY, force = true)
        if (alternate.isNotEmpty()) alternate += steps.filter { it.rule == MathRule.VERIFY }
        return success(displayRoots(variable, accepted), alternate)
    }

    private fun equationPolynomial(statement: MathStatement): MathPolynomial {
        val left = reduce(statement.left)
        val right = reduce(requireNotNull(statement.right))
        val reduced = "$left = $right"
        addStep(statement.display(), reduced, MathRule.SIMPLIFY_SIDES)
        val polynomial = if (left.polynomial != null && right.polynomial != null) {
            requireNotNull(left.polynomial) - requireNotNull(right.polynomial)
        } else {
            left.numerator * right.denominator - right.numerator * left.denominator
        }
        val rule = if (left.polynomial == null || right.polynomial == null) MathRule.CLEAR_DENOMINATORS else MathRule.MOVE_TERMS
        addStep(reduced, "$polynomial = 0", rule)
        return polynomial
    }

    private fun solveInequality(statement: MathStatement, variable: Char): MathResult {
        val relation = requireNotNull(statement.relation)
        val left = reduce(statement.left).polynomial ?: fail(MathIssue.UNSUPPORTED_INEQUALITY)
        val right = reduce(requireNotNull(statement.right)).polynomial ?: fail(MathIssue.UNSUPPORTED_INEQUALITY)
        val difference = left - right
        if (difference.degree > 1) fail(MathIssue.UNSUPPORTED_INEQUALITY)
        val normalized = "$difference ${relation.symbol} 0"
        addStep(statement.display(), normalized, MathRule.MOVE_TERMS)
        val coefficient = difference.coefficient(variable.toString())
        val constant = difference.coefficient("")
        if (coefficient.isZero) {
            val answer = if (relation.accepts(constant.sign)) "$variable ∈ ℝ" else "∅"
            addStep(normalized, answer, MathRule.CLASSIFY)
            addStep(statement.display(), normalized, MathRule.VERIFY, force = true)
            return success(answer)
        }
        val boundary = -constant / coefficient
        val isolatedRelation = if (coefficient.sign > 0) relation else relation.reversed()
        val answer = "$variable ${isolatedRelation.symbol} $boundary"
        val term = MathPolynomial.variable(variable).scale(coefficient)
        val isolatedTerm = "$term ${relation.symbol} ${-constant}"
        addStep(normalized, isolatedTerm, MathRule.MOVE_TERMS)
        addStep(isolatedTerm, answer, if (coefficient.sign > 0) MathRule.ISOLATE_VARIABLE else MathRule.REVERSE_INEQUALITY)
        addStep("$difference = ($coefficient) × ($variable − ($boundary))", answer, MathRule.VERIFY, force = true)
        return success(answer)
    }

    private fun solveSystem(statements: List<MathStatement>, variables: Set<Char>): MathResult {
        if (variables.size != 2 || statements.any { it.relation != MathRelation.EQUAL }) fail(MathIssue.UNSUPPORTED_SYSTEM)
        val (x, y) = variables.toList()
        val rows = statements.map { statement ->
            val left = reduce(statement.left).polynomial ?: fail(MathIssue.UNSUPPORTED_SYSTEM)
            val right = reduce(requireNotNull(statement.right)).polynomial ?: fail(MathIssue.UNSUPPORTED_SYSTEM)
            val polynomial = left - right
            if (polynomial.degree > 1 || restrictions.isNotEmpty()) fail(MathIssue.UNSUPPORTED_SYSTEM)
            polynomial
        }
        val original = statements.joinToString("; ") { it.display() }
        val normalized = rows.joinToString("; ") { "$it = 0" }
        val numbered = "(1) ${rows[0]} = 0; (2) ${rows[1]} = 0"
        addStep(original, normalized, MathRule.MOVE_TERMS)
        val (first, second) = rows.map { row -> listOf(row.coefficient(x.toString()), row.coefficient(y.toString()), -row.coefficient("")) }
        val (a, b, c) = first
        val (d, e, f) = second
        val determinant = a * e - b * d
        val xNumerator = c * e - b * f
        val yNumerator = a * f - c * d
        if (determinant.isZero) {
            val constantContradiction = listOf(first, second).indexOfFirst { it[0].isZero && it[1].isZero && !it[2].isZero }
            val elimination = when {
                constantContradiction >= 0 -> "(${constantContradiction + 1})" to listOf(c, f)[constantContradiction]
                !b.isZero || !e.isZero -> "($e) × (1) − ($b) × (2)" to xNumerator
                else -> "($a) × (2) − ($d) × (1)" to yNumerator
            }
            val contradiction = !elimination.second.isZero
            val independent = rows.firstOrNull { !it.isZero }
            val condition = independent?.let { "$it = 0" }
            val answer = when {
                contradiction -> "∅"
                condition != null -> condition
                else -> "($x, $y) ∈ ℝ²"
            }
            val classification = "0 = ${elimination.second}"
            if (independent != null) addStep(numbered, "${elimination.first} ⇒ $classification", MathRule.ELIMINATE)
            addStep(classification, answer, MathRule.CLASSIFY)
            val check = when {
                contradiction -> "$classification ⇒ ∅"
                independent != null -> {
                    val key = independent.variables.first().toString()
                    val divisor = independent.coefficient(key)
                    rows.joinToString("; ") { row -> "$row = (${row.coefficient(key) / divisor}) × ($independent)" }
                }
                else -> "0 = 0; 0 = 0"
            }
            addStep(original, check, MathRule.VERIFY, force = true)
            return success(answer)
        }
        val solvedX = xNumerator / determinant
        val solvedY = yNumerator / determinant
        val answer = "$x = $solvedX, $y = $solvedY"
        val eliminated = "($determinant)$x = $xNumerator"
        addStep(numbered, "($e) × (1) − ($b) × (2) ⇒ $eliminated", MathRule.ELIMINATE)
        addStep(eliminated, "$x = $solvedX", MathRule.ISOLATE_VARIABLE)
        val substitutionRow = if (b.isZero) second else first
        val substitution = "(${substitutionRow[0]}) × ($solvedX) + (${substitutionRow[1]})$y = ${substitutionRow[2]}"
        addStep(substitution, answer, MathRule.SUBSTITUTE)
        val values = mapOf(x to Exact.number(solvedX), y to Exact.number(solvedY))
        if (!statements.all { verifyCandidate(it, values) }) fail(MathIssue.VERIFICATION_FAILED)
        return success(answer)
    }

    private fun verifyCandidate(statement: MathStatement, values: Map<Char, Exact>): Boolean {
        val substitution = values.entries.joinToString(", ") { "${it.key} = ${it.value}" }
        val before = "${statement.display()} [$substitution]"
        val violated = restrictions.keys.firstOrNull { it.evaluate(values).isZero }
        if (violated != null) {
            addStep(before, "$violated = 0 ⇒ ∅ for $substitution", MathRule.VERIFY, force = true)
            return false
        }
        val left = evaluate(statement.left, values)
        val right = evaluate(requireNotNull(statement.right), values)
        if (!(left - right).isZero) fail(MathIssue.VERIFICATION_FAILED)
        addStep(before, "$left = $right", MathRule.VERIFY, force = true)
        return true
    }

    private fun reduce(node: MathNode): MathFraction = when (node) {
        is MathNode.Number -> number(Rational.parse(node.text))
        is MathNode.Variable -> MathFraction.polynomial(MathPolynomial.variable(node.name))
        is MathNode.Group -> reduce(node.inner)
        is MathNode.Negative -> (-reduce(node.inner)).also { addStep(node.display(), it.toString(), MathRule.DISTRIBUTE) }
        is MathNode.Percent -> (reduce(node.inner) / number(Rational.HUNDRED)).also { addStep(node.display(), it.toString(), MathRule.PERCENT) }
        is MathNode.Root -> {
            val radicand = reduce(node.inner).constant ?: fail(MathIssue.UNSUPPORTED_ROOT)
            val root = radicand.root(node.degree) ?: fail(MathIssue.UNSUPPORTED_ROOT)
            number(root).also { addStep(node.display(), it.toString(), MathRule.ROOT) }
        }
        is MathNode.Binary -> reduceBinary(node)
    }

    private fun reduceBinary(node: MathNode.Binary): MathFraction {
        val left = reduce(node.left)
        val right = reduce(node.right)
        val result = when (node.operator) {
            MathOperator.ADD -> left + right
            MathOperator.SUBTRACT -> left - right
            MathOperator.MULTIPLY -> left * right
            MathOperator.DIVIDE -> {
                requireNonzero(right.numerator, MathIssue.DIVISION_BY_ZERO)
                left / right
            }
            MathOperator.POWER -> {
                val exponent = exponent(right.constant)
                if (exponent < 0) requireNonzero(left.numerator, MathIssue.DIVISION_BY_ZERO)
                if (exponent == 0) requireNonzero(left.numerator, MathIssue.ZERO_POWER)
                left.power(exponent)
            }
        }
        val rule = when (node.operator) {
            MathOperator.ADD, MathOperator.SUBTRACT -> if (result.polynomial == null) MathRule.FRACTION else MathRule.COMBINE_TERMS
            MathOperator.MULTIPLY -> if (result.constant == null) MathRule.DISTRIBUTE else MathRule.EXACT_ARITHMETIC
            MathOperator.DIVIDE -> MathRule.FRACTION
            MathOperator.POWER -> MathRule.POWER
        }
        addStep(node.display(), result.toString(), rule)
        return result
    }

    private fun evaluate(node: MathNode, values: Map<Char, Exact>, trace: Boolean = false): Exact {
        val (result, rule) = when (node) {
            is MathNode.Number -> return Exact.number(Rational.parse(node.text))
            is MathNode.Variable -> return values[node.name] ?: fail(MathIssue.UNSUPPORTED_FORM)
            is MathNode.Group -> return evaluate(node.inner, values, trace)
            is MathNode.Negative -> -evaluate(node.inner, values, trace) to MathRule.EXACT_ARITHMETIC
            is MathNode.Percent -> (evaluate(node.inner, values, trace) / Exact.number(Rational.HUNDRED)) to MathRule.PERCENT
            is MathNode.Root -> evaluate(node.inner, values, trace).root(node.degree) to MathRule.ROOT
            is MathNode.Binary -> {
                val left = evaluate(node.left, values, trace)
                val right = evaluate(node.right, values, trace)
                when (node.operator) {
                    MathOperator.ADD -> (left + right) to MathRule.EXACT_ARITHMETIC
                    MathOperator.SUBTRACT -> (left - right) to MathRule.EXACT_ARITHMETIC
                    MathOperator.MULTIPLY -> (left * right) to MathRule.EXACT_ARITHMETIC
                    MathOperator.DIVIDE -> (left / right) to MathRule.FRACTION
                    MathOperator.POWER -> left.power(exponent(right.rationalValue)) to MathRule.POWER
                }
            }
        }
        if (trace) addStep(node.display(), result.toString(), rule)
        return result
    }

    private fun requireNonzero(polynomial: MathPolynomial, issue: MathIssue) {
        if (polynomial.isZero) fail(issue)
        if (polynomial.degree == 0) return
        val normalized = polynomial.monic()
        val condition = "$normalized ≠ 0"
        if (restrictions.putIfAbsent(normalized, condition) == null) addStep(polynomial.toString(), condition, MathRule.DOMAIN)
    }

    private fun displayRoots(variable: Char, roots: List<Exact>) = when (roots.size) {
        0 -> "∅"
        1 -> "$variable = ${roots.single()}"
        else -> "$variable ∈ {${roots.joinToString(", ")}}"
    }

    private fun exponent(value: Rational?) = value?.integer()?.takeIf { it in -MAX_MATH_POWER..MAX_MATH_POWER }
        ?: fail(MathIssue.UNSUPPORTED_POWER)

    private fun number(value: Rational) = MathFraction.polynomial(MathPolynomial.number(value))

    private fun addStep(before: String, after: String, rule: MathRule, force: Boolean = false) {
        if (!force && before == after) return
        steps += MathStep(before, after, rule, conditions = conditions)
    }

    private fun success(answer: String, alternate: List<MathStep> = emptyList()) = MathResult(
        MathStatus.SOLVED, answer, steps.toList(), conditions, verified = true, alternateSteps = alternate,
    )
}
