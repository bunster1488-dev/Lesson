package app.lesson.ui

import app.lesson.data.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class NextAssignmentLessonTest {
    private val monday = LocalDate.of(2026, 1, 5) // Week A
    private val day = monday.toEpochDay()
    private val early = monday.atTime(7, 59, 59)
    private val subjects = listOf(SubjectEntity(1, "Math"), SubjectEntity(2, "Biology"))
    private val math = LessonEntity(1, 1, 1, 480)
    private val bio = LessonEntity(2, 2, 1, 540)

    private fun schedule(
        lessons: List<LessonEntity> = listOf(math, bio),
        catalog: List<SubjectEntity> = subjects,
        closed: Set<Long> = emptySet(),
        away: Set<Long> = emptySet(),
        overrides: Map<Long, TemporaryBellOverrideEntity> = emptyMap(),
        changes: List<ScheduleChangeEntity> = emptyList(),
        schoolClass: String = "7A",
    ) = AssignmentLessonSchedule(lessons, catalog, closed, away, overrides, changes, schoolClass)

    private fun change(kind: String, name: String = "", through: Int = 1) =
        ScheduleChangeEntity(epochDay = day, className = " 7a ", lessonNumber = 1,
            throughLessonNumber = through, kind = kind, replacementSubject = name, createdAt = 0L)

    @Test fun onlyOrdinaryHomeworkWithAKnownSubjectAndTimetableQualifies() {
        assertEquals(1L, nextLessonSubject("HOMEWORK", 1L))
        assertNull(nextLessonSubject("EXAM", 1L))
        assertNull(nextLessonSubject("HOMEWORK", 0L))
        assertNull(schedule(catalog = subjects.drop(1)).nextDay(1, early))
        assertNull(schedule(lessons = emptyList()).nextDay(1, early))
    }

    @Test fun strictlyFutureStartIncludesLaterTodayButNotAnActiveLesson() {
        val one = schedule()
        assertEquals(day, one.nextDay(1, early))
        assertEquals(day + 7, one.nextDay(1, monday.atTime(8, 0)))
        assertEquals(day + 7, one.nextDay(1, monday.atTime(8, 0, 59)))
        assertEquals(day, one.nextDay(2, monday.atTime(8, 59, 59)))
        val twice = schedule(listOf(bio.copy(subjectId = 1), math))
        assertEquals(day, twice.nextDay(1, monday.atTime(8, 0)))
        assertEquals(day + 7, twice.nextDay(1, monday.atTime(9, 0)))
    }

    @Test fun weekRotationClosuresAndAbsencesApplyTogether() {
        val alternating = schedule(
            listOf(math.copy(recurrence = LessonRecurrence.WEEK_A), bio.copy(recurrence = LessonRecurrence.WEEK_B)),
            closed = setOf(day, day + 14), away = setOf(day + 28),
        )
        assertEquals(day + 42, alternating.nextDay(1, early))
        assertEquals(day + 7, alternating.nextDay(2, early))
    }

    @Test fun replacementCountsOnlyForOneMatchingCatalogSubject() {
        val change = change("REPLACEMENT", " bIoLoGy ")
        val actual = schedule(listOf(math), changes = listOf(change))
        assertEquals(day, actual.nextDay(2, early))
        assertEquals(day + 7, actual.nextDay(1, early))
        val ambiguous = schedule(listOf(math), subjects + SubjectEntity(3, " Biology "), changes = listOf(change))
        assertNull(ambiguous.nextDay(2, early))
        assertNull(ambiguous.nextDay(3, early))
        assertEquals(day + 7, ambiguous.nextDay(1, early))
        val unknown = schedule(listOf(math), changes = listOf(change.copy(replacementSubject = "Drama")))
        assertEquals(day + 7, unknown.nextDay(1, early))
        assertNull(unknown.nextDay(2, early))
    }

    @Test fun changesAreScopedToClassAndDateAndRoomChangesKeepTheSubject() {
        val cancel = change("CANCELLED")
        assertEquals(day, schedule(changes = listOf(cancel), schoolClass = "7B").nextDay(1, early))
        assertEquals(day, schedule(changes = listOf(cancel.copy(epochDay = day + 7))).nextDay(1, early))
        assertEquals(day, schedule(changes = listOf(change("ROOM_CHANGE").copy(room = "34"))).nextDay(1, early))
    }

    @Test fun cancellationIsInclusiveButGoingHomeKeepsTheCurrentSlot() {
        val cancelled = schedule(changes = listOf(change("CANCELLED", through = 2)))
        assertEquals(day + 7, cancelled.nextDay(1, early))
        assertEquals(day + 7, cancelled.nextDay(2, early))
        val home = schedule(changes = listOf(change("HOME")))
        assertEquals(day, home.nextDay(1, early))
        assertEquals(day + 7, home.nextDay(2, early))
    }

    @Test fun usesAdjustedStartIncludingAnEarlierOrLaterBell() {
        val shorter = schedule(overrides = mapOf(day to TemporaryBellOverrideEntity(day, 30, 5)))
        assertEquals(day, shorter.nextDay(2, monday.atTime(8, 34, 59)))
        assertEquals(day + 7, shorter.nextDay(2, monday.atTime(8, 35)))
        val longer = schedule(overrides = mapOf(day to TemporaryBellOverrideEntity(day, 60, 15)))
        assertEquals(day, longer.nextDay(2, monday.atTime(9, 1)))
    }

    @Test fun lastDayOfLookaheadIsIncludedAndNoDateIsInventedAfterALongHoliday() {
        val closed = (day..day + 61).toSet()
        val holidays = schedule(listOf(math.copy(dayOfWeek = 7), bio), closed = closed)
        assertEquals(day + 62, holidays.nextDay(1, early))
        assertNull(holidays.nextDay(2, early)) // First actual Monday is day + 63.
        assertEquals(day + 63, holidays.nextDay(2, monday.plusDays(1).atStartOfDay()))
    }

    @Test fun midnightAndSupportedCalendarBoundsUseEpochDays() {
        val midnight = schedule(listOf(math.copy(dayOfWeek = 2, startMinute = 0)))
        assertEquals(day + 1, midnight.nextDay(1, monday.atTime(23, 59, 59)))
        assertEquals(day + 8, midnight.nextDay(1, monday.plusDays(1).atStartOfDay()))
        for (bound in listOf(MIN_HOMEWORK_DUE_DAY, MAX_HOMEWORK_DUE_DAY)) {
            val date = LocalDate.ofEpochDay(bound)
            val actual = schedule(listOf(math.copy(dayOfWeek = date.dayOfWeek.value)))
            assertEquals(bound, actual.nextDay(1, date.atStartOfDay()))
        }
        assertNull(schedule().nextDay(1, LocalDate.of(9999, 12, 31).atTime(23, 59)))
        assertNull(schedule().nextDay(1, LocalDate.of(0, 12, 31).atStartOfDay()))
    }

    @Test fun agreesWithTheUnindexedDayResolverOverTwoRotatingWeeks() {
        val lessons = listOf(math, bio, math.copy(id = 3, dayOfWeek = 4, recurrence = LessonRecurrence.WEEK_A),
            bio.copy(id = 4, dayOfWeek = 6, recurrence = LessonRecurrence.WEEK_B))
        val closed = setOf(day + 7, day + 14)
        val away = setOf(day + 3)
        val bells = mapOf(day to TemporaryBellOverrideEntity(day, 30, 5))
        val changes = listOf(change("REPLACEMENT", " BIOLOGY "), change("CANCELLED").copy(epochDay = day + 12))
        val indexed = schedule(lessons, subjects, closed, away, bells, changes)
        fun reference(subject: Long, now: LocalDateTime): Long? {
            for (offset in 0L..62L) {
                val date = now.toLocalDate().plusDays(offset)
                val epoch = date.toEpochDay()
                val raw = LessonTimetable.lessonsOn(lessons, date, epoch in closed || epoch in away, bells[epoch])
                val resolved = ScheduleChangeResolver.effective(raw, subjects, date, "7A", changes)
                for (lesson in resolved.lessons) {
                    val renamed = resolved.replacementSubjectsByLessonId[lesson.id]
                    val actualId = if (renamed == null) lesson.subjectId else subjects.singleOrNull {
                        it.name.trim().equals(renamed.name.trim(), ignoreCase = true)
                    }?.id
                    if (actualId == subject && date.atStartOfDay().plusMinutes(lesson.startMinute.toLong()) > now) return epoch
                }
            }
            return null
        }
        for (offset in 0L..14L) for (minute in listOf(0, 479, 480, 515, 1439)) for (id in 1L..2L) {
            val now = monday.plusDays(offset).atStartOfDay().plusMinutes(minute.toLong()).plusSeconds(13)
            assertEquals("subject $id at $now", reference(id, now), indexed.nextDay(id, now))
        }
    }
}
