package app.lesson.ui

import app.lesson.data.GradeEntity
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JournalForecastBaselineTest {
    @Test fun noRowsForThisSubjectKeepsDefaultScaleAndZeroSums() {
        for (rows in listOf(emptyList(), listOf(grade(1, subject = 2)))) {
            val result = journalForecastBaseline(rows, 1)
            assertNull(result.latestMax)
            assertEquals(0.0.toBits(), result.totalWeight.toBits())
            assertEquals(0.0.toBits(), result.weightedScore.toBits())
        }
    }

    @Test fun latestDateBeforeEpochPreservesFirstRowOnATie() {
        val rows = listOf(
            grade(1, day = -719_162, max = 4.0),
            grade(2, day = -5, max = 7.5),
            grade(3, day = -5, max = 100.0),
            grade(4, day = 2_932_896, subject = 2),
        )
        assertEquals(7.5.toBits(), checkNotNull(checkParity(rows, 1).latestMax).toBits())
        assertEquals(100.0.toBits(), checkNotNull(checkParity(rows.reversed(), 1).latestMax).toBits())
    }

    @Test fun changingSubjectOrReplacingARowDoesNotReuseOldValues() {
        val rows = listOf(grade(1), grade(2, subject = 2, max = 20.0))
        val updated = listOf(rows[0].copy(maxValue = 50.0, value = 30.0, weight = 2.5), rows[1])
        val original = checkParity(rows, 1)
        assertEquals(20.0.toBits(), checkNotNull(checkParity(rows, 2).latestMax).toBits())
        assertEquals(50.0.toBits(), checkNotNull(checkParity(updated, 1).latestMax).toBits())
        assertEquals(checkParity(rows, 2), checkParity(updated, 2))
        assertEquals(original, checkParity(rows, 1))
    }

    @Test fun sumsKeepInputOrderAndExtremeValidValues() {
        val rows = listOf(
            grade(1, day = 1, weight = 10_000.0),
            grade(2, day = 3, weight = 5e-13),
            grade(3, day = 2, weight = 5e-13),
            grade(4, max = Double.MIN_VALUE, weight = Double.MIN_VALUE),
            grade(5, max = Double.MAX_VALUE, weight = 0.25).copy(value = -0.0),
        )
        checkParity(rows, 1)
        checkParity(rows.reversed(), 1)
    }

    @Test fun seededMixedJournalsMatchOriginalCalculationBitForBit() {
        val random = Random(175)
        val scales = listOf(Double.MIN_VALUE, 0.125, 1.0, 5.5, 10.0, 100.0, Double.MAX_VALUE)
        val weights = listOf(Double.MIN_VALUE, 1e-12, 0.25, 1.0, 1.75, 10_000.0)
        repeat(60) {
            val rows = List(random.nextInt(1, 81)) { index ->
                val max = scales.random(random)
                grade(index.toLong(), random.nextLong(1, 4), random.nextLong(-10, 11), max, weights.random(random))
                    .copy(value = max * random.nextDouble())
            }
            for (id in 1L..4L) checkParity(rows, id)
        }
    }

    @Test fun oneSnapshotNeedsOnePassForInitialDisplayAndTenEdits() {
        val rows = List(2_000) { grade(it.toLong(), subject = it % 10 + 1L) }
        val original = CountingList(rows)
        val selected = CountingList(original.filter { it.subjectId == 1L })
        val input = CountingList(rows)
        val baseline = journalForecastBaseline(input, 1)
        assertEquals(selected.maxByOrNull { it.dateEpochDay }?.maxValue?.toBits(), baseline.latestMax?.toBits())
        // Count list reads, not elapsed time or Compose recompositions.
        repeat(11) {
            assertEquals(selected.sumOf { it.weight }.toBits(), baseline.totalWeight.toBits())
            assertEquals(selected.sumOf { it.value / it.maxValue * it.weight }.toBits(), baseline.weightedScore.toBits())
        }
        assertEquals(6_600, original.reads + selected.reads)
        assertEquals(2_000, input.reads)
    }

    private fun checkParity(grades: List<GradeEntity>, subjectId: Long): JournalForecastBaseline {
        val saved = grades.filter { it.subjectId == subjectId }
        val actual = journalForecastBaseline(grades, subjectId)
        assertEquals(saved.maxByOrNull { it.dateEpochDay }?.maxValue?.toBits(), actual.latestMax?.toBits())
        assertEquals(saved.sumOf { it.weight }.toBits(), actual.totalWeight.toBits())
        assertEquals(saved.sumOf { (it.value / it.maxValue) * it.weight }.toBits(), actual.weightedScore.toBits())
        return actual
    }

    private fun grade(id: Long, subject: Long = 1, day: Long = 0, max: Double = 10.0, weight: Double = 1.0) =
        GradeEntity(id = id, subjectId = subject, value = max, maxValue = max, weight = weight, dateEpochDay = day)

    private class CountingList(private val rows: List<GradeEntity>) : AbstractList<GradeEntity>() {
        var reads = 0
            private set
        override val size: Int get() = rows.size
        override fun get(index: Int): GradeEntity {
            reads++
            return rows[index]
        }
    }
}
