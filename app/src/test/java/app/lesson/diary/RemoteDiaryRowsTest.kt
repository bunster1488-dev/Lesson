package app.lesson.diary

import androidx.room.Room
import app.lesson.data.LessonDatabase
import app.lesson.data.SubjectEntity
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RemoteDiaryRowsTest {
    @Test fun writesOnlyConfirmedSubjectsAndNeverCreatesASubjectForAnUnmatchedGrade() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LessonDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val dao = database.dao()
            dao.upsertSubject(SubjectEntity(1, "Математика"))
            val grade = GradeProposal("Matem?", 8.0, 10.0, 20794, "")
            val pending = DiaryImportPlan(emptyList(), emptyList(), listOf(grade), 0, requireKnownSubjects = true)
            assertEquals(0, pending.write(database).added)
            assertEquals(listOf("Математика"), dao.allSubjects().map { it.name })
            val resolved = pending.copy(grades = listOf(grade.copy(subject = "Математика")))
            assertEquals(1, resolved.write(database).added)
            assertEquals(0, resolved.write(database).added)
            assertEquals(1L, dao.allGrades().single().subjectId)
            val subjectsOnly = pending.copy(grades = emptyList(), subjects = listOf("Астрономия"))
            assertEquals(listOf("Астрономия"), subjectsOnly.write(database).inserted.subjects)
            assertEquals(1, dao.allGrades().size)
        } finally {
            database.close()
        }
    }

    @Test fun importsSeveralWrittenNumericMarksWithoutTreatingHomeworkNumbersAsGrades() {
        val rows = decodeRemoteDiaryRows(
            """{"month":"decembrie","rows":[
                  {"dayOfMonth":7,"subject":"Рум.","grade":6},
                  {"dayOfMonth":7,"subject":"Мат.","grade":"(9)"},
                  {"dayOfMonth":7,"subject":"Био.","grade":"7,5"},
                  {"dayOfMonth":7,"subject":"Ист.","grade":"85/100","homework":"страница 55"},
                  {"dayOfMonth":7,"subject":"Гео.","homework":"страница 55"}
                ]}""", LocalDate.of(2026, 12, 7),
        ).orEmpty()
        assertEquals(listOf("6", "9", "7,5", "85/100", ""), rows.map { it.grade })
        val grades = DiaryDraft.fromRows(rows, hasSchedule = true, gradeScale = 10).toPlan().grades
        assertEquals(listOf(6.0, 9.0, 7.5, 85.0), grades.map { it.value })
        assertEquals(100.0, grades.last().max, 0.0)
    }

    @Test fun readsMonthInWordsAndKeepsANumericGradeWhileSuggestingTheDate() {
        val rows = decodeRemoteDiaryRows(
            """{"month":"декабрь","rows":[
                {"weekday":1,"number":4,"subject":"рум","grade":10},
                {"weekday":2,"dayOfMonth":8,"number":1,"subject":"Математика","homework":"стр. 55"}
            ]}""", LocalDate.of(2026, 12, 7),
        ).orEmpty()
        val gradeRow = rows.first()
        assertEquals(4, gradeRow.number)
        assertEquals("10", gradeRow.grade)
        assertEquals("2026-12-07", gradeRow.date)
        assertEquals(true, gradeRow.dateSuggested)
        val subject = matchDiarySubject(gradeRow.subject, listOf("Математика", "Румынский язык"))
        val plan = DiaryDraft.fromRows(listOf(gradeRow.copy(subject = subject)), hasSchedule = true, gradeScale = 5).toPlan()
        assertEquals("Румынский язык", plan.grades.single().subject)
        assertEquals(10.0, plan.grades.single().max, 0.0)
    }

    @Test fun doesNotGuessAWeekWhenPhotographedDatesPointToDifferentWeeks() {
        val rows = decodeRemoteDiaryRows(
            """{"month":"decembrie","rows":[
                {"weekday":1,"number":4,"subject":"Rom.","grade":"10"},
                {"dayOfMonth":8,"subject":"Математика"},
                {"dayOfMonth":15,"subject":"История"}
            ]}""", LocalDate.of(2026, 12, 7),
        ).orEmpty()
        assertEquals("", rows.first().date)
    }

    @Test fun usesCurrentYearForAVisibleDayAndMonthDespiteMissingOrMismatchedWeekdays() {
        val result = decodeRemoteDiaryRows(
            """{"month":12,"rows":[
                {"dayOfMonth":7,"subject":"Биология","homework":"§ 2.11"},
                {"dayOfMonth":8,"weekday":1,"subject":"Химия"},
                {"date":"9.12","subject":"Физика"},
                {"month":1,"dayOfMonth":11,"subject":"Математика"}
            ]}""", LocalDate.of(2026, 12, 7),
        ).orEmpty()
        assertEquals(listOf("2026-12-07", "2026-12-08", "2026-12-09", "2026-01-11"), result.map { it.date })
        assertEquals(listOf(1, 2, 3, 7), result.map { it.weekday })
        assertEquals("§ 2.11", result.first().homework)
    }

    @Test fun keepsWrittenYearsAndLeavesInvalidOrIncompleteDatesForReview() {
        val result = decodeRemoteDiaryRows(
            """{"year":2024,"month":2,"rows":[
                {"dayOfMonth":29,"subject":"Биология"},
                {"date":"7 decembrie 2025","subject":"Химия"},
                {"dayOfMonth":30,"subject":"Физика"},
                {"number":4,"weekday":1,"subject":"Математика"}
            ]}""", LocalDate.of(2026, 12, 7),
        ).orEmpty()
        assertEquals(listOf("2024-02-29", "2025-12-07", "30.2.2024", ""), result.map { it.date })
        assertNull(DiaryDraft.validDay(result[2].date))
        assertNull(DiaryDraft.validDay(result[3].date))
    }
}
