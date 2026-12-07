package app.lesson.diary

import app.lesson.data.parseLessonDate
import java.time.LocalDate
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

    @Test fun expandsOnlyUnambiguousSubjectAbbreviations() {
        assertEquals("Румынский язык", matchDiarySubject("Рум.", listOf("Румынский язык", "История")))
        assertEquals("Limba română", matchDiarySubject("рум", listOf("Limba română", "Istorie")))
        assertEquals("Румынский язык", matchDiarySubject("Rom.", listOf("Румынский язык")))
        assertEquals("Румынский язык", matchDiarySubject("PyM.", listOf("Румынский язык")))
        assertEquals("PyM.", matchDiarySubject("PyM.", listOf("Румынский язык", "Limba română")))
        assertEquals("инф", matchDiarySubject("инф", listOf("Информатика", "Информационные технологии")))
        assertEquals("хим", matchDiarySubject("хим", listOf("История")))
        assertEquals("Математика", matchDiarySubject("Matem", listOf("Математика", "История")))
        assertEquals("Limba engleză", matchDiarySubject("англ.", listOf("Limba engleză")))
        assertEquals("Биология", matchDiarySubject("bio.", listOf("Биология")))
        assertEquals("Биология", DiaryHandwriting.applySubject("Биол.", DiaryHandwriting.subjectSubstitution("биол", "Биология")))
        assertEquals("Биол.", DiaryHandwriting.apply("Биол.", DiaryHandwriting.subjectSubstitution("биол", "Биология")))
    }

    @Test fun scannedSubjectCanUseTheFourthTimetableSlotWithoutAddingTheOcrName() {
        val date = LocalDate.of(2026, 12, 7)
        val scanned = DiaryRow(1, 4, "Unclear name", "Page 55", "8.5", date.toString())
        val linked = reconcileDiarySubject(scanned, date) { actual, number ->
            "Румынский язык".takeIf { actual == date && number == 4 }
        }
        assertEquals("Румынский язык", linked.scheduleSubject)
        val draft = DiaryDraft.fromRows(listOf(linked), hasSchedule = true, gradeScale = 10,
            knownSubjectNames = setOf("Румынский язык"))
        val plan = draft.copy(subjectRows = emptyList(), homework = emptyList(),
            grades = listOf(linked.copy(subject = linked.scheduleSubject!!))).toPlan()
        assertTrue(plan.lessons.isEmpty() && plan.homework.isEmpty() && plan.subjects.isEmpty())
        assertEquals(8.5, plan.grades.single().value, 0.0)
        assertEquals("Румынский язык", plan.grades.single().subject)
        assertTrue(draft.copy(subjectRows = emptyList()).toPlan().grades.isEmpty())
        assertEquals(listOf("Unclear name"), draft.copy(homework = emptyList(), grades = emptyList()).toPlan().subjects)
        assertNull(reconcileDiarySubject(scanned.copy(dateSuggested = true), date) { actual, _ ->
            if (actual == date) "Румынский язык" else "История"
        }.scheduleSubject)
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
        val currentYear = LocalDate.now().year
        assertEquals("$currentYear-12-04", partial.date)
        assertEquals(LocalDate.of(currentYear, 12, 4).toEpochDay(), DiaryDraft.validDay(partial.date))
    }

    @Test fun manualDatesUseCurrentYearUnlessAYearIsEntered() {
        val expected = LocalDate.of(2026, 12, 7)
        for (input in listOf("07.12", "7/12", "7 декабря", "7 decembrie", "7 December")) {
            assertEquals(input, expected, parseLessonDate(input, 2026))
        }
        assertEquals(LocalDate.of(2024, 2, 29), parseLessonDate("29.02.2024", 2026))
        assertNull(parseLessonDate("29.02", 2026))
        assertNull(parseLessonDate("31.11", 2026))
        assertNull(parseLessonDate("0000-12-07", 2026))
        assertNull(DiaryLayout.date("Понедельник | § 2.11 | 8/10"))
        assertNull(DiaryLayout.date("Понедельник § 2.11"))
    }

    @Test fun localDiaryScanKeepsDayAndMonthWhenYearIsAbsent() {
        val currentYear = LocalDate.now().year
        val expected = LocalDate.of(currentYear, 12, 7)
        val rotated = cell("Понедельник 7.12", -25f, 40f, 9f, 56f)
        val row = DiaryLayout.rows(headings + listOf(rotated, cell("Биология", 37f, 55f), cell("§ 2.11", 154f, 55f))).single()
        val parsed = DiaryDraft.fromRows(listOf(row), hasSchedule = true, gradeScale = 10).toPlan()
        assertEquals(expected.toString(), row.date)
        assertEquals(1, parsed.size)
        val tabular = DiaryLayout.delimitedRows("Luni | 7 decembrie\nПредмет | ДЗ\nБиология | § 2.11").single()
        assertEquals(expected.toString(), tabular.date)
    }

    @Test fun localScanReadsTheMonthHeadingAndGradeFromItsOwnRow() {
        val currentYear = LocalDate.now().year
        val rotated = cell("Понедельник 7", -25f, 40f, 9f, 56f)
        val row = DiaryLayout.rows(headings + listOf(
            cell("Месяц: декабрь", 80f, 1f), rotated, cell("4", 5f, 55f, 7f),
            cell("Рум", 37f, 55f), cell("10", 334f, 55f, 14f),
        )).single()
        assertEquals(4, row.number)
        assertEquals("10", row.grade)
        assertEquals("$currentYear-12-07", row.date)
        val separated = DiaryLayout.delimitedRows("Месяц | декабрь\nПонедельник | 7\n№ | Предмет | ДЗ | Оценка\n4 | Рум | | 10").single()
        assertEquals(row.date, separated.date)
        assertEquals("10", separated.grade)
    }

    @Test fun dayInTheMergedMarginAppliesToLessonsAboveAndBelowItsLabel() {
        val rows = DiaryLayout.rows(headings + listOf(
            cell("Декабрь", 80f, 1f), cell("Понедельник", -28f, 77f, 31f),
            cell("7", -10f, 96f, 10f), cell("1", 5f, 42f, 8f),
            cell("Математика", 37f, 42f), cell("Стр. 55", 154f, 42f),
            cell("4", 5f, 117f, 8f), cell("Рум.", 37f, 117f), cell("10", 334f, 117f, 14f),
        ))
        assertEquals(listOf(1, 4), rows.map(DiaryRow::number))
        assertEquals(List(2) { "${LocalDate.now().year}-12-07" }, rows.map(DiaryRow::date))
        assertTrue(rows.none(DiaryRow::dateSuggested))
    }
}
