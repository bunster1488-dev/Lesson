package app.lesson.math

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class LessCalcArithmeticCorpusTest(private val problem: String, private val expected: String) {
    @Test fun computesAnExactAnswerAndEquivalentNumericSteps() {
        val solution = MathEngine.solve(problem)
        assertEquals(problem, MathStatus.SOLVED, solution.status)
        assertTrue(problem, solution.verified)
        assertEquals(problem, expected, solution.answer.replace("−", "-").replace(" ", ""))
        solution.steps.forEach { step ->
            assertTrue(step.explanation.isNotBlank())
            val before = MathEngine.solve(step.before)
            val after = MathEngine.solve(step.after)
            if (before.status == MathStatus.SOLVED && after.status == MathStatus.SOLVED &&
                before.verified && after.verified) {
                assertEquals("${step.rule}: ${step.before} → ${step.after}", before.answer, after.answer)
            }
        }
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{index}: {0} = {1}")
        fun problems(): List<Array<String>> = buildList {
            for (n in 1..24) {
                add(arrayOf("($n+3)*($n-2)-4", ((n + 3) * (n - 2) - 4).toString()))
                add(arrayOf("(-$n+2)*3+$n", (6 - 2 * n).toString()))
                add(arrayOf("($n/3 + $n/6)*2", n.toString()))
                add(arrayOf("($n/5)/($n/15)", "3"))
                add(arrayOf("sqrt(${n * n})+(50%)*2", (n + 1).toString()))
                add(arrayOf("($n^2)^2 / $n^2", (n * n).toString()))
            }
            add(arrayOf("1/3+1/6", "1/2"))
            add(arrayOf("-2^2", "-4"))
            add(arrayOf("2^-3", "1/8"))
            add(arrayOf("0.1+0.2", "3/10"))
            add(arrayOf("0,25*4", "1"))
            add(arrayOf("√(81)/9", "1"))
        }
    }
}
