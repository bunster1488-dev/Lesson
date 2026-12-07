package app.lesson.diary

import app.lesson.data.parseLessonDate
import app.lesson.data.lessonDate
import app.lesson.data.lessonMonth
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

internal data class DiaryBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val x get() = (left + right) / 2
    val y get() = (top + bottom) / 2
    val height get() = bottom - top
    val vertical get() = height > (right - left) * 1.5f
}

internal enum class DiaryColumn { SUBJECT, HOMEWORK, GRADE, NUMBER, DATE, START, END, ROOM, IGNORED }

internal data class DiaryRow(
    val weekday: Int?,
    val number: Int?,
    val subject: String,
    val homework: String,
    val grade: String,
    val date: String,
    val start: String = "",
    val end: String = "",
    val room: String = "",
    val teacher: String? = null,
    val kind: String = "HOMEWORK",
    val importance: Int = 1,
    val gradeLabel: String = "",
    val dateSuggested: Boolean = false,
    val scheduleSubject: String? = null,
    val sourceSubject: String? = null,
)

internal data class LocatedDiaryRow(val entry: DiaryRow, val assignmentBoxes: List<DiaryBox>)

internal fun diaryWeekDate(weekday: Int?, month: Int?, year: Int, reference: LocalDate): LocalDate? {
    if (weekday == null || month == null) return null
    val day = reference.plusDays((weekday - reference.dayOfWeek.value).toLong())
    return day.takeIf { it.monthValue == month && it.year == year }
}

internal object DiaryLayout {
    private val words = Regex("""[\p{L}\p{M}]+""")
    private val marks = Regex("""\p{M}+""")

    private fun key(value: String) = words.findAll(Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD))
        .joinToString(" ") { it.value.replace(marks, "") }

    private val columns = mapOf(
        DiaryColumn.SUBJECT to "предмет|предметы|учебный предмет|учебные предметы|название предмета|subject|subjects|disciplină|discipline|disciplinele|disciplina de învățământ|materie|materia|obiectul|lecția|denumirea disciplinei",
        DiaryColumn.HOMEWORK to "дз|д з|домашнее задание|домашние задания|задание на дом|homework|temă|tema pentru acasă|teme|teme pentru acasă|temele pentru acasă|tema de acasă|temele de acasă|sarcina pentru acasă|sarcini pentru acasă|temă de casă|tema pe acasă|lucru pentru acasă|activitate pentru acasă",
        DiaryColumn.GRADE to "оценка|оценки|отметка|отметки|grade|mark|notă|note|nota obținută|calificativ|evaluare|apreciere",
        DiaryColumn.NUMBER to "n|no|номер|номер урока|lesson number|nr|nr crt|numărul lecției|număr curent",
        DiaryColumn.DATE to "дата|день|date|data|ziua|zi|data lecției",
        DiaryColumn.START to "начало|время начала|start|început",
        DiaryColumn.END to "конец|время окончания|end|sfârșit",
        DiaryColumn.ROOM to "кабинет|аудитория|room|sală|sala",
        DiaryColumn.IGNORED to "месяц|год|день недели|подпись|подпись учителя|подпись преподавателя|подпись родителей|отсутствие|отсутствия|из них по болезни|пропуски|опоздание|отсутствовал|опоздал|signature|teacher signature|parent signature|absence|late|month|year|weekday|semnătură|semnătura profesorului|semnătura profesorului de serviciu|semnătura dirigintelui|semnătura părinților|semnătura părintelui|semnăturile părinților|semnătura|absență|absențe|din care pe motiv de boală|absent|întârziere|întârzieri|luna|an|anul|ziua săptămânii|orar",
    ).flatMap { (field, labels) -> labels.split('|').map { key(it) to field } }.toMap()

    private val days = listOf(
        "понедельник|пн|monday|mon|luni",
        "вторник|вт|tuesday|tue|marți|marti",
        "среда|ср|wednesday|wed|miercuri",
        "четверг|чт|thursday|thu|joi",
        "пятница|пт|friday|fri|vineri",
        "суббота|сб|saturday|sat|sâmbătă|sambata|simbata",
        "воскресенье|вс|sunday|sun|duminică|duminica",
    ).flatMapIndexed { index, labels -> labels.split('|').map { key(it) to index + 1 } }.toMap()

    private val isoDate = Regex("""(?<!\d)\d{4}-\d{2}-\d{2}(?!\d)""")
    private val numericDate = Regex("""(?<!\d)(\d{1,2})[./](\d{1,2})[./](\d{4})(?!\d)""")
    private val dateLabel = Regex("""(?iu)^(?:дата|date|data)\s*[:=]\s*""")
    private val weekdayDatePrefix = Regex("""[\p{L}\p{M}\s/:,–—-]+""")
    private val monthCaption = Regex("""(?iu)^(?:месяц|month|luna)\b\s*[:=–—-]?\s*""")
    private val calendarDay = Regex("""(\d{1,2})\.?""")
    private val number = Regex("""(?:№\s*)?(\d{1,2})[.)]?""")
    private val separators = Regex("""[\s\p{Punct}§№—–…]+""")
    private val grade = Regex("""\d{1,3}(?:[.,]\d{1,3})?(?:\s*/\s*\d{1,3}(?:[.,]\d{1,3})?)?""")
    private val labelSeparator = Regex("""\s*(?::|：|\n)\s*""")
    private val diaryFooterCaptions = setOf("absente", "отсутствия", "dincarepemotivdeboala", "изнихпоболезни")
    private val homeworkReference = Regex(
        """(?iu)(?:^|[\s,(])(?:§\s*|№\s*|с\.?\s*|(?:стр|упр|зад|п|pag|p|ex)\.?\s+|(?:страница|параграф|упражнение|задача|задание|pagina|paragraful|exercițiul|exercitiul|problema|page|section|exercise|problem)\s+(?:№\s*)?)\d""",
    )
    private val homeworkAction = Regex(
        """(?iu)^(?:прочитать|дочитать|решить|выучить|выполнить|переписать|повторить|подготовить|сделать|нарисовать|написать|пересказ|контрольная|citește|citeste|rezolvă|rezolva|învață|invata|scrie|repetă|repeta|de citit|de rezolvat|de învățat|read|solve|memorize|complete|write)\s+\S""",
    )

    private val captions = columns.entries.sortedByDescending { it.key.length }

    private fun labels(value: String): List<DiaryColumn> {
        var remaining = key(value)
        val roles = mutableListOf<DiaryColumn>()
        // OCR can merge translations or several neighboring captions into one box.
        while (remaining.isNotEmpty() && roles.size < 10) {
            val caption = captions.firstOrNull { remaining == it.key || remaining.startsWith(it.key + " ") }
                ?: return emptyList()
            roles += caption.value
            remaining = remaining.drop(caption.key.length).trimStart()
        }
        return roles.takeIf { remaining.isEmpty() }.orEmpty()
    }

    internal fun column(value: String): DiaryColumn? {
        if (value.trim() in setOf("№", "#")) return DiaryColumn.NUMBER
        if (value.split('/', '|').any { key(it).replace(" ", "") in diaryFooterCaptions }) return DiaryColumn.IGNORED
        if (value.any(Char::isDigit)) return null
        val roles = labels(value).distinct()
        return if (roles.size > 1) DiaryColumn.IGNORED else roles.singleOrNull()
    }

    internal fun weekday(value: String): Int? {
        val label = key(value.takeWhile { !it.isDigit() })
        val parts = label.split(' ')
        val resolved = parts.mapNotNull(days::get).distinct()
        return resolved.singleOrNull()?.takeIf { parts.all { part -> days[part] != null } }
    }

    internal fun filled(value: String): Boolean = value.isNotBlank() &&
        !separators.matches(value) && !value.contains("[?]") && column(value) == null && weekday(value) == null

    private fun cellValue(raw: String, field: DiaryColumn): String {
        val parts = raw.split(labelSeparator, limit = 2)
        val value = if (parts.size == 2 && column(parts.first()) == field) parts.last().trim() else raw.trim()
        if (!filled(value)) return ""
        return when (field) {
            DiaryColumn.SUBJECT -> value.takeIf { it.any(Char::isLetter) }.orEmpty()
            DiaryColumn.GRADE -> gradeCell(value)
            else -> value
        }
    }

    internal fun gradeCell(value: String): String =
        value.trim().removeSurrounding("(", ")").trim().takeIf(grade::matches).orEmpty()

    private fun recoverableHomework(raw: String): String {
        val value = cellValue(raw, DiaryColumn.HOMEWORK)
        if (value.isEmpty()) return ""
        val labeled = raw.split(labelSeparator, limit = 2).first().let { column(it) == DiaryColumn.HOMEWORK }
        return value.takeIf {
            labeled || (!number.matches(it) && (homeworkReference.containsMatchIn(it) || homeworkAction.containsMatchIn(it)))
        }.orEmpty()
    }

    internal fun containsRecordedText(value: String): Boolean =
        value.lineSequence().flatMap { it.split('|', '\t').asSequence() }.any {
            filled(it) && !number.matches(it.trim())
        }

    internal fun hasGrade(value: String, expected: Double): Boolean {
        val text = numericDate.replace(isoDate.replace(value, ""), "")
        if (text.split('|', '\t').any { it.trim().replace(',', '.').toDoubleOrNull() == expected }) return true
        val gradeLabel = Regex("""(?iu)(?:оценка|отметка|grade|mark|notă|nota)\s*[:=–-]?\s*(\d+(?:[.,]\d+)?)""")
        return gradeLabel.findAll(text).any { it.groupValues[1].replace(',', '.').toDoubleOrNull() == expected }
    }

    internal fun date(value: String): LocalDate? {
        val trimmed = value.trim()
        val dates = isoDate.findAll(trimmed).mapNotNull { parseLessonDate(it.value) } +
            numericDate.findAll(trimmed).mapNotNull { parseLessonDate(it.value) } +
            trimmed.splitToSequence('|', '\t').mapNotNull { cell ->
                val candidate = cell.trim()
                when {
                    weekday(candidate) != null -> parseLessonDate(weekdayDate(candidate))
                    dateLabel.containsMatchIn(candidate) -> parseLessonDate(dateLabel.replaceFirst(candidate, ""))
                    candidate == trimmed -> parseLessonDate(candidate)
                    else -> null
                }
            }
        return dates.distinct().take(2).toList().singleOrNull()
    }

    /** Column headers identify cells by x; weekday labels identify row groups even when vertical. */
    internal fun rows(candidates: List<OcrCandidate>): List<DiaryRow> = locatedRows(candidates).map(LocatedDiaryRow::entry).distinct()

    internal fun locatedRows(candidates: List<OcrCandidate>): List<LocatedDiaryRow> {
        val reference = LocalDate.now()
        val located = candidates.filter { it.box != null && it.confidence >= .45f }
        val headingCells = located.filter { column(it.text) != null }
        val dayCells = located.filter { weekday(it.text) != null }
        val months = located.mapNotNull { cell -> monthHeading(cell.text)?.let { cell.box!! to it } }
        val content = located.filter { filled(it.text) && monthHeading(it.text) == null }
        if (content.isEmpty()) return emptyList()
        val tolerance = content.map { it.box!!.height }.sorted().let { it[it.size / 2] * .58f }.coerceAtLeast(3f)
        val headerRows = lineGroups(headingCells, tolerance).map(::mergeAdjacentCaptions).flatMap(::splitTables).filter { header ->
            val fields = header.mapNotNull { column(it.text) }.toSet() - DiaryColumn.IGNORED
            DiaryColumn.HOMEWORK in fields || (DiaryColumn.SUBJECT in fields && fields.size >= 2)
        }
        val dates = located.filter { column(it.text) == null && date(it.text) != null }
        return lineGroups(content, tolerance).flatMap { row ->
            val y = row.first().box!!.y
            val previous = headerRows.filter { y > it.first().box!!.y + tolerance }
            val headerY = previous.maxOfOrNull { it.first().box!!.y }
            if (headerY == null) return@flatMap listOfNotNull(recoverHomeworkRow(row, dayCells, tolerance))
            previous.filter { abs(headerY - it.first().box!!.y) <= tolerance }.mapNotNull { header ->
                val first = header.first().box!!
                val last = header.last().box!!
                val firstSubject = header.firstOrNull { column(it.text) == DiaryColumn.SUBJECT }?.box ?: first
                val firstNumber = header.firstOrNull { column(it.text) == DiaryColumn.NUMBER }?.box
                val month = months.filter { (box, _) -> box.y < headerY && box.x in (first.left - 8 * tolerance)..last.right }
                    .maxByOrNull { it.first.y }?.second
                val nextHeaderY = headerRows.asSequence().map { it.first().box!! }
                    .filter { it.y > headerY + tolerance && abs(it.left - first.left) <= 3 * tolerance }
                    .minOfOrNull { it.y } ?: Float.POSITIVE_INFINITY
                val dayAnchors = dayCells.filter {
                    it.box!!.x < firstSubject.x && it.box.x >= first.left - 8 * tolerance &&
                        it.box.y >= headerY - tolerance && it.box.y < nextHeaderY
                }
                val day = dayAnchors
                    .filter { it.box!!.vertical || it.box.y <= y + tolerance }
                    .minByOrNull { abs(y - it.box!!.y) } ?: dayAnchors.singleOrNull()
                val left = first.left - tolerance
                val right = last.right + last.height * 1.5f
                val byColumn = row.mapNotNull { cell ->
                    val box = cell.box!!
                    if (box.left > right) return@mapNotNull null
                    val rowNumber = header.none { column(it.text) == DiaryColumn.NUMBER } &&
                        box.left in (left - 6 * tolerance)..left && box.right < first.left &&
                        box.right - box.left <= tolerance && number.matches(cell.text.trim())
                    if (!rowNumber && box.x < left) return@mapNotNull null
                    val caption = header.firstOrNull { it.box!!.x in box.left..box.right }
                        ?: header.minBy { abs(it.box!!.x - box.x) }
                    val field = if (rowNumber) DiaryColumn.NUMBER else column(caption.text)
                    field?.takeIf { cell.confidence >= .55f || it == DiaryColumn.HOMEWORK }?.let {
                        val value = cellValue(cell.text, it)
                        if (value.isEmpty()) null else it to cell.copy(text = value)
                    }
                }.groupBy({ it.first }, { it.second })
                fun field(column: DiaryColumn) = byColumn[column].orEmpty().joinToString(" ") { it.text }.trim()
                val subject = field(DiaryColumn.SUBJECT)
                val homeworkCells = byColumn[DiaryColumn.HOMEWORK].orEmpty().ifEmpty {
                    if (header.any { column(it.text) == DiaryColumn.HOMEWORK }) emptyList()
                    else listOfNotNull(row.filter { it.box!!.left >= firstSubject.right }.mapNotNull { cell ->
                        recoverableHomework(cell.text).takeIf(String::isNotBlank)?.let { cell.copy(text = it) }
                    }.distinctBy { it.text }.singleOrNull())
                }
                val homework = homeworkCells.joinToString(" ") { it.text }
                val grade = field(DiaryColumn.GRADE).takeIf(grade::matches).orEmpty()
                if (subject.isBlank() && homework.isBlank() && grade.isBlank()) return@mapNotNull null
                val index = number.matchEntire(field(DiaryColumn.NUMBER))?.groupValues?.get(1)?.toIntOrNull()
                val dateCell = field(DiaryColumn.DATE)
                val writtenDay = day?.let { weekdayDate(it.text) }.orEmpty()
                val marginDay = if (day != null && month != null && firstNumber != null) {
                    val anchor = day.box!!
                    val distance = maxOf(3 * tolerance, anchor.height / 2 + tolerance)
                    located.filter { it.box!!.x >= first.left - 8 * tolerance && it.box.right <= firstNumber.left &&
                        abs(it.box.y - anchor.y) <= distance }
                        .mapNotNull { dayNumber(it.text) }.distinct().singleOrNull()?.toString().orEmpty()
                } else ""
                val rowDate = date(dateCell) ?: day?.let { anchor ->
                    date(anchor.text) ?: dates.filter { it.box!!.right <= firstSubject.left && abs(it.box.y - anchor.box!!.y) <= tolerance }
                        .mapNotNull { date(it.text) }.distinct().singleOrNull()
                } ?: dateFromMonth(dateCell.ifBlank { writtenDay.ifBlank { marginDay } }, month, reference)
                val rawDate = dateCell.ifBlank { writtenDay.ifBlank { marginDay } }
                val weekday = day?.let { weekday(it.text) }
                val suggested = if (rowDate == null && rawDate.isBlank()) diaryWeekDate(weekday, month, reference.year, reference) else null
                val entry = DiaryRow(weekday ?: rowDate?.dayOfWeek?.value, index, subject, homework, grade,
                    (rowDate ?: suggested)?.toString() ?: rawDate,
                    field(DiaryColumn.START), field(DiaryColumn.END), field(DiaryColumn.ROOM), dateSuggested = suggested != null)
                LocatedDiaryRow(entry, homeworkCells.mapNotNull(OcrCandidate::box))
            }
        }.distinctBy(LocatedDiaryRow::entry)
    }

    private fun recoverHomeworkRow(row: List<OcrCandidate>, days: List<OcrCandidate>, tolerance: Float): LocatedDiaryRow? {
        val entry = row.mapNotNull { cell ->
            if (cell.box!!.vertical) return@mapNotNull null
            recoverableHomework(cell.text).takeIf(String::isNotBlank)?.let { cell to it }
        }.distinctBy { it.second }.singleOrNull() ?: return null
        val (cell, homework) = entry
        val box = cell.box!!
        val day = days.filter { it.box!!.right <= box.left && (it.box.vertical || it.box.y <= box.y + tolerance) }
            .minByOrNull { abs(box.y - it.box!!.y) }
        val dayText = day?.text.orEmpty()
        return LocatedDiaryRow(DiaryRow(weekday(dayText), null, "", homework, "", date(dayText)?.toString() ?: weekdayDate(dayText)), listOf(box))
    }

    private fun mergeAdjacentCaptions(row: List<OcrCandidate>): List<OcrCandidate> {
        val merged = mutableListOf<OcrCandidate>()
        for (caption in row) {
            val previous = merged.lastOrNull()
            val box = caption.box!!
            val before = previous?.box
            if (previous != null && before != null && column(previous.text) == column(caption.text) &&
                box.left - before.right <= minOf(before.height, box.height)
            ) {
                merged[merged.lastIndex] = OcrCandidate(previous.text + " / " + caption.text, minOf(previous.confidence, caption.confidence),
                    DiaryBox(before.left, minOf(before.top, box.top), maxOf(before.right, box.right), maxOf(before.bottom, box.bottom)))
            } else merged += caption
        }
        return merged
    }

    private fun splitTables(row: List<OcrCandidate>): List<List<OcrCandidate>> {
        val tables = mutableListOf<MutableList<OcrCandidate>>()
        var table = mutableListOf<OcrCandidate>()
        tables += table
        for (caption in row) {
            if (column(caption.text) == DiaryColumn.SUBJECT && table.any { column(it.text) == DiaryColumn.SUBJECT }) {
                table = mutableListOf()
                tables += table
            }
            table += caption
        }
        return tables
    }

    internal fun delimitedRows(text: String): List<DiaryRow> {
        val reference = LocalDate.now()
        var fields = emptyList<DiaryColumn?>()
        var day: Int? = null
        var currentDate = ""
        var month: Int? = null
        var suggested = false
        return text.lineSequence().mapNotNull { line ->
            val trimmed = line.trim()
            val cells = trimmed.removePrefix("|").let { if (trimmed.startsWith('|')) it.removeSuffix("|") else it }
                .split('|', '\t').map(String::trim)
            val head = cells.map(::column)
            val headingMonth = if (cells.count(String::isNotBlank) <= 2) monthHeading(cells.joinToString(" ").trim()) else null
            if (headingMonth != null) {
                month = headingMonth
                return@mapNotNull null
            }
            val dayCell = cells.firstOrNull { weekday(it) != null }
            if (dayCell != null) {
                day = weekday(dayCell)
                val remaining = cells.filter { it.isNotBlank() && it != dayCell }
                val adjacent = remaining.singleOrNull()
                    ?.takeIf { parseLessonDate(it) != null || (month != null && dayNumber(it) != null) }.orEmpty()
                val raw = weekdayDate(dayCell).ifBlank { adjacent }
                val known = date(dayCell) ?: date(line) ?: parseLessonDate(adjacent) ?: dateFromMonth(raw, month, reference)
                val guessed = if (known == null && raw.isBlank()) diaryWeekDate(day, month, reference.year, reference) else null
                currentDate = (known ?: guessed)?.toString() ?: raw
                suggested = guessed != null
                if (remaining.isEmpty() || adjacent.isNotEmpty()) return@mapNotNull null
            }
            if ((DiaryColumn.HOMEWORK in head || DiaryColumn.SUBJECT in head) &&
                head.filterNotNull().size == cells.count(String::isNotBlank)) {
                fields = head
                return@mapNotNull null
            }
            if (cells.all { it.isEmpty() || separators.matches(it) }) return@mapNotNull null
            if (fields.isEmpty() || cells.size != fields.size) {
                val homework = cells.map(::recoverableHomework).filter(String::isNotBlank).distinct().singleOrNull()
                    ?: return@mapNotNull null
                return@mapNotNull DiaryRow(day, null, "", homework, "", currentDate, dateSuggested = suggested)
            }
            fun cell(column: DiaryColumn) = cellValue(cells.getOrNull(fields.indexOf(column)).orEmpty(), column)
            val subject = cell(DiaryColumn.SUBJECT)
            val homework = cell(DiaryColumn.HOMEWORK)
            val grade = cell(DiaryColumn.GRADE)
            if (subject.isEmpty() && homework.isEmpty() && grade.isEmpty()) return@mapNotNull null
            val writtenDate = cell(DiaryColumn.DATE)
            val dateCell = writtenDate.ifBlank { currentDate }
            val rowDate = date(dateCell) ?: dateFromMonth(dateCell, month, reference)
            val index = number.matchEntire(cell(DiaryColumn.NUMBER))?.groupValues?.get(1)?.toIntOrNull()
            DiaryRow(day ?: rowDate?.dayOfWeek?.value, index, subject, homework, grade,
                rowDate?.toString() ?: dateCell, cell(DiaryColumn.START), cell(DiaryColumn.END), cell(DiaryColumn.ROOM),
                dateSuggested = writtenDate.isBlank() && suggested)
        }.distinct().toList()
    }

    private fun weekdayDate(label: String): String {
        val prefix = label.takeWhile { !it.isDigit() }
        if (!weekdayDatePrefix.matches(prefix)) return ""
        return label.drop(prefix.length).trim().take(40)
    }

    private fun monthHeading(value: String): Int? {
        val trimmed = value.trim()
        if (monthCaption.containsMatchIn(trimmed)) return lessonMonth(monthCaption.replaceFirst(trimmed, ""))
        return trimmed.takeIf { it.any(Char::isLetter) }?.let(::lessonMonth)
    }

    private fun dayNumber(value: String): Int? =
        calendarDay.matchEntire(value.trim())?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..31 }

    private fun dateFromMonth(value: String, month: Int?, reference: LocalDate): LocalDate? {
        if (month == null) return null
        return dayNumber(value)?.let { lessonDate(reference.year, month, it) }
    }

    private fun lineGroups(cells: List<OcrCandidate>, tolerance: Float): List<List<OcrCandidate>> {
        val lines = mutableListOf<MutableList<OcrCandidate>>()
        for (cell in cells.sortedBy { it.box!!.y }) {
            val line = lines.lastOrNull()
            if (line == null || abs(line.first().box!!.y - cell.box!!.y) > tolerance) lines += mutableListOf(cell)
            else line += cell
        }
        return lines.map { row -> row.sortedBy { it.box!!.x } }
    }

    internal fun transcript(candidates: List<OcrCandidate>): String {
        return transcriptLines(candidates).joinToString("\n") { line -> line.joinToString(" | ", transform = ::markedText) }
    }

    private fun transcriptLines(candidates: List<OcrCandidate>): List<List<OcrCandidate>> {
        if (candidates.isEmpty() || candidates.any { it.box == null }) return candidates.map(::listOf)
        val tolerance = candidates.filterNot { it.box!!.vertical }.map { it.box!!.height }.sorted()
            .let { it.getOrNull(it.size / 2)?.times(.58f) ?: 3f }.coerceAtLeast(3f)
        return lineGroups(candidates, tolerance)
    }

    private fun markedText(candidate: OcrCandidate) =
        candidate.text + if (candidate.confidence < .55f) " [?]" else ""
}
