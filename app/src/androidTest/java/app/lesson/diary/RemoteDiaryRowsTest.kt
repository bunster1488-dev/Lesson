package app.lesson.diary

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoteDiaryRowsTest {
    @Test fun keepsNativeScriptAndPageNumbersWithTheSameRow() {
        val response = """
            ```json
            {"rows":[
              {"weekday":1,"number":2,"subject":"Химия","homework":"§ 3, с. 52, упр. 7, 9","grade":null},
              {"weekday":3,"subject":null,"homework":"Citește pag. 12","grade":null}
            ]}
            ```
        """.trimIndent()
        val rows = checkNotNull(decodeRemoteDiaryRows(response))
        assertEquals(listOf("Химия", ""), rows.map(DiaryRow::subject))
        assertEquals(listOf("§ 3, с. 52, упр. 7, 9", "Citește pag. 12"), rows.map(DiaryRow::homework))
        assertEquals(listOf(1, 3), rows.map(DiaryRow::weekday))
        assertTrue(rows.all { it.grade.isEmpty() && it.date.isEmpty() })
    }

    @Test fun dropsTemplateCaptionsAndDistinguishesEmptyFromInvalid() {
        val response = """{"rows":[{"subject":"Discipline / Предметы","homework":"Temele pentru acasă","grade":"Nota"}]}"""
        assertEquals(emptyList<DiaryRow>(), decodeRemoteDiaryRows(response))
        assertEquals(emptyList<DiaryRow>(), decodeRemoteDiaryRows("""{"rows":[]}"""))
        assertNull(decodeRemoteDiaryRows("""{"homework":"no rows key"}"""))
        assertNull(decodeRemoteDiaryRows("""{"rows":[]} trailing text"""))
    }

    @Test fun keepsTheCalendarDaySeparateFromThePrintedLessonNumber() {
        val response = """
            {"month":12,"rows":[
              {"weekday":1,"dayOfMonth":7,"number":2,"subject":"Химия","homework":"с. 52"},
              {"weekday":3,"dayOfMonth":9,"number":6,"subject":"История","homework":"§ 3"},
              {"weekday":5,"dayOfMonth":9,"number":3,"subject":"Биология"},
              {"dayOfMonth":7,"number":1,"subject":"Пение"}
            ]}
        """.trimIndent()
        val rows = checkNotNull(decodeRemoteDiaryRows(response, LocalDate.of(2026, 12, 7)))
        assertEquals(listOf(2, 6, 3, 1), rows.map(DiaryRow::number))
        assertEquals(listOf("2026-12-07", "2026-12-09", "2026-12-09", "2026-12-07"), rows.map(DiaryRow::date))
        assertEquals(listOf(1, 3, 3, 1), rows.map(DiaryRow::weekday))
    }
}
