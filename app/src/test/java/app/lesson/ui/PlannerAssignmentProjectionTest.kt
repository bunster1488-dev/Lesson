package app.lesson.ui

import app.lesson.data.HomeworkEntity
import app.lesson.data.NO_HOMEWORK_DEADLINE
import app.lesson.data.SubjectEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class PlannerAssignmentProjectionTest {
    private val today = 20_800L
    private val subjects = listOf(SubjectEntity(1, "Физика"), SubjectEntity(2, "Română")).associateBy { it.id }
    private val projection = PlannerAssignmentProjection

    @Test fun previewsMatchFullStableSortAndOriginalFilterOrderIncludingWeekBoundary() {
        val rows = listOf(
            task(91, today, importance = 3),
            task(71, today, importance = 3),
            task(31, today, importance = 3),
            task(21, today, importance = 3),
            task(1, today - 2), task(3, today + 1), task(2, today - 1, done = true),
            task(4, today, exam = true), task(5, today + 6, exam = true),
            task(6, today + 7, exam = true), task(7, today + 2, exam = true, done = true),
            task(8, NO_HOMEWORK_DEADLINE), task(9, NO_HOMEWORK_DEADLINE, exam = true),
        )
        for (input in listOf(emptyList(), rows) + List(20) { rows.shuffled(Random(it)) }) {
            val pending = input.filterNot { it.completed }
            val expected = listOf(
                pending.sortedWith(compareBy<HomeworkEntity> { it.dueEpochDay }.thenByDescending { it.importance }),
                input.filter { it.completed }, input, pending.filter { it.id == 3L }, pending.filter { it.id == 1L },
                pending.filter { it.id == 4L || it.id == 5L },
            )
            expected.forEachIndexed { filter, all ->
                for ((size, limit) in listOf(-1 to 1, 0 to 1, 1 to 3, 2 to Int.MAX_VALUE, 3 to Int.MAX_VALUE)) {
                    val result = projection.today(input, today, filter, size)
                    assertEquals(all.size, result.total)
                    assertEquals(all.take(limit), result.rows)
                }
            }
        }
    }

    @Test fun groupsKeepDateSubjectAndRowOrderForEachSort() {
        val input = listOf(
            task(6, today, title = "Zulu", importance = 3, done = true),
            task(7, today, title = "Beta", importance = 2),
            task(5, today, title = "alpha"), task(3, today, title = "ALPHA"),
            task(2, today, title = "Charlie"), task(1, today - 1), task(4, NO_HOMEWORK_DEADLINE),
        )
        val orders = mapOf(
            AssignmentSort.DUE to listOf(7L, 2L, 3L, 5L, 6L),
            AssignmentSort.PRIORITY to listOf(6L, 7L, 2L, 3L, 5L),
            AssignmentSort.TITLE to listOf(3L, 5L, 7L, 2L, 6L),
        )
        for ((sort, expected) in orders) {
            val dated = project(input, sort = sort)
            assertEquals(listOf(today - 1, today, NO_HOMEWORK_DEADLINE), dated.keys.toList())
            assertEquals(expected, dated.getValue(today).getValue(0L).map { it.id })
            val bySubject = project(input, sort = sort, grouped = true).getValue(today)
            val ordered = expected.groupBy { it % 2 + 1 }
            assertEquals(ordered.keys.toList(), bySubject.keys.toList())
            assertEquals(ordered, bySubject.mapValues { (_, rows) -> rows.map { it.id } })
        }
    }

    @Test fun changingDateRowsSubjectAndQueryRefreshesFiltersAndCounters() {
        val rows = listOf(
            task(2, today, title = "Optics", importance = 3), task(3, today + 1, title = "Свет", exam = true),
            task(4, NO_HOMEWORK_DEADLINE), task(5, today - 1, done = true),
        )
        for (date in listOf(today, today + 1)) {
            val counts = projection.counts(rows, date)
            for (scope in AssignmentList.entries) {
                val expected = rows.filter { scope.includes(it, date) }
                assertEquals(expected.count { !it.completed }, counts[scope])
                assertEquals(expected.sortedBy { it.dueEpochDay }, project(rows, scope = scope, date = date).values.flatMap { it.getValue(0L) })
            }
        }
        fun ids(search: String, kind: String = "", subject: Long = 0, names: Map<Long, SubjectEntity> = subjects) =
            project(rows, search = search, kind = kind, subject = subject, names = names)
                .values.flatMap { it.getValue(0L) }.map { it.id }
        assertEquals(listOf(5L, 2L, 3L, 4L), ids("   "))
        assertEquals(listOf(2L, 4L), ids(" ФИЗ "))
        assertEquals(listOf(3L), ids("ROMÂNĂ", "EXAM", 2))
        assertEquals(listOf(3L), ids("сВеТ"))
        assertEquals(listOf(2L), ids("OPTIC", names = emptyMap()))
        assertEquals(emptyList<Long>(), ids("ФИЗ", names = emptyMap()))
        assertEquals(emptyList<Long>(), ids("sФ", subject = 1)) // No match across title/subject boundary.
        val completed = rows.map { it.copy(completed = true) }
        assertEquals(0, projection.today(completed, today, 0, 1).total)
        assertEquals(0, projection.counts(completed, today)[AssignmentList.ALL])
        assertEquals(emptyList<Long>(), project(completed, scope = AssignmentList.TODAY).keys.toList())
    }

    @Test fun quickActionFindsCurrentVersionOrMissingTaskWithoutScanningForNull() {
        val rows = CountingRows(listOf(task(1, today), task(2, today + 2)))
        assertNull(projection.quickTask(rows, null))
        assertEquals(0, rows.reads)
        assertEquals(rows.last(), projection.quickTask(rows, 2))
        val edited = rows.last().copy(completed = true, text = "Updated")
        assertEquals(edited, projection.quickTask(listOf(edited), 2))
        assertNull(projection.quickTask(rows.take(1), 2))
    }

    @Test fun eachProjectionReadsEachSourceRowOnlyOnceEvenForLargeSchools() {
        for (size in listOf(300, 3_000, 12_000)) {
            val rows = CountingRows(List(size) { task(it.toLong(), today + it % 90, done = it % 3 == 0) })
            val preview = projection.today(rows, today, 0, HomeWidgetSize.STANDARD)
            assertEquals(3, preview.rows.size)
            assertEquals(2 * size / 3, preview.total)
            assertEquals(size, rows.reads)
            assertEquals(preview.total, projection.counts(rows, today)[AssignmentList.ALL])
            assertEquals(2 * size, rows.reads)
            assertEquals(size, project(rows).values.sumOf { it.getValue(0L).size })
            assertEquals(3 * size, rows.reads)
            assertEquals(0, project(rows, search = "no match").size)
            assertEquals(4 * size, rows.reads)
        }
    }

    private fun task(id: Long, day: Long, title: String = "Read", importance: Int = 1, done: Boolean = false, exam: Boolean = false) =
        HomeworkEntity(id, id % 2 + 1, title, day, done, if (exam) "EXAM" else "HOMEWORK", importance)

    private fun project(
        rows: List<HomeworkEntity>, sort: AssignmentSort = AssignmentSort.DUE, grouped: Boolean = false,
        scope: AssignmentList = AssignmentList.ALL, date: Long = today, search: String = "", kind: String = "",
        subject: Long = 0, names: Map<Long, SubjectEntity> = subjects,
    ) = projection.groups(rows, names, scope, sort, grouped, search.trim(), kind, subject, date)

    private class CountingRows(private val rows: List<HomeworkEntity>) : AbstractList<HomeworkEntity>() {
        var reads = 0
        override val size get() = rows.size
        override fun get(index: Int): HomeworkEntity {
            reads++
            return rows[index]
        }
    }
}
