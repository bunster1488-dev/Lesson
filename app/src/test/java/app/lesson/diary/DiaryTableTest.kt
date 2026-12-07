package app.lesson.diary

import org.junit.Assert.*
import org.junit.Test

class DiaryTableTest {
    private fun cell(text: String, x: Float, y: Float, width: Float = 60f, height: Float = 14f) =
        OcrCandidate(text, .98f, DiaryBox(x, y, x + width, y + height))

    private val headings = listOf(
        cell("№", 5f, 20f, 8f), cell("Предмет", 35f, 20f), cell("Домашнее задание", 150f, 20f, 100f),
        cell("Оценка", 320f, 20f), cell("Подпись учителя", 415f, 20f, 95f),
    )

    @Test fun emptyTemplateAndPrintedRowNumbersDoNotBecomeRecords() {
        val result = DiaryLayout.rows(headings + listOf(
            cell("Понедельник", 0f, 36f, 10f, 80f), cell("1", 5f, 45f, 7f),
            cell("—", 150f, 45f), cell("2", 5f, 65f, 7f), cell("Подпись", 415f, 65f),
        ))
        assertTrue(result.isEmpty())
        assertFalse(DiaryLayout.containsRecordedText("Месяц | Предмет | ДЗ | Оценка | Подпись\nПонедельник | 1. | —"))
    }

    @Test fun rotatedWeekdayAndNarrowDigitsGuideTheDraftWithoutInventingADate() {
        val result = DiaryLayout.rows(headings + listOf(
            cell("Понедельник", -25f, 52f, 9f, 60f), cell("1", 5f, 45f, 7f),
            cell("Математика", 37f, 45f, 75f), cell("§ 5, № 8", 154f, 45f),
            cell("5", 334f, 45f, 7f), cell("Иванов", 415f, 45f, 60f),
        )).single()
        assertEquals(1, result.weekday)
        assertEquals(1, result.number)
        assertEquals("Математика", result.subject)
        assertEquals("§ 5, № 8", result.homework)
        assertEquals("5", result.grade)
        assertEquals("", result.date)
        val draft = DiaryDraft.fromRows(listOf(result), hasSchedule = false, gradeScale = 5)
        assertEquals(3, draft.size)
        assertEquals(0, draft.toPlan().size)
        val filled = draft.copy(
            lessons = listOf(result.copy(start = "09:00", end = "09:45")),
            homework = listOf(result.copy(date = "2026-12-07")),
            grades = listOf(result.copy(date = "2026-12-07")),
        ).toPlan()
        assertEquals(3, filled.size)
        assertEquals(5.0, filled.grades.single().max, 0.0)
    }

    @Test fun bilingualCaptionsAndOutsideTextDoNotBecomeEntries() {
        val headers = listOf(
            cell("Nr. crt.", 4f, 20f, 25f), cell("Предмет / Disciplina", 40f, 20f, 94f),
            cell("Домашнее задание — Tema de acasa", 150f, 20f, 140f),
            cell("Оценка / Nota", 320f, 20f, 70f), cell("Подпись / Semnătura profesorului", 406f, 20f, 130f),
        )
        val empty = listOf(
            cell("Вторник / Marţi", -9f, 49f, 8f, 65f), cell("1", 8f, 65f, 8f),
            cell("Întârzieri", 422f, 65f), cell("Материал за пределами таблицы", 624f, 65f, 105f),
        )
        assertTrue(DiaryLayout.rows(headers + empty).isEmpty())
        assertFalse(DiaryLayout.filled("Предмет Домашнее задание Оценка Подпись"))
        assertFalse(DiaryLayout.filled("Disciplina Tema pentru acasă Nota Semnătura profesorului"))
        assertTrue(DiaryLayout.filled("Tema pentru acasă: problema 5"))
        val rows = DiaryLayout.rows(headers + empty + listOf(
            cell("Chimie", 48f, 65f), cell("Problema 5", 163f, 65f, 86f), cell("9", 337f, 65f, 7f),
            cell("Заметка за полями", -137f, 65f, 50f),
            OcrCandidate("Русский", .49f, DiaryBox(49f, 90f, 110f, 104f)),
            cell("Exercițiul 3", 163f, 90f, 87f), cell("Calificativ", 337f, 90f, 45f),
        ))
        assertEquals(2, rows.size)
        assertEquals(2, rows[0].weekday)
        assertEquals("Chimie", rows[0].subject)
        assertEquals("Problema 5", rows[0].homework)
        assertEquals("9", rows[0].grade)
        assertEquals("", rows[1].subject)
        assertEquals("", rows[1].grade)
        assertEquals(0, DiaryDraft.fromRows(rows, hasSchedule = true, gradeScale = 10).toPlan().size)
    }

    @Test fun ambiguousWordCorrectionIsNotLearned() {
        assertTrue(DiaryHandwriting.substitutions("Биолопия Биолопия", "Биология Биолопия").isEmpty())
        assertEquals(mapOf("Биолопия" to "Биология"), DiaryHandwriting.substitutions("Биолопия", "Биология"))
    }

    @Test fun pluralBilingualCaptionsAnchorWrittenHomeworkAndKeepEmptyRowsOut() {
        val captions = listOf(
            cell("Discipline / Предметы", 42f, 20f, 82f), cell("Temele pentru acasă / Домашнее задание", 149f, 20f, 130f),
            cell("Nota / Оценка", 335f, 20f, 55f), cell("Semnătura profesorului", 418f, 20f, 106f),
        )
        val rows = DiaryLayout.rows(captions + listOf(
            cell("Luni / Понедельник", -7f, 60f, 8f, 110f), cell("1", 5f, 62f, 8f),
            cell("Химия", 45f, 62f), cell("§ 2.6, с56", 152f, 62f, 190f),
            cell("2", 5f, 83f, 8f), cell("Математика", 43f, 83f), cell("Semnătură", 418f, 83f),
        ))
        val draft = DiaryDraft.fromRows(rows, hasSchedule = true, gradeScale = 10)
        val homework = draft.homework.single()
        assertEquals("Химия", homework.subject)
        assertEquals("§ 2.6, с56", homework.homework)
        assertEquals(1, homework.weekday)
        assertTrue(draft.grades.isEmpty())
        assertFalse(DiaryLayout.filled("din саге ретotvде воaа/изних по болезни"))
    }

    @Test fun keepsRecognizedCyrillicAndRomanianTextInItsOriginalScript() {
        val chemistry = OcrCandidate("Химия", .64f)
        val latinLookalike = OcrCandidate("Xeller", .76f)
        val romanian = OcrCandidate("Învață textul", .76f)
        assertEquals(chemistry, DiaryOcr.choose(listOf(chemistry), listOf(latinLookalike), preferCyrillic = true).single())
        assertEquals(romanian, DiaryOcr.choose(listOf(chemistry), listOf(romanian), preferCyrillic = true).single())
    }

    @Test fun correctsOneVisibleLetterOnlyWithOneExistingSubjectMatch() {
        assertEquals("Химия", matchDiarySubject("Хиия", listOf("Химия", "Биология")))
        assertEquals("Хиия", matchDiarySubject("Хиия", listOf("Химия", "Хилия")))
        assertEquals("", matchDiarySubject("", listOf("Химия")))
        assertEquals("Chimie", matchDiarySubject("Chimie", listOf("Химия")))
    }

    @Test fun croppedDiaryKeepsIdentifiableHomeworkAndLeavesSubjectBlank() {
        val fragment = listOf(cell("Miercuri / Среда", 0f, 40f, 9f, 55f),
            cell("1", 12f, 63f, 8f), cell("§ 2.6, с56", 85f, 63f, 130f), cell("Semnătura", 267f, 63f))
        val row = DiaryLayout.rows(fragment).single()
        assertEquals("§ 2.6, с56", row.homework)
        assertEquals("", row.subject)
        assertEquals(3, row.weekday)
        assertEquals("", row.date)
        assertTrue(DiaryLayout.rows(fragment.filterNot { it.text.contains('§') }).isEmpty())
    }

    @Test fun acceptsMarkdownHomeworkColumnWithoutAReadableSubjectHeading() {
        val rows = DiaryLayout.delimitedRows("""
            Luni / Понедельник
            | Temele pentru acasă | Nota |
            | --- | --- |
            | Пересказ текста | |
        """.trimIndent())
        assertEquals("Пересказ текста", rows.single().homework)
        assertEquals("", rows.single().subject)
    }

    @Test fun delimitedScanKeepsBlankSubjectsAndPartialDates() {
        val input = "Пятница 2026-12-04\n№ | Предмет | ДЗ | Оценка\n2 | | § 7 | 5"
        val rows = DiaryLayout.delimitedRows(input)
        val draft = DiaryDraft.fromRows(rows, hasSchedule = true, gradeScale = 5)
        assertEquals("", draft.homework.single().subject)
        assertEquals("5", draft.grades.single().grade)
        assertEquals(0, draft.toPlan().size)
        assertTrue(draft.lessons.isEmpty())
        assertFalse(DiaryLayout.hasGrade("Оценка 2026-12-05", 5.0))
        val partial = DiaryLayout.delimitedRows(input.replace("2026-12-04", "04.12")).single()
        assertEquals("04.12", partial.date)
        assertNull(DiaryDraft.validDay(partial.date))
    }
}
