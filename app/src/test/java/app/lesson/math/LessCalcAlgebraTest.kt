package app.lesson.math

import org.junit.Assert.*
import org.junit.Test

class LessCalcAlgebraTest {
    private fun solved(problem: String, answer: String): MathResult {
        val result = MathEngine.solve(problem)
        assertEquals("$problem: ${result.issue}", MathStatus.SOLVED, result.status)
        assertTrue("$problem should be verified", result.verified)
        assertEquals(answer, result.answer)
        return result
    }

    @Test fun solvesLinearQuadraticAndIrrationalEquationsExactly() {
        solved("3x + 2 = 11", "x = 3")
        val quadratic = solved("x^2 - 5x + 6 = 0", "x ∈ {2, 3}")
        assertTrue(quadratic.steps.any { it.rule == MathRule.QUADRATIC_FORMULA })
        solved("x^2 = 2", "x ∈ {−√2, √2}")
        solved("x^2 + 1 = 0", "∅")
        solved("x^2 = 0", "x = 0")
    }

    @Test fun labelsEquationSimplificationSeparatelyFromDistributing() {
        val result = solved("2(x + 3) = 9", "x = 3/2")
        val distribution = result.steps.first()
        assertEquals(MathRule.DISTRIBUTE, distribution.rule)
        assertEquals("2x + 6", distribution.after)
        val simplification = result.steps.single { it.after == "2x + 6 = 9" }
        assertEquals(MathRule.SIMPLIFY_SIDES, simplification.rule)
    }

    @Test fun simplifiesPolynomialsAndRetainsDenominatorRestrictions() {
        solved("2(x + 3) - (x - 1)", "x + 7")
        val restricted = solved("x/(x - 1) = 2", "x = 2")
        assertTrue(restricted.conditions.any { it.contains("x − 1 ≠ 0") || it.contains("x - 1 ≠ 0") })
        assertTrue(restricted.steps.any { it.rule == MathRule.DOMAIN })
    }

    @Test fun solvesTwoByTwoSystemsAndClassifiesDependentOrContradictoryOnes() {
        solved("x + y = 5; x - y = 1", "x = 3, y = 2")
        solved("x + y = 2; 2x + 2y = 4", "x + y − 2 = 0")
        solved("x + y = 2; x + y = 3", "∅")
    }

    @Test fun reversesInequalityWhenDividingByNegativeCoefficient() {
        val result = solved("-2x + 4 < 0", "x > 2")
        assertTrue(result.steps.any { it.rule == MathRule.REVERSE_INEQUALITY })
        solved("2x + 4 ≤ 0", "x ≤ −2")
    }

    @Test fun solvesEveryLinearRelationWithStrictAndInclusiveBoundaries() {
        solved("x - 3 < 0", "x < 3")
        solved("x - 3 ≤ 0", "x ≤ 3")
        solved("x - 3 > 0", "x > 3")
        solved("x - 3 ≥ 0", "x ≥ 3")
        solved("x - 3 = 0", "x = 3")

        // A negative leading coefficient reverses each relational operator.
        solved("3 - x < 0", "x > 3")
        solved("3 - x ≤ 0", "x ≥ 3")
        solved("3 - x > 0", "x < 3")
        solved("3 - x ≥ 0", "x ≤ 3")
    }

    @Test fun classifiesZeroCoefficientRelationsWithoutLosingTheVariableDomain() {
        solved("0*x < 1", "x ∈ ℝ")
        solved("0*x ≤ 0", "x ∈ ℝ")
        solved("0*x > 1", "∅")
        solved("0*x ≥ 1", "∅")
        solved("0*x = 0", "x ∈ ℝ")
        solved("0*x = 1", "∅")
    }

    @Test fun retainsOriginalDenominatorExclusionsWhenCheckingEquationCandidates() {
        val excluded = solved("(x^2 - 1)/(x - 1) = 2", "∅")
        assertTrue(excluded.conditions.any { it.contains("x − 1 ≠ 0") || it.contains("x - 1 ≠ 0") })
        assertTrue(excluded.steps.any { it.rule == MathRule.VERIFY && it.after.contains("⇒ ∅") })

        val valid = solved("(x^2 - 1)/(x - 1) = 3", "x = 2")
        assertTrue(valid.conditions.any { it.contains("x − 1 ≠ 0") || it.contains("x - 1 ≠ 0") })
    }

    @Test fun rejectsInjectionMalformedInputExcessiveDepthAndUnsupportedForms() {
        val injection = MathEngine.solve("1; __import__('os').system('echo unsafe')")
        assertNotEquals(MathStatus.SOLVED, injection.status)
        assertNotEquals(MathStatus.SOLVED, MathEngine.solve("${"(".repeat(40)}1${")".repeat(40)}").status)
        assertEquals(MathIssue.COMPLEXITY_LIMIT, MathEngine.solve("1".repeat(257)).issue)
        assertEquals(MathIssue.DIVISION_BY_ZERO, MathEngine.solve("x/0 = 1").issue)
        assertNotEquals(MathStatus.SOLVED, MathEngine.solve("dy/dx = 2").status)
        assertEquals(MathIssue.UNSUPPORTED_EQUATION, MathEngine.solve("x^3 = 1").issue)
    }

    @Test fun exposesGraphAndPracticeOnlyForSupportedProblems() {
        val graph = requireNotNull(MathEngine.graph("x^2 + 1"))
        assertEquals("y = x^2 + 1", graph.label)
        assertEquals(5.0, requireNotNull(graph.evaluate(2.0)), 1e-9)
        assertNull(MathEngine.graph("x + y = 1"))

        val practice = requireNotNull(MathEngine.practice("x + 1 = 4"))
        assertNotEquals("x + 1 = 4", practice)
        assertEquals(MathStatus.SOLVED, MathEngine.solve(practice).status)
        assertNull(MathEngine.practice("sin(x) = 0"))
    }
}
